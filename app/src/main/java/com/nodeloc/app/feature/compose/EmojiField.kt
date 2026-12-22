package com.nodeloc.app.feature.compose

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.em
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.RemoteImage
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.runCatchingCancellable
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The site's emoji drawn in the field as the pictures they will be, while
 * the text underneath stays the `:shortcode:` the server cooks.
 *
 * A text field cannot hold a picture, so each known code is shown as one
 * blank cell the width of a picture and the picture is laid over the cell.
 * What is sent, saved as a draft and counted is still the code; only the
 * drawing changes. A code the site does not have stays as typed.
 */

private val CODE = Regex(""":([A-Za-z0-9_+\-]+):""")

/** An em space: one cell, blank, as wide as the type is tall. */
private const val CELL = " "

/** A little over the letters' own size, which is how the cooked post draws them. */
private val CELL_SIZE = 1.3.em

/** A known code in the text: where it is, and what to draw for it. */
class EmojiSpot(val range: IntRange, val url: String)

fun emojiSpots(text: String, urls: Map<String, String>): List<EmojiSpot> {
    if (urls.isEmpty() || ':' !in text) return emptyList()
    return CODE.findAll(text).mapNotNull { match ->
        urls[match.groupValues[1]]?.let { EmojiSpot(match.range, it) }
    }.toList()
}

/** Shortcode to picture, for every emoji the site has. Empty until the catalogue is in. */
@Composable
fun rememberEmojiUrls(): Map<String, String> {
    var urls by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(Unit) {
        // Cached for the session by the repository; the first field to ask pays.
        val groups = runCatchingCancellable { ServiceLocator.get.siteRepository.emojiGroups() }.getOrDefault(emptyList())
        urls = groups.flatMap { it.emojis }.mapNotNull { emoji -> DiscourseConfig.absoluteUrl(emoji.url)?.let { emoji.name to it } }.toMap()
    }
    return urls
}

/**
 * Shows each known code as one blank cell. The caret cannot land inside a
 * code: every position within one is the far side of its cell.
 */
class EmojiCodeTransformation(private val urls: Map<String, String>) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val spots = emojiSpots(text.text, urls)
        if (spots.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val shown = buildAnnotatedString {
            var at = 0
            spots.forEach { spot ->
                append(text.subSequence(at, spot.range.first))
                withStyle(SpanStyle(fontSize = CELL_SIZE)) { append(CELL) }
                at = spot.range.last + 1
            }
            append(text.subSequence(at, text.length))
        }
        return TransformedText(shown, Mapping(spots))
    }

    override fun equals(other: Any?): Boolean = other is EmojiCodeTransformation && other.urls === urls

    override fun hashCode(): Int = System.identityHashCode(urls)

    private class Mapping(private val spots: List<EmojiSpot>) : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            var shrunk = 0
            for (spot in spots) {
                val length = spot.range.last - spot.range.first + 1
                when {
                    offset <= spot.range.first -> return offset - shrunk
                    offset <= spot.range.last -> return spot.range.first - shrunk + CELL.length
                    else -> shrunk += length - CELL.length
                }
            }
            return offset - shrunk
        }

        override fun transformedToOriginal(offset: Int): Int {
            var shrunk = 0
            for (spot in spots) {
                val cell = spot.range.first - shrunk
                if (offset <= cell) return offset + shrunk
                shrunk += spot.range.last - spot.range.first + 1 - CELL.length
            }
            return offset + shrunk
        }
    }
}

/** Where each cell sits in the text as shown, in the order of [emojiSpots]. */
fun shownCellOffsets(spots: List<EmojiSpot>): List<Int> {
    var shrunk = 0
    return spots.map { spot ->
        val at = spot.range.first - shrunk
        shrunk += spot.range.last - spot.range.first + 1 - CELL.length
        at
    }
}

/**
 * The keyboard's delete takes a character, and a character out of a code
 * leaves `:tada` — a picture turning back into half a word under the thumb.
 * When the one thing a change did was to take the closing colon of a known
 * code, the whole code goes instead.
 */
fun emojiAwareEdit(old: TextFieldValue, new: TextFieldValue, urls: Map<String, String>): TextFieldValue {
    if (urls.isEmpty() || new.text.length != old.text.length - 1 || !new.selection.collapsed) return new
    val at = new.selection.start
    if (at !in 0 until old.text.length || old.text[at] != ':') return new
    // The same text but for the character at the caret.
    if (old.text.removeRange(at, at + 1) != new.text) return new
    val spot = emojiSpots(old.text, urls).firstOrNull { it.range.last == at } ?: return new
    return TextFieldValue(old.text.removeRange(spot.range), TextRange(spot.range.first))
}

/**
 * The pictures, over their cells. Goes in the field's decoration box, in a
 * Box with the inner field, so the two share an origin.
 *
 * [layout] is the field's own last layout. It can be a frame behind the
 * text, so a cell it does not have yet is skipped rather than guessed at.
 */
@Composable
fun EmojiOverlay(text: String, urls: Map<String, String>, layout: TextLayoutResult?) {
    if (layout == null) return
    val spots = remember(text, urls) { emojiSpots(text, urls) }
    if (spots.isEmpty()) return
    val cells = remember(spots) { shownCellOffsets(spots) }
    val density = LocalDensity.current
    val shownLength = layout.layoutInput.text.length
    spots.forEachIndexed { index, spot ->
        val cell = cells[index]
        if (cell >= shownLength) return@forEachIndexed
        val box = layout.getBoundingBox(cell)
        val side = min(box.width, box.height)
        if (side <= 0f) return@forEachIndexed
        RemoteImage(
            spot.url,
            modifier = Modifier
                .offset {
                    IntOffset(
                        (box.left + (box.width - side) / 2).roundToInt(),
                        (box.top + (box.height - side) / 2).roundToInt(),
                    )
                }
                .size(with(density) { side.toDp() }),
            contentScale = ContentScale.Fit,
            contentDescription = null,
            placeholder = false,
        )
    }
}
