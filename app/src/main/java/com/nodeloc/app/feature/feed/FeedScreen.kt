package com.nodeloc.app.feature.feed

import com.nodeloc.app.core.design.refreshNow
import com.nodeloc.app.feature.nav.isAtTop
import com.nodeloc.app.feature.nav.glideToTop
import com.nodeloc.app.feature.nav.TabItem
import com.nodeloc.app.feature.nav.OnTabReselected
import com.nodeloc.app.core.design.HomeChrome
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WifiOff
import com.composables.icons.lucide.Plus
import com.composables.icons.lucide.Menu
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.R
import com.nodeloc.app.core.design.EmptyStateView
import androidx.compose.animation.Crossfade
import com.nodeloc.app.core.design.FloatingHeader
import com.nodeloc.app.core.design.FloatingHeaderBar
import com.nodeloc.app.core.design.FilterPill
import com.nodeloc.app.core.design.FilterPillRow
import com.nodeloc.app.core.model.NodeSort
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.nodeloc.app.core.design.GuestLoginButton
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.NodelocLogo
import com.nodeloc.app.core.design.OnReachedEnd
import com.nodeloc.app.core.design.OfflineBanner
import com.nodeloc.app.core.design.PullToRefreshBox
import com.nodeloc.app.core.design.floatingHeaderInset
import com.nodeloc.app.core.design.isScrolledPastTop
import com.nodeloc.app.core.design.rememberPullToRefreshState
import com.nodeloc.app.core.design.requestScrollToTop
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.feature.nav.AppViewModel
import com.nodeloc.app.feature.media.ImageViewerOverlay
import com.nodeloc.app.feature.media.PostImageViewer
import com.nodeloc.app.feature.media.imageViewerAt
import com.nodeloc.app.feature.nav.Navigator
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type

@Composable
fun FeedScreen(
    app: AppViewModel,
    navigator: Navigator,
    contentPadding: PaddingValues,
    onOpenDrawer: () -> Unit,
) {
    val viewModel: FeedViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    // Hosted by the screen: a row scrolls away and takes its own
    // composition with it, which would close a dialog it had just opened.
    val menu = rememberPostRowMenuHost(navigator)
    // Dropped here rather than by the server: `TopicQuery` has no ignore
    // filter, so a blocked person's topics come back in every list exactly as
    // they were. Their replies inside a topic *are* filtered, by `TopicView`,
    // which is why this is the only place that needs it.
    val blocked by ServiceLocator.get.blockedUsers.usernames.collectAsState()
    val posts = remember(state.posts, blocked) {
        if (blocked.isEmpty()) state.posts
        else state.posts.filterNot { it.authorUsername in blocked }
    }
    menu.Dialogs()
    val mode by viewModel.readingMode.collectAsState()
    val isSignedIn by app.isSignedIn.collectAsState()
    val listState = rememberLazyListState()
    val pullState = rememberPullToRefreshState()
    val headerInset = floatingHeaderInset
    val context = LocalContext.current
    // Tapping a picture in a row opens it full-screen rather than the topic;
    // the row itself still opens the topic everywhere else.
    var viewer by remember { mutableStateOf<PostImageViewer?>(null) }

    val sortChips: @Composable () -> Unit = {
        FeedSortChips(state.sort, isSignedIn, onSelect = { sort ->
            viewModel.selectSort(sort)
            listState.requestScrollToTop()
        })
    }

    LaunchedEffect(Unit) { viewModel.loadIfNeeded() }
    listState.OnReachedEnd { viewModel.loadMore() }

    // Which rows the reader has actually had in front of them, and which they
    // opened, for the server's figures on how well each list is ordered.
    val events = ServiceLocator.get.feedEvents
    val trackedList = FeedEventLog.listFor(state.sort)
    listState.ReportSeenPosts(trackedList, posts, load = state.loads)

    // The sort row is pinned under the bar and folds away with the bottom tab
    // bar (HomeChrome); the bar itself always stays.
    val chromeScope = rememberCoroutineScope()
    val chrome = remember { HomeChrome.connection(chromeScope) }
    var chipsHeight by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val atTop by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 } }
    LaunchedEffect(atTop) { if (atTop) HomeChrome.expand(chromeScope) }
    OnTabReselected(TabItem.Home) {
        if (listState.isAtTop) {
            pullState.refreshNow { viewModel.refresh() }
        } else {
            // The bars come back with it: the tab that was tapped is one of them.
            HomeChrome.expand(chromeScope)
            listState.glideToTop()
        }
    }
    DisposableEffect(Unit) { onDispose { HomeChrome.reset() } }

    Box(Modifier.fillMaxSize().background(Nocturne.bg)) {
        // Back to the top afterwards; see scrollToTopAfterRefresh for why that
        // is not simply a scrollToItem. Pulling means "show me what arrived",
        // and what arrived is at the top.
        PullToRefreshBox(
            pullState,
            onRefresh = {
                viewModel.refresh()
                listState.requestScrollToTop()
            },
        ) {
            // One list for all three states. The skeleton and the empty state used
            // to be Columns of their own, padded differently from the list, so on
            // every chip tap the chips and rows dropped down and sprang back when
            // the new list arrived. Inside the list the chips never move.
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().nestedScroll(chrome),
                contentPadding = PaddingValues(
                    top = headerInset + with(density) { chipsHeight.toDp() },
                    bottom = contentPadding.calculateBottomPadding() + 24.dp,
                ),
            ) {
                state.offlineSavedAt?.let { savedAt ->
                    item(key = "offline") {
                        OfflineBanner(savedAt, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                    }
                }
                if (state.showSkeleton) {
                    item(key = "skeleton") { FeedSkeleton(mode) }
                } else if (state.showEmptyState) {
                    // The chips stay above an empty list: "关注" with no nodes
                    // joined is empty, and the way out is another chip.
                    item(key = "empty") {
                        Box(Modifier.fillParentMaxHeight(0.75f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val offline = state.error?.isOfflineError() == true
                            EmptyStateView(
                                icon = if (offline) Lucide.WifiOff else Lucide.Inbox,
                                title = stringResource(if (offline) R.string.error_offline else R.string.common_empty),
                                detail = if (offline) null else stringResource(R.string.common_empty_hint),
                                retryLabel = if (state.error != null) stringResource(R.string.common_retry) else null,
                                onRetry = { viewModel.load() },
                            )
                        }
                    }
                }
                itemsIndexed(posts, key = { _, post -> post.id }) { index, post ->
                    PostRow(
                        post = post,
                        more = menu.actionsFor(post),
                        mode = mode,
                        onOpen = {
                            trackedList?.let { events.opened(it, post.id, index) }
                            viewModel.markRead(post.id)
                            navigator.openTopic(post.id)
                        },
                        onOpenAuthor = { navigator.openProfile(it) },
                        onOpenTopic = { navigator.openTopic(it) },
                        onShare = {
                            navigator.share(context, "${DiscourseConfig.BASE_URL}/t/${post.id}", post.title)
                        },
                        onVote = { direction, face -> viewModel.vote(post.id, direction, face) },
                        onOpenImage = { index -> viewer = post.imageViewerAt(index) },
                    )
                }
                if (posts.isNotEmpty()) item(key = "footer") {
                    TopicListFooter(
                        count = posts.size,
                        hasMore = state.hasMore,
                        isLoadingMore = state.isLoadingMore,
                        failed = state.loadMoreFailed,
                        onLoadMore = { viewModel.loadMore(retry = true) },
                        onBackToTop = { listState.requestScrollToTop() },
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        }

        viewer?.let { open ->
            ImageViewerOverlay(open.images, open.index, open.source) { viewer = null }
        }

        // Under the bar in z-order, so folding slides it up behind the bar.
        Box(
            Modifier
                .padding(top = headerInset)
                .fillMaxWidth()
                .onSizeChanged {
                    chipsHeight = it.height
                    HomeChrome.spanPx = it.height.toFloat().coerceAtLeast(1f)
                }
                .graphicsLayer { translationY = -HomeChrome.collapse * chipsHeight }
                .background(Nocturne.bg),
        ) { sortChips() }

        FeedHeader(
            // Filled whenever the list has moved: the pinned row is under it.
            scrolled = listState.isScrolledPastTop(threshold = 0) || HomeChrome.collapse > 0f,
            // Past halfway the row is mostly behind the bar, so the bar takes
            // over showing the sorts; HomeChrome settles to an end on release.
            sortsInBar = HomeChrome.collapse > 0.5f,
            sortChips = { modifier ->
                FeedSortChips(
                    state.sort,
                    isSignedIn,
                    modifier = modifier,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                    onSelect = { sort ->
                        viewModel.selectSort(sort)
                        listState.requestScrollToTop()
                    },
                )
            },
            isSignedIn = isSignedIn,
            onOpenDrawer = onOpenDrawer,
            onCompose = { navigator.openCompose() },
            onLogin = { navigator.openAuth() },
        )
    }
}




/**
 * 推荐 first: it is the list the app opens on until the reader picks another,
 * as on the web. Then the design's order: 热门 / 上升中 / 最新 / 精华 / 关注,
 * with 新鲜 right after 最新, its posting-time twin.
 */
private val FEED_SORTS = listOf(NodeSort.Best, NodeSort.Hot, NodeSort.Rising, NodeSort.Latest, NodeSort.Fresh, NodeSort.Featured, NodeSort.Following)

@Composable
private fun FeedSortChips(
    selected: NodeSort,
    isSignedIn: Boolean,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 10.dp),
    onSelect: (NodeSort) -> Unit,
) {
    val label = stringResource(R.string.feed_sorts)
    FilterPillRow(modifier.semantics { contentDescription = label }, contentPadding = contentPadding) {
        FEED_SORTS.filter { isSignedIn || !it.requiresAuth }.forEach { sort ->
            FilterPill(stringResource(sort.labelRes), selected = sort == selected) { onSelect(sort) }
        }
    }
}

@Composable
private fun FeedHeader(
    scrolled: Boolean,
    sortsInBar: Boolean,
    sortChips: @Composable (Modifier) -> Unit,
    isSignedIn: Boolean,
    onOpenDrawer: () -> Unit,
    onCompose: () -> Unit,
    onLogin: () -> Unit,
) {
    // What the bar's own controls take on each side, kept clear of the pills:
    // inset + one 48dp control + gap, and a guest's login chip is wider.
    val sideReserve = FloatingHeader.horizontalInset + if (isSignedIn) FloatingHeader.touchHeight + 8.dp else 96.dp
    FloatingHeaderBar(
        scrolled = scrolled,
        leading = { com.nodeloc.app.feature.nav.DrawerMenuButton(onClick = onOpenDrawer) },
        // The logo at rest; once the sort row has folded behind the bar, the
        // sorts themselves, scrolling sideways between the two controls.
        center = {
            // Both states fill the whole slot, centred. Crossfade stacks them
            // top-left in a box as tall as the taller one, so while the pills
            // were fading out the logo sat high, then dropped to centre when
            // they left: the jump after the logo reappeared.
            Crossfade(sortsInBar, Modifier.fillMaxSize(), label = "homeBarCenter") { inBar ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (inBar) {
                        sortChips(Modifier.fillMaxWidth().padding(horizontal = sideReserve))
                    } else {
                        NodelocLogo(height = 26.dp)
                    }
                }
            }
        },
        // Reading mode lives in settings only: it is chosen once and then not
        // thought about, which is not what a permanent seat in the header is
        // for.
        trailing = {
            if (isSignedIn) {
                HeaderIconButton(Lucide.Plus, stringResource(R.string.feed_compose), onClick = onCompose)
            } else {
                GuestLoginButton(onClick = onLogin)
            }
        },
    )
}

