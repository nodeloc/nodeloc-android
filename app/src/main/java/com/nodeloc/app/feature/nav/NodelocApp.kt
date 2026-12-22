package com.nodeloc.app.feature.nav

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import com.nodeloc.app.core.design.Space
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.feature.apps.AppDetailScreen
import com.nodeloc.app.feature.apps.AppsScreen
import com.nodeloc.app.feature.auth.AuthNavHost
import com.nodeloc.app.feature.auth.WelcomeScreen
import com.nodeloc.app.feature.chat.ChatConversationScreen
import com.nodeloc.app.feature.chat.InboxScreen
import com.nodeloc.app.feature.compose.ComposeScreen
import com.nodeloc.app.feature.feed.FeedScreen
import com.nodeloc.app.feature.media.WebPageScreen
import com.nodeloc.app.feature.node.CreateNodeScreen
import com.nodeloc.app.feature.node.NodeGroupScreen
import com.nodeloc.app.feature.node.NodeDetailScreen
import com.nodeloc.app.feature.node.NodesScreen
import com.nodeloc.app.feature.post.ReaderScreen
import com.nodeloc.app.feature.profile.ProfileScreen
import com.nodeloc.app.feature.profile.PublicProfileScreen
import com.nodeloc.app.feature.profile.UpgradeProgressScreen
import com.nodeloc.app.feature.search.NodeSearchScreen
import com.nodeloc.app.feature.search.SearchScreen
import com.nodeloc.app.feature.settings.PostSourceScreen
import com.nodeloc.app.feature.settings.ProfileEditScreen
import com.nodeloc.app.feature.settings.PushSettingsScreen
import com.nodeloc.app.feature.settings.BlockedUsersScreen
import com.nodeloc.app.feature.settings.SecurityScreen
import com.nodeloc.app.feature.settings.SettingsScreen
import kotlinx.coroutines.launch

/**
 * Single-Activity host.
 *
 * Everything the iOS build draws as a stacked overlay is a navigation
 * destination here, so predictive back unwinds the reader → list → tab chain
 * without any bespoke gesture handling.
 */
@Composable
fun NodelocApp(startDestination: Any = Route.Home) {
    val navController = rememberNavController()
    val app: AppViewModel = viewModel()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val backStackEntry by navController.currentBackStackEntryAsState()
    val showsTabBar = backStackEntry.isTabDestination()
    val unreadConversations by app.unreadConversations.collectAsState()
    val unreadNotifications by app.unreadNotifications.collectAsState()
    val isSignedIn by app.isSignedIn.collectAsState()

    LaunchedEffect(isSignedIn) {
        if (isSignedIn) app.refreshBadge()
    }

    val navigator = remember(navController) { Navigator(navController) }
    val context = LocalContext.current

    // A link that arrived as an intent — before the graph existed, or while it
    // was already up and a mini program handed one back.
    val pendingLink by com.nodeloc.app.MainActivity.pendingLink.collectAsState()
    LaunchedEffect(pendingLink) {
        pendingLink?.let { link ->
            com.nodeloc.app.MainActivity.consumePendingLink()
            navigator.openUrl(context, link)
        }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = showsTabBar,
        drawerContent = {
            SidebarDrawer(
                onClose = { scope.launch { drawerState.close() } },
                onOpenNode = { navigator.openNode(it.id, it.slug); scope.launch { drawerState.close() } },
                onBrowseNodes = { navigator.openNodes(); scope.launch { drawerState.close() } },
                onOpenApps = { navigator.openApps(); scope.launch { drawerState.close() } },
                onOpenRank = { navigator.openWealthRank(); scope.launch { drawerState.close() } },
                onOpenInvite = { navigator.openInvite(); scope.launch { drawerState.close() } },
                onOpenDrafts = { navigator.openDrafts(); scope.launch { drawerState.close() } },
                onOpenProfile = { navigator.openMe(); scope.launch { drawerState.close() } },
                onOpenModDashboard = { navigator.openModDashboard(it); scope.launch { drawerState.close() } },
                onOpenBookmarks = { navigator.openBookmarks(); scope.launch { drawerState.close() } },
                onOpenHistory = { navigator.openHistory(); scope.launch { drawerState.close() } },
                onOpenTrades = { navigator.openTrades(); scope.launch { drawerState.close() } },
                onOpenGuide = { navigator.openOnboardingGuide(); scope.launch { drawerState.close() } },
                onOpenGuidelines = {
                    navigator.openUrl(context, "${com.nodeloc.app.core.network.DiscourseConfig.BASE_URL}/guidelines")
                    scope.launch { drawerState.close() }
                },
                onOpenSettings = { navigator.openSettings(); scope.launch { drawerState.close() } },
                onOpenFeed = { id, name -> navigator.openCustomFeed(id, name); scope.launch { drawerState.close() } },
                onCreateFeed = { navigator.openCreateCustomFeed(); scope.launch { drawerState.close() } },
                visible = drawerState.targetValue == DrawerValue.Open,
            )
        },
    ) {
        Scaffold(
            containerColor = Nocturne.bg,
            bottomBar = {
                AnimatedVisibility(
                    visible = showsTabBar,
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    // On home it folds away with the sort row as the list is read.
                    val onHome = backStackEntry.matches(TabItem.Home)
                    androidx.compose.foundation.layout.Column(
                        Modifier.graphicsLayer {
                            translationY = if (onHome) size.height * com.nodeloc.app.core.design.HomeChrome.collapse else 0f
                        },
                    ) {
                        BottomTabBar(navController, unreadConversations, unreadNotifications)
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().background(Nocturne.bg)) {
                NodelocNavHost(
                    navController = navController,
                    navigator = navigator,
                    app = app,
                    startDestination = startDestination,
                    contentPadding = padding,
                    onOpenDrawer = { scope.launch { drawerState.open() } },
                )
            }
        }
    }

    LoginGateSheet(app, onOpenAuth = { signup -> navigator.openAuth(signup = signup) })
    // The age and consent dialogs a game launch may raise, from any screen.
    com.nodeloc.app.feature.games.GameLaunchDialogs()
    // Sign-in from any screen may need a human-verification token first.
    com.nodeloc.app.feature.auth.CaptchaHost()
}

/**
 * The tabs, as a capsule floating over the page.
 *
 * The same bar iOS has: nothing behind it but the page, which scrolls
 * underneath, and the selection is a lighter pill that slides to the tab that
 * was tapped rather than a colour that jumps. A bar across the whole width
 * with a line above it cut the bottom of every list off at the line.
 */
@Composable
private fun BottomTabBar(navController: NavHostController, unreadConversations: Int, unreadNotifications: Int) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val tabs = TabItem.entries
    // Kept while a pushed screen is on top, so the pill does not fly off and
    // back as the bar leaves and returns.
    var selectedIndex by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    tabs.indexOfFirst { backStackEntry.matches(it) }.takeIf { it >= 0 }?.let { selectedIndex = it }
    val pill by androidx.compose.animation.core.animateFloatAsState(
        selectedIndex.toFloat(),
        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f),
        label = "tab",
    )
    val shape = androidx.compose.foundation.shape.CircleShape

    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.navigationBars)
            .padding(horizontal = Space.page)
            .padding(top = 6.dp, bottom = 8.dp)
            .height(TabBarHeight)
            .shadow(10.dp, shape)
            .clip(shape)
            .background(Nocturne.surface)
            .border(1.dp, Nocturne.divider, shape),
    ) {
        val slot = maxWidth / tabs.size
        Box(
            Modifier
                // Measured from the start edge, as the row is: in a right-to-left
                // language both mirror, and the pill still lands on its tab.
                .offset { androidx.compose.ui.unit.IntOffset((slot * pill).roundToPx(), 0) }
                .width(slot)
                .fillMaxHeight()
                .padding(4.dp)
                .clip(shape)
                .background(Nocturne.selected),
        )
        run {
            androidx.compose.foundation.layout.Row(Modifier.fillMaxSize()) {
                tabs.forEach { tab ->
                    val selected = tabs.indexOf(tab) == selectedIndex
                    val tint = if (selected) Nocturne.accent else Nocturne.muted(0.55f)
                    val unread = when (tab) {
                        TabItem.Inbox -> unreadConversations
                        TabItem.Profile -> unreadNotifications
                        else -> 0
                    }
                    androidx.compose.foundation.layout.Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(shape)
                            .clickable(
                                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                // The pill sliding in is the feedback; a ripple
                                // under it is a second one in the same place.
                                indication = null,
                                role = androidx.compose.ui.semantics.Role.Tab,
                            ) {
                                if (!selected) {
                                    haptics.performHapticFeedback(
                                        androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove,
                                    )
                                } else if (backStackEntry.matches(tab)) {
                                    // Only with the tab's own root on show:
                                    // from a pushed screen the tap goes back
                                    // to it, which is answer enough.
                                    TabReselect.fire(tab)
                                    return@clickable
                                }
                                navController.navigate(tab.route()) {
                                    popUpTo(Route.Home) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    ) {
                        val glyph = @Composable {
                            Icon(
                                androidx.compose.ui.res.painterResource(if (selected) tab.selectedIcon else tab.icon),
                                null,
                                modifier = Modifier.size(22.dp),
                                // Unspecified keeps the two-coloured 节点 mark as drawn.
                                tint = if (selected && tab.selectedKeepsColors) Color.Unspecified else tint,
                            )
                        }
                        if (unread > 0) {
                            BadgedBox(badge = { Badge { Text(if (unread > 99) "99+" else unread.toString()) } }) { glyph() }
                        } else {
                            glyph()
                        }
                        Text(
                            stringResource(tab.labelRes),
                            style = Type.body(10, if (selected) FontWeight.SemiBold else FontWeight.Medium),
                            color = tint,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

private val TabBarHeight = 58.dp

private fun TabItem.route(): Any = when (this) {
    TabItem.Home -> Route.Home
    TabItem.Nodes -> Route.Nodes
    TabItem.Inbox -> Route.Inbox
    TabItem.Search -> Route.Search
    TabItem.Profile -> Route.Profile
}

private fun NavBackStackEntry?.matches(tab: TabItem): Boolean {
    val destination = this?.destination ?: return false
    return when (tab) {
        TabItem.Home -> destination.hasRoute(Route.Home::class)
        TabItem.Nodes -> destination.hasRoute(Route.Nodes::class)
        TabItem.Inbox -> destination.hasRoute(Route.Inbox::class)
        TabItem.Search -> destination.hasRoute(Route.Search::class)
        TabItem.Profile -> destination.hasRoute(Route.Profile::class)
    }
}

private fun NavBackStackEntry?.isTabDestination(): Boolean =
    TabItem.entries.any { matches(it) }

@Composable
private fun NodelocNavHost(
    navController: NavHostController,
    navigator: Navigator,
    app: AppViewModel,
    startDestination: Any,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    onOpenDrawer: () -> Unit,
) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        modifier = Modifier.fillMaxSize(),
        enterTransition = { slideInHorizontally { it / 6 } + fadeIn() },
        exitTransition = { fadeOut() },
        popEnterTransition = { fadeIn() },
        popExitTransition = { slideOutHorizontally { it / 6 } + fadeOut() },
    ) {
        composable<Route.Home> {
            FeedScreen(app, navigator, contentPadding, onOpenDrawer)
        }
        composable<Route.Nodes> {
            NodesScreen(app, navigator, contentPadding, onOpenDrawer)
        }
        composable<Route.Inbox> {
            InboxScreen(app, navigator, contentPadding, onOpenDrawer)
        }
        composable<Route.Search> {
            SearchScreen(app, navigator, contentPadding)
        }
        composable<Route.Profile> {
            ProfileScreen(app, navigator, contentPadding, onOpenDrawer)
        }

        composable<Route.Reader> { entry ->
            val route = entry.toRoute<Route.Reader>()
            ReaderScreen(route.topicId, route.postNumber, app, navigator)
        }
        composable<Route.NodeDetail> { entry ->
            val route = entry.toRoute<Route.NodeDetail>()
            NodeDetailScreen(route.categoryId, route.slug, app, navigator)
        }
        composable<Route.NodeGroup> { entry ->
            val route = entry.toRoute<Route.NodeGroup>()
            NodeGroupScreen(route.categoryId, route.name, app, navigator)
        }
        composable<Route.CreateNode> { CreateNodeScreen(navigator) }
        composable<Route.CustomFeed> { entry ->
            val route = entry.toRoute<Route.CustomFeed>()
            com.nodeloc.app.feature.feed.CustomFeedScreen(route.id, route.name, navigator)
        }
        composable<Route.History> { com.nodeloc.app.feature.profile.HistoryScreen(navigator) }
        composable<Route.Notifications> { com.nodeloc.app.feature.chat.NotificationsScreen(app, navigator) }
        composable<Route.Trades> { com.nodeloc.app.feature.profile.TradesScreen(navigator) }
        composable<Route.OnboardingGuide> { com.nodeloc.app.feature.profile.OnboardingGuideScreen(navigator) }
        composable<Route.TagTopics> { entry ->
            com.nodeloc.app.feature.tag.TagScreen(entry.toRoute<Route.TagTopics>().name, navigator)
        }
        composable<Route.CreateCustomFeed> { com.nodeloc.app.feature.feed.CreateCustomFeedScreen(navigator) }
        composable<Route.EditCustomFeed> { entry ->
            com.nodeloc.app.feature.feed.CreateCustomFeedScreen(navigator, editId = entry.toRoute<Route.EditCustomFeed>().id)
        }
        composable<Route.Compose> { entry ->
            val route = entry.toRoute<Route.Compose>()
            ComposeScreen(route, navigator)
        }
        composable<Route.PublicProfile> { entry ->
            PublicProfileScreen(entry.toRoute<Route.PublicProfile>().username, app, navigator)
        }
        composable<Route.UpgradeProgress> { entry ->
            UpgradeProgressScreen(entry.toRoute<Route.UpgradeProgress>().username, navigator)
        }
        composable<Route.ChatConversation> { entry ->
            val route = entry.toRoute<Route.ChatConversation>()
            ChatConversationScreen(route.channelId, route.messageId, route.threadId, navigator)
        }
        composable<Route.Browser> { entry ->
            WebPageScreen(entry.toRoute<Route.Browser>().url, navigator)
        }
        composable<Route.NodeSearch> { entry ->
            NodeSearchScreen(entry.toRoute<Route.NodeSearch>().slug, navigator)
        }

        composable<Route.ModDashboard> { entry ->
            com.nodeloc.app.feature.moderation.ModDashboardScreen(entry.toRoute<Route.ModDashboard>().nodeSlug, navigator)
        }
        composable<Route.ReviewQueue> { entry ->
            val route = entry.toRoute<Route.ReviewQueue>()
            com.nodeloc.app.feature.moderation.ReviewQueueScreen(route.nodeSlug, navigator, initialTab = route.tab)
        }
        composable<Route.ReviewItem> { entry ->
            val route = entry.toRoute<Route.ReviewItem>()
            com.nodeloc.app.feature.moderation.ReviewItemScreen(route.itemId, route.nodeSlug, navigator)
        }
        composable<Route.ModUsers> { com.nodeloc.app.feature.moderation.ModUsersScreen(navigator) }
        composable<Route.ModUser> { entry ->
            val route = entry.toRoute<Route.ModUser>()
            com.nodeloc.app.feature.moderation.ModUserScreen(route.userId, route.username, route.nodeSlug, navigator)
        }
        composable<Route.AuditLog> { entry ->
            val route = entry.toRoute<Route.AuditLog>()
            com.nodeloc.app.feature.moderation.AuditLogScreen(route.nodeSlug, navigator, initialFilter = route.filter)
        }
        composable<Route.NodeAdmin> { entry ->
            com.nodeloc.app.feature.moderation.NodeAdminScreen(entry.toRoute<Route.NodeAdmin>().slug, navigator)
        }
        composable<Route.NodeChannels> { entry ->
            com.nodeloc.app.feature.moderation.NodeChannelsScreen(entry.toRoute<Route.NodeChannels>().slug, navigator)
        }

        composable<Route.Achievements> { entry ->
            com.nodeloc.app.feature.profile.AchievementsScreen(entry.toRoute<Route.Achievements>().username, navigator)
        }
        composable<Route.EnergyHistory> { com.nodeloc.app.feature.profile.EnergyScreen(navigator) }
        composable<Route.WealthRank> { com.nodeloc.app.feature.profile.WealthRankScreen(navigator) }
        composable<Route.Invite> { com.nodeloc.app.feature.settings.InviteScreen(navigator) }
        composable<Route.Drafts> { com.nodeloc.app.feature.settings.DraftsScreen(navigator) }
        composable<Route.Bookmarks> { com.nodeloc.app.feature.profile.BookmarksScreen(navigator) }

        composable<Route.Apps> { AppsScreen(navigator) }
        composable<Route.AppDetail> { entry ->
            val route = entry.toRoute<Route.AppDetail>()
            AppDetailScreen(route.slug, navigator, autoStart = route.autoStart, room = route.room)
        }
        composable<Route.GameEnergyHistory> { com.nodeloc.app.feature.games.GameEnergyHistoryScreen(navigator) }

        composable<Route.Settings> { SettingsScreen(app, navigator) }
        composable<Route.SettingsPush> { PushSettingsScreen(navigator) }
        composable<Route.SettingsPostSource> { PostSourceScreen(navigator) }
        composable<Route.SettingsSecurity> { SecurityScreen(navigator) }
        composable<Route.SettingsBlocked> { BlockedUsersScreen(navigator) }
        composable<Route.SettingsGames> { com.nodeloc.app.feature.games.GameSettingsScreen(navigator) }
        composable<Route.ProfileEdit> { ProfileEditScreen(navigator) }

        composable<Route.Auth> { AuthNavHost(app, navigator) }
        composable<Route.AuthSignup> { AuthNavHost(app, navigator, startAtSignup = true) }
        composable<Route.Welcome> {
            WelcomeScreen(
                // "Get started" is for people without an account; sending them
                // to the login form made them find the signup link themselves.
                onGetStarted = { navigator.openAuth(signup = true) },
                onLogin = { navigator.openAuth() },
                onBrowseAsGuest = {
                    navController.navigate(Route.Home) { popUpTo(Route.Welcome) { inclusive = true } }
                },
            )
        }
    }
}
