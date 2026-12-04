package com.nodeloc.app.feature.games

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebView
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.nodeloc.app.BuildConfig
import com.nodeloc.app.core.network.DiscourseError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/*
 * The JS ⇄ native bridge (§6.2–§6.4), as the SDK's Android adapter expects
 * it (sdk/game-sdk/nl-game-sdk.js `androidAdapter`):
 *
 *  - requests arrive as JSON text through `window.nlBridge.postMessage`, the
 *    object `WebViewCompat.addWebMessageListener` injects, as
 *    `{v:1, id, method, params}`; a request without an `id` (audio.play,
 *    haptics.impact) is fire-and-forget;
 *  - replies go back as JSON text through the reply proxy to `nlBridge.onmessage`,
 *    as `{v:1, id, ok, result | error:{code,message}}`;
 *  - events go into the page through `window.__nlDispatch({v:1, event, data})`.
 *
 * The listener is registered for the game's own origin only, and every call is
 * checked again here: main frame, that origin, and a scope both declared by
 * the package and approved by review.
 */

/** §6.3. */
enum class GameBridgeErrorCode {
    NOT_SUPPORTED,
    SCOPE_DENIED,
    USER_CANCELLED,

    /** Not signed in, or the session expired (the token call got a 401). */
    AUTH_REQUIRED,
    INVALID_PARAMS,
    RATE_LIMITED,
    NETWORK,
    INTERNAL,
}

class GameBridgeError(val code: GameBridgeErrorCode, override val message: String = "") : Exception(message) {
    companion object {
        fun invalid(message: String) = GameBridgeError(GameBridgeErrorCode.INVALID_PARAMS, message)

        /** Server failures as the game sees them: no network vs. anything else. */
        fun from(error: Throwable): GameBridgeError = when (error) {
            is GameBridgeError -> error
            is DiscourseError.Transport -> GameBridgeError(GameBridgeErrorCode.NETWORK, "network")
            is DiscourseError.BadResponse -> when {
                error.code == 429 -> GameBridgeError(GameBridgeErrorCode.RATE_LIMITED, error.serverMessage ?: "rate limited")
                error.code == 401 -> GameBridgeError(GameBridgeErrorCode.AUTH_REQUIRED, "auth required")
                else -> GameBridgeError(GameBridgeErrorCode.INTERNAL, error.serverMessage ?: "HTTP ${error.code}")
            }
            else -> GameBridgeError(GameBridgeErrorCode.INTERNAL, error.message ?: error.javaClass.simpleName)
        }
    }
}

/** One call's parameters, with readers that fail as `INVALID_PARAMS`. */
class GameBridgeParams(val raw: JsonObject) {
    private fun primitive(key: String): JsonPrimitive? = (raw[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }

    fun string(key: String): String =
        primitive(key)?.takeIf { it.isString }?.content?.takeIf { it.isNotEmpty() }
            ?: throw GameBridgeError.invalid("$key must be a string")

    fun optionalString(key: String): String? = primitive(key)?.takeIf { it.isString }?.content
    fun double(key: String): Double? = primitive(key)?.doubleOrNull
    fun bool(key: String): Boolean? = primitive(key)?.booleanOrNull
    fun long(key: String): Long? = primitive(key)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
    fun int(key: String): Int? = long(key)?.toInt()

    fun strings(key: String): List<String> =
        (raw[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            ?: throw GameBridgeError.invalid("$key must be a string array")
}

/** One group of methods (`audio.*`, `haptics.*`, …). Called on the main thread. */
interface GameBridgeModule {
    val methods: Set<String>

    /** A JSON value, or null for `undefined`. */
    suspend fun handle(method: String, params: GameBridgeParams): JsonElement?

    /** The page went away (exit, or a reload after a crash or a sign-in). */
    fun reset() {}
}

class GameBridge(
    gameId: String,
    val grantedScopes: Set<String>,
    /** `https://{id}.nlgame.androidplatform.net`, the only origin that may call. */
    private val origin: String,
    private val scope: CoroutineScope,
) {
    private val gameId = gameId.lowercase()
    private val modules = linkedMapOf<String, GameBridgeModule>()
    private var webView: WebView? = null

    fun register(module: GameBridgeModule) {
        module.methods.forEach { modules[it] = module }
    }

    fun resetModules() {
        modules.values.toSet().forEach { it.reset() }
    }

    fun isAllowed(method: String): Boolean {
        val required = requiredScopes(method) ?: return true
        return required.any { it in grantedScopes }
    }

    /** `system.getInfo().capabilities`: what works here, so the game can degrade without knowing the platform. */
    val capabilities: List<String>
        get() {
            val list = modules.keys.filter(::isAllowed).toMutableList()
            if (!BuildConfig.DEBUG) list.remove("debug.log")
            // §9.6: whether staked play is offered on this client at all.
            if ("game.energy.stake" in grantedScopes) list += "energy.stake"
            return list.sorted()
        }

    /** True when the listener could be installed; without it the SDK reports NOT_SUPPORTED. */
    @SuppressLint("RequiresFeature")
    fun attach(view: WebView): Boolean {
        webView = view
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return false
        WebViewCompat.addWebMessageListener(view, HANDLER_NAME, setOf(origin)) { _, message, sourceOrigin, isMainFrame, reply ->
            onMessage(message, sourceOrigin, isMainFrame, reply)
        }
        return true
    }

    fun detach() {
        webView?.let { view ->
            if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                runCatching { WebViewCompat.removeWebMessageListener(view, HANDLER_NAME) }
            }
        }
        webView = null
    }

    private fun onMessage(message: WebMessageCompat, sourceOrigin: Uri, isMainFrame: Boolean, reply: JavaScriptReplyProxy) {
        // Only the game's own top-level document may call in.
        val from = "${sourceOrigin.scheme}://${sourceOrigin.host}"
        if (!isMainFrame || !from.equals(origin, ignoreCase = true)) return

        val request = decode(message.data) ?: run {
            send(reply, replyJson(null, GameBridgeError.invalid("malformed request")))
            return
        }
        val id = request.id
        val module = modules[request.method]
        if (module == null) {
            if (id != null) send(reply, replyJson(id, GameBridgeError(GameBridgeErrorCode.NOT_SUPPORTED, request.method)))
            return
        }
        if (!isAllowed(request.method)) {
            if (id != null) send(reply, replyJson(id, GameBridgeError(GameBridgeErrorCode.SCOPE_DENIED, request.method)))
            return
        }
        val params = GameBridgeParams(request.params)
        scope.launch {
            val outcome = try {
                Result.success(module.handle(request.method, params))
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                Result.failure(GameBridgeError.from(error))
            }
            // Fire-and-forget: it ran, nothing goes back.
            if (id == null) return@launch
            outcome.fold(
                onSuccess = { send(reply, replyJson(id, it)) },
                onFailure = { send(reply, replyJson(id, it as GameBridgeError)) },
            )
        }
    }

    private fun send(reply: JavaScriptReplyProxy, payload: JsonObject) {
        // A page that went away under a slow call throws here; nobody is listening.
        runCatching { reply.postMessage(payload.toString()) }
    }

    private data class Request(val id: String?, val method: String, val params: JsonObject)

    private fun decode(text: String?): Request? {
        if (text.isNullOrEmpty()) return null
        val root = runCatching { packageJson.parseToJsonElement(text) as? JsonObject }.getOrNull() ?: return null
        val method = (root["method"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotEmpty() } ?: return null
        val version = (root["v"] as? JsonPrimitive)?.longOrNull
        if (version != null && version > PROTOCOL_VERSION) return null
        val id = (root["id"] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
        return Request(id, method, root["params"] as? JsonObject ?: JsonObject(emptyMap()))
    }

    private fun replyJson(id: String?, result: JsonElement?): JsonObject = buildJsonObject {
        put("v", PROTOCOL_VERSION)
        put("id", id?.let { JsonPrimitive(it) } ?: JsonNull)
        put("ok", true)
        put("result", result ?: JsonNull)
    }

    private fun replyJson(id: String?, error: GameBridgeError): JsonObject = buildJsonObject {
        put("v", PROTOCOL_VERSION)
        put("id", id?.let { JsonPrimitive(it) } ?: JsonNull)
        put("ok", false)
        put("error", buildJsonObject {
            put("code", error.code.name)
            put("message", error.message)
        })
    }

    /** `{v:1, event, data}` into the page; the SDK fans it out to listeners. */
    fun dispatch(event: String, data: JsonObject = JsonObject(emptyMap())) {
        val view = webView ?: return
        val payload = buildJsonObject {
            put("v", PROTOCOL_VERSION)
            put("event", event)
            put("data", data)
        }
        view.evaluateJavascript("window.__nlDispatch && window.__nlDispatch($payload);", null)
    }

    companion object {
        const val HANDLER_NAME = "nlBridge"
        const val PROTOCOL_VERSION = 1

        /**
         * Scopes that unlock a method; any one of them is enough. Methods not
         * listed (lifecycle, system, ui) need none.
         */
        fun requiredScopes(method: String): Set<String>? = when {
            method.startsWith("audio.") -> setOf("game.audio")
            method.startsWith("haptics.") -> setOf("game.haptics")
            method.startsWith("auth.") -> setOf("game.identity")
            method.startsWith("share.") -> setOf("game.share")
            // Reading the wallet is implied by any energy scope.
            method in setOf("energy.getWallet", "energy.getHistory", "energy.claimDaily", "energy.withdraw") ->
                setOf("game.energy.read", "game.energy.stake", "game.energy.pay")
            method == "energy.confirmStake" -> setOf("game.energy.stake")
            // The order kind is only known server-side, so either spending
            // scope opens the sheet; the server checks the order against the token.
            method.startsWith("energy.") -> setOf("game.energy.stake", "game.energy.pay")
            else -> null
        }

        /** `window.__NL_NATIVE__`, set before any game code runs (§5.2, §6.1). */
        fun bootstrapScript(): String {
            val info = buildJsonObject {
                put("platform", "android")
                put("sdkProtocol", PROTOCOL_VERSION)
                put("clientVersion", BuildConfig.VERSION_NAME)
            }
            return "Object.defineProperty(window, '__NL_NATIVE__', {value: Object.freeze($info), writable: false, configurable: false});"
        }

        /** Shorthand for modules building a result. */
        fun ok(vararg pairs: Pair<String, Any?>): JsonObject = buildJsonObject {
            pairs.forEach { (key, value) -> put(key, json(value)) }
        }

        fun json(value: Any?): JsonElement = when (value) {
            null -> JsonNull
            is JsonElement -> value
            is String -> JsonPrimitive(value)
            is Number -> JsonPrimitive(value)
            is Boolean -> JsonPrimitive(value)
            is Map<*, *> -> JsonObject(value.entries.associate { (k, v) -> k.toString() to json(v) })
            is Iterable<*> -> JsonArray(value.map { json(it) })
            else -> JsonPrimitive(value.toString())
        }
    }
}

