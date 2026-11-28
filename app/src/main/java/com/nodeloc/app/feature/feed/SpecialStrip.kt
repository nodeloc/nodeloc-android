package com.nodeloc.app.feature.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ArrowLeftRight
import com.composables.icons.lucide.ChartNoAxesColumn
import com.composables.icons.lucide.Gift
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Mail
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.TopicSpecial
import com.nodeloc.app.core.util.DiscourseFormat
import java.time.Duration
import java.time.Instant

/*
 * The special-post status in topic lists (design V324, Android 日常 5–7): a
 * strip under the title in the expanded and card lists, a chip in the compact
 * list's meta line. One line of the essentials, one of detail, a progress bar
 * for polls and red envelopes, and the call to action on the right. Ended ones
 * (drawn, closed, emptied, sold) go grey and lose the button, or, for a
 * lottery or a poll, offer 看结果.
 */

private data class Tone(val ink: Color, val ground: Color)

@Composable
private fun tone(s: TopicSpecial): Tone = when {
    s.ended -> Tone(Nocturne.textSecondary, Nocturne.surface)
    s.kind == "lottery" -> Tone(Nocturne.lotteryInk, Nocturne.lotteryBg)
    s.kind == "poll" -> Tone(Nocturne.pollInk, Nocturne.pollBg)
    s.kind == "red_envelope" -> Tone(Nocturne.envelopeInk, Nocturne.envelopeBg)
    else -> Tone(Nocturne.tradeInk, Nocturne.tradeBg)
}

private fun icon(s: TopicSpecial): ImageVector = when (s.kind) {
    "lottery" -> Lucide.Gift
    "poll" -> Lucide.ChartNoAxesColumn
    "red_envelope" -> Lucide.Mail
    else -> Lucide.ArrowLeftRight
}

@Composable
private fun kindLabel(s: TopicSpecial): String = stringResource(
    when (s.kind) {
        "lottery" -> R.string.special_kind_lottery
        "poll" -> R.string.special_kind_poll
        "red_envelope" -> R.string.special_kind_envelope
        else -> R.string.special_kind_trade
    },
)

/** The strip, for the expanded and card lists. Tapping anywhere opens the topic, where the real control is. */
@Composable
fun SpecialStrip(special: TopicSpecial, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val tone = tone(special)
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(tone.ground)
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(Nocturne.bg),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon(special), null, tint = tone.ink, modifier = Modifier.size(17.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                headline(special),
                style = Type.body(13, FontWeight.Bold),
                color = tone.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            detail(special)?.let {
                Text(it, style = Type.body(12), color = Nocturne.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            progress(special)?.let { fraction ->
                Box(
                    Modifier
                        .padding(top = 5.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Nocturne.bg.copy(alpha = 0.7f)),
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(tone.ink))
                }
            }
        }
        action(special)?.let { label ->
            Text(
                label,
                style = Type.body(13, FontWeight.Bold),
                color = tone.ink,
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Nocturne.bg)
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }
    }
}

/** The compact list's version: one chip in the meta line, "抽奖 · 还剩 2 天". */
@Composable
fun SpecialChip(special: TopicSpecial, modifier: Modifier = Modifier) {
    val tone = tone(special)
    Row(
        modifier
            .height(18.dp)
            .clip(CircleShape)
            .background(tone.ground)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon(special), null, tint = tone.ink, modifier = Modifier.size(11.dp))
        Text(
            kindLabel(special) + " · " + chipDetail(special),
            style = Type.body(12, FontWeight.Bold),
            color = tone.ink,
            maxLines = 1,
        )
    }
}

// ------------------------------------------------------------------ the words

@Composable
private fun headline(s: TopicSpecial): String {
    val parts = mutableListOf(kindLabel(s))
    when (s.kind) {
        "lottery" -> {
            s.prize?.let(parts::add)
            s.participants?.let { parts += stringResource(R.string.special_participants, DiscourseFormat.count(it)) }
        }
        "poll" -> {
            s.voters?.let { parts += stringResource(R.string.special_voters, DiscourseFormat.count(it)) }
            parts += stringResource(if (s.multiple) R.string.special_multiple else R.string.special_single)
        }
        "red_envelope" -> {
            s.total?.let { parts += stringResource(R.string.special_energy, DiscourseFormat.count(it)) }
            s.count?.let { parts += stringResource(R.string.special_count, it) }
        }
        else -> {
            parts += stringResource(if (s.selling) R.string.special_sell else R.string.special_buy)
            s.priceCents?.let { parts += price(it) }
        }
    }
    return parts.joinToString(" · ")
}

@Composable
private fun detail(s: TopicSpecial): String? {
    val parts = mutableListOf<String>()
    when (s.kind) {
        "lottery" -> parts += when {
            s.ended -> stringResource(R.string.special_drawn)
            else -> remaining(s.drawAt)?.let { stringResource(R.string.special_draw_in, it) } ?: return null
        }
        "poll" -> {
            if (s.leadingOption != null && s.leadingPercent != null) {
                parts += stringResource(R.string.special_leading, s.leadingOption, s.leadingPercent)
            }
            when {
                s.ended -> parts += stringResource(R.string.special_poll_closed)
                else -> remaining(s.closesAt)?.let { parts += stringResource(R.string.special_left, it) }
            }
        }
        "red_envelope" -> {
            if (s.ended) parts += stringResource(R.string.special_envelope_done)
            else s.claimed?.let { parts += stringResource(R.string.special_claimed, it) }
            if (s.needsReply && !s.ended) parts += stringResource(R.string.special_needs_reply)
        }
        else -> {
            parts += stringResource(R.string.special_escrow)
            parts += stringResource(
                when {
                    s.sold -> R.string.special_sold
                    s.ended -> R.string.special_trade_closed
                    else -> R.string.special_on_sale
                },
            )
            s.wanted?.takeIf { it > 0 && !s.ended }?.let { parts += stringResource(R.string.special_wanted, it) }
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** The bar under the detail: the leading option's share, or how much of the envelope is gone. */
private fun progress(s: TopicSpecial): Float? = when (s.kind) {
    "poll" -> s.leadingPercent?.let { (it / 100f).coerceIn(0f, 1f) }
    "red_envelope" -> {
        val count = s.count
        val claimed = s.claimed
        if (count != null && count > 0 && claimed != null) (claimed.toFloat() / count).coerceIn(0f, 1f) else null
    }
    else -> null
}

@Composable
private fun action(s: TopicSpecial): String? = when {
    s.ended && (s.kind == "lottery" || s.kind == "poll") -> stringResource(R.string.special_see_result)
    s.ended -> null
    s.kind == "lottery" -> stringResource(R.string.special_go_lottery)
    s.kind == "poll" -> stringResource(R.string.special_go_poll)
    s.kind == "red_envelope" -> stringResource(R.string.special_go_envelope)
    else -> stringResource(R.string.special_go_trade)
}

@Composable
private fun chipDetail(s: TopicSpecial): String = when (s.kind) {
    "lottery" -> if (s.ended) stringResource(R.string.special_drawn)
    else remaining(s.drawAt, coarse = true)?.let { stringResource(R.string.special_left, it) }
        ?: s.participants?.let { stringResource(R.string.special_participants, DiscourseFormat.count(it)) }.orEmpty()
    "poll" -> if (s.ended) stringResource(R.string.special_poll_closed)
    else s.voters?.let { stringResource(R.string.special_voters, DiscourseFormat.count(it)) }.orEmpty()
    "red_envelope" -> {
        val left = (s.count ?: 0) - (s.claimed ?: 0)
        if (s.ended || left <= 0) stringResource(R.string.special_envelope_done)
        else stringResource(R.string.special_remaining, left)
    }
    else -> when {
        s.sold -> stringResource(R.string.special_sold)
        s.ended -> stringResource(R.string.special_trade_closed)
        else -> listOfNotNull(s.priceCents?.let(::price), stringResource(R.string.special_on_sale)).joinToString(" ")
    }
}

/**
 * "2 天 3 小时" until [at]; [coarse] keeps the largest unit alone ("2 天"),
 * for the chip. Null when there is no time or it has passed.
 */
@Composable
private fun remaining(at: String?, coarse: Boolean = false): String? {
    val end = DiscourseFormat.instant(at) ?: return null
    val left = Duration.between(Instant.now(), end)
    if (left.isNegative || left.isZero) return null
    val days = left.toDays().toInt()
    val hours = (left.toHours() % 24).toInt()
    val minutes = (left.toMinutes() % 60).toInt().coerceAtLeast(1)
    val parts = when {
        days > 0 -> listOfNotNull(
            stringResource(R.string.special_days, days),
            hours.takeIf { it > 0 && !coarse }?.let { stringResource(R.string.special_hours, it) },
        )
        hours > 0 -> listOfNotNull(
            stringResource(R.string.special_hours, hours),
            minutes.takeIf { !coarse }?.let { stringResource(R.string.special_minutes, it) },
        )
        else -> listOf(stringResource(R.string.special_minutes, minutes))
    }
    return parts.joinToString(" ")
}

/** ¥1,280, or ¥12.50 when there are fen. */
private fun price(cents: Long): String {
    val yuan = java.text.NumberFormat.getIntegerInstance().format(cents / 100)
    return if (cents % 100 == 0L) "¥$yuan" else "¥$yuan.%02d".format(cents % 100)
}
