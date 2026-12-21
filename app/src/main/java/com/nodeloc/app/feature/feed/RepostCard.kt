package com.nodeloc.app.feature.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.EyeOff
import com.composables.icons.lucide.Lock
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Repeat
import com.composables.icons.lucide.ShieldAlert
import com.composables.icons.lucide.Trash2
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.html.breakingLongTokens
import com.nodeloc.app.core.model.RepostCard
import com.nodeloc.app.core.model.TopicRepost
import com.nodeloc.app.core.util.DiscourseFormat

private val ORIGIN_SHAPE = RoundedCornerShape(12.dp)

/**
 * The topic a repost quotes, drawn inside the repost: in a feed card and under
 * the opening post of the repost itself.
 *
 * It is the original as it is now, not a copy — where it lives, who wrote it,
 * its title, then its pictures or its clip (or a line of its text when it has
 * neither), and what it has gathered. The whole card opens the original; a
 * clip plays in place, the way it does on the original's own card.
 *
 * An original the reader may not see is a dashed box that says why and opens
 * nothing: the server sends no title, author or node for one, so there is
 * nothing here to leak.
 */
@Composable
fun RepostOriginCard(card: RepostCard, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    if (!card.available) {
        RepostGone(card, modifier)
        return
    }
    Column(
        modifier
            .fillMaxWidth()
            .clip(ORIGIN_SHAPE)
            .border(1.dp, Nocturne.divider, ORIGIN_SHAPE)
            .clickable(onClick = onOpen)
            .padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (card.node.isNotEmpty()) {
                Text(
                    card.node,
                    style = Type.body(12, FontWeight.Bold),
                    color = Nocturne.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
            val rest = listOf(card.author, card.time).filter { it.isNotEmpty() }.joinToString(" · ")
            if (rest.isNotEmpty()) {
                Text(
                    if (card.node.isNotEmpty()) "· $rest" else rest,
                    style = Type.body(12),
                    color = Nocturne.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            card.title.breakingLongTokens(),
            style = Type.body(15, FontWeight.SemiBold).copy(lineHeight = Type.lineHeight(15, 6)),
            color = Nocturne.text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        when {
            card.gated -> OriginNote(Lucide.Lock, stringResource(R.string.repost_gated))
            card.adult -> OriginNote(Lucide.EyeOff, stringResource(R.string.repost_adult_folded))
            // A line of the text only where there is no picture to carry it.
            card.media.isEmpty() && card.videoUrl == null && card.excerpt.isNotEmpty() -> {
                Spacer(Modifier.height(4.dp))
                Text(
                    card.excerpt,
                    style = Type.body(13).copy(lineHeight = Type.lineHeight(13, 6)),
                    color = Nocturne.muted(0.86f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (card.media.isNotEmpty() || card.videoUrl != null) {
            Spacer(Modifier.height(8.dp))
            // A picture opens the original rather than the viewer: the gallery
            // belongs to that topic, and so do the comments under it.
            CardMedia(card.media, card.videoUrl, onOpen = onOpen, onOpenImage = { onOpen() })
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                repostStats(card),
                style = Type.body(12),
                color = Nocturne.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.repost_view_original),
                style = Type.body(12, FontWeight.Bold),
                color = Nocturne.accent,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun OriginNote(icon: ImageVector, text: String) {
    Spacer(Modifier.height(6.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Icon(icon, null, tint = Nocturne.textTertiary, modifier = Modifier.size(14.dp))
        Text(text, style = Type.body(13), color = Nocturne.textSecondary)
    }
}

/** The dashed stand-in for an original that is private, removed or deleted. */
@Composable
private fun RepostGone(card: RepostCard, modifier: Modifier) {
    val (icon, text) = when (card.state) {
        TopicRepost.STATE_PRIVATE -> Lucide.Lock to R.string.repost_gone_private
        TopicRepost.STATE_REMOVED -> Lucide.ShieldAlert to R.string.repost_gone_removed
        else -> Lucide.Trash2 to R.string.repost_gone_deleted
    }
    val line = Nocturne.divider
    Row(
        modifier
            .fillMaxWidth()
            .drawBehind {
                drawRoundRect(
                    color = line,
                    cornerRadius = CornerRadius(12.dp.toPx()),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                    ),
                )
            }
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, tint = Nocturne.textTertiary, modifier = Modifier.size(16.dp))
        Text(stringResource(text), style = Type.body(13), color = Nocturne.textSecondary)
    }
}

@Composable
private fun repostStats(card: RepostCard): String = stringResource(
    R.string.repost_stats,
    DiscourseFormat.count(card.score),
    DiscourseFormat.count(card.comments),
)

/**
 * The one line a dense row has room for: where the repost came from and what
 * the original has gathered, or that it cannot be shown.
 */
@Composable
internal fun RepostFromLine(card: RepostCard, modifier: Modifier = Modifier) {
    val text = when {
        card.available -> {
            val origin = listOf(card.node, card.author).filter { it.isNotEmpty() }.joinToString(" · ")
            stringResource(R.string.repost_from, origin) + " · " + repostStats(card)
        }
        card.state == TopicRepost.STATE_PRIVATE -> stringResource(R.string.repost_from_private)
        else -> stringResource(R.string.repost_from_gone)
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(Lucide.Repeat, null, tint = Nocturne.textTertiary, modifier = Modifier.size(12.dp))
        Text(
            text,
            style = Type.body(12),
            color = Nocturne.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 转发, beside the time in a row's byline and in the reader's header. */
@Composable
fun RepostBadge(modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(CircleShape)
            .background(Nocturne.neutral400)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(Lucide.Repeat, null, tint = Nocturne.textSecondary, modifier = Modifier.size(11.dp))
        Text(
            stringResource(R.string.repost_badge),
            style = Type.body(11, FontWeight.Bold),
            color = Nocturne.textSecondary,
            maxLines = 1,
        )
    }
}
