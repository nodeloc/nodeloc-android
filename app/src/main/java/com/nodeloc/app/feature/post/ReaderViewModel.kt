package com.nodeloc.app.feature.post

import com.nodeloc.app.core.util.sha1Hex
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.core.util.rethrowIfCancellation
import android.util.LruCache
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.R
import com.nodeloc.app.feature.compose.ComposerBlock
import com.nodeloc.app.feature.compose.toMarkdown
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.html.PostContent
import com.nodeloc.app.core.html.PostHtmlParser
import com.nodeloc.app.core.html.LinkCard
import com.nodeloc.app.core.html.PostLinks
import com.nodeloc.app.core.model.PostComment
import com.nodeloc.app.core.model.PostLottery
import com.nodeloc.app.core.model.PostPoll
import com.nodeloc.app.core.model.PostReaction
import com.nodeloc.app.core.model.ReplySort
import com.nodeloc.app.core.model.RepostCard
import com.nodeloc.app.core.model.TopicPost
import com.nodeloc.app.core.model.NodeFlair
import com.nodeloc.app.core.model.PostedVia
import com.nodeloc.app.core.model.TopicResponse
import com.nodeloc.app.core.model.NestedTopicResponse
import com.nodeloc.app.core.network.servesSnapshot
import com.nodeloc.app.core.model.TopicRedEnvelope
import com.nodeloc.app.core.model.UserProfileTarget
import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.network.ApiPollVoter
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.FeedMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReaderState(
    val topicId: Int = 0,
    /** Set when the thread on screen is the saved copy because the server was unreachable. */
    val offlineSavedAt: Long? = null,
    val title: String = "",
    /** As saved (`tags[]`), not the localised label; each opens its tag page. */
    val tags: List<String> = emptyList(),
    val categoryId: Int? = null,
    val nodeName: String = "",
    val nodeSlug: String = "",
    val nodeLogoUrl: String? = null,
    /** A private message has no node; the header names the conversation instead. */
    val isPrivateMessage: Boolean = false,
    val pmHandle: String = "",
    val pmName: String = "",
    val pmAvatarUrl: String? = null,
    val createdAt: String = "",
    /** Nobody may reply to a closed topic; staff can reopen it. */
    val closed: Boolean = false,
    val pinned: Boolean = false,
    val featured: Boolean = false,
    val content: PostContent = PostContent.Empty,
    val comments: List<PostComment> = emptyList(),
    /**
     * Whose replies to leave out.
     *
     * The server does filter these — `TopicView` drops an ignored user's posts
     * with `posts.post_number != 1` — but only on the next fetch, and this
     * screen is looked at while the block is being made. Filtered here rather
     * than at the list, because every jump and every collapse counts indices
     * into [visibleComments] and would land on the wrong reply otherwise.
     */
    val blocked: Set<String> = emptySet(),
    val firstPostId: Int? = null,
    /** 1 for an unedited post; the history sheet opens from "已编辑 N 次" above 1. */
    val firstPostVersion: Int = 1,
    /**
     * The opening post is not a ReplyRow, so its actions live in the topic
     * menu instead. Same guardian answer, different place to put it.
     */
    val firstPostCanEdit: Boolean = false,
    val firstAuthor: UserProfileTarget? = null,
    val firstAuthorTitle: String? = null,
    /** The tail on the opening post, when its author chose to show one. */
    val firstPostSource: String? = null,
    val firstAuthorFlairUrl: String? = null,
    /** The opening post's author's badge in this node (节点用户标识). */
    val firstAuthorNodeFlair: NodeFlair? = null,
    /** The verified device the opening post was sent from (发帖设备). */
    val firstPostVia: PostedVia? = null,
    val firstPostLiked: Boolean = false,
    /** Whether the opening post is already bookmarked; drives the menu label. */
    val firstPostBookmarked: Boolean = false,
    val firstPostLikeCount: Int = 0,
    /**
     * discourse-vote on the opening post. Null where voting is off, which is
     * what the action bar reads to choose between a heart and two arrows.
     */
    val firstPostVoteScore: Int? = null,
    val firstPostVoteDirection: VoteDirection = VoteDirection.None,
    val firstPostCanVoteDown: Boolean = false,
    /**
     * The faces the opening post carries, ordered by count, and how many people
     * put one there. The arrows net these into a score; this is what was
     * actually said.
     */
    val firstPostReactions: List<PostReaction> = emptyList(),
    val firstPostReactionCount: Int = 0,
    /**
     * Where discourse-vote folds a post, straight from the site. Null means
     * nothing folds — see [com.nodeloc.app.core.model.isVoteCollapsed].
     */
    val voteCollapseThreshold: Int? = null,
    /**
     * Posts the reader has chosen to see past the fold, this reading only.
     * Folding states a score, not a preference, so it is not persisted.
     */
    val expandedLowScore: Set<Int> = emptySet(),
    val polls: List<PostPoll> = emptyList(),
    val myPollVotes: Map<String, List<String>> = emptyMap(),
    /**
     * Posts whose translation the reader has touched, by post id: fetched on
     * request, or the server's with 查看原文 flipped. Wins over the server's.
     */
    val translations: Map<Int, PostTranslation> = emptyMap(),
    /** The opening post in the reader's language, as the topic arrived; see [PostComment.translatedContent]. */
    val firstPostServerTranslation: PostTranslation? = null,
    /** What the opening post was written in, when the server knows. */
    val firstPostSourceLocale: String? = null,
    /** Posts whose translation is on its way. */
    val translating: Set<Int> = emptySet(),
    val lottery: PostLottery? = null,
    /**
     * Whether the reader is in the topic's node, from the node directory's
     * `joined`; null when unknown (signed out, or the node not in it). A
     * members-only lottery only offers 加入本节点 when this is false: unknown
     * lets the reader try, and the server has the last word.
     */
    val nodeJoined: Boolean? = null,
    /**
     * The server's `permissions.reply` for this reader. False for a signed-in
     * reader outside a node that only lets members reply — and also for a
     * closed topic or a silenced account, which is why [mustJoinToReply] asks
     * for more than this.
     */
    val canReply: Boolean = true,
    val redEnvelope: TopicRedEnvelope? = null,
    /**
     * Set on a repost: the topic it quotes. The opening post of a repost holds
     * only what the reposter wrote, which is often nothing — the original's
     * title, pictures and clip are here.
     */
    val repost: RepostCard? = null,
    val totalReplyCount: Int = 0,
    val replySort: ReplySort = ReplySort.Old,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isSubmitting: Boolean = false,
    /** Attachments staged for the reply being written. */
    val replyMedia: List<ComposerBlock.Media> = emptyList(),
    val isUploadingReplyMedia: Boolean = false,
    /** How far the current video upload has got, or null when none is. */
    val replyUploadProgress: Float? = null,
    val hasMoreComments: Boolean = false,
    val loadingChildren: Set<Int> = emptySet(),
    val collapsed: Set<Int> = emptySet(),
    val error: Throwable? = null,
    /** The thread loaded but its replies did not — distinct from having none. */
    val repliesFailed: Boolean = false,
    /** The floor of the accepted answer, from the activity log; see [TopicLogFacts]. */
    val acceptedPostNumber: Int? = null,
    /** Accepted by the topic's author rather than by a moderator on their behalf. */
    val acceptedByOp: Boolean = true,
    /**
     * Whether this reader may accept or withdraw an answer here. Only a topic
     * with the site's 求助 tag takes an answer at all; the server says so in
     * `can_accept`, and until it does the tag itself is checked.
     */
    val canAccept: Boolean = false,
    val bestAnswer: BestAnswer? = null,
    /** Keyed by floor; only deleted replies the log has an entry for. */
    val deletions: Map<Int, ReplyDeletion> = emptyMap(),
    /** Source of deleted replies the reader has opened, keyed by post id. */
    val revealed: Map<Int, String> = emptyMap(),
    val related: Map<RelatedSource, List<RelatedTopic>> = emptyMap(),
    val relatedSource: RelatedSource? = null,
    val relatedBatch: Int = 0,
    /** Counts the loads of [related]: a refetch in place shows its rows anew, to be counted as seen again. */
    val relatedLoad: Int = 0,
    /** Preview cards behind the bodies' bare pasted URLs, keyed by URL; see [LinkDataApi]. */
    val linkCards: Map<String, LinkCard> = emptyMap(),
    /** Post id → URL → how often it was opened. */
    val linkClicks: Map<Int, Map<String, Long>> = emptyMap(),
) {
    /** What a post's body needs to draw its link cards and click counts. */
    fun linksFor(postId: Int?): PostLinks =
        PostLinks(cards = linkCards, clicks = postId?.let { linkClicks[it] }.orEmpty())

    /**
     * The reply the server will refuse until the reader joins the node. Only
     * when the directory says outright that they have not: unknown lets them
     * try, and the refusal is shown in the sheet.
     */
    val mustJoinToReply: Boolean
        get() = !canReply && nodeJoined == false && !closed && !isPrivateMessage

    /** Nothing arrived and the load is over — the screen must say so. */
    val failedToLoad: Boolean
        get() = error != null && !isLoading && content.isEmpty && comments.isEmpty() && title.isEmpty()

    /**
     * Rows actually drawn: a collapsed reply hides its whole subtree, and the
     * flattened list makes that a filter rather than a tree rewrite.
     */
    val visibleComments: List<PostComment>
        get() {
            val shown =
                if (blocked.isEmpty()) comments else comments.filterNot { it.author in blocked }
            if (collapsed.isEmpty()) return shown
            val result = ArrayList<PostComment>(shown.size)
            var hideBelowDepth: Int? = null
            for (comment in shown) {
                val hidden = hideBelowDepth
                if (hidden != null) {
                    if (comment.nestingDepth > hidden) continue
                    hideBelowDepth = null
                }
                result += comment
                if (comment.postNumber in collapsed) hideBelowDepth = comment.nestingDepth
            }
            return result
        }
}

/**
 * The reader: topic body, the server's nested reply tree, plugin payloads, and
 * every write action available from the page.
 *
 * The tree is flattened once into rows carrying their own rail geometry, so the
 * screen renders as a flat LazyColumn. Nesting composables per level would put
 * the whole thread in one measure pass — the shape that froze the iOS build.
 */
class ReaderViewModel : ViewModel() {
    private val services = ServiceLocator.get
    private val client = services.client
    private val site = services.siteRepository
    private val snapshots = services.snapshots

    private val _state = MutableStateFlow(ReaderState())
    val state: StateFlow<ReaderState> = _state.asStateFlow()

    init {
        // Blocking from a reply's own menu should take the reply with it, and
        // the only thing that changes at that moment is this set.
        viewModelScope.launch {
            services.blockedUsers.usernames.collect { names ->
                if (names != _state.value.blocked) _state.value = _state.value.copy(blocked = names)
            }
        }
        // The saved copy gives way to the live thread as soon as the network
        // is back; reload() keeps it on screen until the new one lands.
        viewModelScope.launch {
            services.network.online.collect { online ->
                if (online && _state.value.offlineSavedAt != null && !loadInFlight) reload()
            }
        }
    }

    private var loadedId: Int? = null
    private var nestedRoots: List<TopicPost> = emptyList()
    private var nestedPage = 0

    /**
     * Only the first page carries these, and only when there are any — so they
     * are kept rather than re-read, or loading page two would un-pin everything
     * the reader is looking at.
     */
    private var pinnedPostIds: Set<Int> = emptySet()

    /** Next children page per parent post number. */
    private val childPages = mutableMapOf<Int, Int>()

    private val tracker = ReadTracker(client)

    /** Serialises whole-thread loads so a sort change cannot race a refetch. */
    private var loadJob: Job? = null

    /**
     * True while a whole-thread load is running, initial or refetch.
     *
     * Distinct from `isLoading`, which drives the skeleton and is deliberately
     * left alone during a refetch so the thread stays on screen. Pagination
     * still has to stand off, or a load-more races the reset and one of the two
     * pages is lost.
     */
    private var loadInFlight = false

    fun bind(topicId: Int) {
        if (loadedId == topicId) return
        load(topicId)
    }

    fun load(topicId: Int) {
        loadJob?.cancel()
        extrasJob?.cancel()
        loadJob = viewModelScope.launch {
            // A different topic: nothing of the old one should survive.
            _state.value = ReaderState(topicId = topicId, isLoading = true, replySort = _state.value.replySort)
            fetch(topicId)
        }
    }

    /**
     * Refetches the thread in place.
     *
     * Suspends, and leaves what is on screen alone while it runs. Posting a
     * reply used to call [load], which rebuilt the state as empty-and-loading:
     * the reader flashed back to a skeleton, and the caller's "scroll to the
     * reply I just wrote" looked for it in a list that had just been cleared,
     * so it never once worked.
     */
    private suspend fun reload(): Boolean {
        val topicId = _state.value.topicId.takeIf { it != 0 } ?: return false
        // Through the same job as every other whole-thread load. Running
        // outside it meant a sort change could not cancel a refetch, and the
        // refetch would then land on top of the new sort and revert it.
        loadJob?.cancelAndJoin()
        _state.value = _state.value.copy(error = null)
        val job = viewModelScope.launch { fetch(topicId) }
        loadJob = job
        job.join()
        return _state.value.error == null
    }

    private suspend fun fetch(topicId: Int) {
        loadInFlight = true
        try {
            try {
                // The topic's first page as last opened, when the network has
                // nothing to say: read-only, with a line saying so. Only the
                // network failing earns the fallback — a 404 or 403 means the
                // topic is gone or no longer ours, and a copy would contradict it.
                var savedAt: Long? = null
                val topic = try {
                    client.topic(topicId).also { fresh ->
                        snapshots.store(topicSnapshotKey(topicId), TopicResponse.serializer(), fresh)
                        snapshots.prune(TOPIC_SNAPSHOT_PREFIX, keep = TOPIC_SNAPSHOTS_KEPT)
                    }
                } catch (error: Throwable) {
                    error.rethrowIfCancellation()
                    if (!error.servesSnapshot()) throw error
                    val snapshot = snapshots.load(topicSnapshotKey(topicId), TopicResponse.serializer()) ?: throw error
                    site.warmFromSnapshot()
                    savedAt = snapshot.savedAt
                    snapshot.value
                }
                _state.value = _state.value.copy(offlineSavedAt = savedAt)
                val posts = topic.postStream.posts
                streamPosts = posts
                envelopeClaims = topic.redEnvelope?.claims.orEmpty()
                contentRestricted = !topic.canReadTopic
                val first = posts.firstOrNull()
                parseContents(posts)
                site.siteResponse()
                val category = site.category(topic.categoryId)
                val isPm = topic.archetype == "private_message"
                // Who the conversation is *with*: the one other person, or the
                // group it was addressed to. The subject line is the name only
                // when neither of those exists.
                val others = topic.details?.allowedUsers.orEmpty()
                    .filterNot { it.username.equals(services.session.username, ignoreCase = true) }
                val group = topic.details?.allowedGroups.orEmpty().firstOrNull()?.name
                val counterpart = others.singleOrNull()

                _state.value = _state.value.copy(
                    // As written: the translated title travels with the opening
                    // post's translation, so 查看原文 can bring both back together.
                    title = topic.title,
                    categoryId = topic.categoryId,
                    nodeName = category?.name.orEmpty(),
                    nodeSlug = category?.slug.orEmpty(),
                    // A join made from this thread stands: the directory it
                    // would otherwise be read from again is refreshed later.
                    nodeJoined = if (_state.value.nodeJoined == true && _state.value.categoryId == topic.categoryId) true
                    else category?.isJoined?.takeIf { services.session.isSignedIn.value },
                    nodeLogoUrl = DiscourseConfig.absoluteUrl(category?.uploadedLogo?.url),
                    isPrivateMessage = isPm,
                    pmHandle = when {
                        counterpart != null -> "u/${counterpart.username}"
                        group != null -> "@$group"
                        else -> ""
                    },
                    pmName = counterpart?.name?.takeIf { it.isNotBlank() }
                        ?: counterpart?.username
                        ?: topic.title,
                    pmAvatarUrl = DiscourseConfig.avatarUrl(counterpart?.avatarTemplate, 80),
                    createdAt = DiscourseFormat.relative(first?.createdAt ?: topic.createdAt),
                    closed = topic.closed,
                    canReply = topic.canReply ?: true,
                    pinned = topic.pinned,
                    featured = topic.featured,
                    content = first?.let { contentFor(it) } ?: PostContent.Empty,
                    firstPostServerTranslation = first?.let { post ->
                        serverTranslation(post, title = topic.fancyTitle.takeIf { topic.fancyTitleLocalized == true })
                    },
                    firstPostSourceLocale = first?.sourceLocale,
                    firstPostId = first?.id,
                    firstPostVersion = first?.version ?: 1,
                    firstPostCanEdit = first?.canEdit == true,
                    firstAuthor = first?.let {
                        UserProfileTarget(it.username, it.name, DiscourseConfig.avatarUrl(it.avatarTemplate))
                    },
                    firstAuthorTitle = first?.userTitle,
                    firstPostSource = first?.mobileSource,
                    firstAuthorFlairUrl = flairImageUrl(first?.flairUrl),
                    firstAuthorNodeFlair = first?.nodeFlair,
                    firstPostVia = first?.postedVia,
                    firstPostLiked = first?.likedByMe == true,
                    firstPostBookmarked = first?.bookmarked == true,
                    firstPostLikeCount = first?.likeCount ?: 0,
                    firstPostVoteScore = first?.voteScore,
                    firstPostVoteDirection = VoteDirection.from(first?.voteDirection),
                    firstPostCanVoteDown = first?.canVoteDown == true,
                    firstPostReactions = first?.reactions.orEmpty(),
                    firstPostReactionCount = first?.reactionUsersCount ?: 0,
                    voteCollapseThreshold = site.voteCollapseThreshold,
                    polls = first?.polls.orEmpty(),
                    myPollVotes = first?.pollsVotes.orEmpty(),
                    lottery = first?.lottery,
                    redEnvelope = topic.redEnvelope,
                    repost = topic.repost?.let(FeedMapper::repost),
                    canAccept = topic.canAccept ?: topic.tagNames.any { it.equals(HELP_TAG, ignoreCase = true) },
                    tags = topic.tagNames,
                    totalReplyCount = ((topic.postsCount ?: 1) - 1).coerceAtLeast(0),
                )
                loadedId = topicId
                tracker.begin(topicId)
                // A conversation is read by opening it, the way a messenger
                // works — the reader is not going to scroll a two-line reply
                // into view to earn it. The inbox row flips locally too, since
                // arriving from a notification never told it anything.
                if (isPm) markConversationRead(topic)
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _state.value = _state.value.copy(error = error, isLoading = false)
                // Nothing to hang replies off, and a heartbeat for a topic that
                // did not load is a request per tick to a 404.
                return
            }
            loadNested(reset = true)
            _state.value = _state.value.copy(isLoading = false)
            startHeartbeat()
            loadExtras(topicId)
        } finally {
            loadInFlight = false
        }
    }

    // ------------------------------------------------------------ replies

    /**
     * The topic's own post stream, kept as the fallback for replies.
     *
     * The threaded view lives behind nodeloc's `n/{slug}/…` route, which is
     * scoped to a node — a private message has none, so that call comes back
     * empty and the conversation looks like it has no replies at all. The
     * stream is flat rather than threaded, which for a two-person message is
     * what it is anyway.
     */
    private var streamPosts: List<TopicPost> = emptyList()

    /**
     * What each post drew from the topic's red envelope, by post id. The
     * replies are built from the threaded listing, whose posts carry no
     * claim, so the line under a reply is looked up here.
     */
    private var envelopeClaims: Map<Int, Int> = emptyMap()

    /**
     * discourse-read-permission has locked this topic above the reader's trust
     * level. The topic call still answers — with a notice in place of the
     * posts — but `n/{slug}/{id}`, `t/{id}/posts` and the rest all answer 403.
     */
    private var contentRestricted = false

    private suspend fun loadNested(reset: Boolean) {
        val topicId = _state.value.topicId.takeIf { it != 0 } ?: return
        // Nothing to ask for: the threaded tree is one of the endpoints the
        // plugin refuses, and its refusal is a 403 the whole app used to read
        // as a dead session. What the server *does* serve is the notice, and
        // that arrived with the topic.
        if (contentRestricted) {
            if (reset) fallBackToStream()
            return
        }
        if (reset) {
            childPages.clear()
        } else {
            _state.value = _state.value.copy(isLoadingMore = true)
        }
        // Held until the response lands: advancing first meant one failed
        // load-more skipped that page of replies permanently.
        val page = if (reset) 0 else nestedPage + 1
        try {
            val sort = _state.value.replySort.key
            // The first page of replies is kept with the topic (per sort, since
            // that is a different tree), and replayed when the topic itself came
            // from disk — the network that failed it will fail this too.
            val repliesKey = "${topicSnapshotKey(topicId)}-replies-$sort"
            val saved = if (reset && _state.value.offlineSavedAt != null) {
                snapshots.load(repliesKey, NestedTopicResponse.serializer())?.value
            } else {
                null
            }
            val response = saved ?: client.nestedTopic(topicId, sort = sort, page = page).also { fresh ->
                if (reset) snapshots.store(repliesKey, NestedTopicResponse.serializer(), fresh)
            }
            val roots = response.roots.orEmpty()
            if (reset && roots.isEmpty() && streamPosts.size > 1) {
                fallBackToStream()
                return
            }
            nestedPage = page
            reportedLoadMoreFailure = false
            _state.value = _state.value.copy(repliesFailed = false)
            // A fresh fetch carries the server's own view of every like, so the
            // local overrides have done their job and would now fight it.
            if (reset) {
                likeOverrides.clear()
                voteOverrides.clear()
                pollVoteOverrides.clear()
                pollOverrides.clear()
                exhaustedChildren.clear()
            }
            if (reset) pinnedPostIds = response.pinnedPostIds.toSet()
            nestedRoots = if (reset) roots else nestedRoots + roots
            parseContents(flatten(nestedRoots))
            _state.value = _state.value.copy(
                comments = buildComments(nestedRoots),
                hasMoreComments = response.hasMoreRoots?.value == true,
                isLoadingMore = false,
            )
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            if (reset) {
                nestedRoots = emptyList()
                if (streamPosts.size > 1) {
                    fallBackToStream()
                    return
                }
                // The thread loaded and its replies did not: without this the
                // action bar says "N comments" over an empty space, and there
                // is nothing to retry from.
                _state.value = _state.value.copy(
                    comments = emptyList(),
                    isLoadingMore = false,
                    repliesFailed = true,
                )
            } else {
                // hasMoreComments stays true so scrolling back down retries —
                // but the sentinel re-fires on every bounce off the bottom, and
                // offline that would be a toast per bounce. Said once, until
                // something succeeds.
                _state.value = _state.value.copy(isLoadingMore = false)
                if (!reportedLoadMoreFailure) {
                    reportedLoadMoreFailure = true
                    ToastCenter.showError(error)
                }
            }
        }
    }

    private suspend fun markConversationRead(topic: TopicResponse) {
        services.messageCenter.markConversationRead(topic.id)
        val highest = topic.highestPostNumber ?: topic.postStream.posts.lastOrNull()?.postNumber ?: return
        runCatchingCancellable {
            client.sendTopicTimings(topic.id, READ_MS, (1..highest).associateWith { READ_MS })
        }
    }

    /** Flat replies from the post stream, for a topic the threaded route cannot serve. */
    private suspend fun fallBackToStream() {
        val replies = streamPosts.drop(1)
        // This is a reset like any other: it replaces the whole reply list, so
        // the per-load bookkeeping goes with it. Leaving `repliesFailed` set
        // put the failure banner above a populated list, and every row below it
        // was then off by one for read timing and every scroll-to-post.
        likeOverrides.clear()
        voteOverrides.clear()
        pollVoteOverrides.clear()
        pollOverrides.clear()
        exhaustedChildren.clear()
        _state.value = _state.value.copy(repliesFailed = false)
        nestedRoots = replies
        parseContents(replies)
        _state.value = _state.value.copy(
            comments = buildComments(replies),
            hasMoreComments = false,
            isLoadingMore = false,
        )
    }

    /** The replies alone, for when the thread loaded and they did not. */
    fun retryReplies() {
        if (_state.value.topicId == 0) return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _state.value = _state.value.copy(
                repliesFailed = false,
                hasMoreComments = false,
                isLoading = true,
                error = null,
            )
            loadNested(reset = true)
            _state.value = _state.value.copy(isLoading = false)
        }
    }

    fun loadMoreComments() {
        val current = _state.value
        // isLoading too: a sort change empties the list, which puts the
        // end-of-list sentinel on screen and fired a load-more straight into
        // the reset that was still running — whichever answered second won,
        // and a page of replies vanished.
        if (!current.hasMoreComments || current.isLoadingMore || loadInFlight) return
        viewModelScope.launch { loadNested(reset = false) }
    }

    /** Fetches the next page of direct replies under one post, splicing them in. */
    fun loadMoreChildren(parentPostNumber: Int) {
        val topicId = _state.value.topicId
        if (parentPostNumber in _state.value.loadingChildren) return
        viewModelScope.launch {
            _state.value = _state.value.copy(loadingChildren = _state.value.loadingChildren + parentPostNumber)
            val page = childPages[parentPostNumber] ?: 0
            runCatchingCancellable {
                client.nestedChildren(topicId, parentPostNumber, sort = _state.value.replySort.key, page = page)
            }.onSuccess { response ->
                childPages[parentPostNumber] = page + 1
                val fetched = response.children.orEmpty()
                if (fetched.isNotEmpty()) {
                    nestedRoots = appendChildren(nestedRoots, parentPostNumber, fetched)
                    parseContents(flatten(fetched))
                    _state.value = _state.value.copy(comments = buildComments(nestedRoots))
                } else {
                    // The count said there were more and the page came back
                    // empty. Left alone, the row stays and every further tap
                    // fetches another empty page.
                    exhaustedChildren += parentPostNumber
                    _state.value = _state.value.copy(comments = buildComments(nestedRoots))
                }
            }.onFailure {
                // A tap that does nothing at all is the one thing this must
                // not be.
                ToastCenter.showError(it)
            }
            _state.value = _state.value.copy(loadingChildren = _state.value.loadingChildren - parentPostNumber)
        }
    }

    fun applySort(sort: ReplySort) {
        if (sort == _state.value.replySort) return
        _state.value = _state.value.copy(
            replySort = sort,
            comments = emptyList(),
            // Cleared with the list it describes, or the sentinel that appears
            // in the empty list asks for the next page of the old sort.
            hasMoreComments = false,
            isLoading = true,
        )
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            loadNested(reset = true)
            _state.value = _state.value.copy(isLoading = false)
        }
    }

    /** Collapsing hides the reply's entire subtree; page-local state. */
    fun toggleCollapsed(postNumber: Int) {
        val collapsed = _state.value.collapsed
        _state.value = _state.value.copy(
            collapsed = if (postNumber in collapsed) collapsed - postNumber else collapsed + postNumber,
        )
    }

    // ------------------------------------------------ answer, deletions, related

    private val extras = ReaderExtrasApi(client.api)
    private var extrasJob: Job? = null

    /**
     * Everything the page shows around the thread rather than in it. Each part
     * is optional decoration, so a failure leaves that part out instead of
     * saying anything: the reader asked for the topic, not for these.
     */
    private fun loadExtras(topicId: Int) {
        extrasJob?.cancel()
        extrasJob = viewModelScope.launch {
            if (_state.value.isPrivateMessage) return@launch
            val related = async { relatedTopics(topicId) }
            runCatchingCancellable { extras.topicLogFacts(topicId) }.onSuccess { facts ->
                val opAuthor = _state.value.firstAuthor?.username
                _state.value = _state.value.copy(
                    acceptedPostNumber = facts.acceptedPostNumber,
                    acceptedByOp = facts.acceptedBy == null || facts.acceptedBy.equals(opAuthor, ignoreCase = true),
                    deletions = facts.deletions,
                )
                resolveBestAnswer(topicId, facts.acceptedPostNumber)
            }
            val lists = related.await()
            val current = _state.value.relatedSource
            // Each column is a list of its own in the server's figures, and
            // this is a fresh load of both.
            RelatedSource.entries.forEach { services.feedEvents.reloaded(it.list, topicId.toString()) }
            _state.value = _state.value.copy(
                related = lists,
                relatedSource = current?.takeIf { it in lists } ?: lists.keys.firstOrNull(),
                relatedBatch = 0,
                relatedLoad = _state.value.relatedLoad + 1,
            )
        }
    }

    private suspend fun resolveBestAnswer(topicId: Int, postNumber: Int?) {
        if (postNumber == null) {
            _state.value = _state.value.copy(bestAnswer = null)
            return
        }
        val loaded = flatten(nestedRoots).firstOrNull { it.postNumber == postNumber }
        val answer = if (loaded != null) {
            BestAnswer(
                postId = loaded.id,
                postNumber = postNumber,
                author = loaded.username,
                avatarUrl = DiscourseConfig.avatarUrl(loaded.avatarTemplate, 80),
                time = DiscourseFormat.relative(loaded.createdAt),
                content = contentFor(loaded),
                votes = loaded.voteScore,
            )
        } else {
            // A reply on a later page, or deep in a fold: one floor on its own.
            runCatchingCancellable { extras.floor(topicId, postNumber) }.getOrNull()
                ?.takeIf { !it.deleted && !it.hidden }
                ?.let { post ->
                    BestAnswer(
                        postId = post.id,
                        postNumber = postNumber,
                        author = post.author,
                        avatarUrl = DiscourseConfig.avatarUrl(post.authorAvatar, 80),
                        time = DiscourseFormat.relative(post.createdAt),
                        content = withContext(Dispatchers.Default) { PostHtmlParser.parseSync(post.html) },
                        votes = (post.upvotes - post.downvotes).takeIf { _state.value.firstPostVoteScore != null },
                    )
                }
        }
        if (_state.value.acceptedPostNumber == postNumber) _state.value = _state.value.copy(bestAnswer = answer)
    }

    /**
     * Accepts or withdraws [comment] as the answer. Optimistic like every other
     * toggle here; the server decides who may (the topic's author and the node's
     * moderators) and whether the topic takes answers at all, and its refusal
     * says which.
     */
    fun setAccepted(comment: PostComment, accept: Boolean) {
        val before = _state.value
        val topicId = before.topicId
        _state.value = before.copy(
            acceptedPostNumber = if (accept) comment.postNumber else null,
            acceptedByOp = before.firstAuthor?.username?.equals(services.session.username, ignoreCase = true) != false,
            bestAnswer = if (accept) {
                BestAnswer(comment.id, comment.postNumber, comment.author, comment.avatarUrl, comment.time, comment.content, comment.voteScore)
            } else {
                null
            },
        )
        viewModelScope.launch {
            runCatchingCancellable { extras.setAccepted(comment.id, accept) }.onFailure { error ->
                if (_state.value.topicId == topicId) {
                    _state.value = _state.value.copy(
                        acceptedPostNumber = before.acceptedPostNumber,
                        acceptedByOp = before.acceptedByOp,
                        bestAnswer = before.bestAnswer,
                    )
                }
                ToastCenter.showError(error)
            }
        }
    }

    /**
     * "撤销采纳" on the answer card. The accepted reply may be on a page not
     * loaded yet, so this works from the card's own post id rather than
     * needing the row.
     */
    fun withdrawAccepted() {
        val before = _state.value
        val answer = before.bestAnswer ?: return
        val topicId = before.topicId
        _state.value = before.copy(acceptedPostNumber = null, bestAnswer = null)
        viewModelScope.launch {
            runCatchingCancellable { extras.setAccepted(answer.postId, false) }.onFailure { error ->
                if (_state.value.topicId == topicId) {
                    _state.value = _state.value.copy(
                        acceptedPostNumber = before.acceptedPostNumber,
                        acceptedByOp = before.acceptedByOp,
                        bestAnswer = before.bestAnswer,
                    )
                }
                ToastCenter.showError(error)
            }
        }
    }

    /** Opens or closes a deleted reply's source for the people allowed to see it. */
    fun toggleOriginal(postId: Int) {
        val revealed = _state.value.revealed
        if (postId in revealed) {
            _state.value = _state.value.copy(revealed = revealed - postId)
            return
        }
        viewModelScope.launch {
            runCatchingCancellable { extras.raw(postId) }
                .onSuccess { raw -> _state.value = _state.value.copy(revealed = _state.value.revealed + (postId to raw)) }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    private val linkData = LinkDataApi(client.api)

    /** Asked once per topic each; a post or URL already asked about is not asked again. */
    private val linkStatsAsked = mutableSetOf<Int>()
    private val linkPreviewsAsked = mutableSetOf<String>()
    private var linkDataTopic = 0

    /**
     * Fetches the link cards and click counts for whatever bodies are loaded
     * and have not been asked about yet. Called as pages land. Decoration: a
     * failure leaves the plain link, which is what the HTML already says.
     */
    fun ensureLinkData() {
        val state = _state.value
        val topicId = state.topicId.takeIf { it != 0 } ?: return
        if (linkDataTopic != topicId) {
            linkDataTopic = topicId
            linkStatsAsked.clear()
            linkPreviewsAsked.clear()
        }
        val bodies = buildList {
            state.firstPostId?.let { add(it to state.content) }
            state.comments.forEach { if (!it.isLoadMore && !it.deleted && it.id > 0) add(it.id to it.content) }
        }
        val posts = bodies.filter { (id, content) -> id !in linkStatsAsked && content.hasOutboundLinks() }.map { it.first }
        val urls = bodies.flatMap { it.second.oneboxUrls() }.distinct().filter { it !in linkPreviewsAsked }
        if (posts.isEmpty() && urls.isEmpty()) return
        linkStatsAsked += posts
        linkPreviewsAsked += urls
        viewModelScope.launch {
            posts.chunked(LinkDataApi.MAX_STATS_POSTS).forEach { chunk ->
                runCatchingCancellable { linkData.stats(topicId, chunk) }.onSuccess { clicks ->
                    if (_state.value.topicId == topicId) _state.value = _state.value.copy(linkClicks = _state.value.linkClicks + clicks)
                }
            }
            urls.chunked(LinkDataApi.MAX_PREVIEWS).forEach { chunk ->
                runCatchingCancellable { linkData.previews(chunk) }.onSuccess { cards ->
                    if (_state.value.topicId == topicId) _state.value = _state.value.copy(linkCards = _state.value.linkCards + cards)
                }
            }
        }
    }

    /**
     * Counts an opened link the way the web does: sent alongside the opening,
     * never waited on. The count shown takes the server's answer, which already
     * leaves out a repeat by the same reader. A failure costs one uncounted
     * click and says nothing — the link itself opened.
     */
    fun recordLinkClick(postId: Int?, url: String) {
        val topicId = _state.value.topicId
        // A relative href is a place on this site, which the server does not
        // count; anything else it checks against the post's own links.
        if (postId == null || !url.startsWith("http")) return
        viewModelScope.launch {
            runCatchingCancellable { linkData.click(postId, url) }.onSuccess { result ->
                val clicks = result.clicks ?: return@onSuccess
                val current = _state.value
                if (current.topicId != topicId) return@onSuccess
                val forPost = current.linkClicks[postId].orEmpty() + (url to clicks)
                _state.value = current.copy(linkClicks = current.linkClicks + (postId to forPost))
            }
        }
    }

    fun selectRelated(source: RelatedSource) {
        if (source == _state.value.relatedSource) return
        _state.value = _state.value.copy(relatedSource = source, relatedBatch = 0)
    }

    fun nextRelatedBatch() {
        val state = _state.value
        val size = state.related[state.relatedSource].orEmpty().size
        val batches = (size + RELATED_BATCH - 1) / RELATED_BATCH
        if (batches > 1) _state.value = state.copy(relatedBatch = (state.relatedBatch + 1) % batches)
    }

    /**
     * There is no related-topics endpoint — the web renders that column into
     * the page — so the two sources a client can ask for stand in: the node's
     * own list and the site's hot list. Ten each, two batches, as on the web.
     */
    private suspend fun relatedTopics(topicId: Int): Map<RelatedSource, List<RelatedTopic>> = coroutineScope {
        val slug = _state.value.nodeSlug
        val node = async {
            if (slug.isBlank()) emptyList()
            else runCatchingCancellable { extras.nodeTopics(slug, RELATED_FETCH) }.getOrDefault(emptyList())
        }
        val hot = async { runCatchingCancellable { extras.hotTopics(RELATED_FETCH) }.getOrDefault(emptyList()) }
        fun shape(list: List<com.nodeloc.app.core.network.ApiTopicSummary>) = list
            .filter { it.id != topicId && !it.adult }
            .take(RELATED_BATCH * 2)
            .map { topic ->
                val topicSlug = topic.nodeSlug.orEmpty()
                RelatedTopic(
                    id = topic.id,
                    title = topic.title,
                    nodeSlug = topicSlug,
                    nodeName = topic.nodeName.orEmpty(),
                    logoUrl = DiscourseConfig.absoluteUrl(site.categoryBySlug(topicSlug)?.uploadedLogo?.url),
                    author = topic.author.orEmpty(),
                    time = DiscourseFormat.relative(topic.createdAt),
                    votes = topic.voteScore ?: 0,
                    replies = topic.replyCount ?: 0,
                    read = topic.lastReadPostNumber != null,
                    imageUrl = DiscourseConfig.absoluteUrl(topic.imageUrl),
                )
            }
        buildMap {
            shape(node.await()).takeIf { it.isNotEmpty() }?.let { put(RelatedSource.Node, it) }
            shape(hot.await()).takeIf { it.isNotEmpty() }?.let { put(RelatedSource.Hot, it) }
        }
    }

    /** Dedupes by id so a page overlapping the inlined preview doesn't double up. */
    private fun appendChildren(
        posts: List<TopicPost>,
        parentNumber: Int,
        newKids: List<TopicPost>,
    ): List<TopicPost> = posts.map { post ->
        when {
            post.postNumber == parentNumber -> {
                val existing = post.children.orEmpty().mapTo(mutableSetOf()) { it.id }
                post.copy(children = post.children.orEmpty() + newKids.filterNot { it.id in existing })
            }
            !post.children.isNullOrEmpty() ->
                post.copy(children = appendChildren(post.children, parentNumber, newKids))
            else -> post
        }
    }

    /**
     * DFS-flattens the server tree into rows using each post's own `children`
     * (already server-sorted) rather than re-inferring nesting from
     * `reply_to_post_number`.
     */
    /**
     * Likes the reader has cast, kept apart from the server's copy.
     *
     * `comments` is derived from `nestedRoots`, so anything written straight
     * into it — an optimistic like — disappeared the next time the list was
     * rebuilt, which loading more replies does. Consulted during the rebuild
     * instead, so the flip survives and a later rollback still lands on the
     * right row.
     */
    private val likeOverrides = mutableMapOf<Int, Boolean>()

    // Same shape as likeOverrides, plus the id the DELETE needs: creating a
    // bookmark is what hands that back, so a post bookmarked in this session
    // can be un-bookmarked without refetching the topic.
    private val bookmarkOverrides = mutableMapOf<Int, Boolean>()
    private val bookmarkIds = mutableMapOf<Int, Int>()

    /** So a repeatedly-failing tail says so once rather than on every bounce. */
    private var reportedLoadMoreFailure = false

    /**
     * Votes cast on a reply's poll, kept beside the server's copy for the same
     * reason [likeOverrides] is: `comments` is rebuilt from `nestedRoots`, so
     * anything written straight into it is lost on the next rebuild.
     */
    private val pollVoteOverrides = mutableMapOf<Pair<Int, String>, List<String>>()

    /**
     * The server's recount after voting on a reply's poll.
     *
     * `replacePoll` only rewrites the first post's polls, so without this the
     * checkmark moved but the bars and the voter count stayed where they were
     * until a full reload.
     */
    private val pollOverrides = mutableMapOf<Pair<Int, String>, PostPoll>()

    private fun recordReplyPoll(postId: Int, pollName: String, poll: PostPoll) {
        pollOverrides[postId to pollName] = poll
        _state.value = _state.value.copy(comments = buildComments(nestedRoots))
    }

    /** One place both the optimistic write and its rollback go through. */
    private fun applyVote(postId: Int, pollName: String, options: List<String>?, isReply: Boolean) {
        if (isReply) {
            if (options == null) pollVoteOverrides.remove(postId to pollName)
            else pollVoteOverrides[postId to pollName] = options
            _state.value = _state.value.copy(comments = buildComments(nestedRoots))
        } else {
            _state.value = _state.value.copy(
                myPollVotes = _state.value.myPollVotes + (pollName to options.orEmpty()),
            )
        }
    }

    /** Parents whose "more replies" the server has already run out of. */
    private val exhaustedChildren = mutableSetOf<Int>()

    private fun likeDelta(post: TopicPost): Int {
        val override = likeOverrides[post.id] ?: return 0
        if (override == post.likedByMe) return 0
        return if (override) 1 else -1
    }

    /**
     * The ballot this reader has cast on a post since the thread was loaded.
     *
     * The score arrives whole from the server now — a vote is a reaction, and
     * which faces count against a post is a setting no client is sent — so
     * there is nothing here to derive it from. What is kept instead is the
     * *answer*: score and direction together, either the optimistic pair or the
     * server's own once it replies.
     */
    private val voteOverrides = mutableMapOf<Int, Ballot>()

    private data class Ballot(val score: Int, val direction: VoteDirection)

    private fun buildComments(roots: List<TopicPost>): List<PostComment> {
        val result = mutableListOf<PostComment>()

        fun append(post: TopicPost, parent: TopicPost?, depth: Int, groupId: Int) {
            val kids = post.children.orEmpty()
            result += PostComment(
                id = post.id,
                author = post.username,
                version = post.version ?: 1,
                authorName = post.name,
                time = DiscourseFormat.relative(post.createdAt),
                source = post.mobileSource,
                content = contentFor(post),
                translatedContent = translatedContentFor(post),
                sourceLocale = post.sourceLocale,
                sourceName = post.sourceName,
                // Only on the post that claimed it; see RedEnvelopeClaim.
                redEnvelopeClaim = post.redEnvelopeClaim?.takeIf { it.postId == post.id }
                    ?: envelopeClaims[post.id]?.let { com.nodeloc.app.core.model.RedEnvelopeClaim(postId = post.id, pointsReceived = it) },
                votes = post.likeCount + likeDelta(post),
                postNumber = post.postNumber ?: 0,
                pinned = post.id in pinnedPostIds,
                canEdit = post.canEdit,
                canDelete = post.canDelete,
                canRecover = post.canRecover,
                deleted = post.deletedAt != null,
                locked = post.locked,
                replyToPostNumber = post.replyToPostNumber,
                parentAuthor = parent?.takeIf { it.postNumber != 1 }?.username,
                parentText = parent?.takeIf { it.postNumber != 1 }
                    ?.let { contentFor(it).excerpt(120) }?.takeIf { it.isNotEmpty() },
                avatarUrl = DiscourseConfig.avatarUrl(post.avatarTemplate, 80),
                // 8 levels of indent is where the rails stop biting into the
                // text column on a phone.
                nestingDepth = minOf(depth, 8),

                hasChildren = kids.isNotEmpty(),
                groupId = groupId,
                authorTitle = post.userTitle,
                flairUrl = flairImageUrl(post.flairUrl),
                flairName = post.flairName,
                flairBgColor = post.flairBgColor,
                flairColor = post.flairColor,
                nodeFlair = post.nodeFlair,
                postedVia = post.postedVia,
                polls = post.polls.orEmpty().map { poll ->
                    pollOverrides[post.id to poll.pollName] ?: poll
                },
                myPollVotes = post.pollsVotes.orEmpty() +
                    pollVoteOverrides.filterKeys { it.first == post.id }.mapKeys { it.key.second },
                isLiked = likeOverrides[post.id] ?: post.likedByMe,
                isBookmarked = bookmarkOverrides[post.id] ?: (post.bookmarked == true),
                voteScore = post.voteScore?.let { voteOverrides[post.id]?.score ?: it },
                voteDirection = voteOverrides[post.id]?.direction
                    ?: VoteDirection.from(post.voteDirection),
                canVoteDown = post.canVoteDown,
                reactions = post.reactions.orEmpty(),
                reactionCount = post.reactionUsersCount ?: 0,
            )

            kids.forEach { kid -> append(kid, post, depth + 1, groupId) }

            // Actionable only while direct replies remain unloaded; the count
            // shown is the whole subtree, matching the web's "N 条回复".
            val directRemaining = (post.directReplyCount ?: 0) - kids.size
            val subtreeRemaining = (post.totalDescendantCount ?: post.directReplyCount ?: 0) - subtreeCount(kids)
            val parentNumber = post.postNumber
            if (directRemaining > 0 && subtreeRemaining > 0 &&
                parentNumber != null && parentNumber !in exhaustedChildren
            ) {
                result += PostComment(
                    id = -post.id,
                    author = "",
                    time = "",
                    content = PostContent.Empty,
                    votes = 0,
                    nestingDepth = minOf(depth + 1, 8),
                    groupId = groupId,
                    isLoadMore = true,
                    loadMoreParent = parentNumber,
                    loadMoreRemaining = subtreeRemaining,
                )
            }
        }

        roots.forEach { root -> append(root, null, 0, root.postNumber ?: root.id) }
        return result
    }

    private fun subtreeCount(posts: List<TopicPost>): Int =
        posts.sumOf { 1 + subtreeCount(it.children.orEmpty()) }

    private fun flatten(posts: List<TopicPost>): List<TopicPost> =
        posts.flatMap { listOf(it) + flatten(it.children.orEmpty()) }

    // ---------------------------------------------------------- parsing

    private fun cacheKey(post: TopicPost) = "${post.id}-${post.version ?: 0}"

    private fun contentFor(post: TopicPost): PostContent =
        ParsedContentCache.get(cacheKey(post)) ?: PostHtmlParser.parseSync(post.cooked)
            .also { ParsedContentCache.put(cacheKey(post), it) }

    /** Keyed by language too: switching it must not hand back the last one's text. */
    private fun translatedKey(post: TopicPost) =
        "${cacheKey(post)}-tr-${com.nodeloc.app.core.util.AppLocale.readingLanguage()}"

    private fun translatedContentFor(post: TopicPost): PostContent? {
        val html = post.translatedCooked ?: return null
        return ParsedContentCache.get(translatedKey(post)) ?: PostHtmlParser.parseSync(html)
            .also { ParsedContentCache.put(translatedKey(post), it) }
    }

    private fun serverTranslation(post: TopicPost, title: String? = null): PostTranslation? {
        val content = translatedContentFor(post) ?: return null
        return PostTranslation(
            sourceName = post.sourceName ?: post.sourceLocale.orEmpty(),
            content = content,
            title = title?.takeIf { it.isNotBlank() },
        )
    }

    /**
     * Parses every body in one concurrent pass so the row builder stays
     * synchronous. Default dispatcher: this is CPU work, not I/O.
     */
    private suspend fun parseContents(posts: List<TopicPost>) {
        val pending = posts.filter { ParsedContentCache.get(cacheKey(it)) == null }
        if (pending.isEmpty()) return
        withContext(Dispatchers.Default) {
            pending.flatMap { post ->
                listOfNotNull(
                    async { cacheKey(post) to PostHtmlParser.parseSync(post.cooked) },
                    post.translatedCooked?.let { html -> async { translatedKey(post) to PostHtmlParser.parseSync(html) } },
                )
            }.awaitAll()
        }.forEach { (key, content) -> ParsedContentCache.put(key, content) }
    }

    /**
     * Discourse's `flair_url` is either an image path or a bare Font Awesome
     * icon name (e.g. "gem"). Feeding an icon name to the image loader fires a
     * junk request per render, so only a real path counts as an image.
     */
    private fun flairImageUrl(raw: String?): String? =
        raw?.takeIf { it.startsWith("/") || it.startsWith("http") }?.let(DiscourseConfig::absoluteUrl)

    // ---------------------------------------------------------- actions

    /**
     * discourse-vote on the opening post.
     *
     * The tap says which arrow was pressed; what is sent is the direction to
     * end up in, so pressing the arrow you are already on takes the vote back
     * and a replayed request cannot drift from the server.
     *
     * The score is moved by a step and then corrected from the answer, rather
     * than recomputed: a vote is a reaction now, and which faces count against
     * a post is a setting the app is never sent.
     */
    fun voteOnFirstPost(tapped: VoteDirection, face: String? = null) {
        val id = _state.value.firstPostId ?: return
        if (!client.auth.isAuthenticated) return
        val before = _state.value
        val score = before.firstPostVoteScore ?: return
        // Picking a face always casts that direction; only the bare arrow
        // toggles a vote back off.
        val next = if (face != null) tapped else before.firstPostVoteDirection.after(tapped)
        if (next == VoteDirection.Down && !before.firstPostCanVoteDown) {
            ToastCenter.show(R.string.vote_down_not_allowed)
            return
        }

        _state.value = before.copy(
            firstPostVoteDirection = next,
            firstPostVoteScore = score + before.firstPostVoteDirection.stepTo(next),
        )
        viewModelScope.launch {
            runCatchingCancellable { client.castVote(id, next, face) }
                .onSuccess { result ->
                    _state.value = _state.value.copy(
                        firstPostVoteDirection = VoteDirection.from(result.voteDirection),
                        firstPostVoteScore = result.voteScore ?: _state.value.firstPostVoteScore,
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(
                        firstPostVoteDirection = before.firstPostVoteDirection,
                        firstPostVoteScore = score,
                    )
                    ToastCenter.showError(it)
                }
        }
    }

    /**
     * Shows a post the site folded for its score.
     *
     * One way only: the fold is a statement about the score, so putting it back
     * would be undoing a reading, not a setting. It returns on its own the next
     * time the thread is opened.
     */
    fun expandLowScore(postId: Int) {
        _state.value = _state.value.copy(
            expandedLowScore = _state.value.expandedLowScore + postId,
        )
    }

    /** Same ballot, on a reply; see [voteOnFirstPost]. */
    fun voteOnReply(id: Int, tapped: VoteDirection, face: String? = null) {
        if (!client.auth.isAuthenticated) return
        val current = _state.value.comments.firstOrNull { it.id == id } ?: return
        val score = current.voteScore ?: return
        val next = if (face != null) tapped else current.voteDirection.after(tapped)
        if (next == VoteDirection.Down && !current.canVoteDown) {
            ToastCenter.show(R.string.vote_down_not_allowed)
            return
        }
        val previous = voteOverrides[id]

        voteOverrides[id] = Ballot(score + current.voteDirection.stepTo(next), next)
        _state.value = _state.value.copy(comments = buildComments(nestedRoots))

        viewModelScope.launch {
            runCatchingCancellable { client.castVote(id, next, face) }
                .onSuccess { result ->
                    // The server's own answer. Worth taking over the guess: a
                    // rule may have moved the ballot somewhere the tap did not
                    // aim it, and a face the reader already held on this post
                    // moves the tally further than one step.
                    voteOverrides[id] = Ballot(
                        result.voteScore ?: (score + current.voteDirection.stepTo(next)),
                        VoteDirection.from(result.voteDirection),
                    )
                    _state.value = _state.value.copy(comments = buildComments(nestedRoots))
                }
                .onFailure {
                    if (previous == null) voteOverrides.remove(id) else voteOverrides[id] = previous
                    _state.value = _state.value.copy(comments = buildComments(nestedRoots))
                    ToastCenter.showError(it)
                }
        }
    }

    fun toggleFirstPostLike() {
        val id = _state.value.firstPostId ?: return
        if (!client.auth.isAuthenticated) return
        val wasLiked = _state.value.firstPostLiked
        _state.value = _state.value.copy(
            firstPostLiked = !wasLiked,
            firstPostLikeCount = _state.value.firstPostLikeCount + if (wasLiked) -1 else 1,
        )
        viewModelScope.launch {
            runCatchingCancellable { if (wasLiked) client.unlikePost(id) else client.likePost(id) }
                .onFailure {
                    _state.value = _state.value.copy(
                        firstPostLiked = wasLiked,
                        firstPostLikeCount = _state.value.firstPostLikeCount + if (wasLiked) 1 else -1,
                    )
                    ToastCenter.showError(it)
                }
        }
    }

    fun toggleReplyLike(id: Int) {
        if (!client.auth.isAuthenticated) return
        val current = _state.value.comments.firstOrNull { it.id == id } ?: return
        val wasLiked = current.isLiked

        likeOverrides[id] = !wasLiked
        _state.value = _state.value.copy(comments = buildComments(nestedRoots))

        viewModelScope.launch {
            runCatchingCancellable { if (wasLiked) client.unlikePost(id) else client.likePost(id) }
                .onFailure {
                    likeOverrides.remove(id)
                    _state.value = _state.value.copy(comments = buildComments(nestedRoots))
                    ToastCenter.showError(it)
                }
        }
    }

    /** Returns the new reply's post number so the reader can scroll to it. */
    /**
     * Uploads a reply attachment, showing it from the moment it is picked.
     *
     * Same shape as the composer: a pending block with a local preview goes in
     * straight away, and only its source changes when the server answers.
     */
    /**
     * Attaches one upload to the reply being written.
     *
     * A reply carries a single attachment — one picture, one clip or one GIF.
     * The sheet has room for exactly that, and a thread reads worse when every
     * answer is a gallery.
     */
    /**
     * A clip or a GIF from the trimmer, streamed off disk.
     *
     * Kept apart from [uploadReplyMedia], which takes bytes because a picture
     * genuinely is a handful of them. A minute of video is not, and reading it
     * into an array to hand to a request body — then again to hash it — is
     * three copies of something that never needed to be in memory once.
     */
    /** Abandon the clip going up; see the composer's note on the same. */
    fun cancelReplyUpload() {
        videoUpload?.cancel()
        videoUpload = null
    }

    private var videoUpload: kotlinx.coroutines.Job? = null

    fun uploadReplyVideo(
        media: com.nodeloc.app.feature.media.TrimmedMedia,
        source: android.net.Uri? = null,
        /** Re-editing the one already attached rather than attaching another. */
        replacing: Boolean = false,
    ) {
        if (!replacing && _state.value.replyMedia.isNotEmpty()) return
        val kind =
            if (media.mimeType == "image/gif") ComposerBlock.MediaKind.Gif
            else ComposerBlock.MediaKind.Video
        // A GIF is its own preview and already a file; a clip has a still.
        val preview = if (kind == ComposerBlock.MediaKind.Gif) {
            media.file.absolutePath
        } else {
            media.posterBytes?.let { cachePreview(it) }
        } ?: return
        val slot = ComposerBlock.Media(
            "", "", media.fileName, kind, preview,
            posterPath = preview,
            // Kept so the editor can be opened on the clip again, from the
            // whole of it and with what was decided last time still in place.
            sourceUri = source?.toString(),
            videoEdit = media.edit,
        )
        _state.value = _state.value.copy(
            replyMedia = listOf(slot),
            isUploadingReplyMedia = true,
            replyUploadProgress = 0f,
        )
        videoUpload = viewModelScope.launch {
            runCatchingCancellable {
                client.uploadMediaFile(media.file, media.fileName, media.mimeType) { sent ->
                    _state.value = _state.value.copy(replyUploadProgress = sent)
                }
            }
                .onSuccess { upload ->
                    val markdownUrl = upload.composerUrl
                    val posterUrl = media.posterBytes?.let { poster ->
                        val digest = withContext(Dispatchers.IO) { sha1Hex(media.file) }
                        runCatchingCancellable { client.uploadVideoPoster(poster, digest) }.getOrNull()?.url
                    }
                    _state.value = _state.value.copy(
                        replyMedia = _state.value.replyMedia.map {
                            if (it !== slot) it
                            else it.copy(
                                url = markdownUrl.orEmpty(),
                                displayUrl = when {
                                    kind == ComposerBlock.MediaKind.Video -> posterUrl.orEmpty()
                                    else -> upload.url ?: markdownUrl.orEmpty()
                                },
                                name = upload.displayFilename,
                                pendingPreview = null,
                            )
                        },
                    )
                }
                .onFailure {
                    _state.value = _state.value.copy(replyMedia = _state.value.replyMedia - slot)
                    ToastCenter.showError(it)
                }
            _state.value = _state.value.copy(isUploadingReplyMedia = false, replyUploadProgress = null)
            // The trimmer left it in the cache for us. A GIF's file is still
            // the preview on screen, so that one stays.
            if (kind != ComposerBlock.MediaKind.Gif) {
                withContext(Dispatchers.IO) { runCatching { media.file.delete() } }
            }
        }
    }

    fun uploadReplyMedia(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        kind: ComposerBlock.MediaKind = ComposerBlock.MediaKind.Image,
        posterBytes: ByteArray? = null,
        /** Re-editing the one already attached rather than attaching another. */
        replacing: Boolean = false,
    ) {
        if (!replacing && _state.value.replyMedia.isNotEmpty()) return
        // A clip is shown by its poster frame, here and in the post: the video
        // itself is not an image, so without one there is nothing to show.
        val preview = cachePreview(posterBytes ?: bytes) ?: return
        val slot = ComposerBlock.Media("", "", fileName, kind, preview, posterPath = preview)
        _state.value = _state.value.copy(
            replyMedia = listOf(slot),
            isUploadingReplyMedia = true,
        )
        viewModelScope.launch {
            runCatchingCancellable { client.uploadComposerMedia(bytes, fileName, mimeType) }
                .onSuccess { upload ->
                    val markdownUrl = upload.composerUrl
                    // Discourse links a poster to its video by filename alone
                    // (`original_filename LIKE '<video_sha1>.%'`); the URL it
                    // returns is also the only fetchable thumbnail we get.
                    val posterUrl = posterBytes?.let { poster ->
                        runCatchingCancellable { client.uploadVideoPoster(poster, sha1(bytes)) }.getOrNull()?.url
                    }
                    _state.value = _state.value.copy(
                        replyMedia = _state.value.replyMedia.map {
                            if (it !== slot) it
                            else it.copy(
                                url = markdownUrl.orEmpty(),
                                displayUrl = when {
                                    kind == ComposerBlock.MediaKind.Video -> posterUrl.orEmpty()
                                    else -> upload.url ?: markdownUrl.orEmpty()
                                },
                                name = upload.displayFilename,
                                pendingPreview = null,
                            )
                        },
                    )
                }
                .onFailure {
                    // A slot with nothing behind it promises an attachment the
                    // reply will not carry.
                    _state.value = _state.value.copy(replyMedia = _state.value.replyMedia - slot)
                    ToastCenter.showError(it)
                }
            _state.value = _state.value.copy(isUploadingReplyMedia = false)
        }
    }

    /**
     * The uploaded picture, back as a bitmap, so it can be edited again.
     *
     * The same trip the composer makes for the same reason: what was uploaded
     * is all that is left of it, the local copy having been the encoder's
     * output and nobody's to keep.
     */
    suspend fun loadBitmap(url: String): android.graphics.Bitmap? = runCatchingCancellable {
        val bytes = client.fetchBytes(url)
        withContext(Dispatchers.Default) {
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?.let { com.nodeloc.app.feature.media.ImageEditRenderer.downscale(it) }
        }
    }.getOrNull()

    /**
     * A GIF is already hosted by Klipy; there is nothing to upload, so it goes
     * straight into the reply as its own URL.
     */
    fun attachReplyGif(url: String) {
        if (_state.value.replyMedia.isNotEmpty()) return
        _state.value = _state.value.copy(
            replyMedia = listOf(
                ComposerBlock.Media(
                    url = url,
                    displayUrl = url,
                    name = "gif",
                    kind = ComposerBlock.MediaKind.Gif,
                ),
            ),
        )
    }

    /** GIF search has no draft behind it, so the sheet keeps its own results. */
    suspend fun searchGifs(query: String): List<com.nodeloc.app.core.model.KlipyGif> =
        runCatchingCancellable { client.klipySearch(query) }.getOrNull()?.results.orEmpty()

    private fun sha1(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-1").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    fun removeReplyMedia(index: Int) {
        val media = _state.value.replyMedia.toMutableList()
        if (index !in media.indices) return
        media.removeAt(index)
        _state.value = _state.value.copy(replyMedia = media)
    }

    private fun cachePreview(bytes: ByteArray): String? = runCatchingCancellable {
        val dir = java.io.File(services.appContext.cacheDir, "reply").apply { mkdirs() }
        java.io.File(dir, "preview-${System.nanoTime()}.jpg").also { it.writeBytes(bytes) }.absolutePath
    }.getOrNull()

    /**
     * [onPosted] runs the instant the reply exists, before the thread is
     * refetched, and is where the composer closes.
     *
     * The two used to be one: the sheet stayed up for the refetch as well, and
     * because the button stops being a loader as soon as the reply lands, what
     * was left on screen for those two round trips was a live send button over
     * a sent reply — a second tap away from posting it twice.
     */
    suspend fun submitReply(
        raw: String,
        replyToPostNumber: Int? = null,
        onPosted: () -> Unit = {},
    ): Int? {
        // Attachments ride along as markdown paragraphs after the prose.
        val attachments = _state.value.replyMedia.filterNot { it.isPending }
        val trimmed = listOf(raw.trim())
            .plus(attachments.map { it.toMarkdown() })
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        if (trimmed.isEmpty() || !client.auth.isAuthenticated) return null
        val topicId = _state.value.topicId

        val created = try {
            _state.value = _state.value.copy(isSubmitting = true)
            client.reply(topicId, trimmed, replyToPostNumber)
        } catch (error: Throwable) {
            error.rethrowIfCancellation()
            ToastCenter.showError(error)
            return null
        } finally {
            // Released as soon as the reply exists. Holding it across the
            // refetch left the sheet sitting on "Sending…" for two more round
            // trips after the reply had already been posted.
            _state.value = _state.value.copy(isSubmitting = false)
        }

        _state.value = _state.value.copy(replyMedia = emptyList())
        // Between the `finally` above and here nothing suspends, so the button
        // never draws a frame live while the sheet is still up.
        onPosted()
        // The reader's own reply is not news to them. Nothing reported it as
        // read unless it happened to scroll into view, so the read mark trailed
        // it and the topic came back as having updates — the reader's own.
        created.postNumber?.let { number ->
            runCatchingCancellable { client.sendTopicTimings(topicId, READ_MS, mapOf(number to READ_MS)) }
        }
        // Awaited, so the caller can find the new reply in the list: the old
        // fire-and-forget reload returned before it existed.
        if (!reload()) {
            // The reply is posted and the thread could not be refetched, so the
            // list will not show it. Saying nothing would look like it vanished.
            _state.value.error?.let { ToastCenter.showError(it) }
        }
        announceEnvelopeClaim(topicId, created.id)
        return created.postNumber
    }

    /**
     * Says what a reply drew from the topic's red envelope.
     *
     * Replying is the claim, and nothing else answers it: the reply request
     * says only that the post exists. Without this the energy arrived in the
     * account and the reader was left to wonder whether they had been in time.
     */
    private suspend fun announceEnvelopeClaim(topicId: Int, postId: Int?) {
        postId ?: return
        val envelope = _state.value.redEnvelope ?: return
        var points = envelopeClaims[postId]
        val me = services.session.username?.lowercase()
        // The server pays out after the post is made, so the refetch above can
        // be a moment early. Asked once more, and only where a claim could
        // still be coming: packets left, and none drawn by this reader yet.
        if (points == null && envelope.exhausted != true && (me == null || me !in envelope.claimsByUser)) {
            delay(ENVELOPE_SETTLE_MS)
            val fresh = runCatchingCancellable { client.redEnvelope(topicId) }.getOrNull() ?: return
            if (_state.value.topicId != topicId) return
            envelopeClaims = fresh.claims
            _state.value = _state.value.copy(redEnvelope = fresh, comments = buildComments(nestedRoots))
            points = fresh.claims[postId]
        }
        points?.takeIf { it > 0 }?.let {
            ToastCenter.show(R.string.reader_claimed_points, it)
            // The balance in 我的 and the sidebar is the session's copy.
            runCatchingCancellable { services.session.refresh(force = true) }
        }
    }

    /**
     * Refetches after the topic was rewritten somewhere else.
     *
     * Editing the opening post leaves this screen for the composer, so the
     * thread comes back holding the version that was replaced. See [PostEdits].
     */
    fun reloadAfterEdit() {
        viewModelScope.launch { reload() }
    }

    fun bookmarkFirstPost() {
        bookmarkPost(_state.value.firstPostId ?: return)
    }

    /**
     * Adds the bookmark, or takes it off again.
     *
     * It only ever added before, so a second tap came back as "you cannot
     * bookmark the same post twice" — and because nothing on screen showed the
     * state, that error was the only way to find out it was already saved.
     *
     * Discourse bookmarks a post, not a topic; a reply is as bookmarkable as
     * the first. Removal is keyed on the bookmark rather than the post, so the
     * id is either the one the topic arrived with or the one creating it just
     * handed back.
     */
    /**
     * Shows a post in [locale] (a server language code), or as written when
     * null. A language already on hand is switched to; any other is asked for. The
     * endpoint wants a signed-in reader.
     */
    fun translate(postId: Int, locale: String?) {
        val known = _state.value.translations[postId] ?: serverTranslationOf(postId)
        val reading = com.nodeloc.app.core.util.AppLocale.readingLanguage()
        if (known != null && (locale == null || known.locale.ifEmpty { reading } == locale)) {
            _state.update { it.copy(translations = it.translations + (postId to known.copy(showingOriginal = locale == null))) }
            return
        }
        if (locale == null) return
        if (postId in _state.value.translating) return
        if (!services.session.isSignedIn.value) {
            com.nodeloc.app.feature.nav.LoginGate.show()
            return
        }
        fetchTranslation(postId, locale, automatic = false)
    }

    /** Posts the automatic pass already tried, this reading; a failure is not retried on every scroll. */
    private val autoTried = mutableSetOf<Int>()

    /** 设置 › 偏好 › 自动翻译; the button works either way. */
    private val autoTranslateOn = services.preferences.autoTranslate
        .stateIn(viewModelScope, kotlinx.coroutines.flow.SharingStarted.Eagerly, true)

    /** Set once the hourly allowance for fresh translations runs out: the rest keep their 翻译 button. */
    private var autoPaused = false

    /**
     * Shows a post on screen in the reader's language without being asked,
     * when it looks like another one — what reading in English should mean.
     * Called as each post comes into view rather than for the whole thread:
     * stored translations cost nothing, but a fresh one counts against the
     * reader's 30 an hour, and a thread of 200 replies would spend that on
     * posts nobody scrolled to. Quiet on failure; the button remains.
     */
    fun autoTranslate(postId: Int, content: PostContent, sourceLocale: String?) {
        if (!autoTranslateOn.value || autoPaused || postId in autoTried) return
        if (!services.session.isSignedIn.value) return
        val state = _state.value
        if (postId in state.translations || postId in state.translating) return
        // The server already sent it in the reader's language: nothing to ask for.
        if (serverTranslationOf(postId) != null) return
        val reader = com.nodeloc.app.core.util.AppLocale.readingLanguage()
        if (!offersTranslation(content.excerpt(400), sourceLocale, reader)) return
        autoTried += postId
        fetchTranslation(postId, reader, automatic = true)
    }

    private fun fetchTranslation(postId: Int, locale: String, automatic: Boolean) {
        _state.update { it.copy(translating = it.translating + postId) }
        viewModelScope.launch {
            runCatchingCancellable { client.translatePost(postId, locale) }
                .onSuccess { answer ->
                    // The html decides, not `same`: a translation made on the
                    // spot but not kept (`Translate` sets same = !stored) comes
                    // back with same=true and the translated html beside it,
                    // which is how replies — translated on request, rarely
                    // stored — got "already in 简体中文" instead of their text.
                    val html = answer.html
                    if (html.isNullOrBlank()) {
                        if (!automatic) ToastCenter.show(R.string.post_translate_same, answer.sourceName.ifBlank { answer.locale })
                    } else {
                        val content = withContext(Dispatchers.Default) { PostHtmlParser.parseSync(html) }
                        val translation = PostTranslation(
                            sourceName = answer.sourceName.ifBlank { answer.sourceLocale },
                            content = content,
                            title = answer.title?.takeIf { it.isNotBlank() },
                            locale = locale,
                        )
                        _state.update { it.copy(translations = it.translations + (postId to translation)) }
                    }
                }
                .onFailure { error ->
                    if (!automatic) ToastCenter.showError(error)
                    else if ((error as? com.nodeloc.app.core.network.DiscourseError)?.isRateLimited == true) autoPaused = true
                }
            _state.update { it.copy(translating = it.translating - postId) }
        }
    }

    /** The translation the topic arrived with, for the opening post or a reply on screen. */
    private fun serverTranslationOf(postId: Int): PostTranslation? {
        val state = _state.value
        if (postId == state.firstPostId) return state.firstPostServerTranslation
        val comment = state.comments.firstOrNull { it.id == postId } ?: return null
        val content = comment.translatedContent ?: return null
        return PostTranslation(sourceName = comment.sourceName ?: comment.sourceLocale.orEmpty(), content = content, title = null)
    }

    fun bookmarkPost(postId: Int) {
        val bookmarked = isBookmarked(postId)
        setBookmarked(postId, !bookmarked)
        viewModelScope.launch {
            if (bookmarked) {
                val id = bookmarkIds[postId]
                if (id == null) {
                    // Bookmarked, but the server never said which bookmark —
                    // an older topic payload. Nothing can be deleted without
                    // it, so put the flag back rather than claim it worked.
                    setBookmarked(postId, true)
                    return@launch
                }
                runCatchingCancellable { client.removeBookmark(id) }
                    .onSuccess {
                        bookmarkIds.remove(postId)
                        ToastCenter.show(R.string.reader_bookmark_removed)
                    }
                    .onFailure {
                        setBookmarked(postId, true)
                        ToastCenter.showError(it)
                    }
            } else {
                runCatchingCancellable { client.bookmark(postId) }
                    .onSuccess { created ->
                        created.id?.let { bookmarkIds[postId] = it }
                        // Saved unfiled; the folder is one tap away rather than
                        // a sheet in the way of every save.
                        ToastCenter.showWithAction(R.string.reader_bookmarked_unfiled, R.string.bookmarks_choose_folder) {
                            chooseFolder(postId)
                        }
                    }
                    .onFailure {
                        setBookmarked(postId, false)
                        ToastCenter.showError(it)
                    }
            }
        }
    }

    /** The save the folder sheet is open for, with the account's folders. */
    data class FolderChoice(
        val bookmark: com.nodeloc.app.core.network.ApiSaved,
        val folders: List<com.nodeloc.app.core.network.ApiBookmarkFolder>,
    )

    private val bookmarkApi by lazy { com.nodeloc.app.core.network.BookmarkApi(client.api) }
    private val _folderChoice = MutableStateFlow<FolderChoice?>(null)
    val folderChoice: StateFlow<FolderChoice?> = _folderChoice.asStateFlow()

    /** Finds the save just made — the server answers without its id — and opens the chooser on it. */
    fun chooseFolder(postId: Int) {
        viewModelScope.launch {
            runCatchingCancellable {
                val found = bookmarkApi.find(postId, _state.value.title)
                found?.let { FolderChoice(it, bookmarkApi.folders().folders) }
            }
                .onSuccess { choice ->
                    if (choice == null) ToastCenter.show(R.string.error_action_failed) else _folderChoice.value = choice
                }
                .onFailure(ToastCenter::showError)
        }
    }

    fun dismissFolderChoice() {
        _folderChoice.value = null
    }

    fun moveBookmark(folderId: Int?) {
        val choice = _folderChoice.value ?: return
        _folderChoice.value = null
        viewModelScope.launch {
            runCatchingCancellable { bookmarkApi.move(listOf(choice.bookmark.id), folderId) }
                .onSuccess { ToastCenter.show(R.string.bookmarks_moved) }
                .onFailure(ToastCenter::showError)
        }
    }

    fun createFolderAndMove(name: String) {
        val choice = _folderChoice.value ?: return
        _folderChoice.value = null
        viewModelScope.launch {
            runCatchingCancellable {
                val id = bookmarkApi.createFolder(name.trim())
                bookmarkApi.move(listOf(choice.bookmark.id), id)
            }
                .onSuccess { ToastCenter.show(R.string.bookmarks_moved) }
                .onFailure(ToastCenter::showError)
        }
    }

    private fun isBookmarked(postId: Int): Boolean =
        bookmarkOverrides[postId]
            ?: if (postId == _state.value.firstPostId) {
                _state.value.firstPostBookmarked
            } else {
                _state.value.comments.firstOrNull { it.id == postId }?.isBookmarked == true
            }

    /** The opening post is not a row, so its flag sits in state beside them. */
    private fun setBookmarked(postId: Int, value: Boolean) {
        bookmarkOverrides[postId] = value
        _state.value = _state.value.copy(
            firstPostBookmarked =
                if (postId == _state.value.firstPostId) value else _state.value.firstPostBookmarked,
            comments = _state.value.comments.map {
                if (it.id == postId) it.copy(isBookmarked = value) else it
            },
        )
    }

    /**
     * Pins a reply to the top of the thread, or takes the pin off.
     *
     * Not optimistic, unlike the likes and bookmarks around it: pinning moves
     * the reply to a different place in the list, and a row that jumps to the
     * top and then jumps back is worse than one that waits a beat. The server
     * answers with the new list, so the reload after it is showing what is,
     * not what was asked for.
     */
    fun togglePinned(postId: Int) {
        val topicId = _state.value.topicId.takeIf { it != 0 } ?: return
        viewModelScope.launch {
            runCatchingCancellable { client.toggleNestedPin(topicId, postId) }
                .onSuccess { response ->
                    pinnedPostIds = response.pinnedPostIds.toSet()
                    ToastCenter.show(
                        if (postId in pinnedPostIds) R.string.reader_pinned else R.string.reader_unpinned,
                    )
                    loadNested(reset = true)
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    /**
     * The source text of a post, for the editor.
     *
     * `cooked` is already on the screen and is HTML; an editor needs what was
     * typed, which only `GET /posts/:id` carries.
     */
    suspend fun postSource(postId: Int): String? =
        runCatchingCancellable { client.postDetail(postId).raw }
            .onFailure { ToastCenter.showError(it) }
            .getOrNull()

    /**
     * Saves an edit.
     *
     * No optimistic write: the server may refuse — past the edit window it
     * answers with `too_late_to_edit` rather than a bare rejection — and
     * showing the new text first would make a refusal look like it saved and
     * then reverted.
     */
    fun editPost(postId: Int, raw: String, onDone: () -> Unit) {
        // Anything attached while the sheet was open rides along as its own
        // paragraph, exactly as it would on a reply — it is the same slot, and
        // whichever of the two is sent first is the one that carries it.
        val attachments = _state.value.replyMedia.filterNot { it.isPending }
        val trimmed = listOf(raw.trim())
            .plus(attachments.map { it.toMarkdown() })
            .filter { it.isNotBlank() }
            .joinToString("\n\n")
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            _state.value = _state.value.copy(isSubmitting = true)
            runCatchingCancellable { client.updatePost(postId, trimmed) }
                .onSuccess {
                    _state.value = _state.value.copy(isSubmitting = false, replyMedia = emptyList())
                    ToastCenter.show(R.string.reader_edit_saved)
                    onDone()
                    reload()
                }
                // The server's own words. It knows which of a dozen rules
                // refused this and the client does not. The sheet stays open on
                // what was written, with its attachment still staged.
                .onFailure {
                    _state.value = _state.value.copy(isSubmitting = false)
                    ToastCenter.showError(it)
                }
        }
    }

    fun deletePost(postId: Int) {
        viewModelScope.launch {
            runCatchingCancellable { client.deletePost(postId) }
                .onSuccess {
                    ToastCenter.show(R.string.reader_delete_done)
                    reload()
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    fun recoverPost(postId: Int) {
        viewModelScope.launch {
            runCatchingCancellable { client.recoverPost(postId) }
                .onSuccess {
                    ToastCenter.show(R.string.reader_recover_done)
                    reload()
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    /** Staff. A locked post is one its author can no longer edit. */
    fun setPostLocked(postId: Int, locked: Boolean) {
        viewModelScope.launch {
            runCatchingCancellable { client.setPostLocked(postId, locked) }
                .onSuccess {
                    ToastCenter.show(if (locked) R.string.reader_locked else R.string.reader_unlocked)
                    reload()
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    /** Staff. Deleting the whole thread, which is what deleting its first post means. */
    fun deleteTopic(onDeleted: () -> Unit) {
        val topicId = _state.value.topicId.takeIf { it != 0 } ?: return
        viewModelScope.launch {
            runCatchingCancellable { client.deleteTopic(topicId) }
                .onSuccess {
                    ToastCenter.show(R.string.reader_topic_deleted)
                    onDeleted()
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    fun setTopicClosed(closed: Boolean) {
        val topicId = _state.value.topicId.takeIf { it != 0 } ?: return
        viewModelScope.launch {
            runCatchingCancellable { client.setTopicStatus(topicId, "closed", closed) }
                .onSuccess {
                    ToastCenter.show(if (closed) R.string.reader_topic_closed else R.string.reader_topic_reopened)
                    reload()
                }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    fun repost(categoryId: Int, title: String) {
        viewModelScope.launch {
            runCatchingCancellable { client.repost(_state.value.topicId, categoryId, title) }
                .onSuccess { ToastCenter.show(R.string.reader_reposted) }
                .onFailure { ToastCenter.showError(it) }
        }
    }

    // ------------------------------------------------------ plugin actions

    /**
     * Keyed by post as well as name. Discourse names an unnamed poll "poll", so
     * the topic's and every reply's shared one key — and a vote on the second
     * was dropped without a write, a request or a word to the reader.
     */
    private val pollsInFlight = mutableSetOf<Pair<Int, String>>()

    fun vote(pollName: String, options: List<String>, postId: Int? = null) {
        val target = postId ?: _state.value.firstPostId ?: return
        if (!pollsInFlight.add(target to pollName)) return
        val isReply = target != _state.value.firstPostId
        val previousVotes = if (isReply) {
            pollVoteOverrides[target to pollName]
        } else {
            _state.value.myPollVotes[pollName]
        }
        applyVote(target, pollName, options, isReply)
        viewModelScope.launch {
            runCatchingCancellable { client.votePoll(target, pollName, options) }
                .onSuccess { response ->
                    response.poll?.let { poll ->
                        if (isReply) recordReplyPoll(target, pollName, poll) else replacePoll(poll, pollName)
                    }
                    response.vote?.let { applyVote(target, pollName, it, isReply) }
                }
                .onFailure {
                    applyVote(target, pollName, previousVotes, isReply)
                    ToastCenter.showError(it)
                }
            pollsInFlight.remove(target to pollName)
        }
    }

    fun removeVote(pollName: String, postId: Int? = null) {
        val target = postId ?: _state.value.firstPostId ?: return
        if (!pollsInFlight.add(target to pollName)) return
        val isReply = target != _state.value.firstPostId
        val previousVotes = if (isReply) {
            pollVoteOverrides[target to pollName]
        } else {
            _state.value.myPollVotes[pollName]
        }
        applyVote(target, pollName, emptyList(), isReply)
        viewModelScope.launch {
            runCatchingCancellable { client.removePollVote(target, pollName) }
                .onSuccess {
                    it.poll?.let { poll ->
                        if (isReply) recordReplyPoll(target, pollName, poll) else replacePoll(poll, pollName)
                    }
                }
                .onFailure {
                    applyVote(target, pollName, previousVotes, isReply)
                    ToastCenter.showError(it)
                }
            pollsInFlight.remove(target to pollName)
        }
    }

    /** The author or staff close a poll early, or reopen one closed by hand. */
    fun setPollClosed(pollName: String, closed: Boolean, postId: Int? = null) {
        val target = postId ?: _state.value.firstPostId ?: return
        if (!pollsInFlight.add(target to pollName)) return
        val isReply = target != _state.value.firstPostId
        viewModelScope.launch {
            runCatchingCancellable { client.setPollClosed(target, pollName, closed) }
                .onSuccess { poll ->
                    poll?.let { if (isReply) recordReplyPoll(target, pollName, it) else replacePoll(it, pollName) }
                }
                .onFailure { ToastCenter.showError(it) }
            pollsInFlight.remove(target to pollName)
        }
    }

    /**
     * Voters already fetched, by post and poll, with the tally (votes per
     * option) they were fetched at. A poll in the reply list loses its state
     * each time it scrolls out of view; without this, every scroll back asked again.
     */
    private val pollVoterCache = mutableMapOf<Pair<Int, String>, Pair<List<Int?>, Map<String, List<ApiPollVoter>>>>()

    fun cachedPollVoters(pollName: String, postId: Int? = null): Map<String, List<ApiPollVoter>> {
        val target = postId ?: _state.value.firstPostId ?: return emptyMap()
        return pollVoterCache[target to pollName]?.second.orEmpty()
    }

    /**
     * A public poll's voters by option id; empty when the server will not say.
     * Asked again only when the tally has moved.
     */
    suspend fun pollVoters(pollName: String, tally: List<Int?>, postId: Int? = null): Map<String, List<ApiPollVoter>> {
        val target = postId ?: _state.value.firstPostId ?: return emptyMap()
        val key = target to pollName
        pollVoterCache[key]?.let { (at, voters) -> if (at == tally) return voters }
        return runCatchingCancellable { client.pollVoters(target, pollName) }
            .onSuccess { pollVoterCache[key] = tally to it }
            .getOrDefault(emptyMap())
    }

    private fun replacePoll(poll: PostPoll, name: String) {
        _state.value = _state.value.copy(
            polls = _state.value.polls.map { if (it.pollName == name) poll else it },
        )
    }

    private val _lotteryBuying = MutableStateFlow(false)
    val lotteryBuying: StateFlow<Boolean> = _lotteryBuying.asStateFlow()

    /** The terms of the last purchase that did not come back, and the key it went out with. */
    private var pendingLotteryBuy: Pair<String, String>? = null

    /**
     * Buys lottery tickets the reader has confirmed. Trying the very same terms
     * again after a failure reuses the Idempotency-Key, so a timeout that did
     * go through is answered rather than charged twice.
     */
    fun participateInLottery(quantity: Int, isRandom: Boolean, onBought: () -> Unit = {}) {
        val lottery = _state.value.lottery ?: return
        if (_lotteryBuying.value) return
        val terms = "${lottery.id}|$quantity|$isRandom|${lottery.userTickets ?: 0}"
        val key = pendingLotteryBuy?.takeIf { it.first == terms }?.second ?: java.util.UUID.randomUUID().toString()
        pendingLotteryBuy = terms to key
        _lotteryBuying.value = true
        viewModelScope.launch {
            try {
                val before = lottery.userTickets ?: 0
                val total = client.participateInLottery(lottery.id, quantity, isRandom, key)
                pendingLotteryBuy = null
                onBought()
                if (total != null) {
                    if (isRandom) ToastCenter.show(R.string.lot2_bought_random, total - before, total)
                    else ToastCenter.show(R.string.lot2_bought, total)
                }
                reloadLottery()
                // The balance under the buy button is the session's; the
                // purchase just spent from it.
                runCatchingCancellable { services.session.refresh(force = true) }
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                val bad = error as? com.nodeloc.app.core.network.DiscourseError.BadResponse
                if (bad?.code == 403 && bad.fault?.type == "members_only") {
                    // The directory said joined (or didn't know): it was
                    // stale. The bar turns into 加入本节点, and the notice
                    // offers the same; `onBought` only closes the sheet.
                    _state.value = _state.value.copy(nodeJoined = false)
                    reloadLottery()
                    onBought()
                    val said = bad.serverMessage
                    if (said != null) {
                        ToastCenter.showWithAction(said, R.string.lot2_join_node) { joinLotteryNode() }
                    } else {
                        ToastCenter.showWithAction(R.string.lot2_members_only_hint, R.string.lot2_join_node) { joinLotteryNode() }
                    }
                } else if (bad?.code == 403 && bad.fault?.type == "reply_required") {
                    // No reply of theirs stands in the topic (never wrote one,
                    // or it was deleted since): read the lottery again so the
                    // bar asks for a reply instead of selling.
                    reloadLottery()
                    onBought()
                    val said = bad.serverMessage
                    if (said != null) ToastCenter.show(said) else ToastCenter.show(R.string.lot2_reply_required_hint)
                } else {
                    ToastCenter.showError(error)
                }
            } finally {
                _lotteryBuying.value = false
            }
        }
    }

    /** Joins the topic's node so the reader can reply; see [ReaderState.mustJoinToReply]. */
    fun joinNodeToReply() {
        val categoryId = _state.value.categoryId ?: return
        if (_joiningNode.value) return
        _joiningNode.value = true
        viewModelScope.launch {
            try {
                client.joinNode(categoryId)
                // Ahead of the server's word: membership was the one thing in
                // the way, and a reply it still refuses now says so in the sheet.
                _state.value = _state.value.copy(nodeJoined = true, canReply = true)
                ToastCenter.show(R.string.node_join_success)
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                ToastCenter.showError(error)
            } finally {
                _joiningNode.value = false
            }
        }
    }

    private val _joiningNode = MutableStateFlow(false)
    val joiningNode: StateFlow<Boolean> = _joiningNode.asStateFlow()

    /** Joins the topic's node, for a members-only lottery. */
    fun joinLotteryNode() {
        val categoryId = _state.value.categoryId ?: return
        if (_joiningNode.value) return
        _joiningNode.value = true
        viewModelScope.launch {
            try {
                client.joinNode(categoryId)
                _state.value = _state.value.copy(nodeJoined = true)
                ToastCenter.show(R.string.lot2_joined_node)
                reloadLottery()
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                ToastCenter.showError(error)
            } finally {
                _joiningNode.value = false
            }
        }
    }

    private suspend fun reloadLottery() {
        val current = _state.value.lottery ?: return
        val postId = current.postId ?: _state.value.firstPostId ?: return
        runCatchingCancellable { client.lottery(postId) }.getOrNull()?.let {
            _state.value = _state.value.copy(lottery = it)
        }
    }

    private var lotteryDrawWatch: Job? = null

    /**
     * The countdown reached zero. The draw is a server job that runs at or a
     * little after `draw_at`, so one fetch at zero usually still finds the
     * lottery open; a few spaced retries pick the result up without the
     * reader having to leave and come back.
     */
    fun lotteryDeadlinePassed() {
        if (lotteryDrawWatch?.isActive == true) return
        lotteryDrawWatch = viewModelScope.launch {
            repeat(LOTTERY_DRAW_POLLS) { attempt ->
                if (attempt > 0) delay(LOTTERY_DRAW_POLL_MS)
                reloadLottery()
                if (_state.value.lottery?.isOpen != true) return@launch
            }
        }
    }

    suspend fun lotteryParticipants(lotteryId: Int, offset: Int): com.nodeloc.app.core.model.LotteryParticipantsPage =
        client.lotteryParticipants(lotteryId, offset)

    // ------------------------------------------------------ read progress

    fun setVisiblePosts(postNumbers: Set<Int>) = tracker.setVisible(postNumbers)

    private var heartbeatStarted = false

    private fun startHeartbeat() {
        if (heartbeatStarted) return
        heartbeatStarted = true
        viewModelScope.launch {
            var sinceFlush = 0
            while (isActive) {
                delay(1000)
                tracker.tick()
                sinceFlush += 1
                if (sinceFlush >= 10) {
                    sinceFlush = 0
                    tracker.flush()
                }
            }
        }
    }

    override fun onCleared() {
        // One last flush so the final seconds of reading aren't lost.
        val pending = tracker
        ServiceLocator.get.let {
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { pending.flush() }
        }

    }
}

/**
 * Which posts are on screen and for how long, reported to `topics/timings`.
 * That is what marks posts read, accrues read time, and clears the topic's
 * unread state — the same bookkeeping the web client's screen tracker does.
 */
private class ReadTracker(private val client: com.nodeloc.app.core.network.DiscourseClient) {
    private var topicId: Int? = null
    private val visible = mutableSetOf<Int>()
    private val pendingByPost = mutableMapOf<Int, Int>()
    private var pendingTopicTime = 0

    fun begin(topicId: Int) {
        // A refetch of the same thread is not a new reading session. Restarting
        // here discarded up to ten seconds of unflushed timings and reset the
        // visible set to the first post, which the screen only corrects on its
        // next scroll.
        if (this.topicId == topicId) return
        this.topicId = topicId
        visible.clear()
        // The first post is on screen the moment a topic opens.
        visible += 1
        pendingByPost.clear()
        pendingTopicTime = 0
    }

    /**
     * Replaces the visible set rather than adding to it.
     *
     * The screen only ever reported arrivals, so a post scrolled past stayed
     * "visible" for the rest of the session: every tick credited it another
     * second, and every flush re-sent the whole accumulated list. A long thread
     * meant hundreds of timing fields per request and read times that bore no
     * relation to what anyone had read.
     */
    fun setVisible(postNumbers: Set<Int>) {
        visible.clear()
        visible += postNumbers
    }

    fun tick(elapsedMs: Int = 1000) {
        if (topicId == null || visible.isEmpty()) return
        visible.forEach { pendingByPost[it] = (pendingByPost[it] ?: 0) + elapsedMs }
        pendingTopicTime += elapsedMs
    }

    suspend fun flush() {
        val id = topicId ?: return
        if (pendingByPost.isEmpty()) return
        // Read progress belongs to an account. Signed out, every flush was a
        // 403 BAD CSRF — one every few seconds for as long as a guest kept
        // reading, and nothing to show for any of them.
        if (!client.auth.isAuthenticated) {
            pendingByPost.clear()
            pendingTopicTime = 0
            return
        }
        val timings = pendingByPost.toMap()
        val time = pendingTopicTime
        pendingByPost.clear()
        pendingTopicTime = 0
        runCatchingCancellable { client.sendTopicTimings(id, time, timings) }
    }
}

/**
 * Parsed bodies keyed by post id + edit version, shared across reader
 * instances: backing out of a topic and reopening it must not re-parse HTML
 * that hasn't changed. Bounded, because a long session visits many topics.
 */
private object ParsedContentCache {
    private val cache = LruCache<String, PostContent>(600)

    fun get(key: String): PostContent? = cache.get(key)

    fun put(key: String, content: PostContent) {
        cache.put(key, content)
    }
}

/** Enough time on screen for Discourse to count a post as read. */
private const val READ_MS = 1_000

/** The web's related column shows five at a time and keeps two batches per source. */
const val RELATED_BATCH = 5

/** One over the two batches, so leaving out the topic being read still fills them. */
private const val RELATED_FETCH = RELATED_BATCH * 2 + 1

/**
 * The site setting content.help_tag's default. Only the fallback for a server
 * without `can_accept` reads it; the setting itself is not served to the app.
 */
private const val HELP_TAG = "求助"

/** Every saved topic and its replies share this prefix, which is what pruning counts by. */
private const val TOPIC_SNAPSHOT_PREFIX = "topic-"

/** About twenty topics with a reply tree or two each; older ones go first. */
private const val TOPIC_SNAPSHOTS_KEPT = 60

private fun topicSnapshotKey(topicId: Int) = "$TOPIC_SNAPSHOT_PREFIX$topicId"

/** How long the server is given to pay a red envelope out after the reply that claimed it. */
private const val ENVELOPE_SETTLE_MS = 1_200L
