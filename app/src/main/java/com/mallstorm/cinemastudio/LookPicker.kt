package com.mallstorm.cinemastudio

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Order of the side panel: the most used looks come first. "Без фильтра" removes the look. */
internal val PANEL_LOOKS: List<StudioLook> = listOf(
    StudioLook.NONE, StudioLook.BLOCKBUSTER, StudioLook.NOIR,
    StudioLook.COMIC, StudioLook.RETRO, StudioLook.THRILLER,
).let { first -> first + StudioLook.entries.filterNot { it in first } }

/** Groups of the extended filter drawer. */
internal val LOOK_GROUPS: List<Pair<Int, List<StudioLook>>> = listOf(
    R.string.look_group_cinema to listOf(StudioLook.NONE, StudioLook.BLOCKBUSTER, StudioLook.THRILLER,
        StudioLook.NOIR, StudioLook.BLEACH),
    R.string.look_group_film to listOf(StudioLook.RETRO, StudioLook.FILM, StudioLook.VHS),
    R.string.look_group_art to listOf(StudioLook.COMIC, StudioLook.WATERCOLOR, StudioLook.SKETCH, StudioLook.NEON),
    R.string.look_group_effects to listOf(StudioLook.ANAGLYPH, StudioLook.MINIATURE),
)

@Composable
internal fun LookGrid(
    looks: List<StudioLook>, columns: Int, active: StudioLook, thumbnails: Map<StudioLook, ImageBitmap>,
    onPick: (StudioLook) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        looks.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                row.forEach { look -> LookTile(look, look == active, thumbnails[look], Modifier.weight(1f)) { onPick(look) } }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun LookTile(look: StudioLook, chosen: Boolean, image: ImageBitmap?, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(CinemaPalette.Shape)
            .border(if (chosen) 2.dp else 1.dp, if (chosen) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.Shape)
            .clickable(role = Role.Button, onClick = onClick).padding(3.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f).clip(CinemaPalette.Shape).background(CinemaPalette.Control)) {
            if (image != null) Image(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
        Text(look.label, fontSize = 8.sp, lineHeight = 10.sp, maxLines = 2, minLines = 2,
            fontWeight = FontWeight.Medium, color = if (chosen) CinemaPalette.Accent else CinemaPalette.Text,
            textAlign = TextAlign.Center)
    }
}
