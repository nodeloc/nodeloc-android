package com.nodeloc.app.feature.feed

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.model.Post

/**
 * Tells the server which rows of a topic list the reader has had in front of
 * them, for its figures on how well each list is ordered (FeedEventReporter).
 *
 * [list] is the server's name for the list, null for one it keeps no figures
 * on; [scope] says which of the lists by that name this is (see FeedEventLog).
 * [rows] are the topic rows as displayed, after anything the screen filtered
 * out, so a row's index is the position the reader saw it at. [key] is the
 * key the row has in the lazy list, which is how a laid-out item is matched
 * back to its row: headers, banners and footers match nothing and are skipped.
 *
 * [load] is for a list that can be reloaded in place: change it when a fresh
 * load lands, and the rows still on screen are told again. Without it nothing
 * says so until one scrolls away and back, because the same rows in the same
 * places is no change the layout knows of.
 *
 * Content padding is taken to be covered, as it is under the floating headers:
 * "on screen" is the part of the viewport between the paddings.
 */
@Composable
fun <T> LazyListState.ReportSeenTopics(
    list: String?,
    rows: List<T>,
    scope: String = "",
    load: Int = 0,
    key: (T) -> Any,
    topicId: (T) -> Int,
) {
    // Read when rows come into view, long after this composition: the effect
    // must not keep the list it was started with.
    val shownRows by rememberUpdatedState(rows)
    val shownLoad by rememberUpdatedState(load)
    val keyOf by rememberUpdatedState(key)
    val topicOf by rememberUpdatedState(topicId)
    if (list == null) return
    LaunchedEffect(this, list, scope) {
        val events = ServiceLocator.get.feedEvents
        snapshotFlow {
            val layout = layoutInfo
            val end = layout.viewportEndOffset - layout.afterContentPadding
            shownLoad to layout.visibleItemsInfo.mapNotNull { item ->
                item.key.takeIf { FeedEventLog.halfOnScreen(item.offset, item.size, 0, end) }
            }
        }.collect { (_, keys) ->
            val current = shownRows
            keys.forEach { shown ->
                val position = current.indexOfFirst { keyOf(it) == shown }
                if (position >= 0) events.seen(list, topicOf(current[position]), position, scope)
            }
        }
    }
}

/** [ReportSeenTopics] for the feed's own rows, which are keyed by their topic's id. */
@Composable
fun LazyListState.ReportSeenPosts(list: String?, posts: List<Post>, scope: String = "", load: Int = 0) =
    ReportSeenTopics(list, posts, scope, load, key = { it.id }, topicId = { it.id })

/**
 * For a topic row that is not an item of a lazy list (the related topics are
 * five rows inside one): calls [onShown] whenever at least half of it is on
 * screen, on every move while it is, so the callee decides what is news.
 * FeedEventReporter counts a row once however often it is told.
 */
fun Modifier.onHalfShown(onShown: () -> Unit): Modifier = onGloballyPositioned { coordinates ->
    // Clipped to what the scrolling parents and the window let through.
    val visible = coordinates.boundsInWindow().height.toInt()
    val screen = coordinates.findRootCoordinates().size.height
    if (FeedEventLog.halfShown(visible, coordinates.size.height, screen)) onShown()
}
