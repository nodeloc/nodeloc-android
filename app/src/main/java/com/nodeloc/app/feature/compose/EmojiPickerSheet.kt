package com.nodeloc.app.feature.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Search
import com.composables.icons.lucide.X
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
 * Drops `:shortcode:` in at the caret, with a space either side of it where
 * there is not one already — `:tada::tada:` cooks, but `word:tada:` does not.
 */
fun insertEmoji(value: TextFieldValue, shortcode: String): TextFieldValue {
    val at = value.selection.start.coerceIn(0, value.text.length)
    val end = value.selection.end.coerceIn(at, value.text.length)
    val before = value.text.take(at)
    val lead = if (before.isEmpty() || before.last().isWhitespace() || before.endsWith(":")) "" else " "
    val inserted = "$lead:$shortcode: "
    return TextFieldValue(
        value.text.replaceRange(at, end, inserted),
        TextRange(at + inserted.length),
    )
}

/**
 * The site's emoji, not the handset's.
 *
 * Discourse stores an emoji as `:shortcode:` and cooks it into an image, so
 * what this sheet inserts is text — which is also why the site's own uploads
 * work at all: a phone keyboard has no `:xhj001:`, and those are the ones
 * people here actually use.
 *
 * The sheet stays open after a pick. Emoji arrive in runs, and closing after
 * each one would make a three-emoji reply three trips.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmojiPickerSheet(onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var groups by remember { mutableStateOf<List<EmojiGroup>>(emptyList()) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var groupIndex by remember { mutableIntStateOf(0) }
    // Opens at half height and drags to full, like iOS's medium and large.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val gridState = rememberLazyGridState()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        val loaded = runCatchingCancellable { ServiceLocator.get.siteRepository.emojiGroups() }
            .getOrDefault(emptyList())
        groups = loaded
        failed = loaded.isEmpty()
    }

    // A search crosses every group; without one the sheet is the selected tab.
    // Names that start with the term come first, shortest first: "cat" should
    // offer the cat before every name that merely has those letters in it.
    val term = query.trim().lowercase()
    val shown: List<DiscourseEmoji> = remember(groups, term, groupIndex) {
        if (term.isEmpty()) {
            groups.getOrNull(groupIndex)?.emojis.orEmpty()
        } else {
            groups.flatMap { it.emojis }
                .filter { it.name.contains(term) }
                .distinctBy { it.name }
                .sortedWith(compareBy({ !it.name.startsWith(term) }, { it.name.length }))
                .take(200)
        }
    }

    // The same sheet as iOS, piece for piece: a title with a close button, a
    // pill of a search field, the groups as pills, and eight emoji to a row.
    // The two apps are used by the same people, often side by side.
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Nocturne.bg) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).imePadding()) {
            Box(Modifier.fillMaxWidth().padding(horizontal = Space.page)) {
                Text(
                    stringResource(R.string.compose_emoji),
                    style = Type.body(16, FontWeight.SemiBold),
                    color = Nocturne.text,
                    modifier = Modifier.align(Alignment.Center),
                )
                Icon(
                    Lucide.X,
                    stringResource(R.string.common_close),
                    tint = Nocturne.text,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .clip(CircleShape)
                        .clickable(onClick = onDismiss)
                        .padding(6.dp)
                        .size(18.dp),
                )
            }

            Row(
                Modifier
                    .padding(horizontal = Space.page)
                    .padding(top = 10.dp, bottom = 10.dp)
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(CircleShape)
                    .background(Nocturne.surface)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Lucide.Search, null, tint = Nocturne.textTertiary, modifier = Modifier.size(16.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = Type.body(15).copy(color = Nocturne.text),
                    cursorBrush = SolidColor(Nocturne.accent),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) {
                            Text(
                                stringResource(R.string.compose_emoji_search),
                                style = Type.body(15),
                                color = Nocturne.muted(0.3f),
                            )
                        }
                        inner()
                    },
                )
                if (query.isNotEmpty()) {
                    Icon(
                        Lucide.CircleX,
                        stringResource(R.string.common_clear),
                        tint = Nocturne.textTertiary,
                        modifier = Modifier.clip(CircleShape).clickable { query = "" }.size(18.dp),
                    )
                }
            }

            if (term.isEmpty() && groups.size > 1) {
                LazyRow(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    contentPadding = PaddingValues(horizontal = Space.page),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(groups, key = { _, it -> it.name }) { index, group ->
                        val selected = index == groupIndex
                        Box(
                            Modifier
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(if (selected) Nocturne.accent else Nocturne.surface)
                                .clickable {
                                    groupIndex = index
                                    scope.launch { gridState.scrollToItem(0) }
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                group.label,
                                style = Type.body(13, FontWeight.SemiBold),
                                color = if (selected) Nocturne.bg else Nocturne.textSecondary,
                            )
                        }
                    }
                }
            }

            when {
                groups.isEmpty() && !failed ->
                    Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) {
                        NodelocLoader(height = 20.dp, tint = Nocturne.accent)
                    }

                failed -> Text(
                    stringResource(R.string.compose_emoji_failed),
                    style = Type.body(14),
                    color = Nocturne.muted(0.45f),
                    modifier = Modifier.padding(horizontal = Space.page, vertical = 24.dp),
                )

                else -> LazyVerticalGrid(
                    // Eight across on any phone, as on iOS, rather than as
                    // many 52dp cells as fit: the row is the picker's rhythm.
                    columns = GridCells.Fixed(8),
                    state = gridState,
                    modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                    contentPadding = PaddingValues(start = Space.page, end = Space.page, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(shown, key = { it.name }) { emoji ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(Radius.sm))
                                .clickable { onPick(emoji.name) }
                                .padding(2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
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
