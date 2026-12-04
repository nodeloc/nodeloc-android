package com.nodeloc.app.feature.games

import android.os.Build
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.View
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.AppLocale
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/*
 * The bridge modules (§6.4) other than audio, which has a file of its own.
 * All run on the main thread, called by [GameBridge] after its origin and
 * scope checks.
 */

/** Lifecycle, system info and the native UI a game may drive. No scope needed. */
class GameSystemModule(private val session: GameSession) : GameBridgeModule {
    override val methods = setOf(
        "ready", "setLoadingProgress", "exit",
        "lifecycle.setExitGuard",
        "system.getInfo",
        "ui.getCapsuleRect", "ui.toast", "ui.requestFullscreen",
        "debug.log",
    )

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        when (method) {
            "ready" -> session.markReady()
            "setLoadingProgress" -> {
                val value = params.double("p") ?: params.double("progress") ?: throw GameBridgeError.invalid("p must be a number")
                session.setLoadingProgress(value)
            }
            "exit" -> session.requestExit()
            "lifecycle.setExitGuard" -> session.setExitGuard(params.bool("on") ?: false, params.optionalString("message"))
            "system.getInfo" -> return info()
            "ui.getCapsuleRect" -> {
                val rect = session.capsuleRect
                return GameBridge.ok("x" to rect.left, "y" to rect.top, "width" to rect.width, "height" to rect.height)
            }
            "ui.toast" -> session.showToast(params.string("text").take(80))
            // Native is always full screen.
            "ui.requestFullscreen" -> Unit
            "debug.log" -> if (BuildConfig.DEBUG) {
                Log.d("Game", "[${session.slug}] ${params.optionalString("message") ?: params.raw}")
            }
            else -> throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, method)
        }
        return null
    }

    private fun info(): JsonObject {
        val insets = session.safeArea
        return GameBridge.ok(
            "platform" to "android",
            "osVersion" to Build.VERSION.RELEASE,
            "clientVersion" to BuildConfig.VERSION_NAME,
            "sdkProtocol" to GameBridge.PROTOCOL_VERSION,
            "locale" to (AppLocale.tag.value ?: Locale.getDefault().toLanguageTag()),
            // In CSS pixels, which on Android are dp.
            "safeArea" to mapOf("top" to insets.top, "right" to insets.right, "bottom" to insets.bottom, "left" to insets.left),
            "pixelRatio" to session.pixelRatio,
            "capabilities" to (session.bridge?.capabilities ?: emptyList()),
            "launch" to (session.launchRoom?.let { mapOf("room" to it) } ?: emptyMap<String, String>()),
            "gameService" to session.gameService,
        )
    }
}

/**
 * `game.haptics`: the view's own haptic feedback, so no VIBRATE permission.
 * At most one tap per 50ms; anything faster is dropped, not queued.
 */
class GameHapticsModule(private val view: () -> View?) : GameBridgeModule {
    override val methods = setOf("haptics.impact", "haptics.notify", "haptics.selection")
    private var last = 0L

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        val now = System.currentTimeMillis()
        if (now - last < MINIMUM_INTERVAL_MILLIS) return null
        val constant = when (method) {
            "haptics.impact" -> when (params.optionalString("style") ?: "medium") {
                "light", "soft" -> HapticFeedbackConstants.CLOCK_TICK
                "medium" -> HapticFeedbackConstants.KEYBOARD_TAP
                "heavy", "rigid" -> HapticFeedbackConstants.LONG_PRESS
                else -> throw GameBridgeError.invalid("unknown style")
            }
            "haptics.notify" -> when (params.optionalString("type") ?: "success") {
                "success" -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP
                "warning" -> HapticFeedbackConstants.LONG_PRESS
                "error" -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
                else -> throw GameBridgeError.invalid("unknown type")
            }
            "haptics.selection" -> HapticFeedbackConstants.CLOCK_TICK
            else -> throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, method)
        }
        // The game's view turns haptics off for long-press; this flag ignores that.
        @Suppress("DEPRECATION")
        view()?.performHapticFeedback(constant, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING)
        last = now
        return null
    }

    companion object {
        const val MINIMUM_INTERVAL_MILLIS = 50L
    }
}

/**
 * `game.identity` (§7.2): a per-game anonymous id, the name and avatar the
 * consent sheet said the game would get, and a short-lived token for the
 * game service. The forum credential stays in native code.
 */
class GameAuthModule(private val session: GameSession) : GameBridgeModule {
    override val methods = setOf("auth.getUser", "auth.getToken", "auth.login")
    private var grant: GameTokenGrant? = null
    private var pending: CompletableDeferred<GameTokenGrant>? = null

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        if (method == "auth.login") {
            // The game's own 登录 button. A sign-in leaves the game for the
            // app's sign-in, so this reply rarely reaches anyone.
            if (!session.requestSignIn()) throw GameBridgeError(GameBridgeErrorCode.USER_CANCELLED)
            return GameBridge.ok("signedIn" to true)
        }
        val grant = currentGrant()
        return when (method) {
            "auth.getUser" -> GameBridge.ok(
                "id" to grant.user.id,
                "username" to grant.user.username,
                "name" to (grant.user.name ?: grant.user.username),
                "avatar" to (grant.user.avatar ?: ""),
                *listOfNotNull(grant.user.tier?.let { "tier" to it }).toTypedArray(),
            )
            // Milliseconds, as JS dates are.
            "auth.getToken" -> GameBridge.ok("token" to grant.token, "expiresAt" to grant.expiresAt * 1000)
            else -> throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, method)
        }
    }

    /** Reused until a minute before it expires; concurrent callers share one request. */
    private suspend fun currentGrant(): GameTokenGrant {
        grant?.let { if (it.expiresAt - System.currentTimeMillis() / 1000 > 60) return it }
        pending?.let { return it.await() }
        val build = session.pkg?.build ?: throw GameBridgeError(GameBridgeErrorCode.INTERNAL, "not ready")
        if (!ServiceLocator.get.client.auth.isAuthenticated) {
            session.offerSignIn()
            throw GameBridgeError(GameBridgeErrorCode.AUTH_REQUIRED, session.string(R.string.game_sign_in_title))
        }
        val deferred = CompletableDeferred<GameTokenGrant>()
        pending = deferred
        try {
            val fresh = session.api.token(session.slug, build)
            grant = fresh
            deferred.complete(fresh)
            return fresh
        } catch (error: Throwable) {
            val bridgeError = if (error is kotlinx.coroutines.CancellationException) error else GameBridgeError.from(error)
            deferred.completeExceptionally(bridgeError)
            // The forum session expired under the game: ask once, natively.
            if (bridgeError is GameBridgeError && bridgeError.code == GameBridgeErrorCode.AUTH_REQUIRED) session.offerSignIn()
            throw bridgeError
        } finally {
            pending = null
        }
    }

    override fun reset() {
        pending?.cancel()
        pending = null
        // A reload may follow a sign-in as someone else.
        grant = null
    }
}

/**
 * `game.share`: a link back into the game through the system share sheet.
 * Android has no forum-chat picker yet, so it is the sheet every time.
 */
class GameShareModule(private val session: GameSession) : GameBridgeModule {
    override val methods = setOf("share.invite")

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        val title = params.string("title")
        val text = listOfNotNull(title, params.optionalString("text")).joinToString("\n")
        val link = inviteUrl(session.slug, params.optionalString("roomCode"))
        // Only an image inside the package; never a URL the game picked.
        val image = params.optionalString("image")?.let { path ->
            session.pkg?.resolve(path)?.takeIf { it.extension.lowercase() in IMAGE_EXTENSIONS }
                ?: throw GameBridgeError.invalid("image must be a picture in the package")
        }
        return GameBridge.ok("shared" to session.share(text, link, image))
    }

    companion object {
        private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif")

        /** `https://www.nodeloc.com/games/{slug}?room={code}`. */
        fun inviteUrl(slug: String, roomCode: String?): String {
            val base = "${DiscourseConfig.BASE_URL}/games/${android.net.Uri.encode(slug)}"
            return if (roomCode.isNullOrEmpty()) base else "$base?room=${android.net.Uri.encode(roomCode)}"
        }
    }
}

/** An order waiting on the reader. */
data class GamePaymentPrompt(val order: GameOrder, val balance: Long?)

/** The deposit sheet's numbers. The amount is picked there, never by the game. */
data class GameDepositPrompt(val walletBalance: Long, val communityBalance: Long, val remainingToday: Long) {
    val maximum: Long get() = maxOf(0L, minOf(communityBalance, remainingToday))
}

/** 兑回: withdrawable game energy back to community energy. */
data class GameWithdrawPrompt(
    val walletBalance: Long,
    val withdrawable: Long,
    val remainingToday: Long,
    val minimum: Long,
    /** Days withdrawn energy can't be sent to anyone else. */
    val lockDays: Int,
) {
    val maximum: Long get() = maxOf(0L, minOf(withdrawable, remainingToday))
}

/**
 * §9.4: before a staked table — the base stake, the most one hand can cost,
 * and what today's limits still allow.
 */
data class GameStakePrompt(val base: Long, val cap: Long, val title: String?, val wallet: GameWallet?) {
    val remainingStake: Long? get() = wallet?.let { maxOf(0L, it.limits.stakeCap - it.limits.stakeToday) }
    val remainingLoss: Long? get() = wallet?.let { maxOf(0L, it.limits.netLossCap - it.limits.netLossToday) }
    val isOverLimits: Boolean get() = (remainingStake ?: Long.MAX_VALUE) < base || (remainingLoss ?: Long.MAX_VALUE) <= 0
    /** The seat holds the most one hand can lose. */
    val isShortOfBalance: Boolean get() = (wallet?.balance ?: Long.MAX_VALUE) < cap
    /** Today's limits already rule the table out; the server would refuse the seat anyway. */
    val blocked: Boolean get() = isOverLimits || isShortOfBalance || wallet?.isPaused == true
}

/**
 * `game.energy.*` (§9.4). The game can read the wallet and its history and
 * claim the daily grant; anything that moves energy opens a sheet the app
 * draws over the game, which the game can neither fake nor cover, and the
 * server call is made from here after the reader confirms.
 */
class GameEnergyModule(private val session: GameSession) : GameBridgeModule {
    override val methods = setOf(
        "energy.getWallet", "energy.getHistory", "energy.claimDaily", "energy.deposit", "energy.withdraw",
        "energy.requestPayment", "energy.confirmStake",
    )

    override suspend fun handle(method: String, params: GameBridgeParams): JsonElement? {
        val api = session.api
        try {
            return when (method) {
                "energy.getWallet" -> json(api.wallet())
                "energy.getHistory" -> {
                    // This game's entries and the wallet's own, unless the game asks for all.
                    val all = params.bool("allGames") ?: false
                    val limit = (params.int("limit") ?: 20).coerceIn(1, 50)
                    val kinds = (params.raw["kinds"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
                    json(api.history(if (all) null else session.slug, kinds, params.optionalString("cursor"), limit))
                }
                "energy.claimDaily" -> api.claimDaily().let { GameBridge.ok("granted" to it.granted, "balance" to it.balance) }
                "energy.deposit" -> {
                    val (wallet, community) = coroutineScope {
                        val wallet = async { api.wallet() }
                        val community = async { api.communityBalance() }
                        wallet.await() to community.await()
                    }
                    val prompt = GameDepositPrompt(
                        walletBalance = wallet.balance,
                        communityBalance = community,
                        remainingToday = wallet.limits.depositCap - wallet.limits.depositToday,
                    )
                    val amount = session.askDeposit(prompt)?.takeIf { it > 0 } ?: throw GameBridgeError(GameBridgeErrorCode.USER_CANCELLED)
                    val result = api.deposit(amount)
                    session.showToast(session.string(R.string.game_deposit_done, result.deposited))
                    GameBridge.ok("deposited" to result.deposited, "balance" to result.balance)
                }
                "energy.withdraw" -> {
                    val wallet = api.wallet()
                    if (wallet.limits.withdrawEnabled != true) throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, "withdraw is off")
                    val remaining = wallet.remaining?.withdraw
                        ?: maxOf(0L, (wallet.limits.withdrawCap ?: 0L) - (wallet.limits.withdrawToday ?: 0L))
                    val prompt = GameWithdrawPrompt(
                        walletBalance = wallet.balance,
                        withdrawable = wallet.withdrawable ?: 0,
                        remainingToday = remaining,
                        minimum = maxOf(wallet.limits.withdrawMin ?: 1L, 1L),
                        lockDays = wallet.limits.withdrawLockDays ?: 0,
                    )
                    val amount = session.askWithdraw(prompt)?.takeIf { it > 0 } ?: throw GameBridgeError(GameBridgeErrorCode.USER_CANCELLED)
                    val result = api.withdraw(amount, UUID.randomUUID().toString())
                    session.showToast(session.string(R.string.game_withdraw_done, result.withdrawn))
                    GameBridge.ok("withdrawn" to result.withdrawn, "balance" to result.balance, "withdrawable" to result.withdrawable)
                }
                "energy.requestPayment" -> {
                    val order = api.order(params.string("orderToken"))
                    val balance = runCatching { api.wallet().balance }.getOrNull()
                    if (!session.askPayment(GamePaymentPrompt(order, balance))) throw GameBridgeError(GameBridgeErrorCode.USER_CANCELLED)
                    val confirmed = api.confirmOrder(order.id)
                    GameBridge.ok("status" to confirmed.status, "orderId" to confirmed.orderId)
                }
                "energy.confirmStake" -> {
                    val base = params.long("base") ?: throw GameBridgeError.invalid("base")
                    val cap = params.long("cap") ?: base
                    if (base <= 0 || cap < base || cap > 1_000_000) throw GameBridgeError.invalid("base/cap")
                    // 「本次游戏同一底注不再确认」
                    if (base in session.rememberedStakes) return GameBridge.ok("confirmed" to true, "remembered" to true)
                    val wallet = runCatching { api.wallet() }.getOrNull()
                    val prompt = GameStakePrompt(base, cap, params.optionalString("title")?.take(40), wallet)
                    val remember = session.askStake(prompt) ?: throw GameBridgeError(GameBridgeErrorCode.USER_CANCELLED)
                    if (remember) session.rememberedStakes += base
                    GameBridge.ok("confirmed" to true, "remembered" to false)
                }
                else -> throw GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, method)
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            throw GameBridgeError.from(error)
        }
    }

    companion object {
        /** The wallet as the SDK documents it: camelCase, `pausedUntil` in ms. */
        fun json(wallet: GameWallet): JsonObject {
            val l = wallet.limits
            val limits = buildMap<String, Any?> {
                put("stakeToday", l.stakeToday)
                put("stakeCap", l.stakeCap)
                put("netLossToday", l.netLossToday)
                put("netLossCap", l.netLossCap)
                put("depositToday", l.depositToday)
                put("depositCap", l.depositCap)
                l.withdrawToday?.let { put("withdrawToday", it) }
                l.withdrawCap?.let { put("withdrawCap", it) }
                l.withdrawMin?.let { put("withdrawMin", it) }
                l.withdrawLockDays?.let { put("withdrawLockDays", it) }
                l.withdrawEnabled?.let { put("withdrawEnabled", it) }
            }
            val body = buildMap<String, Any?> {
                put("balance", wallet.balance)
                put("dailyFreeClaimable", wallet.dailyFreeClaimable)
                put("limits", limits)
                wallet.withdrawable?.let { put("withdrawable", it) }
                wallet.remaining?.let { r ->
                    put("remaining", listOf("stake" to r.stake, "netLoss" to r.netLoss, "deposit" to r.deposit, "withdraw" to r.withdraw)
                        .filter { it.second != null }.toMap())
                }
                if (wallet.isPaused) put("pausedUntil", wallet.pausedUntilInstant?.toEpochMilli())
            }
            return GameBridge.json(body) as JsonObject
        }

        fun json(page: GameWalletHistory): JsonObject {
            val entries = page.entries.map { e ->
                buildMap<String, Any?> {
                    put("id", e.id)
                    put("createdAt", e.createdAt)
                    put("kind", e.kind)
                    put("label", e.label)
                    put("amount", e.amount)
                    put("balanceAfter", e.balanceAfter)
                    put("withdrawableDelta", e.withdrawableDelta ?: 0)
                    put("withdrawableAfter", e.withdrawableAfter ?: JsonNull)
                    put("game", e.game?.let { mapOf("slug" to it.slug, "name" to it.name) } ?: JsonNull)
                    e.roomId?.let { put("roomId", it) }
                    e.orderId?.let { put("orderId", it) }
                }
            }
            return GameBridge.ok("entries" to entries, "nextCursor" to (page.nextCursor ?: JsonNull))
        }
    }
}
