package com.nodeloc.app.feature.games

import com.nodeloc.app.BuildConfig
import com.nodeloc.app.core.network.DiscourseError
import com.nodeloc.app.core.network.NodelocApi
import com.nodeloc.app.core.util.rethrowIfCancellation
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/*
 * The game container's calls to the server, all under `/api/v1/games/*`
 * (game-container-design.md §4.1, §7.2, §9.4). Kept apart from the mini-app
 * calls: games run in their own container and share nothing with the
 * sandboxed mini apps but the directory. Shapes follow the Go handlers in
 * internal/games; the client sends `client=android` so the server can gate
 * builds per platform (`min_client.android`).
 */

/** `GET /api/v1/games/{slug}/manifest` — the build this client should run. */
@Serializable
data class GameRelease(
    val version: String = "",
    val build: Int = 0,
    /** The `.nlgame` package, normally on the games CDN. */
    val url: String = "",
    /** Hex SHA-256 of the whole package as downloaded. */
    val sha256: String = "",
    val size: Long? = null,
    val scopes: List<String>? = null,
    /** What review granted. Only declared ∩ approved is ever used. */
    val approvedScopes: List<String>? = null,
    /** Kill switch for this one game. */
    val killed: Boolean? = null,
    /** `active`, `deprecated` or `revoked`. A revoked build is deleted locally. */
    val status: String? = null,
    val minClient: Map<String, String>? = null,
) {
    val isRevoked: Boolean get() = status == "revoked"
}

/** `GET /api/v1/games/config` — global switch and service addresses. */
@Serializable
data class GamesConfig(
    val enabled: Boolean? = null,
    /** Slugs worth downloading ahead of time (§4.3). */
    val prewarm: List<String>? = null,
    val keyVersion: Int? = null,
    val gameService: String? = null,
    /** Where avatars live when storage is on another host; the CSP's img-src allows them. */
    val imageOrigins: List<String>? = null,
)

/** `POST /api/v1/games/{slug}/token` — the short-lived game-scoped token (§7.1). */
@Serializable
data class GameTokenGrant(
    val token: String = "",
    /** Unix seconds. */
    val expiresAt: Long = 0,
    val user: Player = Player(),
) {
    @Serializable
    data class Player(
        /** Per-game anonymous id, never the forum user id. */
        val id: String = "",
        val username: String = "",
        val name: String? = null,
        val avatar: String? = null,
        val tier: Int? = null,
    )
}

/** `GET /api/v1/games/wallet` — the game energy wallet (§9.2, §9.4). */
@Serializable
data class GameWallet(
    val balance: Long = 0,
    /** The part that can go back to community energy: deposits and wins against people. */
    val withdrawable: Long? = null,
    val dailyFreeClaimable: Boolean = false,
    val limits: Limits = Limits(),
    val remaining: Remaining? = null,
    /** Set while the reader has paused staked tables. */
    val pausedUntil: String? = null,
    val selfLimits: SelfLimits? = null,
    val platformCaps: PlatformCaps? = null,
) {
    @Serializable
    data class Limits(
        val stakeToday: Long = 0,
        val stakeCap: Long = 0,
        val netLossToday: Long = 0,
        val netLossCap: Long = 0,
        val depositToday: Long = 0,
        val depositCap: Long = 0,
        val withdrawToday: Long? = null,
        val withdrawCap: Long? = null,
        val withdrawMin: Long? = null,
        val withdrawEnabled: Boolean? = null,
        val withdrawLockDays: Int? = null,
    )

    /** What today's limits still allow. */
    @Serializable
    data class Remaining(
        val stake: Long? = null,
        val netLoss: Long? = null,
        val deposit: Long? = null,
        val withdraw: Long? = null,
    )

    /** §9.3 自我限制: lower applies at once, higher after 24 hours (`pendingRaiseAt`). */
    @Serializable
    data class SelfLimits(
        val stakeCap: Long? = null,
        val netLossCap: Long? = null,
        val pendingStakeCap: Long? = null,
        val pendingNetLossCap: Long? = null,
        val pendingRaiseAt: String? = null,
        val pausedUntil: String? = null,
    )

    /** The platform defaults the self-limits can only go under. */
    @Serializable
    data class PlatformCaps(
        val stakeCap: Long? = null,
        val netLossCap: Long? = null,
        val singleHandCap: Long? = null,
        val depositCap: Long? = null,
    )

    val pausedUntilInstant: Instant? get() = parseInstant(pausedUntil ?: selfLimits?.pausedUntil)
    val isPaused: Boolean get() = pausedUntilInstant?.isAfter(Instant.now()) == true
}

@Serializable
data class GameDailyGrant(val granted: Long = 0, val balance: Long = 0)

@Serializable
data class GameDeposit(val deposited: Long = 0, val balance: Long = 0)

@Serializable
data class GameWithdrawal(val withdrawn: Long = 0, val balance: Long = 0, val withdrawable: Long = 0)

/** `GET /api/v1/games/wallet/history` — one page of the ledger, newest first. */
@Serializable
data class GameWalletHistory(
    val entries: List<Entry> = emptyList(),
    val nextCursor: String? = null,
) {
    @Serializable
    data class Entry(
        val id: Long = 0,
        val createdAt: String = "",
        /** `deposit`, `withdraw`, `daily_grant`, `win`, `loss`, `stake_hold`… */
        val kind: String = "",
        /** The kind in the reader's language, from the server. */
        val label: String = "",
        val amount: Long = 0,
        val balanceAfter: Long = 0,
        val withdrawableDelta: Long? = null,
        val withdrawableAfter: Long? = null,
        val game: Game? = null,
        val roomId: String? = null,
        val orderId: String? = null,
    )

    @Serializable
    data class Game(val slug: String = "", val name: String = "")
}

/** An order the game service created; the native sheet shows it before anything is spent. */
@Serializable
data class GameOrder(
    val id: String = "",
    /** `stake`, `ticket` or `item`. */
    val kind: String = "",
    val amount: Long = 0,
    val title: String? = null,
    val status: String? = null,
)

@Serializable
data class GameOrderConfirmation(val status: String = "", val orderId: String = "")

@Serializable
private data class PointsBalance(val balance: Long = 0)

/** The self-limits endpoint takes the whole set; null caps mean the platform default. */
data class GameSelfLimitInput(val stakeCap: Long?, val netLossCap: Long?, val pauseDays: Int = 0)

sealed interface GameManifestFetch {
    data class Fresh(val release: GameRelease, val raw: String, val etag: String?) : GameManifestFetch
    data object NotModified : GameManifestFetch
}

/** ISO-8601 with an offset or a Z, as Go writes `time.Time`. */
fun parseInstant(raw: String?): Instant? {
    if (raw.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
        ?: runCatching { Instant.parse(raw) }.getOrNull()
}

class GamesApi(private val api: NodelocApi) {

    /**
     * The current build for this client, sent with the last `ETag` so an
     * unchanged manifest costs a 304 (§4.1), reported as [GameManifestFetch.NotModified].
     * Read by hand because the transport only hands back bodies, and the
     * ETag is the point here.
     */
    suspend fun manifest(slug: String, etag: String?): GameManifestFetch {
        val url = api.url(
            "api/v1/games/${enc(slug)}/manifest",
            listOf("channel" to "stable", "client" to CLIENT, "clientVersion" to BuildConfig.VERSION_NAME),
        )
        val builder = api.requestBuilder(url).get()
        if (etag != null) builder.header("If-None-Match", etag)
        val request = builder.build()
        val response = try {
            with(api) { api.http.newCall(request).await() }
        } catch (error: IOException) {
            throw DiscourseError.Transport(error)
        }
        response.use { reply ->
            if (reply.code == 304) return GameManifestFetch.NotModified
            val body = try {
                withContext(Dispatchers.IO) { reply.body.string() }
            } catch (error: IOException) {
                throw DiscourseError.Transport(error)
            }
            if (!reply.isSuccessful) throw DiscourseError.BadResponse(reply.code, body.take(200))
            val release = try {
                NodelocApi.json.decodeFromString(GameRelease.serializer(), body)
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                throw DiscourseError.Decoding(error)
            }
            return GameManifestFetch.Fresh(release, body, reply.header("ETag"))
        }
    }

    /** Trades the forum session for a game token. The forum credential never reaches the game. */
    suspend fun token(slug: String, build: Int): GameTokenGrant =
        decode(api.sendRaw("POST", "api/v1/games/${enc(slug)}/token", buildJsonObject {
            put("client", CLIENT)
            put("build", build)
        }))

    suspend fun config(): GamesConfig = api.get("api/v1/games/config", listOf("client" to CLIENT))

    suspend fun wallet(): GameWallet = api.get("api/v1/games/wallet")

    suspend fun setSelfLimits(input: GameSelfLimitInput): GameWallet =
        decode(api.sendRaw("PUT", "api/v1/games/wallet/limits", buildJsonObject {
            put("pause_days", input.pauseDays)
            put("stake_cap", input.stakeCap?.let { JsonPrimitive(it) } ?: JsonNull)
            put("net_loss_cap", input.netLossCap?.let { JsonPrimitive(it) } ?: JsonNull)
        }))

    /**
     * 清除本游戏数据 (§10.5): the cloud save and grants for this account. A
     * server without the route answers 404, which is fine — nothing to clear.
     */
    suspend fun clearData(slug: String) {
        try {
            api.sendRaw("DELETE", "api/v1/games/${enc(slug)}/data")
        } catch (error: DiscourseError.BadResponse) {
            if (error.code != 404) throw error
        }
    }

    suspend fun claimDaily(): GameDailyGrant = decode(api.sendRaw("POST", "api/v1/games/wallet/daily"))

    /** One way, community → game. Only after the reader picked the amount on a native sheet. */
    suspend fun deposit(amount: Long): GameDeposit =
        decode(api.sendRaw("POST", "api/v1/games/wallet/deposit", buildJsonObject { put("amount", amount) }))

    /** Withdrawable game energy back to community energy; `key` makes a retry count once. */
    suspend fun withdraw(amount: Long, key: String): GameWithdrawal =
        decode(api.sendRaw("POST", "api/v1/games/wallet/withdraw", buildJsonObject {
            put("amount", amount)
            put("idempotency_key", key)
        }))

    /** `game` is a slug (that game plus the wallet-wide entries), or null for every game. */
    suspend fun history(game: String?, kinds: List<String> = emptyList(), cursor: String?, limit: Int = 20): GameWalletHistory {
        val query = buildList {
            add("game" to (game ?: "all"))
            add("limit" to limit.toString())
            if (!cursor.isNullOrEmpty()) add("cursor" to cursor)
            if (kinds.isNotEmpty()) add("kinds" to kinds.joinToString(","))
        }
        return api.get("api/v1/games/wallet/history", query)
    }

    /** What an order token is for, so the sheet can say what is being paid. */
    suspend fun order(token: String): GameOrder = api.get("api/v1/games/orders/lookup", listOf("token" to token))

    suspend fun confirmOrder(id: String): GameOrderConfirmation =
        decode(api.sendRaw("POST", "api/v1/games/orders/${enc(id)}/confirm"))

    /** Community energy, shown on the deposit sheet. */
    suspend fun communityBalance(): Long = api.get<PointsBalance>("api/v1/points").balance

    /** `GET /api/v1/mobile/flags` for this platform; null when it could not be read. */
    suspend fun miniGamesFlag(): Boolean? {
        val flags = api.get<JsonObject>(
            "api/v1/mobile/flags",
            listOf("platform" to CLIENT, "build" to BuildConfig.VERSION_CODE.toString()),
        )["flags"] as? JsonObject ?: return null
        val value = (flags["mini_games"] ?: flags["mini_games_enabled"]) as? JsonPrimitive ?: return null
        return value.booleanOrNull
    }

    private inline fun <reified T> decode(body: String): T = try {
        NodelocApi.json.decodeFromString<T>(body)
    } catch (error: Throwable) {
        error.rethrowIfCancellation()
        throw DiscourseError.Decoding(error)
    }

    private fun enc(value: String): String = java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    companion object {
        const val CLIENT = "android"
    }
}
