package com.mallstorm.cinemastudio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun MixerStrip(
    name: String, icon: String, gain: Float, selected: Boolean, mute: Boolean, solo: Boolean,
    onSelect: () -> Unit, onGain: (Float) -> Unit, onMute: () -> Unit, onSolo: () -> Unit,
) {
    val change by rememberUpdatedState(onGain)
    Column(
        Modifier.width(76.dp).fillMaxHeight().clip(CinemaPalette.PanelShape).background(Color(0xFF111A24))
            .border(1.dp, if (selected) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.PanelShape)
            .clickable(onClick = onSelect).padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        CinemaIcon(icon, Modifier.size(16.dp), CinemaPalette.Accent)
        Text(name, fontSize = 9.sp, lineHeight = 11.sp, color = CinemaPalette.Text, maxLines = 2,
            minLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        Canvas(Modifier.weight(1f).width(44.dp)
            .semantics {
                contentDescription = name
                progressBarRangeInfo = ProgressBarRangeInfo(gain, 0f..2f)
                setProgress { change(it.coerceIn(0f, 2f)); true }
            }
            .pointerInput(Unit) { detectTapGestures { change(((1f - it.y / size.height) * 2f).coerceIn(0f, 2f)) } }
            .pointerInput(Unit) {
                detectVerticalDragGestures { event, _ ->
                    change(((1f - event.position.y / size.height) * 2f).coerceIn(0f, 2f)); event.consume()
                }
            }) {
            val top = 7.dp.toPx()
            val length = (size.height - top * 2).coerceAtLeast(1f)
            val y = top + length * (1f - gain / 2f)
            drawLine(CinemaPalette.Track, Offset(center.x, top), Offset(center.x, top + length), 4.dp.toPx(), StrokeCap.Round)
            drawLine(CinemaPalette.Accent, Offset(center.x, y), Offset(center.x, top + length), 4.dp.toPx(), StrokeCap.Round)
            for (i in 0..8) {
                val tick = top + length * i / 8
                drawLine(CinemaPalette.Border, Offset(4.dp.toPx(), tick), Offset(12.dp.toPx(), tick), 1.dp.toPx())
            }
            drawRoundRect(CinemaPalette.Text, Offset(center.x - 13.dp.toPx(), y - 6.dp.toPx()),
                Size(26.dp.toPx(), 12.dp.toPx()), CornerRadius(3.dp.toPx()))
            drawLine(Color(0xFF17212B), Offset(center.x - 9.dp.toPx(), y), Offset(center.x + 9.dp.toPx(), y), 2.dp.toPx())
        }
        WorkspaceValue("${(gain * 100).roundToInt()}%")
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            WorkspaceAction("M", Modifier.weight(1f), active = mute, onClick = onMute)
            WorkspaceAction("S", Modifier.weight(1f), active = solo, onClick = onSolo)
        }
    }
}
