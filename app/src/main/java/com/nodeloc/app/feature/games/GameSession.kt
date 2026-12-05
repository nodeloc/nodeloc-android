package com.nodeloc.app.feature.games

import android.app.Activity
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.util.runCatchingCancellable
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** What the container needs to know about the game before its package is read. */
data class GameLaunch(
    val slug: String,
    val name: String,
    val logoUrl: String?,
    val approvedScopes: List<String>,
    val authorUsername: String?,
    val room: String?,
)

/** Rectangles and insets in CSS pixels (dp), as the SDK reports them. */
data class GameRect(val left: Float = 0f, val top: Float = 0f, val width: Float = 0f, val height: Float = 0f)
data class GameInsets(val top: Float = 0f, val right: Float = 0f, val bottom: Float = 0f, val left: Float = 0f)

/** What the session asks of the activity it runs in. */
interface GameHost {
    val activity: Activity
    fun applyOrientation(orientation: String?)
    /** The system share sheet; true once it opened. */
    fun share(text: String, link: String, image: File?): Boolean
    /** Leaves the game for the app's sign-in. */
    fun openSignIn()
    fun finishGame()
}

/**
 * One run of one game (§5.1): prepares the package, owns the web view, the
 * bridge and its modules, and the state [GameScreen] draws — loading screen,
 * exit guard, native confirmation sheets, toasts.
 *
 * Main-thread only. State is Compose state, so the screen follows it.
 */
class GameSession(val launch: GameLaunch, private val host: GameHost) {
    sealed interface Phase {
        data class Preparing(val step: GamePreparePhase) : Phase
        /** The page is loading; ends at `nl.ready()` or the timeout. */
        data object Loading : Phase
        data object Running : Phase
        data class Failed(val message: String) : Phase
    }

    val slug: String get() = launch.slug
    val launchRoom: String? get() = launch.room
    val api = GamesApi(ServiceLocator.get.client.api)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    var phase: Phase by mutableStateOf(Phase.Preparing(GamePreparePhase.Checking))
        private set
    // The JVM names keep the private setters clear of setLoadingProgress()/setMuted() below.
    @set:JvmName("assignLoadingProgress")
    var loadingProgress by mutableDoubleStateOf(0.0)
        private set
    var pkg: GamePackage? by mutableStateOf(null)
        private set
    var webView: WebView? by mutableStateOf(null)
        private set
    /** Bumped when the web view is replaced (a renderer crash), so the screen re-hosts it. */
    var webViewGeneration by mutableIntStateOf(0)
        private set
    var bridge: GameBridge? = null
        private set
    var gameService: String? = null
        private set
    private var imageOrigins: List<String> = emptyList()

    // Exit guard: while on, leaving asks first.
    private var exitGuardOn = false
    var exitGuardMessage: String? by mutableStateOf(null)
        private set
    var isConfirmingExit by mutableStateOf(false)

    var toast: String? by mutableStateOf(null)
        private set
    var externalLink: String? by mutableStateOf(null)
    var paymentPrompt: GamePaymentPrompt? by mutableStateOf(null)
        private set
    var depositPrompt: GameDepositPrompt? by mutableStateOf(null)
        private set
    var withdrawPrompt: GameWithdrawPrompt? by mutableStateOf(null)
        private set
    var stakePrompt: GameStakePrompt? by mutableStateOf(null)
        private set
    /** Base stakes the reader said not to confirm again this run. */
    val rememberedStakes = mutableSetOf<Long>()
    var showsPlayReminder by mutableStateOf(false)
    var showsAbout by mutableStateOf(false)
    var showsSignInPrompt by mutableStateOf(false)
        private set
    @set:JvmName("assignMuted")
    var isMuted by mutableStateOf(false)
        private set

    /** Measured by the screen, reported to the game. */
    var capsuleRect = GameRect()
    var safeArea = GameInsets()
    val pixelRatio: Float get() = host.activity.resources.displayMetrics.density

    private var audio: GameAudioModule? = null
    private var readyTimeout: Job? = null
    private var toastJob: Job? = null
    private var playClock: Job? = null
    private var paymentReply: CompletableDeferred<Boolean>? = null
    private var depositReply: CompletableDeferred<Long?>? = null
    private var withdrawReply: CompletableDeferred<Long?>? = null
    private var stakeReply: CompletableDeferred<Boolean?>? = null
    private var signInReply: CompletableDeferred<Boolean>? = null
    private var foreground = true
    var isClosed = false
        private set

    fun string(@StringRes id: Int, vararg args: Any): String = host.activity.getString(id, *args)

    // ------------------------------------------------------------------ start

    fun start() {
        if (isClosed) return
        current = this
        GamePackageManager.markRunning(slug, true)
        GameGate.rememberName(host.activity, slug, launch.name)
        host.applyOrientation(GamePackageManager.cachedOrientation(slug))
        startPlayClock()
        scope.launch { prepare() }
    }

    fun retry() {
        if (pkg != null && webView != null) loadEntry() else scope.launch { prepare() }
    }

    private suspend fun prepare() {
        phase = Phase.Preparing(GamePreparePhase.Checking)
        try {
            val config = scope.async { runCatchingCancellable { api.config() }.getOrNull() }
            val prepared = GamePackageManager.prepare(slug, api) { step -> if (!isClosed) phase = Phase.Preparing(step) }
            val fetched = config.await()
            gameService = GameWebView.acceptableService(fetched?.gameService, BuildConfig.DEBUG)
            imageOrigins = fetched?.imageOrigins.orEmpty()
            if (isClosed) return
            install(prepared)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: GamePackageError) {
            if (BuildConfig.DEBUG) Log.w("Game", "prepare $slug", error)
            phase = Phase.Failed(packageErrorMessage(error))
        } catch (error: Throwable) {
            if (BuildConfig.DEBUG) Log.w("Game", "prepare $slug", error)
            phase = Phase.Failed(string(R.string.game_error_network))
        }
    }

    private fun packageErrorMessage(error: GamePackageError): String =
        if (error is GamePackageError.ClientTooOld) string(error.messageRes, error.minimum) else string(error.messageRes)

    private fun install(prepared: GamePackageManager.Prepared) {
        val pkg = prepared.pkg
        this.pkg = pkg
        host.applyOrientation(pkg.manifest.orientation)

        // Declared ∩ approved (§3.2). Offline, the directory's approval stands in.
        val declared = pkg.manifest.scopes.orEmpty().toSet()
        val approved = (prepared.release?.approvedScopes ?: launch.approvedScopes).toSet()
        val bridge = GameBridge(pkg.gameId, declared intersect approved, GameWebView.origin(pkg.gameId), scope)
        val audio = GameAudioModule(host.activity, pkg, scope)
        bridge.register(GameSystemModule(this))
        bridge.register(audio)
        bridge.register(GameHapticsModule { webView })
        bridge.register(GameAuthModule(this))
        bridge.register(GameEnergyModule(this))
        bridge.register(GameShareModule(this))
        this.bridge = bridge
        this.audio = audio
        isMuted = audio.isMuted
        if (bridge.isAllowed("audio.play")) audio.activate()

        makeWebView()
        loadEntry()
    }

    private fun makeWebView() {
        val pkg = pkg ?: return
        val bridge = bridge ?: return
        val client = GameWebViewClient(
            pkg = pkg,
            gameService = gameService,
            imageOrigins = imageOrigins,
            onTamper = { path ->
                if (BuildConfig.DEBUG) Log.w("Game", "$path does not match its signed hash")
                readyTimeout?.cancel()
                phase = Phase.Failed(string(R.string.game_error_verify))
            },
            onExternalLink = { url -> if (externalLink == null) externalLink = url },
            onMainFrameError = {
                readyTimeout?.cancel()
                if (phase == Phase.Loading) phase = Phase.Failed(string(R.string.game_load_failed))
            },
            onRenderGone = { view -> renderProcessGone(view) },
        )
        val view = GameWebView.make(host.activity, client)
        if (!bridge.attach(view)) {
            // Without the listener the SDK has no way in; say so rather than hang.
            phase = Phase.Failed(string(R.string.game_error_webview))
            view.destroy()
            return
        }
        webView = view
        webViewGeneration++
    }

    private fun loadEntry() {
        val view = webView ?: return
        val pkg = pkg ?: return
        bridge?.resetModules()
        loadingProgress = 0.0
        phase = Phase.Loading
        view.loadUrl(GameWebView.entryUrl(pkg, launchRoom))
        readyTimeout?.cancel()
        readyTimeout = scope.launch {
            delay(READY_TIMEOUT_MILLIS)
            if (phase == Phase.Loading) phase = Phase.Failed(string(R.string.game_load_failed))
        }
    }

    /**
     * §5.1: the renderer died (memory, a crash). A WebView whose renderer is
     * gone can't be used again, so a new one takes its place and the entry
     * loads afresh; the game reconnects to its match by itself.
     */
    private fun renderProcessGone(view: WebView) {
        if (isClosed) return
        bridge?.detach()
        if (webView === view) webView = null
        view.destroy()
        showToast(string(R.string.game_restarted))
        makeWebView()
        loadEntry()
    }

    // ------------------------------------------------------------ from the game

    fun markReady() {
        readyTimeout?.cancel()
        loadingProgress = 1.0
        if (phase == Phase.Loading || phase is Phase.Failed) phase = Phase.Running
    }

    fun setLoadingProgress(value: Double) {
        loadingProgress = value.coerceIn(0.0, 1.0)
    }

    fun setExitGuard(on: Boolean, message: String?) {
        exitGuardOn = on
        exitGuardMessage = message?.take(60)
    }

    fun showToast(text: String) {
        toastJob?.cancel()
        toast = text
        toastJob = scope.launch {
            delay(2_200)
            toast = null
        }
    }

    private fun anyPromptOpen() =
        paymentReply != null || depositReply != null || withdrawReply != null || stakeReply != null

    private fun busy(): Nothing = throw GameBridgeError(GameBridgeErrorCode.RATE_LIMITED, "another confirmation is open")

    suspend fun askPayment(prompt: GamePaymentPrompt): Boolean {
        if (anyPromptOpen()) busy()
        val reply = CompletableDeferred<Boolean>().also { paymentReply = it }
        paymentPrompt = prompt
        return reply.await()
    }

    /** Null when declined; otherwise whether to skip asking again for this base stake. */
    suspend fun askStake(prompt: GameStakePrompt): Boolean? {
        if (anyPromptOpen()) busy()
        val reply = CompletableDeferred<Boolean?>().also { stakeReply = it }
        stakePrompt = prompt
        return reply.await()
    }

    suspend fun askDeposit(prompt: GameDepositPrompt): Long? {
        if (anyPromptOpen()) busy()
        val reply = CompletableDeferred<Long?>().also { depositReply = it }
        depositPrompt = prompt
        return reply.await()
    }

    suspend fun askWithdraw(prompt: GameWithdrawPrompt): Long? {
        if (anyPromptOpen()) busy()
        val reply = CompletableDeferred<Long?>().also { withdrawReply = it }
        withdrawPrompt = prompt
        return reply.await()
    }

    /** Called by the sheets, and by their dismissal, which counts as cancel. */
    fun finishPayment(confirmed: Boolean) {
        paymentPrompt = null
        paymentReply?.complete(confirmed)
        paymentReply = null
    }

    fun finishDeposit(amount: Long?) {
        depositPrompt = null
        depositReply?.complete(amount)
        depositReply = null
    }

    fun finishWithdraw(amount: Long?) {
        withdrawPrompt = null
        withdrawReply?.complete(amount)
        withdrawReply = null
    }

    fun finishStake(remember: Boolean?) {
        stakePrompt = null
        stakeReply?.complete(remember)
        stakeReply = null
    }

    fun share(text: String, link: String, image: File?): Boolean = host.share(text, link, image)

    // ------------------------------------------------------------------ sign-in

    /** Asks without waiting: the token call that found no session has already failed. */
    fun offerSignIn() {
        scope.launch { requestSignIn() }
    }

    /**
     * 请先登录后再玩游戏. Signing in happens in the app, so 去登录 leaves the
     * game; the reader starts it again afterwards, as the account they chose.
     */
    suspend fun requestSignIn(): Boolean {
        if (ServiceLocator.get.client.auth.isAuthenticated) return true
        if (isClosed) return false
        val reply = signInReply ?: CompletableDeferred<Boolean>().also { signInReply = it }
        showsSignInPrompt = true
        return reply.await()
    }

    fun startSignIn() {
        showsSignInPrompt = false
        host.openSignIn()
    }

    fun cancelSignIn() {
        showsSignInPrompt = false
        signInReply?.complete(false)
        signInReply = null
    }

    // ------------------------------------------------------------ play reminder

    private fun startPlayClock() {
        if (SystemClock.elapsedRealtime() - lastPlayed > BREAK_MILLIS) playedMillis = 0
        playClock?.cancel()
        playClock = scope.launch {
            while (isActive) {
                delay(TICK_MILLIS)
                tickPlayClock()
            }
        }
    }

    /**
     * §9.3: a reminder after 60 minutes of continuous play. Foreground time
     * only; a break of 10 minutes starts over, and the count carries across
     * games and reopenings.
     */
    private fun tickPlayClock() {
        if (!foreground || phase != Phase.Running) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastPlayed > BREAK_MILLIS + TICK_MILLIS) playedMillis = 0
        playedMillis += TICK_MILLIS
        lastPlayed = now
        if (playedMillis >= REMINDER_MILLIS && !showsPlayReminder && !anyPromptOpen()) {
            playedMillis = 0
            showsPlayReminder = true
        }
    }

    /** Lets a debug build show the reminder without waiting an hour. */
    fun debugTriggerPlayReminder() {
        showsPlayReminder = true
    }

    // --------------------------------------------------------------------- menu

    fun setMuted(muted: Boolean) {
        isMuted = muted
        audio?.setMuted(muted)
    }

    /**
     * 清除本游戏数据 (§10.5): this game's web storage and cookies, its cloud
     * save on the server, the mute setting and the consent, then out, so the
     * next start asks again as for a new game.
     */
    fun clearData() {
        val origin = GameWebView.origin(pkg?.gameId ?: slug)
        WebStorage.getInstance().deleteOrigin(origin)
        clearCookies(origin)
        GameGate.forget(host.activity, launch, pkg?.gameId ?: slug)
        val api = api
        val slug = slug
        // The app scope: the server call outlives this screen.
        ServiceLocator.get.appScope.launch {
            val cleared = runCatchingCancellable { api.clearData(slug) }.isSuccess
            ToastCenter.show(if (cleared) R.string.game_data_cleared else R.string.game_data_cleared_local)
        }
        close()
    }

    /** CookieManager has no per-site delete; each cookie is expired by name instead. */
    private fun clearCookies(origin: String) {
        val manager = CookieManager.getInstance()
        val cookies = manager.getCookie(origin) ?: return
        cookies.split(';').map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.forEach { name ->
            manager.setCookie(origin, "$name=; Max-Age=0; Path=/")
        }
        manager.flush()
    }

    // --------------------------------------------------------------------- exit

    /** The capsule's ✕, back and `nl.exit()`: straight out, unless the game said a match is on. */
    fun requestExit() {
        if (exitGuardOn && phase == Phase.Running) isConfirmingExit = true else close()
    }

    fun close() {
        if (isClosed) return
        isClosed = true
        readyTimeout?.cancel()
        toastJob?.cancel()
        playClock?.cancel()
        finishPayment(false)
        finishDeposit(null)
        finishWithdraw(null)
        finishStake(null)
        cancelSignIn()
        if (current === this) current = null
        audio?.teardown()
        bridge?.detach()
        webView?.let { view ->
            view.stopLoading()
            view.destroy()
        }
        webView = null
        GamePackageManager.markRunning(slug, false)
        scope.cancel()
        host.finishGame()
    }

    // ----------------------------------------------------------- app lifecycle

    fun onPause() {
        foreground = false
        audio?.suspend()
        bridge?.dispatch("lifecycle.pause")
        webView?.onPause()
    }

    fun onResume() {
        foreground = true
        webView?.onResume()
        audio?.resume()
        bridge?.dispatch("lifecycle.resume")
    }

    fun onTrimMemory() {
        audio?.releaseSamples()
        bridge?.dispatch("lifecycle.memoryWarning")
    }

    /** An invite for the game already open arrives as an event instead of a second copy. */
    fun deliverInvite(room: String?) {
        room?.let { bridge?.dispatch("share.invite", GameBridge.ok("room" to it)) }
    }

    companion object {
        /** §5.1: the loading screen gives up after this long without `nl.ready()`. */
        const val READY_TIMEOUT_MILLIS = 15_000L
        const val REMINDER_MILLIS = 60 * 60 * 1000L
        const val BREAK_MILLIS = 10 * 60 * 1000L
        private const val TICK_MILLIS = 30_000L
        private var playedMillis = 0L
        private var lastPlayed = 0L

        /** The game on screen. There is only ever one. */
        var current: GameSession? = null
            private set
    }
}
