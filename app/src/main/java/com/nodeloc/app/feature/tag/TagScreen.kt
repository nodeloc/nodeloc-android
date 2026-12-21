package com.nodeloc.app.feature.tag

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.ArrowLeft
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share2
import com.composables.icons.lucide.WifiOff
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.FilterPill
import com.nodeloc.app.core.design.FilterPillRow
import com.nodeloc.app.core.design.FloatingHeaderBar
import com.nodeloc.app.core.design.HairLine
import com.nodeloc.app.core.design.HeaderGroup
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.OnReachedEnd
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.design.floatingHeaderInset
import com.nodeloc.app.core.design.isScrolledPastTop
import com.nodeloc.app.core.design.requestScrollToTop
import com.nodeloc.app.core.model.DiscourseUser
import com.nodeloc.app.core.model.NodeReadingMode
import com.nodeloc.app.core.model.Post
import com.nodeloc.app.core.model.TopicListItem
import com.nodeloc.app.core.model.VoteDirection
import com.nodeloc.app.core.network.ApiTag
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.FeedMapper
import com.nodeloc.app.core.util.TopicVoting
import com.nodeloc.app.core.util.rethrowIfCancellation
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.feed.Dialogs
import com.nodeloc.app.feature.feed.FeedEventLog
import com.nodeloc.app.feature.feed.FeedSkeleton
import com.nodeloc.app.feature.feed.PostRow
import com.nodeloc.app.feature.feed.ReportSeenPosts
import com.nodeloc.app.feature.feed.TopicListFooter
import com.nodeloc.app.feature.feed.rememberPostRowMenuHost
import com.nodeloc.app.feature.nav.Navigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.URLEncoder

/** The three orders a tag's topics can be read in; [api] is what `tagTopics` takes. */
enum class TagSort(val api: String, val labelRes: Int) {
    Latest("latest", R.string.sort_latest),
    Hot("hot", R.string.sort_hot),
    Featured("featured", R.string.sort_featured),
}

data class TagState(
    /** Null until the tag list answers; the header then shows the name alone. */
    val info: ApiTag? = null,
    val sort: TagSort = TagSort.Latest,
    val posts: List<Post> = emptyList(),
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val error: Throwable? = null,
)

/** One tag: its header, and its topics in the order the reader picks. */
class TagViewModel : ViewModel() {
    private val services = ServiceLocator.get
    private val client = services.client
    private val site = services.siteRepository

    private val _state = MutableStateFlow(TagState())
    val state: StateFlow<TagState> = _state.asStateFlow()

    val readingMode: StateFlow<NodeReadingMode> = services.preferences.readingMode(services.session.isSignedIn)
        .stateIn(viewModelScope, SharingStarted.Eagerly, NodeReadingMode.default(services.session.isSignedIn.value))

    private var name: String? = null
    private var page = 0
    private val usersById = linkedMapOf<Int, DiscourseUser>()
    private var listJob: Job? = null

    fun bind(tag: String) {
        if (name == tag) return
        name = tag
        loadInfo(tag)
        load()
    }

    /**
     * There is no `GET /tags/{name}`: the header comes out of a name search,
     * matched exactly. A miss leaves the header showing the name alone — the
     * topics, which are what the page is for, do not wait on it.
     */
    private fun loadInfo(tag: String) {
        viewModelScope.launch {
            runCatchingCancellable { client.tags(tag) }.onSuccess { tags ->
                _state.value = _state.value.copy(info = tags.firstOrNull { it.name.equals(tag, ignoreCase = true) })
            }
        }
    }

    fun selectSort(sort: TagSort) {
        if (_state.value.sort == sort) return
        _state.value = _state.value.copy(sort = sort, posts = emptyList())
        load()
    }

    fun load() {
        val tag = name ?: return
        val sort = _state.value.sort
        // A sort tapped while the previous one is loading must not have that
        // older answer land on top of it.
        listJob?.cancel()
        listJob = viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, error = null, isLoadingMore = false, loadMoreFailed = false)
            try {
                site.siteResponse()
                val latest = client.tagTopics(tag, sort.api)
                page = 0
                usersById.clear()
                latest.users.orEmpty().forEach { usersById[it.id] = it }
                // Always onto an empty list (a first load, another sort, a
                // retry), so nothing needs telling that the rows are new.
                services.feedEvents.reloaded(FeedEventLog.TAG, tag)
                _state.value = _state.value.copy(
                    posts = latest.topicList.topics.map(::map),
                    isLoading = false,
                    hasMore = latest.topicList.moreTopicsUrl != null,
                )
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _state.value = _state.value.copy(isLoading = false, error = error)
            }
        }
    }

    /** As the home feed's: a no-op while a page is in flight, and after a failure only an explicit retry. */
    fun loadMore(retry: Boolean = false) {
        val tag = name ?: return
        val current = _state.value
        if (!current.hasMore || current.isLoadingMore || current.isLoading) return
        if (current.loadMoreFailed && !retry) return
        val sort = current.sort
        listJob = viewModelScope.launch {
            _state.value = _state.value.copy(isLoadingMore = true, loadMoreFailed = false)
            try {
                val latest = client.tagTopics(tag, sort.api, page + 1)
                page += 1
                latest.users.orEmpty().forEach { usersById[it.id] = it }
                val existing = _state.value.posts.mapTo(mutableSetOf()) { it.id }
                val fresh = latest.topicList.topics.filterNot { it.id in existing }.map(::map)
                _state.value = _state.value.copy(
                    posts = _state.value.posts + fresh,
                    isLoadingMore = false,
                    hasMore = latest.topicList.moreTopicsUrl != null && fresh.isNotEmpty(),
                )
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _state.value = _state.value.copy(isLoadingMore = false, loadMoreFailed = true)
            }
        }
    }

    fun vote(topicId: Int, tapped: VoteDirection, face: String? = null) {
        TopicVoting.cast(
            scope = viewModelScope,
            client = client,
            topicId = topicId,
            tapped = tapped,
            face = face,
            current = { _state.value.posts },
            publish = { _state.value = _state.value.copy(posts = it) },
        )
    }

    private fun map(topic: TopicListItem): Post =
        FeedMapper.post(topic, usersById, site.category(topic.categoryId))
}

@Composable
fun TagScreen(name: String, navigator: Navigator) {
    val viewModel: TagViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val mode by viewModel.readingMode.collectAsState()
    val menu = rememberPostRowMenuHost(navigator)
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val title = state.info?.label?.takeIf { it.isNotBlank() } ?: name

    LaunchedEffect(name) { viewModel.bind(name) }
    listState.OnReachedEnd { viewModel.loadMore() }
    val events = ServiceLocator.get.feedEvents
    listState.ReportSeenPosts(FeedEventLog.TAG, state.posts, scope = name)
    menu.Dialogs()

    Box(Modifier.fillMaxSize().background(Nocturne.bg)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = floatingHeaderInset, bottom = 24.dp),
        ) {
            item(key = "header") { TagHeader(title, state.info) }
            item(key = "sorts") {
                FilterPillRow {
                    TagSort.entries.forEach { sort ->
                        FilterPill(
                            text = stringResource(sort.labelRes),
                            selected = sort == state.sort,
                            onClick = { viewModel.selectSort(sort) },
                        )
                    }
                }
                HairLine()
            }
            when {
                state.isLoading && state.posts.isEmpty() -> item(key = "skeleton") { FeedSkeleton(mode) }
                state.posts.isEmpty() -> item(key = "empty") {
                    Box(Modifier.fillParentMaxHeight(0.6f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val offline = state.error?.isOfflineError() == true
                        EmptyStateView(
                            icon = if (offline) Lucide.WifiOff else Lucide.Inbox,
                            title = stringResource(
                                when {
                                    offline -> R.string.error_offline
                                    state.error != null -> R.string.error_action_failed
                                    else -> R.string.tag_empty
                                },
                            ),
                            retryLabel = if (state.error != null) stringResource(R.string.common_retry) else null,
                            onRetry = viewModel::load,
                        )
                    }
                }
            }
            itemsIndexed(state.posts, key = { _, post -> post.id }) { index, post ->
                PostRow(
                    post = post,
                    more = menu.actionsFor(post),
                    mode = mode,
                    onOpen = {
                        events.opened(FeedEventLog.TAG, post.id, index)
                        navigator.openTopic(post.id)
                    },
                    onOpenAuthor = { navigator.openProfile(it) },
                    onOpenTopic = { navigator.openTopic(it) },
                    onShare = { navigator.share(context, "${DiscourseConfig.BASE_URL}/t/${post.id}", post.title) },
                    onVote = { direction, face -> viewModel.vote(post.id, direction, face) },
                )
            }
            if (state.posts.isNotEmpty()) item(key = "footer") {
                TopicListFooter(
                    count = state.posts.size,
                    hasMore = state.hasMore,
                    isLoadingMore = state.isLoadingMore,
                    failed = state.loadMoreFailed,
                    onLoadMore = { viewModel.loadMore(retry = true) },
                    onBackToTop = { listState.requestScrollToTop() },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        val scrolled = listState.isScrolledPastTop(threshold = 0)
        FloatingHeaderBar(
            scrolled = scrolled,
            leading = { HeaderIconButton(Lucide.ArrowLeft, stringResource(R.string.common_back), onClick = navigator::back) },
            // The page's own header already says the name; the bar picks it up
            // only once that header has scrolled away.
            centerVisible = scrolled,
            center = {
                HeaderGroup {
                    Text(
                        "#$title",
                        style = Type.heading(17, FontWeight.SemiBold),
                        color = Nocturne.headerText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp),
                    )
                }
            },
            trailing = {
                HeaderIconButton(Lucide.Share2, stringResource(R.string.common_share)) {
                    val path = URLEncoder.encode(name, "UTF-8").replace("+", "%20")
                    navigator.share(context, "${DiscourseConfig.BASE_URL}/tag/$path", "#$title")
                }
            },
        )
    }
}

@Composable
private fun TagHeader(title: String, info: ApiTag?) {
    Column(
        Modifier.fillMaxWidth().padding(start = Space.page, end = Space.page, top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TagMark(size = 56.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = Type.heading(24, FontWeight.ExtraBold),
                    color = Nocturne.text,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                info?.topicCount?.let { count ->
                    Text(
                        stringResource(R.string.tag_topic_count, DiscourseFormat.count(count)),
                        style = Type.body(14),
                        color = Nocturne.textSecondary,
                    )
                }
            }
        }
        info?.description?.takeIf { it.isNotBlank() }?.let {
            Text(it.trim(), style = Type.body(15), color = Nocturne.textSecondary)
        }
    }
}

/** A tag's stand-in for a logo: tags have none, so a `#` on the accent tint. */
@Composable
fun TagMark(size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(size / 4))
            .background(Nocturne.accent100),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "#",
            style = Type.heading(if (size >= 48.dp) 26 else 20, FontWeight.Bold),
            color = Nocturne.accent700,
        )
    }
}

/** "2,599 个主题 · 如果寻求帮助请使用求助标签": a search row's second line. */
@Composable
fun tagDetail(tag: ApiTag): String {
    val count = tag.topicCount?.let { stringResource(R.string.tag_topic_count, DiscourseFormat.count(it)) }
    val description = tag.description?.trim()?.takeIf { it.isNotEmpty() }
    return listOfNotNull(count, description).joinToString(" · ")
}
