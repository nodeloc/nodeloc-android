package com.nodeloc.app.feature.nav

import com.nodeloc.app.core.network.DiscourseConfig

/**
 * The single place a URL becomes a destination.
 *
 * Every tapped link funnels through here — post bodies, oneboxes, notifications,
 * the in-app browser — so an in-site link always lands on the native screen
 * rather than sometimes opening a WebView of the same thing.
 *
 * Deliberately free of `android.net.Uri`: the routing table is the part most
 * worth testing, and this way it runs as a plain JVM test.
 */
sealed interface LinkDestination {
    data class Topic(val topicId: Int, val postNumber: Int?) : LinkDestination
    data class User(val username: String) : LinkDestination
    data class Node(val slug: String, val categoryId: Int?) : LinkDestination
    data class Chat(val channelId: Int, val messageId: Int?) : LinkDestination
    data class Tag(val name: String) : LinkDestination
    data object GroupInbox : LinkDestination
    data class InAppBrowser(val url: String) : LinkDestination
    data class External(val url: String) : LinkDestination

    /** `/games/{slug}`, with `?room=` when it is an invite to a table. */
    data class Game(val slug: String, val room: String?) : LinkDestination

    /**
     * A scheme that is only ever an injection vector. Kept distinct from `null`
     * so a WebView can refuse it silently — a `javascript:` href is page
     * machinery, not something the user asked for — while a tap that reached
     * the navigator can still say so.
     */
    data object Blocked : LinkDestination
}

object LinkRouter {

    /**
     * Schemes that can only ever be an attack on the WebView that would load
     * them. Everything else unrecognised is handed to the system instead —
     * see [resolve].
     */
    private val blockedSchemes = setOf(
        "javascript", "data", "file", "content", "blob",
        "about", "jar", "resource", "filesystem",
    )

    /** Where the site was before it was nodeloc.com. */
    private val LEGACY_HOSTS = setOf("nodeloc.cc", "www.nodeloc.cc")

    /** RFC 3986: a scheme is letter, then letters/digits/`+`/`-`/`.`, then `:`. */
    private val schemePattern = Regex("^([a-zA-Z][a-zA-Z0-9+.\\-]*):")

    /**
     * Resolves a tapped URL to a destination.
     *
     * The contract the WebViews depend on: this never returns a loadable URL
     * whose scheme is not http or https. Anything else is either
     * [LinkDestination.External] — the system knows who owns `market://` or
     * `weixin://`, and a failed `startActivity` is harmless — or
     * [LinkDestination.Blocked].
     *
     * The default used to be the other way round, and it was the bug: an
     * unknown scheme fell through to [DiscourseConfig.absoluteUrl], which
     * prefixes anything unrecognised with the site root, so `javascript:alert(1)`
     * became `https://www.nodeloc.com/javascript:alert(1)`, matched the site
     * host, and was handed to a WebView.
     */
    fun resolve(rawUrl: String): LinkDestination? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null

        // Only for the scheme test: `java\tscript:` is a real bypass, but the
        // URL that gets opened must stay exactly what the page wrote.
        val scheme = schemePattern.find(trimmed.filterNot { it.isWhitespace() || it.isISOControl() })
            ?.groupValues?.get(1)
            ?.lowercase()

        if (scheme != null && scheme != "http" && scheme != "https") {
            return if (scheme in blockedSchemes) LinkDestination.Blocked
            else LinkDestination.External(trimmed)
        }

        val written = DiscourseConfig.absoluteUrl(trimmed) ?: return null
        val writtenHost = written.substringAfter("://", "").substringBefore('/').substringBefore('?').lowercase()
        // The site used to live at nodeloc.cc, and years of posts link to
        // each other there. That host answers nothing now, so such a link is
        // read as the same path here: a topic opens as a topic, and whatever
        // still needs a page is asked of the site that has it.
        val absolute = if (writtenHost in LEGACY_HOSTS) {
            val rest = written.substringAfter("://").substringAfter(writtenHost, "")
            DiscourseConfig.BASE_URL + rest
        } else {
            written
        }
        val host = if (writtenHost in LEGACY_HOSTS) DiscourseConfig.HOST else writtenHost

        val isSiteLink = host == DiscourseConfig.HOST || host == "nodeloc.com"
        if (!isSiteLink) return LinkDestination.InAppBrowser(absolute)

        val path = absolute.substringAfter("://", "").substringAfter('/', "")
            .substringBefore('?')
            .substringBefore('#')
        val segments = path.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty()) return LinkDestination.InAppBrowser(absolute)

        return when (segments[0]) {
            // /t/{slug}/{id}/{postNumber} — the slug is optional in practice.
            "t" -> {
                val numbers = segments.drop(1).mapNotNull { it.toIntOrNull() }
                numbers.firstOrNull()
                    ?.let { LinkDestination.Topic(it, numbers.getOrNull(1)) }
                    ?: LinkDestination.InAppBrowser(absolute)
            }

            "u" -> when {
                // /u/{name}/messages/group/{group} is the group inbox.
                segments.getOrNull(2) == "messages" && segments.getOrNull(3) == "group" ->
                    LinkDestination.GroupInbox
                segments.size >= 2 -> LinkDestination.User(segments[1])
                else -> LinkDestination.InAppBrowser(absolute)
            }

            // /n/{slug} is a node on the 2.0 site (it was a nested topic view
            // on the old one, which is why a trailing number still means a topic).
            "n" -> when {
                segments.size >= 3 && segments[2].toIntOrNull() != null ->
                    LinkDestination.Topic(segments[2].toInt(), null)
                segments.size >= 2 -> LinkDestination.Node(segments[1], null)
                else -> LinkDestination.InAppBrowser(absolute)
            }

            "c" -> {
                val id = segments.drop(1).lastOrNull()?.toIntOrNull()
                val slug = segments.drop(1).lastOrNull { it.toIntOrNull() == null }
                if (slug != null) LinkDestination.Node(slug, id) else LinkDestination.InAppBrowser(absolute)
            }

            // /tag/{name} on the 2.0 site; /tags/{name} is the Discourse-era form.
            // Names are percent-encoded in the path (中文 tags are common).
            "tag", "tags" -> segments.getOrNull(1)
                ?.let { runCatching { java.net.URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull() }
                ?.takeIf { it.isNotBlank() }
                ?.let { LinkDestination.Tag(it) }
                ?: LinkDestination.InAppBrowser(absolute)

            // /chat/g/{id} is a group conversation; /chat/c/-/{channelId}/{messageId}
            // the old channel form. A channel named by slug stays on the web.
            "chat" -> {
                val numbers = segments.mapNotNull { it.toIntOrNull() }
                numbers.firstOrNull()
                    ?.let { LinkDestination.Chat(it, numbers.getOrNull(1)) }
                    ?: LinkDestination.InAppBrowser(absolute)
            }

            // /games/{slug}?room={code} is a game, or an invite to one of its
            // rooms. /games/pay and /games/deposit are web pages, not games.
            "games" -> segments.getOrNull(1)
                ?.takeIf { segments.size == 2 && it !in GAME_PAGES }
                ?.let { LinkDestination.Game(it, queryParameter(absolute, "room")) }
                ?: LinkDestination.InAppBrowser(absolute)

            else -> LinkDestination.InAppBrowser(absolute)
        }
    }

    private val GAME_PAGES = setOf("pay", "deposit")

    private fun queryParameter(url: String, name: String): String? =
        url.substringAfter('?', "").substringBefore('#').split('&')
            .firstOrNull { it.substringBefore('=') == name }
            ?.substringAfter('=', "")
            ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
}
