package com.mallstorm.cinemastudio

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Montage, sound and colour share one workspace: the picture stays, the lower panel changes. */
internal enum class EditorMode(val labelRes: Int) {
    MONTAGE(R.string.mode_montage), SOUND(R.string.mode_sound), COLOR(R.string.mode_color),
}

internal val EDITOR_LOWER_PANEL = 184.dp

@Composable
internal fun EditorModeSwitch(mode: EditorMode, onMode: (EditorMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        EditorMode.entries.forEach { item ->
            WorkspaceAction(uiText(item.labelRes), Modifier.weight(if (item == EditorMode.MONTAGE) 1.45f else 1f), active = item == mode) { onMode(item) }
        }
    }
}
