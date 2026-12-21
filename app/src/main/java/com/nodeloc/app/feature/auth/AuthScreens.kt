package com.nodeloc.app.feature.auth

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.X
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.Avatar
import com.nodeloc.app.core.design.FieldSurface
import com.nodeloc.app.core.design.FilledAccentButton
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLogo
import com.nodeloc.app.core.design.PrimaryButton
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.SecondaryButton
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.AuthProvider
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.network.SignupResult
import com.nodeloc.app.feature.nav.AppViewModel
import com.nodeloc.app.feature.nav.Navigator
import com.nodeloc.app.feature.nav.Route
import com.nodeloc.app.feature.node.nodeColor

/**
 * The whole auth flow lives in its own nested graph, so signing in never
 * unwinds the stack the user came from — they land back exactly where the gate
 * appeared.
 */
@Composable
fun AuthNavHost(app: AppViewModel, navigator: Navigator, startAtSignup: Boolean = false) {
    val controller = rememberNavController()
    val viewModel: AuthViewModel = viewModel()

    NavHost(
        navController = controller,
        startDestination = if (startAtSignup) Route.SignupEmail else Route.AuthLogin,
    ) {
        composable<Route.AuthLogin> {
            val signedIn = {
                app.refreshSession()
                app.refreshBadge()
                navigator.finishAuth()
            }
            // The provider runs in a Custom Tab and the result arrives through
            // MainActivity, so this screen only learns of it as the session
            // appearing.
            val context = androidx.compose.ui.platform.LocalContext.current
            var socialStarted by remember { mutableStateOf(false) }
            val isSignedIn by app.isSignedIn.collectAsState()
            LaunchedEffect(isSignedIn, socialStarted) {
                if (isSignedIn && socialStarted) {
                    socialStarted = false
                    signedIn()
                }
            }
            Box(Modifier.fillMaxSize()) {
                LoginScreen(
                    viewModel = viewModel,
                    onClose = navigator::back,
                    onSignedIn = signedIn,
                    onSignup = { controller.navigate(Route.SignupEmail) },
                    onSocial = {
                        socialStarted = true
                        viewModel.startSocialLogin(context, it)
                    },
                )
            }
        }
        composable<Route.SignupEmail> {
            val context = androidx.compose.ui.platform.LocalContext.current
            RegisterScreen(
                viewModel = viewModel,
                // Opened from 注册 this page is the root of the stack, and
                // popping the root does nothing: back has to leave the flow.
                onLeave = { if (controller.previousBackStackEntry != null) controller.popBackStack() else navigator.back() },
                onLogin = {
                    if (controller.previousBackStackEntry != null) controller.popBackStack()
                    else controller.navigate(Route.AuthLogin) { popUpTo(Route.SignupEmail) { inclusive = true } }
                },
                onSocial = { viewModel.startSocialLogin(context, it) },
                onResult = { result ->
                    when (result) {
                        // The welcome page takes over from here; leaving it is
                        // what ends the flow, so the session is only refreshed.
                        is SignupResult.SignedIn -> {
                            app.refreshSession()
                            app.refreshBadge()
                        }
                        is SignupResult.NeedsActivation -> {
                            val email = viewModel.register.value.email.trim()
                            viewModel.finishRegister()
                            controller.navigate(Route.SignupActivation(email))
                        }
                    }
                },
                onFinish = { guide ->
                    viewModel.finishRegister()
                    navigator.finishAuth()
                    if (guide) navigator.openOnboardingGuide()
                },
            )
        }
        composable<Route.SignupActivation> { entry ->
            ActivationScreen(entry.toRoute<Route.SignupActivation>().email) {
                // Leaves the whole flow rather than popping to the login form:
                // entered at the signup step that form is not on this stack at
                // all, so the pop found nothing and the screen was a dead end
                // reachable only by system back. There is nothing to do here
                // either way until the email link is followed.
                navigator.finishAuth()
            }
        }
    }
}

@Composable
private fun AuthScaffold(
    /** null leaves the wordmark and heading out, for a page that draws its own top. */
    title: String?,
    onBack: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    /** The guided signup's place: this step (from 1) of that many, drawn as segments beside the back arrow. */
    progress: Pair<Int, Int>? = null,
    /**
     * The step's one button. Pinned above the keyboard rather than left at the
     * end of the fields: on a short screen it was the first thing the keyboard
     * covered, which on a login form is the only control that matters.
     */
    action: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    // The keyboard inset belongs to the container, with the scroll inside it:
    // that is what shrinks the scrolling viewport, and only a viewport that
    // shrinks can bring a focused field out from under the keyboard. Applied
    // to the scroller itself it merely shifts the contents, and the field
    // stays covered. `adjustResize` in the manifest cannot stand in for it —
    // `enableEdgeToEdge` turns off the decor fitting it works through.
    Column(
        Modifier
            .fillMaxSize()
            .background(Nocturne.bg)
            .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = Space.page, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                HeaderIconButton(Lucide.ArrowLeft, stringResource(R.string.common_back), onClick = onBack)
            }
            if (progress != null) {
                val (at, total) = progress
                Row(
                    Modifier.weight(1f).padding(start = if (onBack != null) 8.dp else 0.dp, end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    repeat(total) { index ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(if (index < at) Nocturne.accent else Nocturne.divider),
                        )
                    }
                }
                Text(
                    stringResource(R.string.signup_position, at, total),
                    style = Type.body(13),
                    color = Nocturne.textSecondary,
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            trailing?.invoke()
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s4),
        ) {
            // The wordmark, not `NodelocLoader` — that one is the app's
            // spinner, and above a form it read as a screen that never
            // finished loading.
            if (title != null) {
                NodelocLogo(height = 30.dp)
                Text(title, style = Type.heading(26, FontWeight.Bold), color = Nocturne.text)
            }
            content()
            // Enough that the last field can clear the pinned button when the
            // keyboard brings it into view.
            Spacer(Modifier.height(Space.s4))
        }
        if (action != null) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(Nocturne.bg)
                    .padding(horizontal = 24.dp)
                    .padding(top = Space.s3, bottom = Space.s6),
            ) {
                action()
            }
        } else {
            Spacer(Modifier.height(Space.s6))
        }
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun AuthField(
    label: String,
    value: String,
    placeholder: String = "",
    isPassword: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    contentType: ContentType? = null,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: (() -> Unit)? = null,
    /** Fixed text ahead of what is typed, e.g. `u/`; it is not part of the value. */
    prefix: String? = null,
    onValueChange: (String) -> Unit,
) {
    // Focusing a field only guarantees the caret is revealed, which leaves the
    // field's own edges tucked under the keyboard or the pinned button; the
    // whole label-plus-field rect has to be asked for, with a margin.
    val bringIntoView = remember { BringIntoViewRequester() }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var focused by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val slack = with(density) { 16.dp.toPx() }
    // Keyed on the keyboard's height as well as the focus, because focus
    // arrives before the keyboard has finished sliding up: a single request
    // aims at a viewport that is still shrinking under it and lands short.
    // Every frame of the animation re-aims, and the last one settles right.
    val imeBottom = WindowInsets.ime.getBottom(density)
    LaunchedEffect(focused, imeBottom, size) {
        if (focused && size != IntSize.Zero) {
            bringIntoView.bringIntoView(
                Rect(0f, 0f, size.width.toFloat(), size.height + slack),
            )
        }
    }
    Column(
        Modifier
            .onSizeChanged { size = it }
            .bringIntoViewRequester(bringIntoView)
            .onFocusChanged { focused = it.hasFocus },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, style = Type.body(12), color = Nocturne.muted(0.55f))
        FieldSurface {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = Type.body(15).copy(color = Nocturne.text),
                cursorBrush = SolidColor(Nocturne.accent),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
                keyboardActions = KeyboardActions(
                    onNext = { onImeAction?.invoke() },
                    onDone = { onImeAction?.invoke() },
                    onGo = { onImeAction?.invoke() },
                ),
                // Autofill hints are what make the password manager and the SMS
                // code prompt appear at all.
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .then(
                        if (contentType != null) {
                            Modifier.semantics { this.contentType = contentType }
                        } else {
                            Modifier
                        },
                    ),
                decorationBox = { inner ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (prefix != null) Text(prefix, style = Type.body(15), color = Nocturne.textSecondary)
                        Box(Modifier.weight(1f)) {
                            if (value.isEmpty() && placeholder.isNotEmpty()) {
                                Text(placeholder, style = Type.body(15), color = Nocturne.muted(0.3f))
                            }
                            inner()
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun LoginScreen(
    viewModel: AuthViewModel,
    onClose: () -> Unit,
    onSignedIn: () -> Unit,
    onSignup: () -> Unit,
    onSocial: (String) -> Unit,
) {
    val state by viewModel.login.collectAsState()
    val context = LocalContext.current
    // site.json is cached for the session, so this is a map read after the
    // first screen that needed it — and an empty list until then, which just
    // leaves the password form standing on its own.
    var providers by remember { mutableStateOf(emptyList<AuthProvider>()) }
    // The code field is appended below the password, i.e. under the keyboard
    // that is still up from typing it. Focusing it is what scrolls it back
    // into view; there is nothing else on screen the user could want next.
    val passwordFocus = remember { FocusRequester() }
    val secondFactorFocus = remember { FocusRequester() }
    // Tapping the button with the password still empty means "next field", the
    // same as the keyboard's own action key — submitting an empty password
    // would only bounce off the server.
    val submit: () -> Unit = {
        if (state.identifier.isNotBlank() && state.password.isBlank()) {
            passwordFocus.requestFocus()
        } else {
            viewModel.submitLogin(onSignedIn)
        }
    }
    LaunchedEffect(state.secondFactorRequired) {
        if (state.secondFactorRequired) {
            // The field is composed this frame but not yet placed, and an
            // unattached FocusRequester throws rather than no-ops.
            withFrameNanos {}
            runCatching { secondFactorFocus.requestFocus() }
        }
    }
    LaunchedEffect(Unit) {
        runCatching {
            val site = ServiceLocator.get.siteRepository
            site.siteResponse()
            providers = site.authProviders().filter { it.canConnect != false }
        }
    }

    AuthScaffold(
        title = stringResource(R.string.common_login),
        onBack = onClose,
        trailing = {
            Text(
                stringResource(R.string.common_signup),
                style = Type.body(14, FontWeight.SemiBold),
                color = Nocturne.accent,
                modifier = Modifier.clickable(onClick = onSignup).padding(8.dp),
            )
        },
        action = {
            // Pinned with the button rather than left in the form: it is the
            // answer to pressing that button, and in the form it appeared in
            // the strip of scrolled-away content behind the keyboard.
            state.error?.let {
                Text(
                    it,
                    style = Type.body(13),
                    color = Nocturne.danger,
                    modifier = Modifier.padding(bottom = Space.s3),
                )
            }
            FilledAccentButton(
                stringResource(R.string.common_continue),
                loading = state.isSubmitting,
                onClick = submit,
            )
        },
    ) {
        Text(
            stringResource(R.string.auth_terms),
            style = Type.body(12),
            color = Nocturne.muted(0.45f),
        )

        // Straight from `site.json`: the server owns every one of these
        // registrations, so adding a provider there adds a button here.
        providers.forEach { provider ->
            ProviderButton(provider) { onSocial(provider.name) }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(1.dp).background(Nocturne.divider))
            Text(stringResource(R.string.common_or), style = Type.body(12), color = Nocturne.muted(0.4f))
            Box(Modifier.weight(1f).height(1.dp).background(Nocturne.divider))
        }

        AuthField(
            label = stringResource(R.string.auth_identifier),
            value = state.identifier,
            placeholder = stringResource(R.string.auth_identifier_hint),
            keyboardType = KeyboardType.Email,
            contentType = ContentType.Username,
            onImeAction = { passwordFocus.requestFocus() },
            onValueChange = viewModel::updateIdentifier,
        )
        AuthField(
            label = stringResource(R.string.auth_password),
            value = state.password,
            isPassword = true,
            contentType = ContentType.Password,
            focusRequester = passwordFocus,
            imeAction = ImeAction.Go,
            onImeAction = submit,
            onValueChange = viewModel::updatePassword,
        )

        if (state.secondFactorRequired) {
            AuthField(
                label = stringResource(if (state.useBackupCode) R.string.auth_backup_code else R.string.auth_code),
                value = state.secondFactorToken,
                placeholder = stringResource(if (state.useBackupCode) R.string.auth_backup_code else R.string.auth_code_hint),
                keyboardType = if (state.useBackupCode) KeyboardType.Text else KeyboardType.Number,
                contentType = if (state.useBackupCode) null else ContentType.SmsOtpCode,
                focusRequester = secondFactorFocus,
                imeAction = ImeAction.Go,
                onImeAction = { viewModel.submitLogin(onSignedIn) },
                onValueChange = viewModel::updateSecondFactor,
            )
            Text(
                stringResource(if (state.useBackupCode) R.string.auth_use_totp else R.string.auth_use_backup),
                style = Type.body(12),
                color = Nocturne.accent,
                modifier = Modifier.clickable { viewModel.toggleBackupCode() },
            )
        }

        Text(
            stringResource(R.string.auth_forgot),
            style = Type.body(12),
            color = Nocturne.muted(0.5f),
            modifier = Modifier.clickable { viewModel.forgotPassword(context) },
        )
    }
}

/**
 * 注册, guided (web Signup / Mobile-Signup): 邮箱 → 验证 → 资料 → 兴趣, one
 * step on screen at a time, then a welcome page. Nothing is registered until
 * the last step; what the server refuses there sends the user back to the
 * step that owns the field. 申请理由 shows only once the server asks for it,
 * and 人机验证 comes from the server's config, through [Captcha]. Without
 * 兴趣标签 to offer the form ends at 资料.
 */
@Composable
private fun RegisterScreen(
    viewModel: AuthViewModel,
    onLeave: () -> Unit,
    onLogin: () -> Unit,
    onSocial: (String) -> Unit,
    onResult: (SignupResult) -> Unit,
    onFinish: (guide: Boolean) -> Unit,
) {
    val state by viewModel.register.collectAsState()
    LaunchedEffect(Unit) { viewModel.loadRegisterInterests() }

    val done = state.done
    if (done != null) {
        // The account exists: "back" into the steps would only invite a second attempt.
        BackHandler { onFinish(false) }
        RegisterWelcome(done, onToggleNode = viewModel::toggleSuggestedNode, onFinish = onFinish)
        return
    }

    val back = { if (!viewModel.registerBack()) onLeave() }
    BackHandler(enabled = state.step != RegisterStep.Email || state.isSubmitting, onBack = back)
    val progress = state.steps.indexOf(state.step) + 1 to state.steps.size
    val finishLabel = stringResource(if (state.needsReason) R.string.signup_finish_review else R.string.signup_finish)
    val errorLine: @Composable () -> Unit = {
        state.error?.let {
            Text(it, style = Type.body(13), color = Nocturne.danger, modifier = Modifier.padding(bottom = Space.s3))
        }
    }

    when (state.step) {
        RegisterStep.Email -> AuthScaffold(
            title = stringResource(R.string.signup_email_title),
            onBack = back,
            progress = progress,
            action = {
                errorLine()
                FilledAccentButton(
                    stringResource(R.string.register_send_code),
                    loading = state.sendingCode,
                ) { viewModel.sendRegisterCode() }
            },
        ) { RegisterEmailStep(state, viewModel, onLogin, onSocial) }

        RegisterStep.Code -> AuthScaffold(
            title = stringResource(R.string.signup_code_title),
            onBack = back,
            progress = progress,
            action = {
                errorLine()
                FilledAccentButton(
                    stringResource(R.string.signup_verify),
                    loading = state.verifying,
                    onClick = viewModel::verifyRegisterCode,
                )
            },
        ) { RegisterCodeStep(state, viewModel) }

        RegisterStep.Profile -> AuthScaffold(
            title = stringResource(R.string.signup_profile_title),
            onBack = back,
            progress = progress,
            action = {
                errorLine()
                FilledAccentButton(
                    if (state.hasInterests) stringResource(R.string.signup_next) else finishLabel,
                    loading = state.isSubmitting,
                ) { viewModel.registerNext(onResult) }
            },
        ) { RegisterProfileStep(state, viewModel) }

        RegisterStep.Interests -> AuthScaffold(
            title = stringResource(R.string.signup_interests_title),
            onBack = back,
            progress = progress,
            action = {
                errorLine()
                val missing = state.needsMorePicks
                FilledAccentButton(
                    if (missing > 0) {
                        stringResource(R.string.signup_pick_more, missing)
                    } else {
                        stringResource(R.string.signup_finish_picked, finishLabel, state.picks.size)
                    },
                    enabled = missing == 0,
                    loading = state.isSubmitting && !state.skipping,
                ) { viewModel.submitRegister(skip = false, onResult = onResult) }
                Text(
                    stringResource(R.string.signup_skip),
                    style = Type.body(14, FontWeight.SemiBold),
                    color = Nocturne.textSecondary.copy(alpha = if (state.isSubmitting) 0.4f else 1f),
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Space.s2)
                        .clip(RoundedCornerShape(Radius.md))
                        .clickable(enabled = !state.isSubmitting) { viewModel.submitRegister(skip = true, onResult = onResult) }
                        .padding(vertical = 10.dp),
                )
            },
        ) { RegisterInterestsStep(state, viewModel) }
    }
}

/** The sentence under a step's heading. */
@Composable
private fun StepLead(text: String) {
    Text(text, style = Type.body(15), color = Nocturne.textSecondary)
}

/** A field's standing explanation, as opposed to [FieldNote]'s verdict on what was typed. */
@Composable
private fun FieldHint(text: String) {
    Text(text, style = Type.body(12), color = Nocturne.textSecondary)
}

@Composable
private fun RegisterEmailStep(
    state: RegisterState,
    viewModel: AuthViewModel,
    onLogin: () -> Unit,
    onSocial: (String) -> Unit,
) {
    var providers by remember { mutableStateOf(emptyList<AuthProvider>()) }
    LaunchedEffect(Unit) {
        runCatching {
            val site = ServiceLocator.get.siteRepository
            site.siteResponse()
            providers = site.authProviders().filter { it.canConnect != false }
        }
    }
    val errors = state.fieldErrors

    StepLead(stringResource(R.string.signup_email_lead))

    AuthField(
        label = stringResource(R.string.auth_email),
        value = state.email,
        placeholder = stringResource(R.string.auth_identifier_hint),
        keyboardType = KeyboardType.Email,
        contentType = ContentType.EmailAddress,
        imeAction = ImeAction.Go,
        onImeAction = { viewModel.sendRegisterCode() },
        onValueChange = { value -> viewModel.updateRegister { it.copy(email = value) } },
    )
    errors["email"]?.let { FieldNote(false, it) }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .clickable(role = androidx.compose.ui.semantics.Role.Checkbox) { viewModel.updateRegister { it.copy(agreed = !it.agreed) } }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.Checkbox(
            checked = state.agreed,
            onCheckedChange = null,
            colors = androidx.compose.material3.CheckboxDefaults.colors(
                checkedColor = Nocturne.accent,
                uncheckedColor = if (errors["agree"] != null) Nocturne.danger else Nocturne.textTertiary,
                checkmarkColor = Nocturne.bg,
            ),
        )
        Text(stringResource(R.string.register_agree), style = Type.body(13), color = Nocturne.textSecondary)
    }
    errors["agree"]?.let { FieldNote(false, it) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.register_have_account), style = Type.body(14), color = Nocturne.textSecondary)
        Text(
            stringResource(R.string.register_go_login),
            style = Type.body(14, FontWeight.Bold),
            color = Nocturne.accent,
            modifier = Modifier.clickable(onClick = onLogin).padding(horizontal = 4.dp, vertical = 6.dp),
        )
    }

    if (providers.isNotEmpty()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(1.dp).background(Nocturne.divider))
            Text(stringResource(R.string.register_or_providers), style = Type.body(12), color = Nocturne.muted(0.4f))
            Box(Modifier.weight(1f).height(1.dp).background(Nocturne.divider))
        }
        providers.forEach { provider -> ProviderButton(provider) { onSocial(provider.name) } }
    }
}

@Composable
private fun RegisterCodeStep(state: RegisterState, viewModel: AuthViewModel) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        // Composed this frame but not yet placed, and an unattached
        // FocusRequester throws rather than no-ops.
        withFrameNanos {}
        runCatching { focus.requestFocus() }
    }

    StepLead(stringResource(R.string.signup_code_lead, state.codeSentTo.ifEmpty { state.email.trim() }))

    AuthField(
        label = stringResource(R.string.signup_code_label),
        value = state.code,
        placeholder = stringResource(R.string.register_code_hint),
        keyboardType = KeyboardType.Number,
        contentType = ContentType.SmsOtpCode,
        focusRequester = focus,
        imeAction = ImeAction.Go,
        onImeAction = viewModel::verifyRegisterCode,
        onValueChange = { value -> viewModel.updateRegister { it.copy(code = value.filter(Char::isDigit).take(6)) } },
    )
    state.fieldErrors["email_code"]?.let { FieldNote(false, it) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val waiting = state.resendIn > 0 || state.sendingCode
        Text(
            if (state.resendIn > 0) {
                stringResource(R.string.signup_resend_in, state.resendIn)
            } else {
                stringResource(R.string.signup_resend)
            },
            style = Type.body(14, FontWeight.SemiBold),
            color = if (waiting) Nocturne.textSecondary else Nocturne.accent,
            modifier = Modifier
                .clickable(enabled = !waiting) { viewModel.sendRegisterCode(resend = true) }
                .padding(vertical = 8.dp),
        )
        Spacer(Modifier.weight(1f))
        Text(
            stringResource(R.string.signup_change_email),
            style = Type.body(14, FontWeight.SemiBold),
            color = Nocturne.accent,
            modifier = Modifier.clickable(onClick = viewModel::changeRegisterEmail).padding(vertical = 8.dp),
        )
    }

    Text(
        stringResource(R.string.signup_code_tip),
        style = Type.body(13),
        color = Nocturne.textSecondary,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(Nocturne.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisterProfileStep(state: RegisterState, viewModel: AuthViewModel) {
    val errors = state.fieldErrors
    val username = state.username.trim()
    val nickname = state.nickname.trim()

    StepLead(stringResource(R.string.signup_profile_lead))

    // 别人看到的你: the name as it will sit beside a post.
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.md))
            .background(Nocturne.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Avatar(
            (nickname.ifEmpty { username }.firstOrNull()?.uppercase() ?: stringResource(R.string.signup_preview_initial)),
            size = 44.dp,
            bg = Nocturne.accent,
            fg = Nocturne.neutral100,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.signup_preview_label), style = Type.body(12), color = Nocturne.textSecondary)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    when {
                        nickname.isNotEmpty() -> nickname
                        username.isNotEmpty() -> "u/$username"
                        else -> stringResource(R.string.signup_preview_empty)
                    },
                    style = Type.body(15, FontWeight.Bold),
                    color = Nocturne.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (nickname.isNotEmpty() && username.isNotEmpty()) {
                    Text("u/$username", style = Type.body(13), color = Nocturne.textSecondary, maxLines = 1)
                }
            }
        }
    }

    AuthField(
        label = stringResource(R.string.auth_username),
        value = state.username,
        contentType = ContentType.NewUsername,
        prefix = "u/",
        onValueChange = { value -> viewModel.updateRegister { it.copy(username = value.take(20)) } },
    )
    val check = state.usernameCheck
    when {
        errors["username"] != null -> FieldNote(false, errors.getValue("username"))
        check.checking -> Text(stringResource(R.string.common_checking), style = Type.body(12), color = Nocturne.textSecondary)
        check.available == true -> FieldNote(true, stringResource(R.string.auth_username_available))
        check.available == false -> FieldNote(false, check.message ?: stringResource(R.string.auth_username_taken))
    }
    FieldHint(stringResource(R.string.signup_username_rule))
    if (check.available == false && check.suggestions.isNotEmpty()) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.signup_username_try),
                style = Type.body(13),
                color = Nocturne.textSecondary,
                modifier = Modifier.align(Alignment.CenterVertically),
            )
            check.suggestions.forEach { suggestion ->
                Text(
                    suggestion,
                    style = Type.body(13, FontWeight.SemiBold),
                    color = Nocturne.text,
                    modifier = Modifier
                        .clip(CircleShape)
                        .border(1.dp, Nocturne.divider, CircleShape)
                        .clickable { viewModel.updateRegister { it.copy(username = suggestion) } }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }

    AuthField(
        label = stringResource(R.string.signup_nickname),
        value = state.nickname,
        onValueChange = { value -> viewModel.updateRegister { it.copy(nickname = value.take(50)) } },
    )
    errors["name"]?.let { FieldNote(false, it) } ?: FieldHint(stringResource(R.string.signup_nickname_hint))

    AuthField(
        label = stringResource(R.string.auth_password),
        value = state.password,
        placeholder = stringResource(R.string.register_password_short, RegisterState.PASSWORD_MINIMUM),
        isPassword = true,
        contentType = ContentType.NewPassword,
        onValueChange = { value -> viewModel.updateRegister { it.copy(password = value) } },
    )
    when {
        errors["password"] != null -> FieldNote(false, errors.getValue("password"))
        state.password.isNotEmpty() -> FieldNote(
            state.passwordLongEnough,
            stringResource(
                if (state.passwordLongEnough) R.string.auth_password_ok else R.string.register_password_short,
                RegisterState.PASSWORD_MINIMUM,
            ),
        )
    }

    if (state.needsReason) {
        AuthField(
            label = stringResource(R.string.register_reason),
            value = state.reason,
            placeholder = stringResource(R.string.register_reason_hint),
            onValueChange = { value -> viewModel.updateRegister { it.copy(reason = value) } },
        )
        errors["reason"]?.let { FieldNote(false, it) } ?: FieldHint(stringResource(R.string.signup_reason_hint))
    }

    AuthField(
        label = stringResource(R.string.register_invite),
        value = state.inviteCode,
        imeAction = ImeAction.Done,
        onValueChange = { value -> viewModel.updateRegister { it.copy(inviteCode = value) } },
    )
    errors["invite_code"]?.let { FieldNote(false, it) } ?: FieldHint(stringResource(R.string.register_invite_hint))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisterInterestsStep(state: RegisterState, viewModel: AuthViewModel) {
    val minimum = minOf(state.minPicks, state.interests.orEmpty().size)
    StepLead(stringResource(R.string.signup_interests_lead, minimum))

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            if (state.picks.isEmpty()) {
                stringResource(R.string.signup_picked_none)
            } else {
                stringResource(R.string.signup_picked_count, state.picks.size)
            },
            style = Type.body(14, FontWeight.SemiBold),
            color = if (state.needsMorePicks == 0) Nocturne.accent else Nocturne.textSecondary,
        )
        Spacer(Modifier.weight(1f))
        if (state.canShuffle) {
            SecondaryButton(stringResource(R.string.signup_shuffle), compact = true, onClick = viewModel::shuffleRegisterInterests)
        }
    }

    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        state.shownInterests.forEach { interest ->
            InterestChip(interest.name, picked = interest.id in state.picks) { viewModel.toggleRegisterInterest(interest.id) }
        }
    }
    if (state.canShuffle) FieldHint(stringResource(R.string.signup_shuffle_hint))
}

@Composable
private fun InterestChip(name: String, picked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(if (picked) Nocturne.accent.copy(alpha = 0.12f) else Nocturne.bg)
            .border(if (picked) 2.dp else 1.dp, if (picked) Nocturne.accent else Nocturne.divider, CircleShape)
            .toggleable(value = picked, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { onClick() })
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (picked) Icon(Lucide.Check, null, tint = Nocturne.accent, modifier = Modifier.size(15.dp))
        Text(
            name,
            style = Type.body(14, FontWeight.SemiBold),
            color = if (picked) Nocturne.accent else Nocturne.text,
            maxLines = 1,
        )
    }
}

/**
 * The page after a signup that signed the account in: what was picked, a few
 * nodes to join from it, and the way on. Each block is there only when there
 * is something to put in it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisterWelcome(
    done: RegisterDone,
    onToggleNode: (String) -> Unit,
    onFinish: (guide: Boolean) -> Unit,
) {
    AuthScaffold(
        title = null,
        action = {
            FilledAccentButton(stringResource(R.string.signup_enter_home)) { onFinish(false) }
            Text(
                stringResource(R.string.signup_open_guide),
                style = Type.body(14, FontWeight.SemiBold),
                color = Nocturne.accent,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = Space.s2)
                    .clip(RoundedCornerShape(Radius.md))
                    .clickable { onFinish(true) }
                    .padding(vertical = 10.dp),
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.s3),
        ) {
            Box(Modifier.size(72.dp).clip(CircleShape).background(Nocturne.accent), contentAlignment = Alignment.Center) {
                Icon(Lucide.Check, null, tint = Nocturne.neutral100, modifier = Modifier.size(34.dp))
            }
            Text(
                stringResource(R.string.signup_welcome, done.shownName),
                style = Type.heading(26, FontWeight.Bold),
                color = Nocturne.text,
                textAlign = TextAlign.Center,
            )
            Text(
                done.guideEnergy?.let { stringResource(R.string.signup_welcome_lead_energy, it) }
                    ?: stringResource(R.string.signup_welcome_lead),
                style = Type.body(15),
                color = Nocturne.textSecondary,
                textAlign = TextAlign.Center,
            )
        }

        if (done.picked.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.md))
                    .background(Nocturne.surface)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(stringResource(R.string.signup_picked_label), style = Type.body(13), color = Nocturne.textSecondary)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    done.picked.forEach { name ->
                        Text(
                            name,
                            style = Type.body(13, FontWeight.SemiBold),
                            color = Nocturne.accent,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Nocturne.accent.copy(alpha = 0.12f))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        if (done.nodes.isNotEmpty()) {
            Text(stringResource(R.string.signup_nodes_title), style = Type.body(14, FontWeight.Bold), color = Nocturne.text)
            done.nodes.forEach { item -> SuggestedNodeRow(item) { onToggleNode(item.node.slug) } }
        }
    }
}

@Composable
private fun SuggestedNodeRow(item: SuggestedNode, onToggle: () -> Unit) {
    val node = item.node
    val shape = RoundedCornerShape(Radius.md)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, Nocturne.divider, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val letter = (node.name.ifEmpty { node.slug }).take(1).uppercase()
        val logo = DiscourseConfig.absoluteUrl(node.logoUrl)
        val ground = nodeColor(node.color)
        when {
            logo != null -> RemoteAvatar(logo, letter, size = 40.dp)
            ground != null -> Avatar(letter, size = 40.dp, bg = ground, fg = Nocturne.neutral100)
            else -> Avatar(letter, size = 40.dp)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "n/${node.slug}",
                style = Type.body(15, FontWeight.Bold),
                color = Nocturne.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            node.description?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = Type.body(13), color = Nocturne.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (item.joined) {
            SecondaryButton(stringResource(R.string.node_joined), compact = true, onClick = onToggle)
        } else {
            PrimaryButton(stringResource(R.string.node_join), compact = true, onClick = onToggle)
        }
    }
}

/**
 * One "continue with…" row, with the provider's own mark on the left.
 *
 * Taller than an ordinary button because it is the first thing on the screen
 * and the mark has to be legible at a glance — a brand is recognised before it
 * is read, which is the whole reason for showing one.
 */
@Composable
private fun ProviderButton(provider: AuthProvider, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Radius.md)
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(shape)
            .border(1.dp, Nocturne.divider, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ProviderMark(provider)
        Text(
            stringResource(R.string.auth_continue_with, provider.label),
            style = Type.heading(15),
            color = Nocturne.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.Center,
        )
        // Balances the mark so the labels stay centred as a column.
        Spacer(Modifier.size(MARK_SIZE))
    }
}

private val MARK_SIZE = 22.dp

/**
 * Matched on the strategy name first and the server's Font Awesome hint
 * second, so a provider re-registered under a different name still gets its
 * mark. An unknown one gets blank space rather than a wrong logo.
 */
@Composable
private fun ProviderMark(provider: AuthProvider) {
    // The 2.0 server's names and hints are bare ("google", "apple", "x");
    // the Discourse-era ones ("google_oauth2", "fab-google") still match.
    val icon = provider.iconOverride?.removePrefix("fab-")
    when {
        provider.name in setOf("google", "google_oauth2") || icon == "google" ->
            Image(painterResource(R.drawable.ic_provider_google), null, Modifier.size(MARK_SIZE))
        provider.name == "telegram" || icon == "telegram" ->
            Image(painterResource(R.drawable.ic_provider_telegram), null, Modifier.size(MARK_SIZE))
        // GitHub's, X's and Apple's marks are one colour by design, and the
        // colour they take is the one the page is written in — black on white,
        // white on black. Tinted rather than shipped twice.
        provider.name == "github" || icon == "github" ->
            Icon(painterResource(R.drawable.ic_provider_github), null, Modifier.size(MARK_SIZE), tint = Nocturne.text)
        provider.name == "twitter" || icon == "x" || icon == "x-twitter" ->
            Icon(painterResource(R.drawable.ic_provider_x), null, Modifier.size(MARK_SIZE), tint = Nocturne.text)
        provider.name == "apple" || icon == "apple" ->
            Icon(painterResource(R.drawable.ic_provider_apple), null, Modifier.size(MARK_SIZE), tint = Nocturne.text)
        else -> Spacer(Modifier.size(MARK_SIZE))
    }
}

/** The tick-or-cross line under a field, as the username step draws it. */
@Composable
private fun FieldNote(good: Boolean, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            if (good) Lucide.Check else Lucide.X,
            null,
            tint = if (good) Nocturne.success else Nocturne.danger,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text,
            style = Type.body(12),
            color = if (good) Nocturne.success else Nocturne.danger,
        )
    }
}

@Composable
private fun ActivationScreen(email: String, onBackToLogin: () -> Unit) {
    // No back button here: the account exists, and going "back" into the signup
    // steps would only invite a duplicate attempt.
    AuthScaffold(stringResource(R.string.auth_check_email),
        action = {
            FilledAccentButton(stringResource(R.string.auth_back_to_login), onClick = onBackToLogin)
        },
    ) {
        Text(
            stringResource(R.string.auth_activation_detail, email),
            style = Type.body(14),
            color = Nocturne.muted(0.62f),
            textAlign = TextAlign.Start,
        )
        Text(
            stringResource(R.string.auth_activation_hint),
            style = Type.body(12),
            color = Nocturne.muted(0.45f),
        )
    }
}
