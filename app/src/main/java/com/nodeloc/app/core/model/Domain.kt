package com.nodeloc.app.core.model

import androidx.annotation.StringRes
import com.nodeloc.app.R

import com.nodeloc.app.core.html.PostContent

/** One resolution of a responsive image set. */
data class ImageVariant(val width: Int, val url: String)

data class PostMedia(
    val url: String,
    val width: Int? = null,
    val height: Int? = null,
    /**
     * The same image at several widths, ascending. Lets each display site fetch
     * a size matching how big it draws instead of upscaling one middling image
     * everywhere.
     */
    val variants: List<ImageVariant> = emptyList(),
    /**
     * The original behind the display copy, where the two differ.
     *
     * A gallery row only gets one optimised URL per picture, so there are no
     * variants to walk up to the full size — the full-screen viewer needs to be
     * told it separately.
     */
    val fullUrl: String? = null,
) {
    /**
     * The smallest variant at least as wide as the target, so it is crisp
     * without over-fetching; falls back to the largest, then to [url].
     */
    fun bestUrl(targetPx: Int): String {
        if (variants.isEmpty() || targetPx <= 0) return url
        return variants.firstOrNull { it.width >= targetPx }?.url ?: variants.last().url
    }

    /** What the full-screen viewer loads. */
    val fullSizeUrl: String get() = fullUrl ?: bestUrl(2048)
}

/**
 * The topic a repost quotes, ready to draw: in a feed row and under the
 * opening post of the repost itself.
 */
data class RepostCard(
    val id: Int,
    /** One of [TopicRepost]'s states. */
    val state: String,
    val title: String = "",
    /** `n/slug`, empty when the original may not be named. */
    val node: String = "",
    /** `u/name`. */
    val author: String = "",
    val time: String = "",
    val excerpt: String = "",
    val media: List<PostMedia> = emptyList(),
    val videoUrl: String? = null,
    val score: Int = 0,
    val comments: Int = 0,
    val adult: Boolean = false,
) {
    val available: Boolean get() = state == TopicRepost.STATE_OK || state == TopicRepost.STATE_GATED
    val gated: Boolean get() = state == TopicRepost.STATE_GATED
}

/** A feed row: the shared shape behind all three reading modes. */
data class Post(
    val id: Int,
    val node: String,
    val avatarLetter: String,
    val variant: Int,
    val time: String,
    val title: String,
    val excerpt: String,
    val baseVotes: Int,
    val comments: Int,
    val hasImage: Boolean,
    val pinned: Boolean = false,
    /** 精华: labels a pinned card as such on the node page. */
    val featured: Boolean = false,
    /** New, or read progress trailing the latest post — drives the unread dot. */
    val isUnread: Boolean = false,
    val imageUrl: String? = null,
    val avatarUrl: String? = null,
    val authorUsername: String? = null,
    val authorName: String? = null,
    val media: List<PostMedia> = emptyList(),
    val tags: List<String> = emptyList(),
    /** First post's video; card mode autoplays it. */
    val videoUrl: String? = null,
    val categoryId: Int? = null,
    /**
     * discourse-vote. Null where voting is off — and where it is on, the vote
     * goes to [opPostId], because a row stands for the topic but a ballot is
     * always cast on a post.
     */
    val voteScore: Int? = null,
    val voteDirection: VoteDirection = VoteDirection.None,
    val opPostId: Int? = null,
    val canVoteDown: Boolean = false,
    /** 抽奖 / 投票 / 红包 / 交易: the status strip (or, compact, the chip) under the title. */
    val special: TopicSpecial? = null,
    /** Set on a repost: the quoted topic, drawn in place of the row's own media. */
    val repost: RepostCard? = null,
) {
    /** `u/name`, for lists where every row is already in the same node. */
    val authorHandle: String? get() = authorUsername?.takeIf { it.isNotBlank() }?.let { "u/$it" }
}

/** Where tapping an author goes. */
data class UserProfileTarget(
    val username: String,
    val displayName: String? = null,
    val avatarUrl: String? = null,
) {
    val initial: String
        get() = (displayName?.takeIf { it.isNotBlank() } ?: username).take(1).uppercase()
}

/**
 * One row of the reader's flattened reply tree.
 *
 * The server hands back a nested tree; the reader depth-first flattens it once
 * and carries the rail geometry per row, so the list can stay a plain
 * LazyColumn instead of nesting composables per level.
 */
data class PostComment(
    val id: Int,
    val author: String,
    /** "iQOO Z11i" — beside the time, when its author opted in. */
    val source: String? = null,
    val authorName: String? = null,
    val time: String,
    /** The post as written. */
    val content: PostContent,
    /** The server's translation into the reader's language, when it has one; the reader shows it first. */
    val translatedContent: PostContent? = null,
    /** What it was written in (`zh-CN`, 简体中文); null when the server does not know. */
    val sourceLocale: String? = null,
    val sourceName: String? = null,
    val redEnvelopeClaim: RedEnvelopeClaim? = null,
    /**
     * A reply can hold a poll like any other post. These used to be dropped on
     * the way in, so the placeholder in the body rendered as a blank gap.
     */
    val polls: List<PostPoll> = emptyList(),
    val myPollVotes: Map<String, List<String>> = emptyMap(),
    val votes: Int,
    val postNumber: Int = 0,
    val replyToPostNumber: Int? = null,
    val parentAuthor: String? = null,
    val parentText: String? = null,
    val avatarUrl: String? = null,
    val nestingDepth: Int = 0,
    /** Staff pinned this reply to the top of the thread. */
    val pinned: Boolean = false,
    /** Straight from the server's Guardian; see [com.nodeloc.app.core.model.TopicPost]. */
    val canEdit: Boolean = false,
    val canDelete: Boolean = false,
    val canRecover: Boolean = false,
    val deleted: Boolean = false,
    val locked: Boolean = false,
    /** Edit version; 1 means never edited. */
    val version: Int = 1,
    val hasChildren: Boolean = false,
    /** The top-level reply this thread hangs off; rows are grouped by it. */
    val groupId: Int = 0,
    /** A "load N more replies" affordance rather than a reply. */
    val isLoadMore: Boolean = false,
    val loadMoreParent: Int = 0,
    val loadMoreRemaining: Int = 0,
    val authorTitle: String? = null,
    val flairUrl: String? = null,
    val flairName: String? = null,
    val flairBgColor: String? = null,
    val flairColor: String? = null,
    /** The author's badge in this topic's node (节点用户标识). */
    val nodeFlair: NodeFlair? = null,
    /** The verified device an app sent it from (发帖设备): the phone after the time. */
    val postedVia: PostedVia? = null,
    val isLiked: Boolean = false,
    /**
     * Whether this reply is already bookmarked.
     *
     * Read from the server rather than assumed false. Without it the menu
     * offered "bookmark" on something already bookmarked, and the only way to
     * find out was to tap it and be told you cannot do it twice.
     */
    val isBookmarked: Boolean = false,
    /**
     * discourse-vote. Null where voting is off, which is also how the reply row
     * decides between the heart and the arrows — see
     * [com.nodeloc.app.core.model.TopicPost.voteScore].
     */
    val voteScore: Int? = null,
    val voteDirection: VoteDirection = VoteDirection.None,
    val canVoteDown: Boolean = false,
    /** The faces this reply carries, ordered by count, and how many chose one. */
    val reactions: List<PostReaction> = emptyList(),
    val reactionCount: Int = 0,
)

/** One face an arrow offers: what to send, and what to draw. */
data class VoteFace(val name: String, val url: String)

/**
 * One tab of the emoji picker.
 *
 * The server names groups in snake_case (`smileys_&_emotion`) and the custom
 * sets by whatever the admin called the upload, so the label is the raw name
 * tidied rather than translated — there is nothing to translate it from.
 */
data class EmojiGroup(val name: String, val emojis: List<DiscourseEmoji>) {
    val label: String get() = name.replace('_', ' ').trim()
}

/** A node in list form, shared by the sidebar, browse page and pickers. */
data class NodeSummary(
    val id: Int,
    val name: String,
    val slug: String,
    val description: String? = null,
    val logoUrl: String? = null,
    val bannerUrl: String? = null,
    val colorHex: String? = null,
    val memberCount: Int? = null,
    val topicCount: Int? = null,
    val parentCategoryId: Int? = null,
    val isJoined: Boolean = false,
    val notificationLevel: Int? = null,
    /** The node's group chat, as the server names it: `on`, `managers` or `off`. */
    val chatMode: String? = null,
) {
    val letter: String get() = name.take(1).uppercase()

    /**
     * Whether the node page offers its group chat. Unknown counts as no: a
     * button that answers "no such chat" is worse than a missing one. A node
     * category (no parent) is a shelf of nodes and has no chat of its own.
     */
    val hasChat: Boolean get() = chatMode != null && chatMode != "off" && parentCategoryId != null

    /** `/c/{parent}/{child}/{id}` needs the slug pair; callers resolve parent. */
    val handle: String get() = "n/$slug"
}

data class NodeGroupSummary(
    val id: Int,
    val name: String,
    val slug: String,
    val nodes: List<NodeSummary>,
    val totalCount: Int = nodes.size,
    val hasMore: Boolean = false,
)

enum class NodeSort(
    val key: String,
    @StringRes val labelRes: Int,
    @StringRes val detailRes: Int,
    val requiresAuth: Boolean = false,
    /**
     * Only the root serves it.
     *
     * `/best` is the community plugin's own route — `get "/best", to:
     * "feed#index"` — and there is no `/c/{slug}/{id}/best.json` behind it, so
     * offering it on a node page would be offering a page that does not exist.
     */
    val feedOnly: Boolean = false,
) {
    /**
     * What the site itself recommends, which is the home page it wants read.
     *
     * The envelope is the ordinary one: `filter: community_feed`, thirty to a
     * page and `more_topics_url: /best.json?page=1`, so it pages like the rest.
     */
    Best("best", R.string.sort_best, R.string.sort_best_detail, feedOnly = true),
    Latest("latest", R.string.sort_latest, R.string.sort_latest_detail),

    /**
     * 最新's topics ordered by when they were posted, so a reply cannot drag
     * an old topic back to the top (`sort=fresh`, cursor paged). Home only:
     * node pages have their own fixed pair of sorts.
     */
    Fresh("fresh", R.string.sort_fresh, R.string.sort_fresh_detail, feedOnly = true),
    New("new", R.string.sort_new, R.string.sort_new_detail, requiresAuth = true),
    Hot("hot", R.string.sort_hot, R.string.sort_hot_detail),

    /**
     * Posted in the last three days and moving fastest over the last twelve
     * hours (`sort=rising`, offset paged like hot). Home only: the server
     * scopes it to a node too, but node pages have no chip row for it.
     */
    Rising("rising", R.string.sort_rising, R.string.sort_rising_detail, feedOnly = true),
    Featured("featured", R.string.sort_featured, R.string.sort_featured_detail),
    Top("top", R.string.sort_top, R.string.sort_top_detail),

    /** Topics from the nodes the reader has joined (`joined=1`). Home only. */
    Following("following", R.string.sort_following, R.string.sort_following_detail, requiresAuth = true, feedOnly = true),
}

/** How a topic list renders. Shared globally across feed and node pages. */
enum class NodeReadingMode(val key: String, @StringRes val labelRes: Int) {
    Compact("compact", R.string.reading_mode_compact),
    Expand("expand", R.string.reading_mode_expand),
    Card("card", R.string.reading_mode_card),
    ;

    companion object {
        fun from(raw: String?): NodeReadingMode? = entries.firstOrNull { it.key == raw }

        /**
         * What to show when neither this device nor an account has chosen.
         *
         * Cards for a guest. There is no account preference to honour and no
         * reading history to move through quickly — someone seeing the site
         * for the first time is better served by the view that shows what the
         * topics are about than by the one that fits the most rows.
         */
        fun default(signedIn: Boolean): NodeReadingMode = if (signedIn) Compact else Card
    }
}

/**
 * How much a node notifies you. The raw values are Discourse's own
 * `NotificationLevels.all` — the same integers the web dropdown sends — so they
 * must never be renumbered.
 */
enum class NodeNotificationLevel(
    val level: Int,
    @StringRes val labelRes: Int,
    @StringRes val detailRes: Int,
) {
    Muted(0, R.string.level_muted, R.string.level_muted_detail),
    Regular(1, R.string.level_regular, R.string.level_regular_detail),
    Tracking(2, R.string.level_tracking, R.string.level_tracking_detail),
    Watching(3, R.string.level_watching, R.string.level_watching_detail),
    WatchingFirstPost(4, R.string.level_watching_first, R.string.level_watching_first_detail),
    ;

    companion object {
        /** Ordered as the web dropdown presents them: most notifying first. */
        val menuOrder = listOf(Watching, Tracking, WatchingFirstPost, Regular, Muted)

        fun from(level: Int?): NodeNotificationLevel = entries.firstOrNull { it.level == level } ?: Regular
    }
}

/** Reply ordering in the reader; server-side sort on the nested endpoint. */
enum class ReplySort(val key: String, @StringRes val labelRes: Int) {
    Top("top", R.string.reply_sort_top),
    New("new", R.string.reply_sort_new),
    Old("old", R.string.reply_sort_old),
}

data class ChatChannelSummary(
    val id: Int,
    val title: String,
    val letter: String,
    val avatarUrl: String? = null,
    val lastMessage: String = "",
    val time: String = "",
    val unreadCount: Int = 0,
    val isDirectMessage: Boolean = false,
    val lastMessageId: Int? = null,
    /** Where this reader got to; the conversation marks its unread from here. */
    val lastReadMessageId: Int? = null,
    /** Raw ISO timestamp of the last message; [time] is the same thing, shown. */
    val lastActivityAt: String? = null,
    /**
     * Who else is in it, by username.
     *
     * The title is a display name, and a block is by username — the two are
     * different strings and only one of them can be matched against.
     */
    val memberUsernames: List<String> = emptyList(),
    /** A node's group chat: its slug, for the row's tile and the way back to the node. */
    val nodeSlug: String? = null,
    val nodeColorHex: String? = null,
    /**
     * A quiet node room with something new in it. It gets a grey dot and no
     * number: [unreadCount] for such a room is only the messages that @ this
     * reader, which is all it adds to the badge.
     */
    val quietNew: Boolean = false,
    /** [unreadCount] counts mentions, so the pill reads "@2" rather than "2". */
    val mentionsOnly: Boolean = false,
    /**
     * Who said the last thing, in a room of several. Blank between two people,
     * where the row's own name already answers it.
     */
    val lastSender: String = "",
    /** A node room's level, which the row's own menu changes; null elsewhere. */
    val nodeLevel: String? = null,
)

data class InboxNotification(
    val id: Int,
    val type: Int,
    val read: Boolean,
    val title: String,
    val detail: String,
    val time: String,
    val topicId: Int? = null,
    val postNumber: Int? = null,
    val slug: String? = null,
    val username: String? = null,
    val avatarUrl: String? = null,
    val chatChannelId: Int? = null,
    val chatMessageId: Int? = null,
    val badgeId: Int? = null,
    val badgeSlug: String? = null,
    val groupName: String? = null,
)

data class PrivateMessageSummary(
    val id: Int,
    val title: String,
    val excerpt: String,
    val time: String,
    val unread: Boolean,
    val counterpartName: String?,
    val avatarUrl: String?,
    val letter: String,
)

data class AppSummary(
    val id: Int,
    val slug: String,
    val name: String,
    val description: String? = null,
    val logoUrl: String? = null,
    val installs: Int? = null,
    val isWebview: Boolean = false,
)
