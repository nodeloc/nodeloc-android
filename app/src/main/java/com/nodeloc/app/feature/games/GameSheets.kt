package com.nodeloc.app.feature.games

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Minus
import com.composables.icons.lucide.Plus
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.PrimaryButton
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.SecondaryButton
import com.nodeloc.app.core.design.Type

/*
 * The confirmations a game can ask for but never draw (§6.4, §9.4): paying
 * an order, sitting at a staked table, moving community energy in and
 * withdrawable game energy back out. The app draws them over the web view,
 * so the game can neither fake nor hide them, and the amount is always
 * picked here. Dismissing a sheet is cancelling it.
 */

@Composable
fun GameEnergySheets(session: GameSession) {
    var historyOpen by remember { mutableStateOf(false) }
    session.paymentPrompt?.let { prompt ->
        PaymentSheet(session.launch.name, prompt, session::finishPayment)
    }
    session.stakePrompt?.let { prompt ->
        StakeSheet(session.launch.name, prompt, session::finishStake)
    }
    session.depositPrompt?.let { prompt ->
        DepositSheet(prompt, onHistory = { historyOpen = true }, onFinish = session::finishDeposit)
    }
    session.withdrawPrompt?.let { prompt ->
        WithdrawSheet(prompt, onHistory = { historyOpen = true }, onFinish = session::finishWithdraw)
    }
    if (historyOpen) {
        GameEnergyHistorySheet(game = session.slug) { historyOpen = false }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EnergySheet(
    title: String,
    confirm: String,
    confirmEnabled: Boolean,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onCancel,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Nocturne.bg,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, style = Type.heading(19, FontWeight.Bold), color = Nocturne.text)
            content()
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.common_cancel), modifier = Modifier.weight(1f), block = true, onClick = onCancel)
                PrimaryButton(confirm, modifier = Modifier.weight(1f), block = true, enabled = confirmEnabled, onClick = onConfirm)
            }
        }
    }
}

@Composable
private fun InfoCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(Nocturne.surface).padding(horizontal = 16.dp, vertical = 6.dp),
        content = content,
    )
}

@Composable
private fun InfoRow(label: String, value: String, strong: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = Type.body(14), color = Nocturne.textSecondary, modifier = Modifier.weight(1f))
        Text(value, style = Type.body(14, if (strong) FontWeight.Bold else FontWeight.Normal), color = Nocturne.text)
    }
}

@Composable
private fun Note(text: String, danger: Boolean = false) {
    Text(text, style = Type.body(12), color = if (danger) Nocturne.danger else Nocturne.textTertiary)
}

@Composable
private fun energy(amount: Long): String = stringResource(R.string.game_energy_amount, amount)

/** §6.4: the game, what for, how much, and the balance it comes out of. */
@Composable
private fun PaymentSheet(gameName: String, prompt: GamePaymentPrompt, onFinish: (Boolean) -> Unit) {
    val insufficient = (prompt.balance ?: Long.MAX_VALUE) < prompt.order.amount
    val kind = when (prompt.order.kind) {
        "ticket" -> stringResource(R.string.game_order_ticket)
        "item" -> stringResource(R.string.game_order_item)
        "stake" -> stringResource(R.string.game_order_stake)
        else -> prompt.order.kind
    }
    EnergySheet(
        title = stringResource(R.string.game_pay_title),
        confirm = stringResource(R.string.game_pay_title),
        confirmEnabled = !insufficient,
        onCancel = { onFinish(false) },
        onConfirm = { onFinish(true) },
    ) {
        InfoCard {
            InfoRow(stringResource(R.string.game_label_game), gameName)
            InfoRow(stringResource(R.string.game_label_purpose), prompt.order.title ?: kind)
            InfoRow(stringResource(R.string.game_label_amount), energy(prompt.order.amount), strong = true)
            prompt.balance?.let { InfoRow(stringResource(R.string.game_label_balance), energy(it)) }
        }
        Note(
            stringResource(if (insufficient) R.string.game_pay_insufficient else R.string.game_energy_rule),
            danger = insufficient,
        )
    }
}

/**
 * §9.4 下注场入座确认: the base stake, the most one hand can lose, and what is
 * left of today's limits. "Don't ask again" holds for this base stake until
 * the game is closed.
 */
@Composable
private fun StakeSheet(gameName: String, prompt: GameStakePrompt, onFinish: (Boolean?) -> Unit) {
    var skipNextTime by remember { mutableStateOf(false) }
    EnergySheet(
        title = stringResource(R.string.game_stake_title),
        confirm = stringResource(R.string.game_stake_sit),
        confirmEnabled = !prompt.blocked,
        onCancel = { onFinish(null) },
        onConfirm = { onFinish(skipNextTime) },
    ) {
        InfoCard {
            InfoRow(stringResource(R.string.game_label_game), gameName)
            prompt.title?.let { InfoRow(stringResource(R.string.game_label_table), it) }
            InfoRow(stringResource(R.string.game_label_base), energy(prompt.base), strong = true)
            InfoRow(stringResource(R.string.game_label_max_loss), energy(prompt.cap))
            prompt.wallet?.let { InfoRow(stringResource(R.string.game_label_balance), energy(it.balance)) }
        }
        if (prompt.wallet != null) {
            Text(stringResource(R.string.game_today_remaining), style = Type.body(13, FontWeight.SemiBold), color = Nocturne.text)
            InfoCard {
                prompt.remainingStake?.let { InfoRow(stringResource(R.string.game_remaining_stake), it.toString()) }
                prompt.remainingLoss?.let { InfoRow(stringResource(R.string.game_remaining_loss), it.toString()) }
            }
        }
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Checkbox) { skipNextTime = !skipNextTime },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = skipNextTime,
                onCheckedChange = { skipNextTime = it },
                colors = CheckboxDefaults.colors(checkedColor = Nocturne.accent),
            )
            Text(stringResource(R.string.game_stake_remember), style = Type.body(14), color = Nocturne.text)
        }
        val footer = when {
            prompt.wallet?.isPaused == true -> R.string.game_stake_paused
            prompt.isOverLimits -> R.string.game_stake_over_limits
            prompt.isShortOfBalance -> R.string.game_stake_short
            else -> R.string.game_stake_rule
        }
        Note(stringResource(footer), danger = prompt.blocked)
    }
}

/** −/+ with the amount between, in steps of 10 once there is room for them. */
@Composable
private fun AmountStepper(label: String, amount: Long, range: LongRange, onChange: (Long) -> Unit) {
    val step = if (range.last >= 100) 10L else 1L
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.lg)).background(Nocturne.surface).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = Type.body(15, FontWeight.SemiBold), color = Nocturne.text, modifier = Modifier.weight(1f))
        StepButton(Lucide.Minus, enabled = amount > range.first) { onChange((amount - step).coerceIn(range)) }
        Text(
            amount.toString(),
            style = Type.body(16, FontWeight.Bold),
            color = Nocturne.text,
            modifier = Modifier.padding(horizontal = 14.dp),
        )
        StepButton(Lucide.Plus, enabled = amount < range.last) { onChange((amount + step).coerceIn(range)) }
    }
}

@Composable
private fun StepButton(icon: androidx.compose.ui.graphics.vector.ImageVector, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (enabled) Nocturne.selected else Nocturne.neutral200)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (enabled) Nocturne.accent else Nocturne.textTertiary, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun HistoryLink(onClick: () -> Unit) {
    Text(
        stringResource(R.string.game_energy_history),
        style = Type.body(14, FontWeight.SemiBold),
        color = Nocturne.accent,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 4.dp),
    )
}

/** §9.4: community energy into the game wallet. */
@Composable
private fun DepositSheet(prompt: GameDepositPrompt, onHistory: () -> Unit, onFinish: (Long?) -> Unit) {
    var amount by remember { mutableLongStateOf(minOf(100L, prompt.maximum)) }
    EnergySheet(
        title = stringResource(R.string.game_deposit_title),
        confirm = stringResource(R.string.common_confirm),
        confirmEnabled = prompt.maximum > 0 && amount > 0,
        onCancel = { onFinish(null) },
        onConfirm = { onFinish(amount) },
    ) {
        InfoCard {
            InfoRow(stringResource(R.string.game_label_community_energy), prompt.communityBalance.toString())
            InfoRow(stringResource(R.string.game_label_game_energy), prompt.walletBalance.toString())
            InfoRow(stringResource(R.string.game_deposit_remaining), maxOf(0L, prompt.remainingToday).toString())
        }
        if (prompt.maximum > 0) {
            AmountStepper(stringResource(R.string.game_deposit_amount), amount, 1L..prompt.maximum) { amount = it }
            Note(stringResource(R.string.game_deposit_rule))
        } else {
            Note(stringResource(if (prompt.remainingToday <= 0) R.string.game_deposit_cap_used else R.string.game_deposit_insufficient), danger = true)
        }
        HistoryLink(onHistory)
    }
}

/** 兑回: withdrawable game energy back to community energy, 1:1. */
@Composable
private fun WithdrawSheet(prompt: GameWithdrawPrompt, onHistory: () -> Unit, onFinish: (Long?) -> Unit) {
    val canWithdraw = prompt.maximum >= prompt.minimum
    var amount by remember { mutableLongStateOf(minOf(maxOf(prompt.minimum, minOf(100L, prompt.maximum)), prompt.maximum)) }
    EnergySheet(
        title = stringResource(R.string.game_withdraw_title),
        confirm = stringResource(R.string.game_withdraw_confirm),
        confirmEnabled = canWithdraw && amount >= prompt.minimum,
        onCancel = { onFinish(null) },
        onConfirm = { onFinish(amount) },
    ) {
        InfoCard {
            InfoRow(stringResource(R.string.game_label_game_energy), prompt.walletBalance.toString())
            InfoRow(stringResource(R.string.game_label_withdrawable), prompt.withdrawable.toString())
            InfoRow(stringResource(R.string.game_withdraw_remaining), maxOf(0L, prompt.remainingToday).toString())
        }
        if (canWithdraw) {
            AmountStepper(stringResource(R.string.game_withdraw_amount), amount, prompt.minimum..prompt.maximum) { amount = it }
            Note(
                stringResource(R.string.game_withdraw_rule) +
                    if (prompt.lockDays > 0) stringResource(R.string.game_withdraw_lock, prompt.lockDays) else "",
            )
        } else {
            val reason = when {
                prompt.remainingToday <= 0 -> stringResource(R.string.game_withdraw_cap_used)
                prompt.withdrawable < prompt.minimum -> stringResource(R.string.game_withdraw_short, prompt.minimum)
                else -> stringResource(R.string.game_withdraw_today_short, prompt.minimum)
            }
            Note(reason, danger = true)
            Note(stringResource(R.string.game_withdraw_which))
        }
        HistoryLink(onHistory)
    }
}

/** The ledger in a sheet, for the game screen, which has no navigation of its own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GameEnergyHistorySheet(game: String?, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Nocturne.bg,
    ) {
        Column(Modifier.fillMaxWidth().height(520.dp)) {
            Text(
                stringResource(R.string.game_energy_history),
                style = Type.heading(17, FontWeight.Bold),
                color = Nocturne.text,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            GameEnergyHistoryList(game)
        }
    }
}
