package com.mallstorm.cinemastudio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Palette swatch per look; the real result is shown on the clip above. */
private fun swatch(look: StudioLook): List<Color> = when (look) {
    StudioLook.NONE -> listOf(Color(0xFF59616B), Color(0xFF2B3037))
    StudioLook.BLOCKBUSTER -> listOf(Color(0xFF0F6C78), Color(0xFFE08A35))
    StudioLook.NOIR -> listOf(Color(0xFFE8E8E8), Color(0xFF050505))
    StudioLook.RETRO -> listOf(Color(0xFFD8B27A), Color(0xFF6A4630))
    StudioLook.THRILLER -> listOf(Color(0xFF7FA3B8), Color(0xFF10222E))
    StudioLook.BLEACH -> listOf(Color(0xFFC9C3B8), Color(0xFF3B3A36))
    StudioLook.COMIC -> listOf(Color(0xFFFFC21C), Color(0xFFE0452B), Color(0xFF14101A))
    StudioLook.ANAGLYPH -> listOf(Color(0xFFE5303A), Color(0xFF16C9D8))
}

@Composable
internal fun LookPicker(active: StudioLook, onPick: (StudioLook) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        StudioLook.entries.forEach { look ->
            val chosen = look == active
            Column(
                Modifier.width(78.dp).clip(CinemaPalette.Shape)
                    .border(if (chosen) 2.dp else 1.dp, if (chosen) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.Shape)
                    .clickable(role = Role.Button) { onPick(look) }.padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(Modifier.fillMaxWidth().height(46.dp).clip(CinemaPalette.Shape).background(Brush.linearGradient(swatch(look))))
                Text(look.label, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 2, minLines = 2,
                    fontWeight = FontWeight.Medium, color = if (chosen) CinemaPalette.Accent else CinemaPalette.Text,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
