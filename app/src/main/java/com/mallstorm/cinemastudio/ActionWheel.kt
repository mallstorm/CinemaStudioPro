package com.mallstorm.cinemastudio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val ACTION_WHEEL_SIZE = 180.dp

internal data class WheelMenuItem(val label: String, val enabled: Boolean = true, val action: () -> Unit)

/** One of the four positions around the centre button. With [menu] it opens a short list instead. */
internal data class WheelAction(
    val icon: String, val label: String, val enabled: Boolean = true, val danger: Boolean = false,
    val menu: List<WheelMenuItem> = emptyList(), val action: () -> Unit = {},
)

/** Thumb-reach hub of the editor: shooting in the middle, the actions for the current context around it. */
@Composable
internal fun ActionWheel(
    top: WheelAction, left: WheelAction, right: WheelAction, bottom: WheelAction,
    centerLabel: String, onCenter: () -> Unit, modifier: Modifier = Modifier, onClose: (() -> Unit)? = null,
) {
    Box(modifier.size(ACTION_WHEEL_SIZE), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().clip(CircleShape).background(CinemaPalette.Panel)
            .border(1.dp, CinemaPalette.Border, CircleShape))
        WheelButton(top, Modifier.align(Alignment.TopCenter).padding(top = 8.dp))
        WheelButton(left, Modifier.align(Alignment.CenterStart).padding(start = 5.dp))
        WheelButton(right, Modifier.align(Alignment.CenterEnd).padding(end = 5.dp))
        WheelButton(bottom, Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp))
        Column(
            Modifier.size(66.dp).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color(0xFFF6D28C), Color(0xFFCE9A3F))))
                .clickable(role = Role.Button, onClick = onCenter),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            CinemaIcon("camera", Modifier.size(24.dp), Color(0xFF1B1408))
            Text(centerLabel, fontSize = 10.sp, lineHeight = 12.sp, fontWeight = FontWeight.Bold,
                color = Color(0xFF1B1408), maxLines = 1)
        }
        if (onClose != null) Box(
            Modifier.align(Alignment.TopEnd).size(28.dp).clip(CircleShape).background(CinemaPalette.Control)
                .border(1.dp, CinemaPalette.Border, CircleShape).clickable(role = Role.Button, onClick = onClose),
            contentAlignment = Alignment.Center,
        ) { Text("✕", fontSize = 12.sp, color = CinemaPalette.Muted) }
    }
}

@Composable
private fun WheelButton(item: WheelAction, modifier: Modifier) {
    var open by remember { mutableStateOf(false) }
    val tint = when {
        !item.enabled -> CinemaPalette.Disabled
        item.danger -> CinemaPalette.Danger
        else -> CinemaPalette.Text
    }
    Box(modifier) {
        Column(
            Modifier.width(54.dp).height(46.dp).clip(CinemaPalette.Shape)
                .clickable(enabled = item.enabled, role = Role.Button) {
                    if (item.menu.isEmpty()) item.action() else open = true
                },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            CinemaIcon(item.icon, Modifier.size(21.dp), tint)
            Spacer(Modifier.height(2.dp))
            Text(item.label, fontSize = 9.sp, lineHeight = 11.sp, color = tint, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            item.menu.forEach { entry ->
                DropdownMenuItem(text = { Text(entry.label) }, enabled = entry.enabled,
                    onClick = { open = false; entry.action() })
            }
        }
    }
}
