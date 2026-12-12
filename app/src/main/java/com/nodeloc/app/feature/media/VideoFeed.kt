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

/**
 * What plays after the clip on screen.
 *
 * The backend's video stream answers with *topics* in posting order, newest
 * first. Each one is opened here and its opening post read for the clip and
 * for the chrome around it (author, votes, replies). A topic that yields no
 * clip is skipped rather than queued: the upload may have been removed since.
 *
 * The stream is walked from the clip the viewer opened on: each refill asks
 * for what comes after the last topic it was given, so swiping keeps going
 * down the stream rather than circling the same batch. Past the oldest clip
 * the server starts again from the newest.
 *
 * One item ahead is resolved while the current one plays, which is what makes
 * this a queue instead of a list: the request behind every clip has to happen
 * before the finger moves, not after.
 */
class VideoFeedQueue(startTopicId: Int?) {
    private val services = ServiceLocator.get
    private val pending = ArrayDeque<VideoSuggestionTopic>()

    /** Where the next refill continues the stream from. */
    private var after: Int? = startTopicId

    /** The stream wraps round to the newest, so a long session meets clips it has shown. */
    private val seen = mutableSetOf<Int>().apply { startTopicId?.let { add(it) } }

    /**
     * The next clip, or null once the site has nothing else to offer.
     *
     * A refill that yields only clips already shown, or only topics with no
     * playable video left in them, would otherwise loop against the endpoint
     * forever, so the stream is asked a bounded number of times.
     */
    suspend fun next(): VideoFeedItem? {
        var refills = 0
        while (true) {
            if (pending.isEmpty()) {
                if (refills++ >= MAX_REFILLS) return null
                val batch = runCatchingCancellable {
                    services.client.videoSuggestions(after).topics
                }.getOrNull().orEmpty()
                if (batch.isEmpty()) return null
                after = batch.last().id
                val fresh = batch.filterNot { it.id in seen }
                seen += fresh.map { it.id }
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
