package com.nodeloc.app.feature.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.WifiOff
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.EmptyStateView
import com.nodeloc.app.core.design.FilterPill
import com.nodeloc.app.core.design.HeaderIconButton
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.network.isOfflineError
import com.nodeloc.app.core.util.DiscourseFormat
import com.nodeloc.app.core.util.rethrowIfCancellation
import com.nodeloc.app.feature.moderation.ModScaffold
import com.nodeloc.app.feature.nav.Navigator
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TradesState(
    val tab: String = "bought",
    val status: String = "",
    val page: ApiTradeOrders? = null,
    val isLoading: Boolean = true,
    val error: Throwable? = null,
)

/** 我的交易: the reader's escrow orders (`GET /api/v1/trade-orders`). Acting on one happens on the site's order page. */
class TradesViewModel : ViewModel() {
    private val api = TradeOrdersApi(ServiceLocator.get.client.api)
    private val _state = MutableStateFlow(TradesState())
    val state: StateFlow<TradesState> = _state.asStateFlow()
    private var job: Job? = null

    fun load() {
        val (tab, status) = _state.value.let { it.tab to it.status }
        job?.cancel()
        job = viewModelScope.launch {
            _state.value = _state.value.copy(isLoading = true, error = null)
            try {
                _state.value = _state.value.copy(page = api.orders(tab, status), isLoading = false)
            } catch (error: Throwable) {
                error.rethrowIfCancellation()
                _state.value = _state.value.copy(isLoading = false, error = error)
            }
        }
    }

    fun selectTab(tab: String) {
        if (_state.value.tab == tab) return
        _state.value = _state.value.copy(tab = tab, status = "", page = null)
        load()
    }

    fun selectStatus(status: String) {
        if (_state.value.status == status) return
        _state.value = _state.value.copy(status = status, page = null)
        load()
    }
}

private val TRADE_TABS = listOf(
    "bought" to R.string.trades_tab_bought,
    "sold" to R.string.trades_tab_sold,
    "disputes" to R.string.trades_tab_disputes,
)

private val TRADE_STATUSES = listOf(
    "" to R.string.history_filter_all,
    "todo" to R.string.trades_status_todo,
    "pending_payment" to R.string.trades_status_pending_payment,
    "paid" to R.string.trades_status_paid,
    "shipped" to R.string.trades_status_shipped,
    "dispute" to R.string.trades_status_dispute,
    "completed" to R.string.trades_status_completed,
    "cancelled" to R.string.trades_status_cancelled,
)

@Composable
fun TradesScreen(navigator: Navigator) {
    val viewModel: TradesViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    var escrowInfo by remember { mutableStateOf(false) }
    val context = LocalContext.current

    LaunchedEffect(Unit) { viewModel.load() }

    if (escrowInfo) {
        AlertDialog(
            onDismissRequest = { escrowInfo = false },
            containerColor = Nocturne.bg,
            title = { Text(stringResource(R.string.trades_escrow_title), style = Type.heading(17), color = Nocturne.text) },
            text = { Text(stringResource(R.string.trades_escrow_body), style = Type.body(14), color = Nocturne.textSecondary) },
            confirmButton = {
                TextButton(onClick = { escrowInfo = false }) {
                    Text(stringResource(R.string.trades_got_it), color = Nocturne.accent)
                }
            },
        )
    }

    ModScaffold(
        stringResource(R.string.sidebar_trades),
        navigator::back,
        actions = {
            HeaderIconButton(Lucide.Info, stringResource(R.string.trades_escrow_info), onClick = { escrowInfo = true })
        },
    ) {
        val page = state.page
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Space.page, end = Space.page, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "tabs") {
                // 我买的 / 我卖的 / 纠纷, each with the orders waiting on the reader.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TRADE_TABS.forEach { (key, label) ->
                        FilterPill(
                            stringResource(label),
                            selected = state.tab == key,
                            count = page?.counts?.get(key)?.takeIf { it > 0 },
                        ) { viewModel.selectTab(key) }
                    }
                }
            }
            page?.summary?.pendingPayoutCents?.takeIf { it > 0 }?.let { payout ->
                item(key = "payout") {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, Nocturne.divider, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                    ) {
                        Text(stringResource(R.string.trades_pending_payout), style = Type.body(13), color = Nocturne.textSecondary)
                        Text(yuan(payout), style = Type.heading(24, FontWeight.Bold), color = Nocturne.text)
                    }
                }
            }
            page?.summary?.todoTotal?.takeIf { it > 0 }?.let { todo ->
                item(key = "todo") {
                    Text(
                        stringResource(R.string.trades_todo_banner, todo),
                        style = Type.body(14, FontWeight.SemiBold),
                        color = Nocturne.warning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Nocturne.warningBg)
                            .padding(12.dp),
                    )
                }
            }
            if (state.tab != "disputes") {
                item(key = "statuses") {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TRADE_STATUSES.forEach { (key, label) ->
                            FilterPill(stringResource(label), selected = state.status == key) { viewModel.selectStatus(key) }
                        }
                    }
                }
            }
            when {
                state.isLoading && page == null -> item(key = "loading") {
                    Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) { NodelocLoader(height = 40.dp) }
                }
                page == null || page.orders.isEmpty() -> item(key = "empty") {
                    val offline = state.error?.isOfflineError() == true
                    EmptyStateView(
                        icon = if (offline) Lucide.WifiOff else Lucide.ArrowLeftRight,
                        title = stringResource(
                            when {
                                offline -> R.string.error_offline
                                state.error != null -> R.string.error_action_failed
                                else -> R.string.trades_empty
                            },
                        ),
                        retryLabel = if (state.error != null) stringResource(R.string.common_retry) else null,
                        onRetry = viewModel::load,
                        modifier = Modifier.padding(top = 32.dp),
                    )
                }
                else -> items(page.orders, key = { it.id }) { order ->
                    // Paying, shipping, confirming and disputes all live on the
                    // site's order page; the list is the way in.
                    OrderCard(order) { navigator.openUrl(context, "${DiscourseConfig.BASE_URL}/trades?order=${order.id}") }
                }
            }
        }
    }
}

@Composable
private fun OrderCard(order: ApiTradeOrder, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(if (order.todo) 1.5.dp else 1.dp, if (order.todo) Nocturne.accent else Nocturne.divider, shape)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(statusTitle(order.status), Nocturne.warning, Nocturne.warningBg)
            Text(order.title, style = Type.body(16, FontWeight.Bold), color = Nocturne.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (order.todo) Chip(stringResource(R.string.trades_todo_badge), Nocturne.accent700, Nocturne.accent100)
            val time = order.createdAt?.let { " · " + DiscourseFormat.relative(it) }.orEmpty()
            Text(stringResource(R.string.trades_order_number, order.id) + time, style = Type.body(12), color = Nocturne.textSecondary)
        }
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Nocturne.surface).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val seller = order.role == "seller"
            (if (seller) order.buyer else order.seller)?.let { other ->
                Text(
                    stringResource(if (seller) R.string.trades_buyer else R.string.trades_seller, other),
                    style = Type.body(14, FontWeight.SemiBold),
                    color = Nocturne.accent,
                )
            }
            Row {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.trades_qty_price), style = Type.body(12), color = Nocturne.textSecondary)
                    Text("${order.quantity ?: 1} × ${yuan(order.unitPriceCents ?: 0)}", style = Type.body(15, FontWeight.Bold), color = Nocturne.text)
                }
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.trades_amount), style = Type.body(12), color = Nocturne.textSecondary)
                    // What the buyer pays when they also pay the fee; the goods otherwise.
                    Text(yuan(order.totalCents ?: order.amountCents ?: 0), style = Type.body(15, FontWeight.Bold), color = Nocturne.text)
                }
            }
        }
        Text(
            stringResource(R.string.trades_view) + " ›",
            style = Type.body(14, FontWeight.Bold),
            color = Nocturne.accent,
            modifier = Modifier.align(Alignment.End),
        )
    }
}

@Composable
private fun Chip(text: String, ink: androidx.compose.ui.graphics.Color, ground: androidx.compose.ui.graphics.Color) {
    Text(
        text,
        style = Type.body(12, FontWeight.Bold),
        color = ink,
        maxLines = 1,
        modifier = Modifier.height(22.dp).clip(CircleShape).background(ground).padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun statusTitle(status: String): String = when (status) {
    "pending_payment" -> stringResource(R.string.trades_status_pending_payment)
    "paid" -> stringResource(R.string.trades_status_paid)
    "shipped" -> stringResource(R.string.trades_status_shipped)
    "completed" -> stringResource(R.string.trades_status_completed)
    "cancelled", "closed" -> stringResource(R.string.trades_status_cancelled)
    "disputed" -> stringResource(R.string.trades_state_disputed)
    "resolved" -> stringResource(R.string.trades_state_resolved)
    else -> status
}
