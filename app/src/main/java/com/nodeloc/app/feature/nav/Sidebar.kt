package com.nodeloc.app.feature.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.Bookmark
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.ChevronUp
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Layers
import com.composables.icons.lucide.LayoutGrid
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Settings
import com.composables.icons.lucide.SlidersHorizontal
import com.composables.icons.lucide.Sparkles
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.Avatar
import com.nodeloc.app.core.design.HairLine
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.PillTone
import com.nodeloc.app.core.design.RemoteAvatar
import com.nodeloc.app.core.design.StatusPill
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.CurrentUser
import com.nodeloc.app.core.model.NodeSummary
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.store.ModPrivileges
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.feature.node.NodeCatalogViewModel

/**
 * The global drawer, laid out as design V324's Android sidebar: the account,
 * the places to go, then groups under a bold heading that folds — recent
 * nodes, joined nodes and feeds, 我的, 关于 — split by full-width rules.
 * Reached from every root screen's hamburger, so it is defined once.
 */
@Composable
fun SidebarDrawer(
    onClose: () -> Unit,
    onOpenNode: (NodeSummary) -> Unit,
    onBrowseNodes: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenRank: () -> Unit,
    onOpenInvite: () -> Unit,
    onOpenDrafts: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenModDashboard: (String?) -> Unit,
    onOpenBookmarks: () -> Unit,
    onOpenHistory: () -> Unit,
    onOpenTrades: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenGuidelines: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFeed: (Long, String) -> Unit,
    onCreateFeed: () -> Unit,
    /** Whether the drawer is open: the parts that change between openings are asked for again then. */
    visible: Boolean,
) {
    val catalog: NodeCatalogViewModel = viewModel()
    val state by catalog.sidebarState.collectAsState()
    val services = ServiceLocator.get
    val user by services.session.currentUser.collectAsState()
    val privileges by services.moderation.privileges.collectAsState()

    LaunchedEffect(Unit) { catalog.loadSidebar() }
    LaunchedEffect(visible, user?.id) { if (visible) catalog.refreshPersonal() }
    // A node moderator has no pushed count; the drawer is where they look, so
    // opening it is when the per-node numbers are worth a fetch.
    LaunchedEffect(privileges.nodes) { services.moderation.refreshNodeCounts() }
    val pendingTotal by services.moderation.menuBadge.collectAsState()

    var showAllJoined by rememberSaveable { mutableStateOf(false) }
    var joinedOpen by rememberSaveable { mutableStateOf(true) }
    var frequentOpen by rememberSaveable { mutableStateOf(true) }
    var favoritesOpen by rememberSaveable { mutableStateOf(true) }
    var mineOpen by rememberSaveable { mutableStateOf(true) }
    var aboutOpen by rememberSaveable { mutableStateOf(true) }

    ModalDrawerSheet(
        drawerContainerColor = Nocturne.bg,
        drawerShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp),
        // A share of the screen rather than a fixed 300dp, which felt cramped
        // on a 412dp phone; capped at Material's own 360dp drawer maximum so a
        // tablet does not get a half-screen drawer. Worked out from the screen
        // width, not chained modifiers: the sheet clamps to 360dp before it
        // measures, so fillMaxWidth's share was taken of 360, not the screen.
        modifier = Modifier.fillMaxHeight().width(
            with(LocalDensity.current) { (LocalWindowInfo.current.containerSize.width * 0.86f).toDp() }
                .coerceAtMost(360.dp),
        ),
    ) {
        Column(Modifier.windowInsetsPadding(WindowInsets.systemBars)) {
            LazyColumn(Modifier.weight(1f)) {
                item { Spacer(Modifier.height(8.dp)) }
                user?.let { me ->
                    item { SidebarUserCard(me, privileges, onOpenProfile) }
                }

                item {
                    SidebarRow(ImageVector.vectorResource(R.drawable.ic_me_rank), stringResource(R.string.me2_sc_rank), onClick = onOpenRank)
                    SidebarRow(Lucide.LayoutGrid, stringResource(R.string.node_browse), onClick = onBrowseNodes)
                    SidebarRule()
                    SidebarRow(
                        ImageVector.vectorResource(R.drawable.ic_me_apps),
                        stringResource(R.string.sidebar_apps),
                        trailing = { RowChevron() },
                        onClick = onOpenApps,
                    )
                }

                // Where the reader actually goes, above where they merely
                // belong: someone in eighty nodes reads five of them.
                if (state.frequent.isNotEmpty()) {
                    item(key = "frequent-header") {
                        SidebarRule()
                        SidebarHeading(stringResource(R.string.sidebar_frequent_nodes), open = frequentOpen) { frequentOpen = !frequentOpen }
                    }
                    if (frequentOpen) {
                        items(state.frequent, key = { "frequent-${it.id}" }) { node ->
                            SidebarNodeRow(node) { onOpenNode(node) }
                        }
                    }
                }

                if (state.favorites.isNotEmpty()) {
                    item(key = "favorites-header") {
                        SidebarRule()
                        SidebarHeading(stringResource(R.string.sidebar_favorite_nodes), open = favoritesOpen) { favoritesOpen = !favoritesOpen }
                    }
                    if (favoritesOpen) {
                        items(state.favorites, key = { "favorite-${it.id}" }) { node ->
                            SidebarNodeRow(node) { onOpenNode(node) }
                        }
                    }
                }

                if (state.joined.isNotEmpty()) {
                    item(key = "joined-header") {
                        SidebarRule()
                        SidebarHeading(stringResource(R.string.sidebar_joined_nodes), open = joinedOpen) { joinedOpen = !joinedOpen }
                    }
                    if (joinedOpen) {
                        // Someone in eighty nodes would otherwise scroll past all of
                        // them to reach anything below; the first few, the rest on request.
                        val joinedShown = if (showAllJoined) state.joined else state.joined.take(JOINED_PREVIEW)
                        items(joinedShown, key = { "joined-${it.id}" }) { node ->
                            SidebarNodeRow(node) { onOpenNode(node) }
                        }
                        if (state.joined.size > JOINED_PREVIEW) {
                            item(key = "joined-more") {
                                SidebarRow(
                                    if (showAllJoined) Lucide.ChevronUp else Lucide.ChevronDown,
                                    if (showAllJoined) stringResource(R.string.mod_entry_show_less)
                                    else stringResource(R.string.mod_entry_show_all, state.joined.size),
                                    tint = Nocturne.textSecondary,
                                ) { showAllJoined = !showAllJoined }
                            }
                        }
                    }
                } else if (state.nodes.isNotEmpty()) {
                    // Offered only to someone who has joined nothing yet: beside
                    // their own nodes, twenty strangers' would bury them.
                    item(key = "nodes-header") {
                        SidebarRule()
                        SidebarHeading(stringResource(R.string.tab_nodes))
                    }
                    items(state.nodes, key = { "node-${it.id}" }) { node ->
                        SidebarNodeRow(node) { onOpenNode(node) }
                    }
                }

                // Feeds read like a node does, so they follow the nodes; the
                // heading stays for the one way to make a new one.
                if (user != null) {
                    item(key = "feeds-header") {
                        SidebarRule()
                        SidebarHeading(
                            stringResource(R.string.sidebar_custom_feeds),
                            action = stringResource(R.string.sidebar_feed_new),
                            onAction = onCreateFeed,
                        )
                    }
                    items(state.feeds, key = { "feed-${it.id}" }) { feed ->
                        SidebarFeedRow(feed) { onOpenFeed(feed.id, feed.name) }
                    }
                }

                user?.let {
                    item(key = "mine") {
                        SidebarRule()
                        SidebarHeading(stringResource(R.string.tab_profile), open = mineOpen) { mineOpen = !mineOpen }
                        if (mineOpen) {
                            SidebarRow(ImageVector.vectorResource(R.drawable.ic_me_invite), stringResource(R.string.me2_sc_invite), onClick = onOpenInvite)
                            SidebarRow(
                                ImageVector.vectorResource(R.drawable.ic_me_drafts),
                                stringResource(R.string.me2_sc_drafts),
                                detail = state.drafts?.takeIf { it > 0 }?.let { stringResource(R.string.sidebar_drafts_count, it) },
                                onClick = onOpenDrafts,
                            )
                            SidebarRow(Lucide.Bookmark, stringResource(R.string.sidebar_bookmarks), onClick = onOpenBookmarks)
                            // One way into moderation rather than a row per managed
                            // node: an account running dozens of them buried the
                            // drawer. The dashboard lists the nodes and their queues.
                            if (privileges.isModerator) {
                                SidebarRow(
                                    Lucide.SlidersHorizontal,
                                    stringResource(R.string.mod_entry_dashboard),
                                    trailing = pendingTotal.takeIf { it > 0 }?.let { n -> { CountBadge(n) } },
                                ) { onOpenModDashboard(null) }
                            }
                            SidebarRow(Lucide.History, stringResource(R.string.sidebar_history), onClick = onOpenHistory)
                            SidebarRow(Lucide.ArrowLeftRight, stringResource(R.string.sidebar_trades), onClick = onOpenTrades)
                        }
                    }
                }

                // 关于, last, as on iOS: the guide is a signed-in reader's
                // checklist; the guidelines are the site's page, for anyone.
                item(key = "about") {
                    SidebarRule()
                    SidebarHeading(stringResource(R.string.sidebar_about), open = aboutOpen) { aboutOpen = !aboutOpen }
                    if (aboutOpen) {
                        if (user != null) {
                            SidebarRow(Lucide.Sparkles, stringResource(R.string.sidebar_guide), onClick = onOpenGuide)
                        }
                        SidebarRow(Lucide.FileText, stringResource(R.string.sidebar_guidelines), onClick = onOpenGuidelines)
                        SidebarRow(Lucide.Settings, stringResource(R.string.common_settings), onClick = onOpenSettings)
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun SidebarUserCard(user: CurrentUser, privileges: ModPrivileges, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val avatar = DiscourseConfig.avatarUrl(user.avatarTemplate, 120)
        if (avatar != null) RemoteAvatar(avatar, user.username.take(1), size = 44.dp)
        else Avatar(user.username.take(1), variant = user.id % 2, size = 44.dp)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    user.name?.takeIf { it.isNotBlank() } ?: user.username,
                    style = Type.body(18, FontWeight.Bold),
                    color = Nocturne.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                when {
                    privileges.isAdmin -> StatusPill(stringResource(R.string.mod_entry_role_admin), PillTone.Accent)
                    privileges.isModerator -> StatusPill(stringResource(R.string.mod_entry_role_moderator), PillTone.Accent)
                }
            }
            user.gamificationScore?.let { energy ->
                Text(
                    stringResource(R.string.mod_entry_energy, DiscourseFormat.count(energy)),
                    style = Type.body(13),
                    color = Nocturne.textSecondary,
                )
            }
        }
    }
}

/** The full-width rule between groups; it runs past the rows' inset, edge to edge. */
@Composable
private fun SidebarRule() {
    HairLine(Modifier.padding(vertical = 8.dp))
}

/**
 * A group's bold heading. With [open] it folds its group and shows which way;
 * with [action] it carries one link instead, as 自定义信息流's 新建 does.
 */
@Composable
private fun SidebarHeading(
    title: String,
    open: Boolean? = null,
    action: String? = null,
    onAction: () -> Unit = {},
    onToggle: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
            .padding(start = 12.dp, end = if (action != null) 0.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = Type.body(15, FontWeight.Bold),
            color = Nocturne.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (open != null) {
            Icon(
                if (open) Lucide.ChevronDown else Lucide.ChevronRight,
                null,
                tint = Nocturne.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        if (action != null) {
            Text(
                action,
                style = Type.body(13, FontWeight.SemiBold),
                color = Nocturne.accent,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onAction).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

/**
 * One row: a 52dp pill inset from the drawer's edge, the icon in a 28dp
 * column so labels line up with the node rows' logos.
 */
@Composable
private fun SidebarRow(
    icon: ImageVector,
    label: String,
    detail: String? = null,
    tint: Color = Nocturne.text,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    SidebarRowFrame(
        leading = {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
            }
        },
        label = label,
        detail = detail,
        trailing = trailing,
        onClick = onClick,
    )
}

@Composable
private fun SidebarRowFrame(
    leading: @Composable () -> Unit,
    label: String,
    detail: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading()
        Text(
            buildAnnotatedString {
                append(label)
                detail?.let {
                    withStyle(SpanStyle(fontSize = Type.body(13).fontSize, fontWeight = FontWeight.Normal, color = Nocturne.textSecondary)) { append(it) }
                }
            },
            style = Type.body(16, FontWeight.Medium),
            color = Nocturne.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
private fun RowChevron() {
    Icon(Lucide.ChevronRight, null, tint = Nocturne.muted(0.45f), modifier = Modifier.size(16.dp))
}

/** The waiting-work count: the amber of a thing to deal with, not the red of an error. */
@Composable
private fun CountBadge(count: Int) {
    Text(
        if (count > 99) "99+" else count.toString(),
        style = Type.body(12, FontWeight.Bold),
        color = Nocturne.warning,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = 22.dp)
            .height(22.dp)
            .clip(CircleShape)
            .background(Nocturne.warningBg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun SidebarNodeRow(node: NodeSummary, onClick: () -> Unit) {
    SidebarRowFrame(
        leading = {
            if (node.logoUrl != null) RemoteAvatar(node.logoUrl, node.letter, size = 28.dp)
            else Avatar(node.letter, variant = node.id % 2, size = 28.dp)
        },
        // Logo + n/slug, the way the web sidebar writes a node: the handle is
        // what people type and link.
        label = node.handle,
        onClick = onClick,
    )
}

/** 我加入的节点 before "展开全部". */
private const val JOINED_PREVIEW = 8

/**
 * One custom feed: its colour square (the server hands every feed one of its
 * palette's bare `rrggbb`s), its name and how many nodes it reads.
 */
@Composable
private fun SidebarFeedRow(feed: com.nodeloc.app.core.network.ApiCustomFeedSummary, onClick: () -> Unit) {
    val ground = feed.color?.removePrefix("#")?.takeIf { it.length == 6 }?.toLongOrNull(16)
        ?.let { Color(0xFF000000 or it) }
        ?: Nocturne.accent700
    SidebarRowFrame(
        leading = {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(8.dp)).background(ground),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Lucide.Layers, null, tint = Nocturne.neutral100, modifier = Modifier.size(15.dp))
            }
        },
        label = feed.name,
        detail = stringResource(R.string.sidebar_feed_nodes, feed.nodeCount),
        trailing = { RowChevron() },
        onClick = onClick,
    )
}
