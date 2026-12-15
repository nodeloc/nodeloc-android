package com.nodeloc.app.feature.post

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type

/**
 * The name in a post's author line, the same as the web's post page (design
 * Post, 「昵称 + 用户名」, 2026-12-15): the nickname in bold followed by a muted,
 * regular-weight `u/username`; without a nickname only a bold `u/username`.
 * The server sends the nickname as `author_name`, empty when there is none or
 * when it is just the username again.
 *
 * A long nickname truncates and the username never does: the username is who
 * someone is, while anyone can choose any nickname.
 */
@Composable
fun AuthorName(
    username: String,
    nickname: String?,
    modifier: Modifier = Modifier,
    size: Int = 13,
    color: Color = Nocturne.text,
) {
    // A deleted reply's stub can come without an author: no bare "u/".
    if (username.isEmpty()) return
    val shown = shownNickname(nickname, username)
    if (shown == null) {
        Text(
            "u/$username",
            style = Type.body(size, FontWeight.Bold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
        return
    }
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Weighted, so it is measured last and gives way when the line is full.
        Text(
            shown,
            style = Type.body(size, FontWeight.Bold),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Text(
            "u/$username",
            style = Type.body(size - 1),
            color = Nocturne.textSecondary,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/**
 * The nickname worth showing: trimmed, and null when empty or just the
 * username in another case. The server already does this; a cached topic
 * should not show a name twice either.
 */
fun shownNickname(nickname: String?, username: String): String? =
    nickname?.trim()?.takeIf { it.isNotEmpty() && !it.equals(username, ignoreCase = true) }
