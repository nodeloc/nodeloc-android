package com.nodeloc.app.feature.post

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Type

/**
 * The topic's tags under its title, each a way into that tag's page. Lists do
 * not show tags (see PostRows); the reader is where a reader wonders "more
 * like this?", so this is where they are offered.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TopicTagRow(tags: List<String>, onOpen: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        tags.forEach { tag ->
            Text(
                "#$tag",
                style = Type.body(13, FontWeight.Medium),
                color = Nocturne.accent700,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(Nocturne.accent100)
                    .clickable(role = Role.Button) { onOpen(tag) }
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}
