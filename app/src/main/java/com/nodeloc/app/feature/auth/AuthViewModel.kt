package com.nodeloc.app.feature.auth

import com.nodeloc.app.core.util.EmailFormat
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.core.util.rethrowIfCancellation
import android.content.Context
import androidx.browser.customtabs.CustomTabsIntent
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.model.NodeSummary
import com.nodeloc.app.core.model.UserFieldDefinition
import com.nodeloc.app.core.network.ApiInterest
import com.nodeloc.app.core.network.ApiSuggestedNode
import com.nodeloc.app.core.network.AuthError
import com.nodeloc.app.core.network.SignupResult
import com.nodeloc.app.feature.node.NodeSummaryFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LoginState(
    val identifier: String = "",
    val password: String = "",
    val secondFactorRequired: Boolean = false,
    val useBackupCode: Boolean = false,
    val secondFactorToken: String = "",
    val isSubmitting: Boolean = false,
    val error: String? = null,
)

data class UsernameCheck(
    val available: Boolean? = null,
    val suggestion: String? = null,
    val checking: Boolean = false,
    /** Why the name cannot be used, in the server's words. */
    val message: String? = null,
    /** Names to try instead, offered only when this one is taken. */
    val suggestions: List<String> = emptyList(),
)

/**
 * What is known about the address so far.
 *
 * No "available" here, unlike the username: this site runs with
 * `hide_email_address_taken`, so `check_email.json` answers OK to everything
 * and there is no availability to report. Claiming one would be inventing it.
 */
data class EmailCheck(
    val checking: Boolean = false,
    val malformed: Boolean = false,
    val rejected: String? = null,
) {
    val settled: Boolean get() = !checking && !malformed && rejected == null
}

data class SignupState(
    val email: String = "",
    val username: String = "",
    val password: String = "",
    /** The server's own option string, not the label shown for it. */
    val gender: String? = null,
    val genderField: UserFieldDefinition? = null,
    /**
     * The nodes themselves, not their ids: "换一批" deals a batch that excludes
     * whatever is already picked, so a picked node is routinely absent from
     * [candidates] and there would be nothing left to draw it from.
     */
    val picked: List<NodeSummary> = emptyList(),
    val candidates: List<NodeSummary> = emptyList(),
    val emailCheck: EmailCheck = EmailCheck(),
    val usernameCheck: UsernameCheck = UsernameCheck(),
    val isSubmitting: Boolean = false,
    val error: String? = null,
) {
    val interests: Set<Int> get() = picked.mapTo(mutableSetOf()) { it.id }
}

/** A node recommended on the welcome page, with the join button's own state. */
data class SuggestedNode(
    val node: ApiSuggestedNode,
    val joined: Boolean = false,
    val busy: Boolean = false,
)

/**
 * The welcome page after a signup that signed the account straight in: who
 * they are and a few nodes to join, chosen from what they picked.
 */
data class RegisterDone(
    /** 昵称, or `u/username` without one. */
    val shownName: String,
    val nodes: List<SuggestedNode> = emptyList(),
    /** What finishing 新人指引 pays, when the server says; null hides the sentence. */
    val guideEnergy: Int? = null,
)

/**
 * The guided signup (web Signup / Mobile-Signup): 邮箱 → 验证 → 资料 → 兴趣,
 * one step on screen at a time and nothing sent to `auth/register` until the
 * last. 申请理由 shows only once the server asks for it — there is no public
 * flag for registration review. Going back keeps everything typed.
 */
data class RegisterState(
    val step: RegisterStep = RegisterStep.Email,
    val email: String = "",
    val code: String = "",
    val username: String = "",
    val nickname: String = "",
    val password: String = "",
    val inviteCode: String = "",
    val reason: String = "",
    val agreed: Boolean = false,
    val needsReason: Boolean = false,
    val codeSent: Boolean = false,
    /** The address the last code went to; the same one within the cooldown is not mailed twice. */
    val codeSentTo: String = "",
    /** `email:code` the server has already confirmed, so going back and forth does not ask again. */
    val codeChecked: String = "",
    val sendingCode: Boolean = false,
    val verifying: Boolean = false,
    /** Seconds until 重新发送; 0 when it is live. */
    val resendIn: Int = 0,
    val usernameCheck: UsernameCheck = UsernameCheck(),
    /**
     * null while the list is still on its way; empty when there is nothing to
     * pick (an older server, or none configured) and the form has three steps.
     */
    val interests: List<ApiInterest>? = null,
    val minPicks: Int = 3,
    val maxPicks: Int = 30,
    val picks: List<Long> = emptyList(),
    val batch: Int = 0,
    /** Picks taken back since the last 换一批, newest first: they lead the batch on offer. */
    val returned: List<Long> = emptyList(),
    val isSubmitting: Boolean = false,
    /** Which of the last step's two buttons is the one working: 先跳过 or the main one. */
    val skipping: Boolean = false,
    /** The sentence under each field: the server's, or ours for a field left empty. */
    val fieldErrors: Map<String, String> = emptyMap(),
    val error: String? = null,
    val done: RegisterDone? = null,
) {
    val emailValid: Boolean get() = EmailFormat.isValid(email.trim())
    val passwordLongEnough: Boolean get() = password.length >= PASSWORD_MINIMUM

    /** Counted as four until the list says otherwise, so the usual case does not jump from 3 to 4. */
    val hasInterests: Boolean get() = interests?.isNotEmpty() != false
    val steps: List<RegisterStep>
        get() = if (hasInterests) RegisterStep.entries else RegisterStep.entries - RegisterStep.Interests
    val chosenInterests: List<ApiInterest>
        get() = SignupFlow.chosen(interests.orEmpty(), picks)
    val offeredInterests: List<ApiInterest>
        get() = SignupFlow.offered(interests.orEmpty(), picks, batch, returned)
    val canShuffle: Boolean get() = SignupFlow.batchCount(interests.orEmpty().size) > 1
    val needsMorePicks: Int get() = (minOf(minPicks, interests.orEmpty().size) - picks.size).coerceAtLeast(0)

    companion object {
        /** The server's rule, not a client guess: at least ten characters. */
        const val PASSWORD_MINIMUM = 10
    }
}

/**
 * Both sign-in paths and the step-by-step signup.
 *
 * The 2FA branch is the subtle one: the server answering
 * `invalid_second_factor` on a *first* attempt is a prompt, not a failure, so
 * the form expands in place rather than bouncing the user out with an error.
 */
class AuthViewModel : ViewModel() {
    private val services = ServiceLocator.get
    private val authService = services.authService
    private val client = services.client
    private val session = services.session
    private val preferences = services.preferences
    // The application context in the app's language, for string resources;
    // never an Activity. Read per use, as the language can change meanwhile.
    private val context get() = com.nodeloc.app.core.util.AppLocale.localized(services.appContext)

    private val _login = MutableStateFlow(LoginState())
    val login: StateFlow<LoginState> = _login.asStateFlow()

    private val _signup = MutableStateFlow(SignupState())
    val signup: StateFlow<SignupState> = _signup.asStateFlow()

    private val _register = MutableStateFlow(RegisterState())
    val register: StateFlow<RegisterState> = _register.asStateFlow()
    private var registerUsernameJob: Job? = null
    private var resendJob: Job? = null
    private var interestsJob: Job? = null

    private var emailJob: Job? = null
    private var usernameJob: Job? = null

    // -------------------------------------------------------------- login

    fun updateIdentifier(value: String) {
        _login.value = _login.value.copy(identifier = value, error = null)
    }

    fun updatePassword(value: String) {
        _login.value = _login.value.copy(password = value, error = null)
    }

    fun updateSecondFactor(value: String) {
        _login.value = _login.value.copy(secondFactorToken = value, error = null)
    }

    fun toggleBackupCode() {
        _login.value = _login.value.copy(useBackupCode = !_login.value.useBackupCode, secondFactorToken = "")
    }

    fun submitLogin(onSuccess: () -> Unit) {
        val current = _login.value
        if (current.isSubmitting) return
        viewModelScope.launch {
            _login.value = current.copy(isSubmitting = true, error = null)
            try {
                authService.login(
                    identifier = current.identifier,
                    password = current.password,
                    secondFactorToken = current.secondFactorToken.takeIf { it.isNotBlank() },
                    // 1 = TOTP, 2 = backup code.
                    secondFactorMethod = if (current.useBackupCode) 2 else 1,
                )
                session.onSignedIn()
                _login.value = LoginState()
                onSuccess()
            } catch (error: AuthError) {
                _login.value = if (error is AuthError.SecondFactorRequired) {
                    _login.value.copy(isSubmitting = false, secondFactorRequired = true, error = null)
                } else {
                    _login.value.copy(isSubmitting = false, error = error.text(context))
                }
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _login.value = _login.value.copy(isSubmitting = false, error = context.getString(R.string.auth_error_login_failed))
            }
        }
    }

    /**
     * A social sign-in in a Custom Tab (providers refuse embedded WebViews). The
     * browser comes back to `nodeloc://auth?code=…`, which MainActivity trades
     * for a token; the login screen watches for the session to appear.
     */
    fun startSocialLogin(context: Context, provider: String) {
        runCatchingCancellable {
            val url = authService.buildAuthorizationUrl(
                services.siteRepository.authProviders().firstOrNull { it.name == provider }?.providerUrl
                    ?: "${com.nodeloc.app.core.network.DiscourseConfig.BASE_URL}/auth/$provider",
            )
            CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, url.toUri())
        }.onFailure { ToastCenter.showError(it) }
    }

    fun forgotPassword(context: Context) {
        val login = _login.value.identifier.trim()
        viewModelScope.launch {
            if (login.isNotEmpty()) {
                runCatchingCancellable { client.requestPasswordReset(login) }
                    .onSuccess { ToastCenter.show(R.string.security_reset_sent) }
                    // Closing the challenge is a choice, not a failure.
                    .onFailure { if (it !is com.nodeloc.app.core.network.CaptchaCancelled) ToastCenter.showError(it) }
            } else {
                CustomTabsIntent.Builder().build().launchUrl(
                    context,
                    "${com.nodeloc.app.core.network.DiscourseConfig.BASE_URL}/password-reset".toUri(),
                )
            }
        }
    }

    // ------------------------------------------------------------- signup

    fun updateEmail(value: String) {
        emailJob?.cancel()
        val trimmed = value.trim()
        val check = when {
            trimmed.isEmpty() -> EmailCheck()
            !EmailFormat.isValid(trimmed) -> EmailCheck(malformed = true)
            else -> EmailCheck(checking = true)
        }
        _signup.value = _signup.value.copy(email = value, error = null, emailCheck = check)
        if (!check.checking) return
        emailJob = viewModelScope.launch {
            delay(400)
            // Only the server knows about blocked domains and screened
            // addresses. It stays quiet about a taken one here, so no answer
            // and a happy answer look alike — and both mean "carry on".
            val result = runCatchingCancellable { client.checkEmail(trimmed) }.getOrNull()
            _signup.value = _signup.value.copy(
                emailCheck = EmailCheck(rejected = result?.errors?.firstOrNull()?.takeIf { result.failed != null }),
            )
        }
    }

    fun updateUsername(value: String) {
        _signup.value = _signup.value.copy(username = value, usernameCheck = UsernameCheck(checking = true))
        usernameJob?.cancel()
        if (value.length < 3) {
            _signup.value = _signup.value.copy(usernameCheck = UsernameCheck())
            return
        }
        usernameJob = viewModelScope.launch {
            // 400ms is enough that typing a name doesn't fire a request per key.
            delay(400)
            val result = runCatchingCancellable { client.checkUsername(value) }.getOrNull()
            _signup.value = _signup.value.copy(
                usernameCheck = UsernameCheck(
                    available = result?.available,
                    suggestion = result?.suggestion,
                    checking = false,
                ),
            )
        }
    }

    fun updateSignupPassword(value: String) {
        _signup.value = _signup.value.copy(password = value, error = null)
    }

    fun updateGender(value: String) {
        _signup.value = _signup.value.copy(gender = value)
    }

    fun toggleInterest(node: NodeSummary) {
        val current = _signup.value.picked
        _signup.value = _signup.value.copy(
            picked = when {
                current.any { it.id == node.id } -> current.filterNot { it.id == node.id }
                // Three is the cap; picking a fourth is simply ignored.
                current.size < 3 -> current + node
                else -> current
            },
        )
    }

    /**
     * The site decides what a signup must answer, so the gender step is built
     * from `site.json` rather than from a list held here: a dropdown's value is
     * matched against the field's own options and anything else is treated as
     * unanswered.
     */
    fun loadSignupFields() {
        viewModelScope.launch {
            val site = services.siteRepository
            site.siteResponse()
            val field = site.signupUserFields().firstOrNull { it.fieldType == "dropdown" }
            _signup.value = _signup.value.copy(genderField = field)
        }
    }

    fun loadInterestCandidates() {
        viewModelScope.launch {
            val site = services.siteRepository
            site.siteResponse()
            val nodes = site.categories().values
                .filter { it.parentCategoryId != null }
                .map(NodeSummaryFactory::summary)
            _signup.value = _signup.value.copy(candidates = nextBatch(nodes))
        }
    }

    fun shuffleInterestCandidates() {
        val site = services.siteRepository
        val nodes = site.categories().values
            .filter { it.parentCategoryId != null }
            .map(NodeSummaryFactory::summary)
        _signup.value = _signup.value.copy(candidates = nextBatch(nodes))
    }

    /** A fresh eight, never dealing back something already picked. */
    private fun nextBatch(nodes: List<NodeSummary>): List<NodeSummary> {
        val picked = _signup.value.interests
        return nodes.filterNot { it.id in picked }.shuffled().take(8)
    }

    /** Returns true when the account was active immediately (no email step). */
    fun submitSignup(onResult: (SignupResult) -> Unit) {
        val current = _signup.value
        if (current.isSubmitting) return
        viewModelScope.launch {
            _signup.value = current.copy(isSubmitting = true, error = null)
            try {
                // Interest nodes are parked first: a fresh account may need
                // email activation before it can join anything, and this way
                // the choice survives to the next successful sign-in.
                preferences.setPendingInterestNodes(current.interests)
                val result = authService.signup(
                    username = current.username,
                    name = current.username,
                    email = current.email,
                    password = current.password,
                    userFields = buildMap {
                        val field = current.genderField
                        val gender = current.gender
                        if (field != null && gender != null) put(field.id, gender)
                    },
                )
                if (result is SignupResult.SignedIn) session.onSignedIn()
                _signup.value = _signup.value.copy(isSubmitting = false)
                onResult(result)
            } catch (error: AuthError.SignupNeedsActivation) {
                _signup.value = _signup.value.copy(isSubmitting = false)
                onResult(SignupResult.NeedsActivation(error.text(context)))
            } catch (error: AuthError) {
                // The server's own sentence, as the login path already does:
                // "用户名已被占用" is something the user can act on, and
                // replacing it with "please try again later" throws away the
                // only part of the answer that was worth reading.
                _signup.value = _signup.value.copy(isSubmitting = false, error = error.text(context))
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _signup.value = _signup.value.copy(
                    isSubmitting = false,
                    error = context.getString(R.string.auth_error_signup_failed),
                )
            }
        }
    }

    // ------------------------------------------------------------ register

    /** Asked for when the form opens, so the list is usually there long before the last step. */
    fun loadRegisterInterests() {
        if (interestsJob != null) return
        interestsJob = viewModelScope.launch {
            val choices = authService.signupInterests()
            _register.value = _register.value.copy(
                interests = choices?.interests.orEmpty(),
                minPicks = choices?.min ?: 3,
                maxPicks = choices?.max ?: 30,
            )
        }
    }

    fun updateRegister(transform: (RegisterState) -> RegisterState) {
        val before = _register.value
        val after = transform(before)
        // A field that changed loses the complaint about it.
        val cleared = after.fieldErrors.filterKeys { key ->
            when (key) {
                "email" -> after.email == before.email
                "agree" -> after.agreed == before.agreed
                "email_code" -> after.code == before.code && after.email == before.email
                "username" -> after.username == before.username
                "name" -> after.nickname == before.nickname
                "password" -> after.password == before.password
                "invite_code" -> after.inviteCode == before.inviteCode
                "reason" -> after.reason == before.reason
                else -> true
            }
        }
        _register.value = after.copy(fieldErrors = cleared, error = null)
        if (after.username != before.username) checkRegisterUsername(after.username)
        // The sixth digit is the whole answer; nothing is gained by a tap on 验证.
        if (after.step == RegisterStep.Code && after.code != before.code && after.code.length == 6) verifyRegisterCode()
    }

    private fun checkRegisterUsername(value: String) {
        registerUsernameJob?.cancel()
        val name = value.trim()
        if (name.length < 3) {
            _register.value = _register.value.copy(usernameCheck = UsernameCheck())
            return
        }
        _register.value = _register.value.copy(usernameCheck = UsernameCheck(checking = true))
        registerUsernameJob = viewModelScope.launch {
            delay(400)
            val result = runCatchingCancellable { client.checkUsername(name) }.getOrNull()
            _register.value = _register.value.copy(
                usernameCheck = UsernameCheck(
                    available = result?.available,
                    suggestion = result?.suggestion,
                    message = result?.message,
                    suggestions = if (result?.taken == true) {
                        SignupFlow.suggestions(name, java.time.Year.now().value)
                    } else {
                        emptyList()
                    },
                ),
            )
        }
    }

    private fun goTo(step: RegisterStep, state: RegisterState = _register.value) {
        _register.value = state.copy(step = step, error = null)
    }

    /**
     * System back and the header arrow: one step back, with everything typed
     * kept. False when there is no step to go back to and the flow itself
     * should be left.
     */
    fun registerBack(): Boolean {
        val current = _register.value
        // Mid-request the press is swallowed: the answer is about to move the
        // form somewhere, and a step change under it would be undone or worse.
        if (current.isSubmitting) return true
        if (current.done != null) return false
        val at = current.steps.indexOf(current.step)
        if (at <= 0) return false
        goTo(current.steps[at - 1])
        return true
    }

    /** 换个邮箱: back to the first step with the address still there to fix. */
    fun changeRegisterEmail() = goTo(RegisterStep.Email)

    private fun emailProblems(state: RegisterState): Map<String, String> = buildMap {
        if (!state.emailValid) {
            put("email", context.getString(if (state.email.isBlank()) R.string.signup_email_missing else R.string.auth_email_invalid))
        }
        if (!state.agreed) put("agree", context.getString(R.string.signup_agree_missing))
    }

    private fun profileProblems(state: RegisterState): Map<String, String> = buildMap {
        val name = state.username.trim()
        when {
            name.isEmpty() -> put("username", context.getString(R.string.signup_username_missing))
            name.length < 3 -> put("username", context.getString(R.string.signup_username_short))
            // Already said under the field; repeating the server's sentence here keeps the button from looking dead.
            state.usernameCheck.available == false ->
                put("username", state.usernameCheck.message ?: context.getString(R.string.auth_username_taken))
        }
        when {
            state.password.isEmpty() -> put("password", context.getString(R.string.signup_password_missing))
            !state.passwordLongEnough ->
                put("password", context.getString(R.string.register_password_short, RegisterState.PASSWORD_MINIMUM))
        }
        if (state.needsReason && state.reason.trim().length !in 10..500) {
            put("reason", context.getString(R.string.signup_reason_length))
        }
    }

    /**
     * 发送验证码, then a minute before it can be asked again. With [resend]
     * false and a code to this very address still inside that minute, nothing
     * is mailed: the user came back to this step and only wants to go forward.
     */
    fun sendRegisterCode(resend: Boolean = false) {
        val current = _register.value
        if (current.sendingCode) return
        val problems = emailProblems(current)
        if (problems.isNotEmpty()) {
            _register.value = current.copy(step = RegisterStep.Email, fieldErrors = current.fieldErrors + problems, error = null)
            return
        }
        val email = current.email.trim()
        if (current.resendIn > 0) {
            if (!resend && current.codeSentTo == email) goTo(RegisterStep.Code)
            // A different address inside the minute falls through to the
            // server, which keeps its own count and says so if it minds.
            if (resend || current.codeSentTo == email) return
        }
        _register.value = current.copy(sendingCode = true, error = null, fieldErrors = current.fieldErrors - "email" - "email_code")
        viewModelScope.launch {
            try {
                authService.requestSignupEmailCode(email)
                _register.value = _register.value.copy(
                    sendingCode = false,
                    codeSent = true,
                    codeSentTo = email,
                    codeChecked = "",
                    code = "",
                    step = RegisterStep.Code,
                )
                startResendCountdown()
                if (resend) ToastCenter.show(R.string.signup_code_resent, email)
            } catch (error: AuthError.SignupRejected) {
                val now = _register.value
                // About the address itself: back to where it can be fixed.
                // Anything else (asked too often, say) is said where the user
                // is — under the code field when this was a resend.
                val aboutEmail = "email" in error.fields
                val field = if (now.step == RegisterStep.Code && !aboutEmail) "email_code" else "email"
                _register.value = now.copy(
                    sendingCode = false,
                    step = if (aboutEmail) RegisterStep.Email else now.step,
                    fieldErrors = now.fieldErrors + (field to (error.fields["email"] ?: error.text(context))),
                )
            } catch (error: AuthError) {
                _register.value = _register.value.copy(sendingCode = false, error = error.text(context))
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _register.value = _register.value.copy(sendingCode = false, error = context.getString(R.string.error_action_failed))
            }
        }
    }

    private fun startResendCountdown() {
        resendJob?.cancel()
        resendJob = viewModelScope.launch {
            for (left in 60 downTo 1) {
                _register.value = _register.value.copy(resendIn = left)
                delay(1000)
            }
            _register.value = _register.value.copy(resendIn = 0)
        }
    }

    /**
     * The second step's 验证: the code has to be right before 资料 opens. It
     * is not spent here; the last step sends it again with everything else.
     */
    fun verifyRegisterCode() {
        val current = _register.value
        if (current.verifying) return
        val email = current.email.trim()
        val code = current.code.trim()
        if (code.length != 6) {
            _register.value = current.copy(fieldErrors = current.fieldErrors + ("email_code" to context.getString(R.string.signup_code_incomplete)))
            return
        }
        val key = "$email:$code"
        if (current.codeChecked == key) {
            goTo(RegisterStep.Profile)
            return
        }
        _register.value = current.copy(verifying = true, error = null, fieldErrors = current.fieldErrors - "email_code")
        viewModelScope.launch {
            try {
                authService.checkSignupEmailCode(email, code)
                val now = _register.value
                // Typed over while the answer was on its way: that answer is about another code.
                if (now.code.trim() != code || now.email.trim() != email) {
                    _register.value = now.copy(verifying = false)
                    return@launch
                }
                _register.value = now.copy(
                    verifying = false,
                    codeChecked = key,
                    step = if (now.step == RegisterStep.Code) RegisterStep.Profile else now.step,
                )
            } catch (error: AuthError.SignupRejected) {
                _register.value = _register.value.copy(
                    verifying = false,
                    fieldErrors = _register.value.fieldErrors + ("email_code" to (error.fields["email_code"] ?: error.text(context))),
                )
            } catch (error: AuthError) {
                _register.value = _register.value.copy(verifying = false, error = error.text(context))
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _register.value = _register.value.copy(verifying = false, error = context.getString(R.string.error_action_failed))
            }
        }
    }

    /**
     * 资料's button: on to 兴趣 when there is such a step, otherwise this is
     * the last step and it registers.
     */
    fun registerNext(onResult: (SignupResult) -> Unit) {
        val current = _register.value
        if (current.isSubmitting) return
        val problems = profileProblems(current)
        if (problems.isNotEmpty()) {
            _register.value = current.copy(fieldErrors = current.fieldErrors + problems, error = null)
            return
        }
        if (current.interests == null) {
            // Still loading. Wait for the answer rather than guess: guessing
            // "none" would silently drop the step for someone on a slow line.
            _register.value = current.copy(isSubmitting = true, error = null)
            viewModelScope.launch {
                loadRegisterInterests()
                interestsJob?.join()
                _register.value = _register.value.copy(isSubmitting = false)
                registerNext(onResult)
            }
            return
        }
        if (current.hasInterests) goTo(RegisterStep.Interests) else submitRegister(skip = true, onResult = onResult)
    }

    fun toggleRegisterInterest(id: Long) {
        val current = _register.value
        val next = when {
            id in current.picks -> current.copy(picks = current.picks - id, returned = listOf(id) + (current.returned - id))
            current.picks.size >= current.maxPicks -> return
            else -> current.copy(picks = current.picks + id, returned = current.returned - id)
        }.copy(error = null)
        // The batch on offer was picked clean: deal the next one instead of leaving the space empty.
        _register.value = if (next.offeredInterests.isEmpty() && next.canShuffle) {
            next.copy(batch = next.batch + 1, returned = emptyList())
        } else {
            next
        }
    }

    fun shuffleRegisterInterests() {
        _register.value = _register.value.copy(batch = _register.value.batch + 1, returned = emptyList())
    }

    /**
     * The one call to `auth/register`, from the last step. [skip] is 先跳过:
     * register without interests. Whatever the server refuses is shown on the
     * step that owns the field, so the user lands where the fix is.
     */
    fun submitRegister(skip: Boolean = false, onResult: (SignupResult) -> Unit) {
        val current = _register.value
        if (current.isSubmitting) return
        val onInterests = current.step == RegisterStep.Interests
        if (onInterests && !skip && current.needsMorePicks > 0) return
        // The earlier steps once more: a field can have been changed on the way back.
        val earlier = emailProblems(current)
        if (earlier.isNotEmpty()) {
            _register.value = current.copy(step = RegisterStep.Email, fieldErrors = current.fieldErrors + earlier, error = null)
            return
        }
        if (current.code.trim().length != 6) {
            _register.value = current.copy(
                step = RegisterStep.Code,
                fieldErrors = current.fieldErrors + ("email_code" to context.getString(R.string.signup_code_incomplete)),
                error = null,
            )
            return
        }
        val profile = profileProblems(current)
        if (profile.isNotEmpty()) {
            _register.value = current.copy(step = RegisterStep.Profile, fieldErrors = current.fieldErrors + profile, error = null)
            return
        }
        val picked = if (onInterests && !skip) current.picks else emptyList()
        _register.value = current.copy(isSubmitting = true, skipping = skip, error = null, fieldErrors = emptyMap())
        viewModelScope.launch {
            try {
                val result = authService.register(
                    username = current.username,
                    email = current.email,
                    password = current.password,
                    emailCode = current.code,
                    inviteCode = current.inviteCode,
                    reason = current.reason.takeIf { current.needsReason },
                    name = current.nickname,
                    interests = picked,
                )
                resendJob?.cancel()
                if (result is SignupResult.SignedIn) {
                    session.onSignedIn()
                    _register.value = _register.value.copy(
                        isSubmitting = false,
                        resendIn = 0,
                        done = RegisterDone(
                            shownName = current.nickname.trim().ifEmpty { "u/${current.username.trim()}" },
                        ),
                    )
                    loadWelcome()
                } else {
                    _register.value = _register.value.copy(isSubmitting = false, resendIn = 0)
                }
                onResult(result)
            } catch (error: AuthError.SignupRejected) {
                val fields = error.fields - "captcha"
                val now = _register.value
                val owner = SignupFlow.stepFor(fields.keys)
                _register.value = now.copy(
                    isSubmitting = false,
                    step = owner ?: now.step,
                    // Asked for 申请理由: registration review is on. The field
                    // appears now, with the server's words under it.
                    needsReason = now.needsReason || "reason" in fields,
                    // A refused code was never confirmed, whatever the check said earlier.
                    codeChecked = if ("email_code" in fields) "" else now.codeChecked,
                    fieldErrors = fields,
                    error = error.text(context).takeIf { owner == null },
                )
            } catch (error: AuthError) {
                _register.value = _register.value.copy(isSubmitting = false, error = error.text(context))
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _register.value = _register.value.copy(
                    isSubmitting = false,
                    error = context.getString(R.string.auth_error_signup_failed),
                )
            }
        }
    }

    /**
     * Fills in the welcome page. Both halves are extras: a server that cannot
     * answer simply leaves its block off the page.
     */
    private fun loadWelcome() {
        viewModelScope.launch {
            val nodes = runCatchingCancellable { authService.suggestedNodes(3) }.getOrDefault(emptyList())
            if (nodes.isNotEmpty()) {
                _register.value.done?.let { done ->
                    _register.value = _register.value.copy(done = done.copy(nodes = nodes.map { SuggestedNode(it) }))
                }
            }
        }
        viewModelScope.launch {
            val energy = runCatchingCancellable { com.nodeloc.app.feature.profile.OnboardingApi(client.api).guide().energy }.getOrNull()?.takeIf { it > 0 }
            if (energy != null) {
                _register.value.done?.let { done ->
                    _register.value = _register.value.copy(done = done.copy(guideEnergy = energy))
                }
            }
        }
    }

    /** 加入 / 已加入 on a recommended node: flips first, and back if the server refuses. */
    fun toggleSuggestedNode(slug: String) {
        val before = _register.value.done?.nodes?.firstOrNull { it.node.slug == slug } ?: return
        if (before.busy) return
        val join = !before.joined
        setSuggestedNode(slug) { it.copy(joined = join, busy = true) }
        viewModelScope.launch {
            runCatchingCancellable { if (join) client.joinNode(slug) else client.leaveNode(slug) }
                .onSuccess { setSuggestedNode(slug) { it.copy(busy = false) } }
                .onFailure { error ->
                    setSuggestedNode(slug) { it.copy(joined = !join, busy = false) }
                    ToastCenter.showError(error)
                }
        }
    }

    private fun setSuggestedNode(slug: String, change: (SuggestedNode) -> SuggestedNode) {
        val done = _register.value.done ?: return
        _register.value = _register.value.copy(
            done = done.copy(nodes = done.nodes.map { if (it.node.slug == slug) change(it) else it }),
        )
    }

    /** Leaving the welcome page: the next signup on this device starts clean. */
    fun finishRegister() {
        resendJob?.cancel()
        registerUsernameJob?.cancel()
        val kept = _register.value
        _register.value = RegisterState(interests = kept.interests, minPicks = kept.minPicks, maxPicks = kept.maxPicks)
    }
}
