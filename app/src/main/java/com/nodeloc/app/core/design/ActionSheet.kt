package com.nodeloc.app.core.design

import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Check
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/**
 * A list of things to do about something, from the foot of the screen.
 *
 * In place of a dropdown hanging off a small glyph: the rows are a full width
 * and a full finger tall, each leads with a picture of what it does, and the
 * sheet is where the thumb already is. The dropdowns it replaces also wore
 * Material's own lavender, which is no colour of this app's.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(),
        containerColor = Nocturne.bg,
    ) {
        Column(Modifier.fillMaxWidth().padding(bottom = Space.s6), content = content)
    }
}

@Composable
fun ActionSheetItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val tint = if (danger) Nocturne.danger else Nocturne.text
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.page, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.card),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp))
        Text(label, style = Type.body(15), color = tint)
    }
}

/**
 * One of a set of settings: its name, what choosing it means, and a tick on
 * the one in force. No leading picture — the options differ in degree, not in
 * kind, and three bells in a column say nothing the words do not.
 */
@Composable
fun ActionSheetChoice(label: String, detail: String? = null, selected: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = Space.page, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.card),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label,
                style = Type.body(15, if (selected) FontWeight.SemiBold else FontWeight.Normal),
                color = if (selected) Nocturne.accent else Nocturne.text,
            )
            if (detail != null) {
                Text(detail, style = Type.body(12), color = Nocturne.textTertiary, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (selected) {
            Icon(Lucide.Check, null, tint = Nocturne.accent, modifier = Modifier.size(18.dp))
        }
    }
}
