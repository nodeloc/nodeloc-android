package com.nodeloc.app.core.design

import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.nodeloc.app.core.network.DiscourseConfig

/** Whether [url] names an SVG, judged by its path: the server stores them as `….svg`. */
fun isSvgUrl(url: String?): Boolean {
    if (url.isNullOrEmpty()) return false
    return url.substringBefore('#').substringBefore('?').endsWith(".svg", ignoreCase = true)
}

/**
 * An SVG drawn by the system WebView, so that its animations run. Coil's SVG
 * decoder renders one still frame, and an animated picture is the reason
 * posts accept SVG at all.
 *
 * The file goes into an `<img>`, never in as the page. Inside an image an SVG
 * cannot run script or fetch anything — the guarantee the site's own pages
 * rest on. The server cleans its uploads too, but a post can link an SVG from
 * anywhere. The server also sends its SVGs as attachments, so pointing the
 * WebView at one would start a download rather than show it.
 *
 * The view refuses every touch, so a tap, and the viewer's pinch, pan and
 * swipe, reach the composables around it as they do for any other picture.
 */
@Composable
fun SvgImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    contentDescription: String? = null,
) {
    val fit = if (contentScale == ContentScale.Crop) "cover" else "contain"
    val page = remember(url, fit) { svgPage(url, fit) }
    // A WebView whose renderer died cannot be used again, only taken out and
    // destroyed; the picture is left blank rather than retried in a loop.
    var rendererGone by remember(url) { mutableStateOf(false) }
    Box(modifier.semantics { contentDescription?.let { this.contentDescription = it } }) {
        if (!rendererGone) {
            AndroidView(
                factory = { SvgWebView(it) { rendererGone = true } },
                update = { it.show(page) },
                onRelease = { it.destroy() },
                modifier = Modifier.matchParentSize(),
            )
        }
    }
}

private fun svgPage(url: String, fit: String): String {
    val src = url
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
    return "<!DOCTYPE html><html><head>" +
        "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">" +
        "<style>html,body{margin:0;width:100%;height:100%;overflow:hidden;background:transparent}" +
        "img{display:block;width:100%;height:100%;object-fit:$fit}</style>" +
        "</head><body><img src=\"$src\" alt=\"\"></body></html>"
}

// Built only from code, never inflated, so the XML constructors are not needed.
@SuppressLint("ViewConstructor")
private class SvgWebView(context: Context, onRendererGone: () -> Unit) : WebView(context) {
    private var shown: String? = null

    init {
        // AndroidView leaves a view at WRAP_CONTENT, and a WebView with a
        // wrap-content height sizes its viewport to the page's content: the
        // page's height:100% then resolves to zero and the picture, loaded and
        // decoded, is laid out with no height at all.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        setBackgroundColor(android.graphics.Color.TRANSPARENT)
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        isFocusable = false
        isFocusableInTouchMode = false
        // The Box around it carries the description; the page inside has nothing to read.
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        settings.javaScriptEnabled = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportZoom(false)
        settings.mediaPlaybackRequiresUserGesture = true
        // The page is the one written above; nothing in it should take the view anywhere else.
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true

            // Unhandled, a renderer crash or an out-of-memory kill takes the
            // whole app down with it, and one heavy picture should not.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                onRendererGone()
                return true
            }
        }
    }

    fun show(page: String) {
        if (page == shown) return
        shown = page
        loadDataWithBaseURL(DiscourseConfig.BASE_URL, page, "text/html", "utf-8", null)
    }

    // Returning false on the first event makes Compose's interop leave the
    // whole gesture unconsumed, for the modifiers on the enclosing Box.
    @SuppressLint("ClickableViewAccessibility")
    override fun dispatchTouchEvent(event: MotionEvent?): Boolean = false
}
