package com.nodeloc.app.feature.compose

import kotlinx.coroutines.flow.map
import java.text.BreakIterator
import kotlinx.coroutines.delay
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Delete
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.nodeloc.app.R
import com.nodeloc.app.ServiceLocator
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.NodelocLoader
import com.nodeloc.app.core.design.Radius
import com.nodeloc.app.core.design.RemoteImage
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.DiscourseEmoji
import com.nodeloc.app.core.model.EmojiGroup
import com.nodeloc.app.core.network.DiscourseConfig
import com.nodeloc.app.core.util.runCatchingCancellable
import kotlinx.coroutines.launch

/**
 * What the keyboard was last seen to stand, in pixels, so the emoji panel can
 * stand exactly as tall: the two trade places, and a composer that moved each
 * time they did would be chased by the thumb. Zero until a keyboard has shown.
 */
object KeyboardHeight {
    var px by mutableIntStateOf(0)
}

/**
 * How tall the emoji panel stands right now, for whichever composer shows it.
 *
 * The panel and the keyboard share one height between them: as the keyboard
 * slides away the panel takes up exactly what it gives back, so the field
 * above does not move at all. The keyboard coming back — the field tapped, or
 * the key icon — is what closes the panel, through [onKeyboardReturned].
 */
@Composable
fun emojiPanelHeight(open: Boolean, onKeyboardReturned: () -> Unit): Dp {
    val density = LocalDensity.current
    // What the keyboard adds over the navigation bar, which a composer
    // already stands clear of.
    val lift = (WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0)
    val returned by rememberUpdatedState(onKeyboardReturned)
    // Once it has stopped moving, not on the way: mid-animation heights are
    // not a height the keyboard has.
    LaunchedEffect(lift, open) {
        if (!open && lift > 0) {
            delay(200)
            KeyboardHeight.px = lift
        }
    }
    // Only after it has been away: at the moment the panel opens the keyboard
    // is still up and on its way down.
    var wentDown by remember { mutableStateOf(false) }
    LaunchedEffect(open, lift) {
        if (!open) {
            wentDown = false
        } else if (lift == 0) {
            wentDown = true
        } else if (wentDown) {
            delay(250)
            returned()
        }
    }
    val target = KeyboardHeight.px.takeIf { it > 0 } ?: with(density) { PANEL_FALLBACK.roundToPx() }
    return with(density) { (target - lift).coerceAtLeast(0).toDp() }
}

/** On a phone whose keyboard has not been seen yet. */
private val PANEL_FALLBACK = 300.dp

/**
 * One step back from the caret
: a whole `:shortcode:` when that is what sits
 * there, as the picture it will become is one thing to the eye; otherwise one
 * character. A selection goes as a selection.
 */
fun deleteBackward(value: TextFieldValue): TextFieldValue {
    val text = value.text
    val start = value.selection.min.coerceIn(0, text.length)
    val end = value.selection.max.coerceIn(start, text.length)
    if (start != end) return TextFieldValue(text.removeRange(start, end), TextRange(start))
    if (start == 0) return value
    // insertEmoji leaves a space after the code; the two go together.
    val trimmed = if (text[start - 1] == ' ' && start >= 2 && text[start - 2] == ':') start - 1 else start
    val code = SHORTCODE_AT_END.find(text.take(trimmed))
    val from = code?.range?.first ?: run {
        // One character as the person deleting it counts them: an emoji is
        // two code units, or several joined, and half of one is a box.
        val breaks = BreakIterator.getCharacterInstance()
        breaks.setText(text)
        breaks.preceding(start).takeIf { it != BreakIterator.DONE } ?: (start - 1)
    }
    return TextFieldValue(text.removeRange(from, start), TextRange(from))
}

/** A standard emoji in at the caret, as the character it is: no code, no padding. */
fun insertText(value: TextFieldValue, text: String): TextFieldValue {
    val at = value.selection.min.coerceIn(0, value.text.length)
    val end = value.selection.max.coerceIn(at, value.text.length)
    return TextFieldValue(value.text.replaceRange(at, end, text), TextRange(at + text.length))
}

private val SHORTCODE_AT_END = Regex(""":[A-Za-z0-9_+\-]+:$""")

/** One strip of the grid: a group under its name. `recent` is the reader's own, first. */
private class PanelSection(val key: String, val label: String?, val emojis: List<DiscourseEmoji>, val start: Int) {
    /** What stands for the group in the strip of tabs: its first emoji. */
    val icon: DiscourseEmoji? get() = emojis.firstOrNull()
}

/** A standard emoji is its own character and has no picture to fetch. */
private val DiscourseEmoji.isCharacter: Boolean get() = url.isEmpty()

/**
 * The site's emoji where the keyboard was, not over the conversation.
 *
 * A sheet covered the thread being answered and closed the keyboard under
 * it, so every emoji was a trip away from the text. This sits in the
 * keyboard's place at the keyboard's height: the field stays put above it
 * with its caret, and the two swap without anything else moving.
 *
 * All the groups are one scroll, each under its name, and the strip of tabs
 * follows the scroll — the way the keyboard it replaces lays emoji out.
 */
@Composable
fun EmojiPanel(
    /** One of the site's own, by shortcode. */
    onPick: (String) -> Unit,
    /** A standard one, as the character itself. */
    onPickText: (String) -> Unit,
    onBackspace: () -> Unit,
    /** To the full sheet, which has room for a search field and the keyboard it needs. */
    onSearch: () -> Unit,
    modifier: Modifier = Modifier,
    /** The side margin; zero inside a container that already has one. */
    edge: Dp = Space.page,
) {
    val services = ServiceLocator.get
    var groups by remember { mutableStateOf<List<EmojiGroup>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    // Null until the store has answered: an empty list here would be taken
    // for "none used yet" and the recents left out for the whole visit.
    val recentNames by remember { services.preferences.recentEmoji.map<List<String>, List<String>?> { it } }
        .collectAsState(initial = null)
    val gridState = rememberLazyGridState()
    val tabsState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(Unit) {
        val loaded = runCatchingCancellable { services.siteRepository.emojiGroups() }.getOrDefault(emptyList())
        groups = loaded
        failed = loaded.isEmpty()
    }

    // The recents as they stood when the panel opened: re-sorting them under
    // the finger after each pick would move the one about to be tapped again.
    var recentAtOpen by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(recentNames, groups) {
        if (recentAtOpen == null) recentAtOpen = recentNames
    }

    val standardLabels = UNICODE_EMOJI.map { stringResource(it.label) }
    val sections = remember(groups, recentAtOpen, standardLabels) {
        val standard = UNICODE_EMOJI.map { group -> group.emojis.map { DiscourseEmoji(name = it, url = "") } }
        val byName = (groups.flatMap { it.emojis } + standard.flatten()).associateBy { it.name }
        val recent = recentAtOpen.orEmpty().mapNotNull(byName::get).take(RECENT_SHOWN)
        var at = 0
        buildList {
            if (recent.isNotEmpty()) {
                add(PanelSection("recent", null, recent, at))
                at += 1 + recent.size
            }
            // The site's own first: they are what this place has that a
            // keyboard does not, and what people here reach for.
            groups.forEach { group ->
                if (group.emojis.isEmpty()) return@forEach
                add(PanelSection(group.name, group.label, group.emojis, at))
                at += 1 + group.emojis.size
            }
            UNICODE_EMOJI.forEachIndexed { index, group ->
                add(PanelSection(group.key, standardLabels[index], standard[index], at))
                at += 1 + group.emojis.size
            }
        }
    }
    val current by remember(sections) {
        derivedStateOf {
            val first = gridState.firstVisibleItemIndex
            sections.indexOfLast { it.start <= first }.coerceAtLeast(0)
        }
    }
    LaunchedEffect(current) { runCatching { tabsState.animateScrollToItem(current) } }

    Box(modifier.fillMaxWidth().background(Nocturne.bg)) {
        when {
            // Both, before the first row is laid out: recents arriving after
            // the grid has drawn would be put in above where it already stands.
            (groups.isEmpty() && !failed) || (!failed && recentAtOpen == null) -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                NodelocLoader(height = 20.dp, tint = Nocturne.accent)
            }

            failed -> Text(
                stringResource(R.string.compose_emoji_failed),
                style = Type.body(14),
                color = Nocturne.muted(0.45f),
                modifier = Modifier.align(Alignment.Center).padding(Space.page),
            )

            else -> Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LazyRow(
                        Modifier.weight(1f),
                        state = tabsState,
                        contentPadding = PaddingValues(start = edge, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(sections, key = { _, it -> it.key }) { index, section ->
                            val selected = index == current
                            // A picture per group, not its name: the packs are
                            // called what their uploader called them, and
                            // "enna" says less than one look at her face.
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) Nocturne.selected else Nocturne.bg)
                                    .clickable { scope.launch { gridState.scrollToItem(section.start) } },
                                contentAlignment = Alignment.Center,
                            ) {
                                val icon = section.icon
                                when {
                                    section.label == null || icon == null -> Icon(
                                        Lucide.Clock,
                                        stringResource(R.string.emoji_recent),
                                        tint = if (selected) Nocturne.accent else Nocturne.textSecondary,
                                        modifier = Modifier.size(18.dp),
                                    )

                                    icon.isCharacter -> Text(icon.name, style = Type.body(17), maxLines = 1)

                                    else -> RemoteImage(
                                        DiscourseConfig.absoluteUrl(icon.url),
                                        modifier = Modifier.size(24.dp),
                                        contentScale = ContentScale.Fit,
                                        contentDescription = section.label,
                                        placeholder = false,
                                    )
                                }
                            }
                        }
                    }
                    Icon(
                        Lucide.Search,
                        stringResource(R.string.compose_emoji_search),
                        tint = Nocturne.textSecondary,
                        modifier = Modifier
                            .padding(end = (edge - 6.dp).coerceAtLeast(0.dp))
                            .clip(CircleShape)
                            .clickable(onClick = onSearch)
                            .padding(7.dp)
                            .size(18.dp),
                    )
                }

                LazyVerticalGrid(
                    // Eight across, as the sheet and iOS have it.
                    columns = GridCells.Fixed(8),
                    state = gridState,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    // Room at the foot for the last row to clear the delete key.
                    contentPadding = PaddingValues(start = edge, end = edge, bottom = 64.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sections.forEach { section ->
                        item(key = "h-${section.key}", span = { GridItemSpan(maxLineSpan) }) {
                            Text(
                                section.label ?: stringResource(R.string.emoji_recent),
                                style = Type.body(12, FontWeight.SemiBold),
                                color = Nocturne.textTertiary,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        items(section.emojis, key = { "${section.key}-${it.name}" }) { emoji ->
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(Radius.sm))
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (emoji.isCharacter) onPickText(emoji.name) else onPick(emoji.name)
                                        scope.launch { services.preferences.addRecentEmoji(emoji.name) }
                                    }
                                    .padding(2.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (emoji.isCharacter) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(1f), Alignment.Center) {
                                        Text(emoji.name, style = Type.body(24), maxLines = 1)
                                    }
                                } else {
                                    RemoteImage(
                                        DiscourseConfig.absoluteUrl(emoji.url),
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                        contentScale = ContentScale.Fit,
                                        contentDescription = emoji.name,
                                        placeholder = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // The key the keyboard took with it. Without one, a wrong emoji
        // meant bringing the keyboard back to remove it.
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = edge, bottom = 10.dp)
                .size(44.dp)
                .shadow(4.dp, CircleShape)
                .clip(CircleShape)
                .background(Nocturne.surface)
                .border(1.dp, Nocturne.divider, CircleShape)
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onBackspace()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Delete, stringResource(R.string.emoji_backspace), tint = Nocturne.text, modifier = Modifier.size(20.dp))
        }
    }
}

private const val RECENT_SHOWN = 24
