package com.nodeloc.app.feature.feed

import com.nodeloc.app.core.model.NodeSort
import com.nodeloc.app.core.network.FeedEvent
import com.nodeloc.app.core.util.runCatchingCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What the reader saw and opened in a topic list, waiting to be told to the
 * server (docs/specs/feed.md 「曝光与点击统计」).
 *
 * A row counts as seen once per load of its list, however often it scrolls
 * past; pulling to refresh is a new visit and counts again. Every opening
 * counts. Events are kept apart by list because the request names one list.
 *
 * "Its list" is narrower than the list's name: every tag page is `tag`, and a
 * topic seen under one tag is still unseen under the next. The scope says
 * which one (the tag, the node, the search, the topic the related ones hang
 * under); it never leaves the device.
 */
class FeedEventLog {
    /**
     * Topics already counted, by list and scope. The scopes used least
     * recently are let go: a session can pass through any number of tags and
     * searches, and all forgetting one costs is a second count for a row of a
     * page left that long ago.
     */
    private val shown = object : LinkedHashMap<Pair<String, String>, HashSet<Int>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, HashSet<Int>>?) =
            size > MAX_SCOPES
    }
    private val pending = LinkedHashMap<String, MutableList<FeedEvent>>()

    /** Whether this was a first sighting, and so something now waits to be sent. */
    fun seen(list: String, topicId: Int, position: Int, scope: String = ""): Boolean {
        if (position < 0 || !shown.getOrPut(list to scope) { HashSet() }.add(topicId)) return false
        pending.getOrPut(list) { mutableListOf() } += FeedEvent(topicId, FeedEvent.IMPRESSION, position)
        return true
    }

    fun opened(list: String, topicId: Int, position: Int) {
        if (position < 0) return
        pending.getOrPut(list) { mutableListOf() } += FeedEvent(topicId, FeedEvent.CLICK, position)
    }

    /** The list was loaded afresh: what is in it has not been seen yet. */
    fun reloaded(list: String, scope: String = "") {
        shown.remove(list to scope)
    }

    /** Hands over everything waiting, in requests the server accepts. */
    fun drain(): List<Pair<String, List<FeedEvent>>> {
        val out = pending.flatMap { (list, events) -> events.chunked(FeedEvent.MAX_PER_REQUEST).map { list to it } }
        pending.clear()
        return out
    }

    companion object {
        /** How many lists' sightings are remembered at once. */
        const val MAX_SCOPES = 64

        // The server's names for the lists that are not a home tab.
        const val NODE = "node"
        const val TAG = "tag"
        const val CUSTOM = "custom"
        const val SEARCH = "search"
        const val RELATED_NODE = "related_node"
        const val RELATED_HOT = "related_hot"

        /**
         * The server's name for a home list, or null for one it keeps no
         * figures on. 推荐 has been `personalized` there since before it had
         * a tab of its own.
         */
        fun listFor(sort: NodeSort): String? = when (sort) {
            NodeSort.Best -> "personalized"
            NodeSort.Hot, NodeSort.Latest, NodeSort.Fresh, NodeSort.Rising, NodeSort.Featured, NodeSort.Following -> sort.key
            // The same list as 热门 under an older name.
            NodeSort.Top -> NodeSort.Hot.key
            else -> null
        }

        /**
         * Whether a row is on screen enough to count as seen: half of it, or
         * half the screen for a row taller than the screen. [offset] and
         * [size] are the row's, [start] and [end] the part of the list the
         * reader can see, all along the scrolling axis.
         */
        fun halfOnScreen(offset: Int, size: Int, start: Int, end: Int): Boolean =
            halfShown(minOf(offset + size, end) - maxOf(offset, start), size, end - start)

        /**
         * The same rule for a row that only knows how much of itself shows:
         * [visible] of its [size], on a [screen] this long.
         */
        fun halfShown(visible: Int, size: Int, screen: Int): Boolean =
            size > 0 && screen > 0 && visible * 2 >= minOf(size, screen)
    }
}

/**
 * The one place the app tells the server what was seen and opened, for every
 * topic list: the lists only say what happened and where.
 *
 * Sightings wait a few seconds so a scroll is one request rather than one per
 * row; an opening goes at once, taking what was waiting with it. Everything is
 * sent on the app's scope, not a screen's, so the last batch still goes out as
 * the reader leaves. Signed-out readers are not recorded.
 *
 * Called from the main thread and drained from the timer's, hence the lock.
 */
class FeedEventReporter(
    private val appScope: CoroutineScope,
    private val signedIn: () -> Boolean,
    private val send: suspend (list: String, events: List<FeedEvent>) -> Unit,
) {
    private val log = FeedEventLog()
    private val lock = Any()
    private var timer: Job? = null

    /** The row at [position] of the list as displayed is at least half visible. */
    fun seen(list: String, topicId: Int, position: Int, scope: String = "") {
        if (!signedIn()) return
        synchronized(lock) {
            if (!log.seen(list, topicId, position, scope) || timer != null) return
            timer = appScope.launch {
                delay(FLUSH_MS)
                val job = coroutineContext[Job]
                deliver(synchronized(lock) {
                    // An opening that got here first has sent it all and
                    // called this wait off; what came after has its own.
                    if (timer !== job) return@launch
                    timer = null
                    log.drain()
                })
            }
        }
    }

    /** The reader opened the topic at [position]. */
    fun opened(list: String, topicId: Int, position: Int) {
        if (!signedIn()) return
        synchronized(lock) { log.opened(list, topicId, position) }
        flush()
    }

    /** See [FeedEventLog.reloaded]. */
    fun reloaded(list: String, scope: String = "") {
        synchronized(lock) { log.reloaded(list, scope) }
    }

    /** Sends what is waiting now: an opening, or the app going to the background. */
    fun flush() {
        val batches = synchronized(lock) {
            timer?.cancel()
            timer = null
            log.drain()
        }
        if (batches.isNotEmpty()) appScope.launch { deliver(batches) }
    }

    /** A batch that fails is dropped: these are figures, and a retry would count a slow request twice. */
    private suspend fun deliver(batches: List<Pair<String, List<FeedEvent>>>) {
        batches.forEach { (list, events) -> runCatchingCancellable { send(list, events) } }
    }

    companion object {
        /** How long seen rows wait to be told together. */
        const val FLUSH_MS = 5_000L
    }
}
