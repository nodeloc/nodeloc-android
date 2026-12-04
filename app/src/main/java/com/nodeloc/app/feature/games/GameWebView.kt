package com.nodeloc.app.feature.games

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.nodeloc.app.core.network.DiscourseConfig
import java.io.ByteArrayInputStream

/*
 * The game's WebView (§5.2, §10.1).
 *
 * Android has no per-view custom scheme with a real origin, so the package is
 * served from `https://{id}.nlgame.androidplatform.net/` — a domain Google
 * reserves for content a WebView app serves to itself (WebViewAssetLoader
 * uses it). Every request to that host is answered here from the package and
 * never reaches the network, and each game gets its own origin, so its
 * storage is its own and can be cleared on its own:
 *
 *  - only files inside the package directory; `..` and links out are refused;
 *  - `Content-Type` from the extension, so modules, wasm and fonts load;
 *  - the §10.2 Content-Security-Policy on every document;
 *  - `.html` and `.js` re-hashed against the signed list as they are served
 *    (§3.4), so a file swapped on disk after install doesn't run;
 *  - single byte ranges, which media elements ask for;
 *  - `__NL_NATIVE__` from `/__nl_native__.js`, put first in the page's head
 *    (an inline script would break the CSP, and the SDK reads it at load).
 *
 * Forum cookies stay out: third-party cookies are off for this view and the
 * site's own cookies are SameSite, so the game's requests to the forum carry
 * only the game token it was given.
 */
object GameWebView {
    const val HOST_SUFFIX = ".nlgame.androidplatform.net"
    private const val NATIVE_SCRIPT = "__nl_native__.js"

    /** A hostname label from the game id: lower case, letters, digits and dashes. */
    fun host(gameId: String): String =
        gameId.lowercase().map { if (it.isLetterOrDigit() && it.code < 128) it else '-' }.joinToString("").trim('-') + HOST_SUFFIX

    fun origin(gameId: String): String = "https://${host(gameId)}"

    fun entryUrl(pkg: GamePackage, room: String?): String {
        val base = "${origin(pkg.gameId)}/${pkg.manifest.entryPath}"
        return if (room.isNullOrEmpty()) base else "$base?room=${Uri.encode(room)}"
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun make(context: Context, client: WebViewClient): WebView {
        val view = WebView(context)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = 100
            cacheMode = WebSettings.LOAD_NO_CACHE
            loadWithOverviewMode = false
            useWideViewPort = true
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
        view.webViewClient = client
        view.setBackgroundColor(Color.TRANSPARENT)
        view.overScrollMode = View.OVER_SCROLL_NEVER
        view.isVerticalScrollBarEnabled = false
        view.isHorizontalScrollBarEnabled = false
        // A canvas, not a document: no text selection or link previews.
        view.isLongClickable = false
        view.setOnLongClickListener { true }
        view.isHapticFeedbackEnabled = false
        return view
    }

    // ------------------------------------------------------------- Serving

    sealed interface Outcome {
        class Served(val response: WebResourceResponse) : Outcome
        class Tampered(val path: String) : Outcome
    }

    fun respond(
        request: WebResourceRequest,
        pkg: GamePackage,
        gameService: String?,
        imageOrigins: List<String>,
    ): Outcome {
        val url = request.url
        var path = url.path.orEmpty().removePrefix("/")
        if (path.isEmpty() || path.endsWith("/")) path += "index.html"

        if (path == NATIVE_SCRIPT) {
            val body = GameBridge.bootstrapScript().toByteArray()
            return Outcome.Served(response(200, mimeType("js"), body, baseHeaders()))
        }

        val file = pkg.resolve(path) ?: return Outcome.Served(response(404, "text/plain", "Not found".toByteArray(), emptyMap()))
        val data = runCatching { file.readBytes() }.getOrNull()
            ?: return Outcome.Served(response(500, "text/plain", ByteArray(0), emptyMap()))
        val ext = file.extension.lowercase()
        if (ext == "html" || ext == "htm" || ext == "js" || ext == "mjs") {
            val expected = pkg.expectedHash(path)
            if (expected == null || GameHash.hex(data) != expected) return Outcome.Tampered(path)
        }

        val mime = mimeType(ext)
        val headers = baseHeaders().toMutableMap()
        var body = data
        if (mime.startsWith("text/html")) {
            headers["Content-Security-Policy"] = contentSecurityPolicy(pkg.manifest, gameService, imageOrigins)
            body = injectBootstrap(data)
        }

        val range = request.requestHeaders.entries.firstOrNull { it.key.equals("Range", ignoreCase = true) }?.value
        val bounds = range?.let { byteRange(it, body.size) }
        if (bounds != null) {
            headers["Content-Range"] = "bytes ${bounds.first}-${bounds.last}/${body.size}"
            headers["Content-Length"] = (bounds.last - bounds.first + 1).toString()
            return Outcome.Served(response(206, mime, body.copyOfRange(bounds.first, bounds.last + 1), headers))
        }
        headers["Content-Length"] = body.size.toString()
        return Outcome.Served(response(200, mime, body, headers))
    }

    private fun baseHeaders(): Map<String, String> = mapOf(
        "Cache-Control" to "no-cache",
        "X-Content-Type-Options" to "nosniff",
        "Accept-Ranges" to "bytes",
    )

    private fun response(status: Int, mime: String, body: ByteArray, headers: Map<String, String>): WebResourceResponse {
        val type = mime.substringBefore(';').trim()
        val charset = mime.substringAfter("charset=", "").trim().ifEmpty { null }
        val reason = when (status) {
            200 -> "OK"
            206 -> "Partial Content"
            404 -> "Not Found"
            else -> "Error"
        }
        return WebResourceResponse(type, charset, status, reason, headers, ByteArrayInputStream(body))
    }

    /** Puts `<script src="/__nl_native__.js">` first in the head, so it runs before any game script. */
    fun injectBootstrap(html: ByteArray): ByteArray {
        val text = String(html, Charsets.UTF_8)
        val tag = "<script src=\"/$NATIVE_SCRIPT\"></script>"
        val lower = text.lowercase()
        val head = Regex("<head(\\s[^>]*)?>").find(lower)
        val htmlTag = Regex("<html(\\s[^>]*)?>").find(lower)
        val doctype = Regex("<!doctype[^>]*>").find(lower)
        val at = head?.range?.last?.plus(1)
            ?: htmlTag?.range?.last?.plus(1)
            ?: doctype?.range?.last?.plus(1)
            ?: 0
        return (text.substring(0, at) + tag + text.substring(at)).toByteArray(Charsets.UTF_8)
    }

    /** `bytes=a-b`, `bytes=a-`, `bytes=-n`; inclusive bounds. */
    fun byteRange(header: String, length: Int): IntRange? {
        if (!header.startsWith("bytes=") || length <= 0) return null
        val spec = header.removePrefix("bytes=")
        if (spec.contains(',')) return null
        val dash = spec.indexOf('-').takeIf { it >= 0 } ?: return null
        val start = spec.substring(0, dash).trim().toIntOrNull()
        val end = spec.substring(dash + 1).trim().toIntOrNull()
        return when {
            start != null && end != null && start <= end && start < length -> start..minOf(end, length - 1)
            start != null && end == null && start < length -> start until length
            start == null && end != null && end > 0 -> maxOf(0, length - end) until length
            else -> null
        }
    }

    /** §10.2. No remote scripts at all: what review saw is what runs. */
    fun contentSecurityPolicy(manifest: GameManifest, gameService: String?, imageOrigins: List<String>): String {
        val site = DiscourseConfig.BASE_URL.trimEnd('/')
        // The service address came from our own config and was checked by acceptableService; its origin is enough.
        val service = gameService?.let(::originOf)
        val connect = manifest.network?.connect.orEmpty().filter(::isSafeSource) + listOfNotNull(service)
        val avatars = imageOrigins.mapNotNull { raw -> originOf(raw)?.takeIf { it.startsWith("https://") || it.startsWith("http://") } }
        val images = manifest.network?.img.orEmpty().filter(::isSafeSource) + avatars
        return listOf(
            "default-src 'self'",
            "script-src 'self' 'wasm-unsafe-eval'",
            "style-src 'self' 'unsafe-inline'",
            (listOf("img-src 'self' data: blob:", "$site/") + images).joinToString(" "),
            "media-src 'self' blob:",
            "font-src 'self' data:",
            (listOf("connect-src 'self' wss://play.nodeloc.com", "$site/api/v1/games/") + connect).joinToString(" "),
            "frame-src 'none'",
            "object-src 'none'",
            "base-uri 'none'",
            "form-action 'none'",
        ).joinToString("; ")
    }

    private fun originOf(raw: String): String? {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val scheme = uri.scheme ?: return null
        val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
        if (!isCleanToken(raw)) return null
        return "$scheme://$host" + (if (uri.port > 0) ":${uri.port}" else "")
    }

    /** A manifest source may only be an https/wss origin or path, never a keyword or a wildcard. */
    private fun isSafeSource(source: String): Boolean =
        (source.startsWith("https://") || source.startsWith("wss://")) && isCleanToken(source)

    private fun isCleanToken(source: String): Boolean =
        source.none { it == ';' || it == '\'' || it == ',' || it == '*' || it.isWhitespace() }

    /** Only `wss://`, plus `ws://` to this machine or the site's own plain-http host in debug builds. */
    fun acceptableService(raw: String?, debug: Boolean): String? {
        if (raw.isNullOrBlank() || !isCleanToken(raw)) return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        val host = uri.host?.takeIf { it.isNotEmpty() } ?: return null
        if (uri.scheme == "wss") return raw
        if (debug && uri.scheme == "ws") {
            if (host in setOf("localhost", "127.0.0.1", "::1", "10.0.2.2")) return raw
            val site = Uri.parse(DiscourseConfig.BASE_URL)
            if (site.scheme == "http" && site.host == host) return raw
        }
        return null
    }

    fun mimeType(ext: String): String = when (ext) {
        "html", "htm" -> "text/html; charset=utf-8"
        "js", "mjs" -> "text/javascript; charset=utf-8"
        "css" -> "text/css; charset=utf-8"
        "json", "map" -> "application/json; charset=utf-8"
        "wasm" -> "application/wasm"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "svg" -> "image/svg+xml"
        "ico" -> "image/x-icon"
        "ktx2" -> "image/ktx2"
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "wav" -> "audio/wav"
        "ogg", "oga" -> "audio/ogg"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "txt", "atlas", "fnt" -> "text/plain; charset=utf-8"
        "xml", "plist" -> "application/xml"
        else -> "application/octet-stream"
    }
}

/**
 * Serves the package and keeps navigation on the game's origin: an https link
 * the player tapped asks before leaving for the browser, and nothing else
 * leaves at all.
 */
class GameWebViewClient(
    private val pkg: GamePackage,
    private val gameService: String?,
    private val imageOrigins: List<String>,
    private val onTamper: (String) -> Unit,
    private val onExternalLink: (String) -> Unit,
    private val onMainFrameError: () -> Unit,
    private val onRenderGone: (WebView) -> Unit,
) : WebViewClient() {
    private val host = GameWebView.host(pkg.gameId)

    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        val url = request.url
        if (url.scheme != "https" || !url.host.equals(host, ignoreCase = true)) return null
        return when (val outcome = GameWebView.respond(request, pkg, gameService, imageOrigins)) {
            is GameWebView.Outcome.Served -> outcome.response
            is GameWebView.Outcome.Tampered -> {
                view.post { onTamper(outcome.path) }
                WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            }
        }
    }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url
        if (url.scheme == "https" && url.host.equals(host, ignoreCase = true)) return false
        if (url.scheme == "https" && request.hasGesture()) onExternalLink(url.toString())
        return true
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (request.isForMainFrame) onMainFrameError()
    }

    /** §5.1: the renderer died (memory, a crash). The view is unusable; the session builds a new one. */
    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        onRenderGone(view)
        return true
    }
}

