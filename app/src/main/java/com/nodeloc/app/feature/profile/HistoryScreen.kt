package com.nodeloc.app.feature.profile

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.EllipsisVertical
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.WifiOff
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.ConfirmDialog
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.FilterPill
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.OnReachedEnd
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.rethrowIfCancellation
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.moderation.ModScaffold
import com.nodeloc.app.feature.nav.Navigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class HistoryState(
    val kind: String = "all",
    val query: String = "",
    val items: List<ApiHistoryItem> = emptyList(),
    val groups: List<ApiHistoryGroup> = emptyList(),
    val total: Int = 0,
    val paused: Boolean = false,
    val retentionDays: Int? = null,
    val resume: ApiHistoryResume? = null,
    val nextCursor: String? = null,
    val isLoading: Boolean = true,
    val isLoadingMore: Boolean = false,
    val error: Throwable? = null,
)

/** 浏览记录 (mobile-api.md): the server keeps it; this page reads, filters and deletes it. */
class HistoryViewModel : ViewModel() {
    private val api = HistoryApi(ServiceLocator.get.client.api)
    private val _state = MutableStateFlow(HistoryState())
    val state: StateFlow<HistoryState> = _state.asStateFlow()
    private var job: Job? = null

    fun load() {
        val (kind, query) = _state.value.let { it.kind to it.query }
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, error = null)
            try {
                val page = api.page(kind, query, cursor = null)
                _state.value = _state.value.copy(
                    items = page.items,
                    groups = page.groups,
                    total = page.total,
                    paused = page.paused,
                    retentionDays = page.retentionDays,
                    resume = page.resume,
                    nextCursor = page.nextCursor,
                    isLoading = false,
                )
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _state.value = _state.value.copy(isLoading = false, error = error)
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        val cursor = current.nextCursor ?: return
        if (current.isLoading || current.isLoadingMore) return
        job = viewModelScope.launch {
            _state.value = _state.value.copy(isLoadingMore = true)
            runCatchingCancellable { api.page(current.kind, current.query, cursor) }
                .onSuccess { page ->
                    val seen = _state.value.items.mapTo(mutableSetOf()) { it.id }
                    _state.value = _state.value.copy(
                        items = _state.value.items + page.items.filterNot { it.id in seen },
                        groups = page.groups.ifEmpty { _state.value.groups },
                        nextCursor = page.nextCursor,
                        isLoadingMore = false,
                    )
                }
                .onFailure { _state.value = _state.value.copy(isLoadingMore = false) }
        }
    }

    fun setKind(kind: String) {
        if (_state.value.kind == kind) return
        _state.value = _state.value.copy(kind = kind, items = emptyList())
        load()
    }

    /** Typing searches after a short pause, the way the other search fields here do. */
    fun setQuery(query: String) {
        _state.value = _state.value.copy(query = query)
        job?.cancel()
        job = viewModelScope.launch {
            delay(320)
            load()
        }
    }

    fun remove(item: ApiHistoryItem) = removeWith { api.remove(listOf(item.id)) }

    fun removeGroup(group: ApiHistoryGroup) =
        removeWith { api.removeGroup(group, _state.value.kind, _state.value.query.trim()) }

    /** Gone from the list at once, back if the server refuses; the toast offers the server's own undo. */
    private fun removeWith(call: suspend () -> ApiHistoryRemoved) {
        viewModelScope.launch {
            runCatchingCancellable { call() }
                .onSuccess { removed ->
                    load()
                    val undo = removed.undo
                    if (undo != null && removed.removed > 0) {
                        val text = ServiceLocator.get.appContext.getString(R.string.history_removed_count, removed.removed)
                        ToastCenter.showWithAction(text, R.string.common_undo) { restore(undo) }
                    }
                }
                .onFailure(ToastCenter::showError)
        }
    }

    private fun restore(undo: String) {
        viewModelScope.launch {
            runCatchingCancellable { api.restore(undo) }
                .onSuccess { load() }
                .onFailure(ToastCenter::showError)
        }
    }

    fun clear() {
        viewModelScope.launch {
            runCatchingCancellable { api.clear() }
                .onSuccess { load() }
                .onFailure(ToastCenter::showError)
        }
    }

    /** Flipped first and restored on failure, like every other setting toggle. */
    fun togglePaused() {
        val next = !_state.value.paused
        _state.value = _state.value.copy(paused = next)
        viewModelScope.launch {
            runCatchingCancellable { api.setPaused(next) }.onFailure {
                _state.value = _state.value.copy(paused = !next)
                ToastCenter.showError(it)
            }
        }
    }
}

@Composable
fun HistoryScreen(navigator: Navigator) {
    val viewModel: HistoryViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    LaunchedEffect(Unit) { viewModel.load() }
    listState.OnReachedEnd { viewModel.loadMore() }

    if (confirmClear) {
        ConfirmDialog(
            title = stringResource(R.string.history_clear_title),
            body = stringResource(R.string.history_clear_body),
            confirmLabel = stringResource(R.string.history_clear),
            onConfirm = {
                confirmClear = false
                viewModel.clear()
            },
            onDismiss = { confirmClear = false },
        )
    }

    ModScaffold(
        stringResource(R.string.sidebar_history),
        navigator::back,
        actions = {
            Box {
                HeaderIconButton(Lucide.EllipsisVertical, stringResource(R.string.common_more), onClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (state.paused) R.string.history_resume_recording else R.string.history_pause)) },
                        onClick = {
                            menu = false
                            viewModel.togglePaused()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.history_clear), color = Nocturne.danger) },
                        enabled = state.total > 0,
                        onClick = {
                            menu = false
                            confirmClear = true
                        },
                    )
                }
            }
        },
    ) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item(key = "head") {
                Column(Modifier.padding(horizontal = Space.page)) {
                    if (state.total > 0) {
                        Text(stringResource(R.string.history_total, state.total), style = Type.body(13), color = Nocturne.textSecondary)
                    }
                    HistorySearch(state.query, viewModel::setQuery, Modifier.padding(top = 10.dp))
                    Row(Modifier.padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            "all" to R.string.history_filter_all,
                            "topic" to R.string.history_filter_topics,
                            "node" to R.string.history_filter_nodes,
                        ).forEach { (kind, label) ->
                            FilterPill(stringResource(label), selected = state.kind == kind) { viewModel.setKind(kind) }
                        }
                    }
                    if (state.paused) {
                        Text(
                            stringResource(R.string.history_paused_note),
                            style = Type.body(13),
                            color = Nocturne.textSecondary,
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(Nocturne.surface)
                                .padding(12.dp),
                        )
                    }
                }
            }

            // 接着看: the first page only, and only on the unfiltered list.
            state.resume?.takeIf { state.kind == "all" && state.query.isBlank() }?.let { resume ->
                item(key = "resume") {
                    ResumeCard(resume) {
                        navigator.openTopic(resume.topicId, resume.readPostNumber.takeIf { it > 1 })
                    }
                }
            }

            when {
                state.isLoading && state.items.isEmpty() -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { NodelocLoader(height = 40.dp) }
                }
                state.items.isEmpty() -> item(key = "empty") {
                    val offline = state.error?.isOfflineError() == true
                    EmptyStateView(
                        icon = if (offline) Lucide.WifiOff else Lucide.History,
                        title = stringResource(
                            when {
                                offline -> R.string.error_offline
                                state.error != null -> R.string.error_action_failed
                                state.query.isNotBlank() || state.kind != "all" -> R.string.history_no_match
                                else -> R.string.history_empty
                            },
                        ),
                        retryLabel = if (state.error != null) stringResource(R.string.common_retry) else null,
                        onRetry = viewModel::load,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
                else -> {
                    // Items arrive newest first and already carry their group,
                    // so a header goes wherever the group changes.
                    state.items.groupBy { it.group }.forEach { (key, rows) ->
                        val group = state.groups.firstOrNull { it.key == key }
                        item(key = "group-$key") {
                            GroupHeader(groupTitle(key), group?.count ?: rows.size, onDelete = group?.let { { viewModel.removeGroup(it) } })
                        }
                        items(rows, key = { "h-${it.id}" }) { entry ->
                            HistoryRow(
                                entry,
                                onOpen = {
                                    when {
                                        entry.state != "ok" -> Unit
                                        entry.kind == "node" && entry.nodeSlug != null -> {
                                            val node = ServiceLocator.get.siteRepository.categoryBySlug(entry.nodeSlug)
                                            if (node != null) navigator.openNode(node.id, entry.nodeSlug)
                                        }
                                        entry.topicId != null -> navigator.openTopic(entry.topicId, entry.readPostNumber?.takeIf { it > 1 })
                                    }
                                },
                                onRemove = { viewModel.remove(entry) },
                            )
                        }
                    }
                    state.retentionDays?.let { days ->
                        item(key = "retention") {
                            Text(
                                stringResource(R.string.history_retention, days),
                                style = Type.body(12),
                                color = Nocturne.textTertiary,
                                modifier = Modifier.fillMaxWidth().padding(top = 20.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** today / yesterday / week / month, else `YYYY-MM` as the reader's own month name. */
@Composable
private fun groupTitle(key: String): String {
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    return when (key) {
    "today" -> stringResource(R.string.history_group_today)
    "yesterday" -> stringResource(R.string.history_group_yesterday)
    "week" -> stringResource(R.string.history_group_week)
    "month" -> stringResource(R.string.history_group_month)
    else -> runCatching {
        val month = java.time.YearMonth.parse(key)
        java.time.format.DateTimeFormatter
            .ofPattern(android.text.format.DateFormat.getBestDateTimePattern(locale, "yMMM"))
            .format(month.atDay(1))
    }.getOrDefault(key)
    }
}

@Composable
private fun GroupHeader(title: String, count: Int, onDelete: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = Space.page, end = 4.dp, top = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = Type.body(14, FontWeight.SemiBold), color = Nocturne.text)
        Text(
            "  " + stringResource(R.string.history_group_count, count),
            style = Type.body(13),
            color = Nocturne.textSecondary,
            modifier = Modifier.weight(1f),
        )
        if (onDelete != null) {
            Text(
                stringResource(R.string.history_delete_group),
                style = Type.body(13),
                color = Nocturne.textSecondary,
                modifier = Modifier.clip(CircleShape).clickable(onClick = onDelete).padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun ResumeCard(resume: ApiHistoryResume, onClick: () -> Unit) {
    Column(
        Modifier
            .padding(start = Space.page, end = Space.page, top = 12.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Nocturne.accent100)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(stringResource(R.string.history_resume_title), style = Type.body(12, FontWeight.SemiBold), color = Nocturne.accent700)
        Text(resume.title, style = Type.body(15, FontWeight.Bold), color = Nocturne.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(progressLine(resume.readPostNumber, resume.highestPostNumber, finished = false, newReplies = resume.newReplies), style = Type.body(12), color = Nocturne.textSecondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(entry: ApiHistoryItem, onOpen: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier
                .fillMaxWidth()
                // Long press for the menu: a swipe would fight the drawer's own.
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(horizontal = Space.page, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NodeSquare(entry.nodeName ?: entry.nodeSlug)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val meta = listOfNotNull(
                    entry.nodeSlug?.let { "n/$it" },
                    entry.author.takeIf { entry.kind == "topic" },
                    DiscourseFormat.clock(entry.viewedAt).takeIf { it.isNotEmpty() },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) Text(meta, style = Type.body(12), color = Nocturne.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val title = when {
                    entry.state == "deleted" -> stringResource(R.string.history_deleted_topic)
                    entry.state == "gone" && entry.kind == "node" -> stringResource(R.string.history_gone_node)
                    entry.state == "gone" -> stringResource(R.string.history_gone_topic)
                    entry.kind == "node" -> entry.nodeName ?: "n/${entry.nodeSlug}"
                    else -> entry.topicTitle.orEmpty()
                }
                Text(
                    title,
                    style = Type.body(15, if (entry.state == "ok") FontWeight.SemiBold else FontWeight.Normal),
                    color = if (entry.state == "ok") Nocturne.text else Nocturne.textTertiary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (entry.state == "ok") {
                    val line = when (entry.kind) {
                        "node" -> entry.topicsViewed.takeIf { it > 0 }?.let { stringResource(R.string.history_node_topics, it) }
                        else -> entry.highestPostNumber?.let {
                            progressLine(entry.readPostNumber ?: 0, it, entry.finished, entry.newReplies)
                        }
                    }
                    line?.let { Text(it, style = Type.body(12), color = Nocturne.textSecondary, maxLines = 1) }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.common_delete), color = Nocturne.danger) },
                onClick = {
                    menu = false
                    onRemove()
                },
            )
        }
    }
}

/** 看到 #2 楼，共 5 楼 · 3 条新回复; "共 5 楼" before any read; 看完了 when finished. */
@Composable
private fun progressLine(read: Int, highest: Int, finished: Boolean, newReplies: Int): String {
    val base = when {
        finished -> stringResource(R.string.history_finished)
        read > 0 -> stringResource(R.string.history_progress, read, highest)
        else -> stringResource(R.string.history_floors, highest)
    }
    return if (newReplies > 0) base + " · " + stringResource(R.string.history_new_replies, newReplies) else base
}

/** The node's initial on a tile; history rows carry no logo, only the node's name. */
@Composable
private fun NodeSquare(name: String?) {
    Box(
        Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Nocturne.accent100),
        contentAlignment = Alignment.Center,
    ) {
        Text(name?.take(1)?.uppercase() ?: "·", style = Type.body(15, FontWeight.Bold), color = Nocturne.accent700)
    }
}

@Composable
private fun HistorySearch(value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(CircleShape)
            .border(1.dp, Nocturne.divider, CircleShape)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Lucide.Search, null, tint = Nocturne.textSecondary, modifier = Modifier.size(18.dp))
        Box(Modifier.weight(1f)) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Type.body(15).copy(color = Nocturne.text),
                cursorBrush = SolidColor(Nocturne.accent),
                modifier = Modifier.fillMaxWidth(),
                decorationBox = { inner ->
                    if (value.isEmpty()) Text(stringResource(R.string.history_search), style = Type.body(15), color = Nocturne.textSecondary)
                    inner()
                },
            )
        }
    }
}
