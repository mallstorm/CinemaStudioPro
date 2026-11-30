package com.mallstorm.cinemastudio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun EditorTool(
    icon: String, caption: String, modifier: Modifier = Modifier.width(50.dp), description: String? = null,
    active: Boolean = false, enabled: Boolean = true, danger: Boolean = false, action: () -> Unit,
) {
    val tint: Color = when {
        !enabled -> CinemaPalette.Disabled
        danger -> CinemaPalette.Danger
        active -> CinemaPalette.Accent
        else -> CinemaPalette.Text
    }
    Column(
        modifier.height(36.dp).clip(CinemaPalette.Shape)
            .background(if (active && enabled) CinemaPalette.ActiveFill else CinemaPalette.IdleFill)
            .border(1.dp, if (active && enabled) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.Shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = action)
            .then(if (description != null) Modifier.semantics { contentDescription = description } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        CinemaIcon(icon, Modifier.size(18.dp), tint)
        Text(caption, fontSize = 8.sp, lineHeight = 10.sp, fontWeight = FontWeight.Medium, color = tint,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
