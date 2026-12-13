package com.nodeloc.app.feature.media

import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.PostActionState
import com.nodeloc.app.core.html.PostHtmlParser
import com.nodeloc.app.core.model.VideoSuggestionTopic
import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.runCatchingCancellable

/** A clip in the full-screen feed, and what the viewer's bars say about it. */
data class VideoFeedItem(
    val topicId: Int?,
    val url: String,
    val source: ImageViewerSource?,
    /** Shown until the clip has a frame of its own: an HLS stream takes seconds to start. */
    val posterUrl: String? = null,
)

/** How often the feed asks the player on screen whether it is running. */
internal const val WATCH_TICK_MS = 250L

/**
 * Adds up how long a clip really ran, from being asked on a tick whether the
 * player is playing. A stretch counts only when the player was running at both
 * ends of it, so buffering, a pause, or the wait before the first frame add
 * nothing. The length is kept as last read: by the time the total is wanted
 * the player may be gone.
 */
internal class WatchMeter {
    var playedMs = 0L
        private set
    var durationMs = 0L
        private set
    private var runningSince: Long? = null

    fun tick(nowMs: Long, playing: Boolean, lengthMs: Long) {
        runningSince?.let { if (playing) playedMs += nowMs - it }
        runningSince = if (playing) nowMs else null
        // An unprepared player reports a negative sentinel for its length.
        if (lengthMs > 0) durationMs = lengthMs
    }
}

/**
 * What plays after the clip on screen.
 *
 * The backend answers with *topics*, picked for this viewer: mostly what they
 * tend to watch, with places kept for what they do not (docs/specs/feed.md
 * 「视频推荐」 on the server). Each one is opened here and its opening post
 * read for the clip and for the chrome around it (author, votes, replies). A
 * topic that yields no clip is skipped rather than queued: the upload may have
 * been removed since.
 *
 * Every refill tells the server what this session has shown so far, in order,
 * and asks what follows the last of them. That is what keeps a batch from
 * repeating the one before, and it is also how the server knows what the
 * viewer has just had three of. Once it has nothing new left it answers from
 * what was already shown, and the feed ends there instead of going round.
 *
 * One item ahead is resolved while the current one plays, which is what makes
 * this a queue instead of a list: the request behind every clip has to happen
 * before the finger moves, not after.
 */
class VideoFeedQueue(startTopicId: Int?) {
    private val services = ServiceLocator.get
    private val pending = ArrayDeque<VideoSuggestionTopic>()

    /** Every topic handed to the feed so far, in the order it plays them. */
    private val shown = mutableListOf<Int>().apply { startTopicId?.let { add(it) } }

    /**
     * The next clip, or null once the site has nothing else to offer.
     *
     * A refill of topics with no playable video left in them would otherwise
     * loop against the endpoint, so it is asked a bounded number of times.
     */
    suspend fun next(): VideoFeedItem? {
        var refills = 0
        while (true) {
            if (pending.isEmpty()) {
                if (refills++ >= MAX_REFILLS) return null
                val batch = runCatchingCancellable {
                    services.client.videoSuggestions(shown.lastOrNull(), shown.dropLast(1)).topics
                }.getOrNull().orEmpty()
                val fresh = batch.filterNot { it.id in shown }.distinctBy { it.id }
                if (fresh.isEmpty()) return null
                shown += fresh.map { it.id }
                pending += fresh
                continue
            }
            resolve(pending.removeFirst())?.let { return it }
        }
    }

    private suspend fun resolve(suggestion: VideoSuggestionTopic): VideoFeedItem? {
        val topic = runCatchingCancellable { services.client.topic(suggestion.id) }.getOrNull() ?: return null
        val first = topic.postStream.posts.firstOrNull() ?: return null
        val video = PostHtmlParser.parse(first.cooked).videos.firstOrNull() ?: return null
        val url = DiscourseConfig.absoluteUrl(video.src) ?: return null

        // The site's own category list, already cached after the first topic
        // this session opened; it is where a node's slug comes from, and the
        // suggestion payload carries only the display name.
        services.siteRepository.siteResponse()
        val node = services.siteRepository.category(topic.categoryId)?.slug.orEmpty()
        val author = first.name?.takeIf { it.isNotBlank() } ?: first.username

        val replies = ((topic.postsCount ?: 1) - 1).coerceAtLeast(0)
        return VideoFeedItem(
            topicId = topic.id,
            url = url,
            posterUrl = DiscourseConfig.absoluteUrl(video.posterSrc),
            source = ImageViewerSource(
                node = if (node.isEmpty()) "" else "n/$node",
                title = DiscourseFormat.displayTitle(
                    topic.fancyTitle,
                    topic.fancyTitleLocalized,
                    topic.title,
                ),
                authorName = author,
                avatarUrl = DiscourseConfig.avatarUrl(first.avatarTemplate),
                avatarLetter = author.take(1).uppercase(),
                likeCount = first.likeCount,
                commentCount = replies,
                // The buttons under a suggestion are that topic's, not the
                // host's — which is what [PostActionState.topicId] is for.
                actions = PostActionState(
                    postId = first.id,
                    topicId = topic.id,
                    voteScore = first.voteScore,
                    voteDirection = VoteDirection.from(first.voteDirection),
                    canVoteDown = first.canVoteDown,
                    liked = first.likedByMe,
                    likeCount = first.likeCount,
                    commentCount = replies,
                ),
            ),
        )
    }

    private companion object {
        const val MAX_REFILLS = 3
    }
}
