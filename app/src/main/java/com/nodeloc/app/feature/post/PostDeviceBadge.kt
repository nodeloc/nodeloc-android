package com.nodeloc.app.feature.post

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.nodeloc.app.R
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.PostedVia

/** The bubble's sentence, the same the web's tooltip reads. */
@Composable
fun postedViaText(via: PostedVia): String = stringResource(
    if (via.platform == "ios") R.string.post_device_ios else R.string.post_device_android,
    via.deviceModel,
    via.osVersion,
)

/**
 * 发帖设备: the small phone after a post's time on posts an app sent with a
 * verified device proof — the web's `.nl-dev`. A tap opens a bubble above it
 * naming the app and device; a tap anywhere else closes it. Nothing for web posts.
 */
@Composable
fun PostDeviceBadge(via: PostedVia?, separator: Boolean = true) {
    via ?: return
    var open by rememberSaveable { mutableStateOf(false) }
    val label = postedViaText(via)
    if (separator) Text("·", style = Type.body(12), color = Nocturne.muted(0.3f))
    Box(
        Modifier
            .size(22.dp)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
            ) { open = !open },
        contentAlignment = Alignment.Center,
    ) {
        PhoneGlyph(if (open) Nocturne.text else Nocturne.textTertiary)
        if (open) {
            val gap = with(LocalDensity.current) { 6.dp.roundToPx() }
            val overhang = with(LocalDensity.current) { 8.dp.roundToPx() }
            Popup(
                popupPositionProvider = remember(gap, overhang) { AboveEndProvider(gap, overhang) },
                onDismissRequest = { open = false },
                properties = PopupProperties(focusable = true),
            ) {
                Text(
                    label,
                    style = Type.body(12, FontWeight.Medium),
                    color = Nocturne.neutral100,
                    maxLines = 1,
                    modifier = Modifier
                        .background(Nocturne.accent900, RoundedCornerShape(Radius.md))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

/**
 * Above the icon, its right edge [overhang] past the icon's — the web's narrow
 * layout: reply rows are left-aligned, so the bubble grows back over the name
 * rather than off the screen. Kept inside the window either way.
 */
private class AboveEndProvider(private val gap: Int, private val overhang: Int) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val maxX = (windowSize.width - popupContentSize.width).coerceAtLeast(0)
        val x = (anchorBounds.right + overhang - popupContentSize.width).coerceIn(0, maxX)
        val above = anchorBounds.top - gap - popupContentSize.height
        val y = if (above >= 0) above else anchorBounds.bottom + gap
        return IntOffset(x, y)
    }
}

/** The web's 24×24 outline phone: a rect (6.5, 2.5, 11×19, r 2.5) and the home bar, at 14dp. */
@Composable
private fun PhoneGlyph(color: Color) {
    Canvas(Modifier.size(14.dp)) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 2.2f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawRoundRect(
            color = color,
            topLeft = Offset(6.5f * u, 2.5f * u),
            size = Size(11f * u, 19f * u),
            cornerRadius = CornerRadius(2.5f * u),
            style = stroke,
        )
        drawLine(color, Offset(10.5f * u, 18.5f * u), Offset(13.5f * u, 18.5f * u), strokeWidth = 2.2f * u, cap = StrokeCap.Round)
    }
}
