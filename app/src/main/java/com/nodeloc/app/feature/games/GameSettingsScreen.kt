package com.nodeloc.app.feature.games

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Gamepad2
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Trash2
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.ConfirmDialog
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.SettingsNavRow
import com.nodeloc.app.core.design.SettingsPickerRow
import com.nodeloc.app.core.design.SettingsRowDivider
import com.nodeloc.app.core.design.SettingsSection
import com.nodeloc.app.core.design.SettingsValueRow
import com.nodeloc.app.core.design.ToastCenter
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.util.runCatchingCancellable
import com.nodeloc.app.feature.moderation.ModTopBar
import com.nodeloc.app.feature.nav.Navigator
import com.nodeloc.app.feature.settings.SettingsScaffold
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/*
 * 设置 › 小游戏 (§4.2, §9.3): the game wallet and today's limits, the
 * reader's own caps and pausing staked tables, and the package cache. The
 * server enforces every limit; this page only says what it will do.
 */

data class GameSettingsState(
    val wallet: GameWallet? = null,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val loadFailed: Boolean = false,
)

class GameSettingsViewModel : ViewModel() {
    private val api = GamesApi(ServiceLocator.get.client.api)
    private val _state = MutableStateFlow(GameSettingsState())
    val state: StateFlow<GameSettingsState> = _state.asStateFlow()

    fun load() {
        if (!ServiceLocator.get.client.auth.isAuthenticated || !GameFlags.enabled.value) return
        _state.value = _state.value.copy(loading = true)
        viewModelScope.launch {
            runCatchingCancellable { api.wallet() }
                .onSuccess { _state.value = _state.value.copy(wallet = it, loading = false, loadFailed = false) }
                // Said in place: an error toast for a page that just opened is noise.
                .onFailure { _state.value = _state.value.copy(loading = false, loadFailed = true) }
        }
    }

    fun save(input: GameSelfLimitInput) {
        _state.value = _state.value.copy(saving = true)
        viewModelScope.launch {
            runCatchingCancellable { api.setSelfLimits(input) }
                .onSuccess {
                    _state.value = _state.value.copy(wallet = it, saving = false)
                    ToastCenter.show(R.string.game_saved)
                }
                .onFailure {
                    _state.value = _state.value.copy(saving = false)
                    ToastCenter.showError(it)
                }
        }
    }

    /** The change on top of what is set now: the endpoint takes the whole set every time. */
    fun input(
        stakeCap: Long? = UNCHANGED,
        netLossCap: Long? = UNCHANGED,
        pauseDays: Int = 0,
    ): GameSelfLimitInput {
        val limits = _state.value.wallet?.selfLimits
        return GameSelfLimitInput(
            stakeCap = if (stakeCap == UNCHANGED) limits?.pendingStakeCap ?: limits?.stakeCap else stakeCap,
            netLossCap = if (netLossCap == UNCHANGED) limits?.pendingNetLossCap ?: limits?.netLossCap else netLossCap,
            pauseDays = pauseDays,
        )
    }

    companion object {
        /** A cap the caller isn't changing; caps are positive, so -1 can't be a real one. */
        const val UNCHANGED = -1L
    }
}

private fun formatInstant(raw: String?): String? = parseInstant(raw)?.let {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(it)
}

@Composable
fun GameSettingsScreen(navigator: Navigator) {
    val viewModel: GameSettingsViewModel = viewModel()
    val state by viewModel.state.collectAsState()
    val enabled by GameFlags.enabled.collectAsState()
    val signedIn by ServiceLocator.get.session.isSignedIn.collectAsState()
    var pauseDays by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(signedIn, enabled) { viewModel.load() }

    SettingsScaffold(
        title = stringResource(R.string.game_settings_title),
        onBack = navigator::back,
        saving = state.saving,
    ) {
        if (signedIn && enabled) {
            WalletSection(state, onHistory = navigator::openGameEnergyHistory)
            LimitsSection(state, viewModel, onPause = { pauseDays = it })
        }
        CacheSection()
    }

    pauseDays?.let { days ->
        ConfirmDialog(
            title = stringResource(R.string.game_pause_confirm_title, days),
            body = stringResource(R.string.game_pause_confirm_message),
            confirmLabel = stringResource(R.string.game_pause),
            onConfirm = {
                pauseDays = null
                viewModel.save(viewModel.input(pauseDays = days))
            },
            onDismiss = { pauseDays = null },
        )
    }
}

@Composable
private fun WalletSection(state: GameSettingsState, onHistory: () -> Unit) {
    SettingsSection(title = stringResource(R.string.game_label_game_energy), footer = stringResource(R.string.game_wallet_footer)) {
        val wallet = state.wallet
        if (wallet == null) {
            Text(
                stringResource(
                    when {
                        state.loading -> R.string.game_loading_short
                        state.loadFailed -> R.string.game_wallet_failed
                        else -> R.string.game_no_data
                    },
                ),
                style = Type.body(14),
                color = Nocturne.textTertiary,
                modifier = Modifier.padding(16.dp),
            )
            return@SettingsSection
        }
        val l = wallet.limits
        SettingsValueRow(stringResource(R.string.game_label_balance_short), wallet.balance.toString())
        wallet.withdrawable?.let {
            SettingsRowDivider()
            SettingsValueRow(stringResource(R.string.game_label_withdrawable), it.toString())
        }
        SettingsRowDivider()
        SettingsValueRow(stringResource(R.string.game_today_stake), "${l.stakeToday} / ${l.stakeCap}")
        SettingsRowDivider()
        SettingsValueRow(stringResource(R.string.game_today_loss), "${l.netLossToday} / ${l.netLossCap}")
        SettingsRowDivider()
        SettingsValueRow(stringResource(R.string.game_today_deposit), "${l.depositToday} / ${l.depositCap}")
        if (l.withdrawEnabled == true && l.withdrawCap != null) {
            SettingsRowDivider()
            SettingsValueRow(stringResource(R.string.game_today_withdraw), "${l.withdrawToday ?: 0} / ${l.withdrawCap}")
        }
        SettingsRowDivider()
        SettingsNavRow(stringResource(R.string.game_energy_history), onClick = onHistory)
    }
}

@Composable
private fun LimitsSection(state: GameSettingsState, viewModel: GameSettingsViewModel, onPause: (Int) -> Unit) {
    val wallet = state.wallet ?: return
    val limits = wallet.selfLimits
    val stakePlatform = wallet.platformCaps?.stakeCap ?: 5_000L
    val lossPlatform = wallet.platformCaps?.netLossCap ?: 1_000L
    val stakeOptions: List<Long?> = listOf<Long?>(null) + listOf(2_000L, 1_000L, 500L, 200L, 100L).filter { it < stakePlatform }
    val lossOptions: List<Long?> = listOf<Long?>(null) + listOf(500L, 200L, 100L, 50L).filter { it < lossPlatform }
    val footer = buildList {
        add(stringResource(R.string.game_limits_footer))
        formatInstant(limits?.pendingRaiseAt)?.let { add(stringResource(R.string.game_limits_pending, it)) }
    }.joinToString("\n")

    SettingsSection(title = stringResource(R.string.game_limits_title), footer = footer) {
        SettingsPickerRow(
            title = stringResource(R.string.game_limit_stake),
            options = stakeOptions,
            selected = limits?.stakeCap,
            label = { it?.toString() ?: stringResource(R.string.game_limit_default, stakePlatform) },
        ) { if (!state.saving) viewModel.save(viewModel.input(stakeCap = it)) }
        SettingsRowDivider()
        SettingsPickerRow(
            title = stringResource(R.string.game_limit_loss),
            options = lossOptions,
            selected = limits?.netLossCap,
            label = { it?.toString() ?: stringResource(R.string.game_limit_default, lossPlatform) },
        ) { if (!state.saving) viewModel.save(viewModel.input(netLossCap = it)) }
        SettingsRowDivider()
        if (wallet.isPaused) {
            SettingsValueRow(
                stringResource(R.string.game_paused_until),
                formatInstant(wallet.pausedUntil ?: limits?.pausedUntil).orEmpty(),
            )
        } else {
            // A picker whose choice is confirmed before anything is sent.
            SettingsPickerRow(
                title = stringResource(R.string.game_pause),
                options = listOf(1, 7, 30),
                // Not one of the options: nothing is paused, so the row shows no value.
                selected = 0,
                label = { if (it == 0) "" else pluralDays(it) },
            ) { days -> if (!state.saving) onPause(days) }
        }
    }
}

@Composable
private fun pluralDays(days: Int): String =
    androidx.compose.ui.res.pluralStringResource(R.plurals.game_days, days, days)

@Composable
private fun CacheSection() {
    val context = LocalContext.current
    // Re-read when a package is added, removed or starts running.
    val version by GamePackageManager.version.collectAsState()
    val installed = remember(version) { GamePackageManager.installed }
    val total = remember(version) { GamePackageManager.totalBytes }
    var confirmClearAll by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<String?>(null) }

    SettingsSection(
        title = stringResource(R.string.game_cache_title),
        footer = stringResource(R.string.game_cache_footer, Formatter.formatShortFileSize(context, total)),
    ) {
        if (installed.isEmpty()) {
            Text(
                stringResource(R.string.game_cache_empty),
                style = Type.body(14),
                color = Nocturne.textTertiary,
                modifier = Modifier.padding(16.dp),
            )
        }
        installed.forEachIndexed { index, (slug, record) ->
            if (index > 0) SettingsRowDivider()
            val running = GamePackageManager.isRunning(slug)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(GameGate.name(context, slug) ?: slug, style = Type.body(15), color = Nocturne.text)
                    Text(
                        stringResource(
                            R.string.game_cache_row,
                            record.version ?: record.build.toString(),
                            Formatter.formatShortFileSize(context, record.bytes + (record.pendingBytes ?: 0)),
                        ),
                        style = Type.body(12),
                        color = Nocturne.textTertiary,
                    )
                }
                if (running) {
                    Text(stringResource(R.string.game_cache_running), style = Type.body(12), color = Nocturne.textTertiary)
                } else {
                    val label = stringResource(R.string.common_delete)
                    Icon(
                        Lucide.Trash2,
                        label,
                        tint = Nocturne.danger,
                        modifier = Modifier.size(18.dp).clickable { removing = slug },
                    )
                }
            }
        }
        if (installed.isNotEmpty()) {
            SettingsRowDivider()
            SettingsNavRow(
                stringResource(R.string.game_cache_clear_all),
                icon = Lucide.Trash2,
                tint = Nocturne.danger,
            ) { confirmClearAll = true }
        }
    }

    if (confirmClearAll) {
        ConfirmDialog(
            title = stringResource(R.string.game_cache_clear_all_title),
            body = stringResource(R.string.game_cache_clear_all_message),
            confirmLabel = stringResource(R.string.game_clear),
            onConfirm = {
                confirmClearAll = false
                GamePackageManager.removeAll()
            },
            onDismiss = { confirmClearAll = false },
        )
    }
    removing?.let { slug ->
        ConfirmDialog(
            title = stringResource(R.string.game_cache_remove_title),
            body = stringResource(R.string.game_cache_remove_message),
            confirmLabel = stringResource(R.string.common_delete),
            onConfirm = {
                removing = null
                GamePackageManager.remove(slug)
            },
            onDismiss = { removing = null },
        )
    }
}

// --------------------------------------------------------------------- history

/** One game's ledger (that game plus the wallet's own entries), or every game's. */
class GameEnergyHistoryViewModel : ViewModel() {
    private val api = GamesApi(ServiceLocator.get.client.api)
    private val _entries = MutableStateFlow<List<GameWalletHistory.Entry>>(emptyList())
    val entries: StateFlow<List<GameWalletHistory.Entry>> = _entries.asStateFlow()
    private val _loading = MutableStateFlow(false)
    val loading: StateFlow<Boolean> = _loading.asStateFlow()
    private val _failed = MutableStateFlow(false)
    val failed: StateFlow<Boolean> = _failed.asStateFlow()
    private val _done = MutableStateFlow(false)
    val done: StateFlow<Boolean> = _done.asStateFlow()
    private var cursor: String? = null
    private var game: String? = null
    private var started = false

    fun start(game: String?) {
        if (started) return
        started = true
        this.game = game
        loadMore()
    }

    fun loadMore() {
        if (_loading.value || _done.value) return
        _loading.value = true
        _failed.value = false
        viewModelScope.launch {
            runCatchingCancellable { api.history(game, cursor = cursor) }
                .onSuccess { page ->
                    _entries.value = (_entries.value + page.entries).distinctBy { it.id }
                    cursor = page.nextCursor
                    _done.value = page.nextCursor == null
                }
                .onFailure { _failed.value = true }
            _loading.value = false
        }
    }
}

@Composable
fun GameEnergyHistoryList(game: String?, modifier: Modifier = Modifier) {
    val viewModel: GameEnergyHistoryViewModel = viewModel(key = "game-history-${game ?: "all"}")
    val entries by viewModel.entries.collectAsState()
    val loading by viewModel.loading.collectAsState()
    val failed by viewModel.failed.collectAsState()
    val done by viewModel.done.collectAsState()
    LaunchedEffect(game) { viewModel.start(game) }

    LazyColumn(modifier.fillMaxSize()) {
        items(entries, key = { it.id }) { entry ->
            HistoryRow(entry)
            if (entry.id == entries.lastOrNull()?.id) LaunchedEffect(entry.id) { viewModel.loadMore() }
        }
        item(key = "foot") {
            Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
                when {
                    loading -> NodelocLoader(height = 20.dp, tint = Nocturne.accent)
                    failed -> Text(
                        stringResource(R.string.game_history_retry),
                        style = Type.body(13),
                        color = Nocturne.accent,
                        modifier = Modifier.clickable(onClick = viewModel::loadMore),
                    )
                    entries.isEmpty() -> Text(stringResource(R.string.game_history_empty), style = Type.body(13), color = Nocturne.textTertiary)
                    done -> Text(stringResource(R.string.game_history_end), style = Type.body(12), color = Nocturne.textTertiary)
                }
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: GameWalletHistory.Entry) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(entry.label.ifEmpty { entry.kind }, style = Type.body(15, FontWeight.SemiBold), color = Nocturne.text)
            val parts = listOfNotNull(
                formatInstant(entry.createdAt),
                entry.game?.name,
                entry.withdrawableAfter?.let { stringResource(R.string.game_history_withdrawable, it) },
            )
            Text(parts.joinToString(" · "), style = Type.body(12), color = Nocturne.textTertiary)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (entry.amount > 0) "+${entry.amount}" else entry.amount.toString(),
                style = Type.body(16, FontWeight.Bold),
                color = if (entry.amount > 0) Nocturne.accent else Nocturne.text,
            )
            Text(stringResource(R.string.game_history_balance, entry.balanceAfter), style = Type.body(12), color = Nocturne.textTertiary)
        }
    }
}

/** 游戏能量明细 as a page of its own, from the energy page and 设置 › 小游戏. */
@Composable
fun GameEnergyHistoryScreen(navigator: Navigator) {
    Column(Modifier.fillMaxSize().background(Nocturne.bg)) {
        ModTopBar(stringResource(R.string.game_energy_history), navigator::back)
        GameEnergyHistoryList(game = null, modifier = Modifier.weight(1f))
    }
}

/**
 * The game wallet's balance under the energy page's hero, a way to its
 * ledger. Only once there is a balance to show: no flag, no account or no
 * wallet means no line.
 */
@Composable
fun GameEnergyLine(onClick: () -> Unit) {
    val enabled by GameFlags.enabled.collectAsState()
    val signedIn by ServiceLocator.get.session.isSignedIn.collectAsState()
    var balance by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(enabled, signedIn) {
        balance = if (enabled && signedIn) {
            runCatchingCancellable { GamesApi(ServiceLocator.get.client.api).wallet().balance }.getOrNull()
        } else {
            null
        }
    }
    val value = balance ?: return
    Row(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Nocturne.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Lucide.Gamepad2, null, tint = Nocturne.accent, modifier = Modifier.size(16.dp))
        Text(stringResource(R.string.game_label_game_energy), style = Type.body(14), color = Nocturne.text, modifier = Modifier.weight(1f))
        Text(value.toString(), style = Type.body(14, FontWeight.SemiBold), color = Nocturne.text)
        Icon(Lucide.ChevronRight, null, tint = Nocturne.textTertiary, modifier = Modifier.size(16.dp))
    }
}
