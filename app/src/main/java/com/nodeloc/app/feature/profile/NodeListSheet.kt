package com.nodeloc.app.feature.profile

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nodeloc.app.core.design.Nocturne
import com.nodeloc.app.core.design.Space
import com.nodeloc.app.core.design.Type
import com.nodeloc.app.core.model.NodeSummary
import com.nodeloc.app.feature.node.NodeMark

/** The 常去节点 card, opened: every node it stands for, each a way into that node. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NodeListSheet(
    title: String,
    nodes: List<NodeSummary>,
    onDismiss: () -> Unit,
    onOpen: (NodeSummary) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState, containerColor = Nocturne.bg) {
        Text(
            title,
            style = Type.heading(18, FontWeight.Bold),
            color = Nocturne.text,
            modifier = Modifier.padding(horizontal = Space.page, vertical = 8.dp),
        )
        LazyColumn(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            items(nodes, key = { it.slug }) { node ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpen(node) }
                        .padding(horizontal = Space.page, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NodeMark(node, 40.dp)
                    Column(Modifier.weight(1f)) {
                        Text(node.name, style = Type.body(16, FontWeight.Medium), color = Nocturne.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            node.description?.takeIf { it.isNotBlank() } ?: "n/${node.slug}",
                            style = Type.body(13),
                            color = Nocturne.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
