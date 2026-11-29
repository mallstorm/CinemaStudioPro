package com.mallstorm.cinemastudio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal object CinemaPalette {
    val Background = Color(0xFF0B1017)
    val Panel = Color(0xFF0B1118)
    val Control = Color(0xFF131C24)
    val Border = Color(0xFF263440)
    val Active = Color(0xFF133541)
    val Accent = Color(0xFF49C7F0)
    val Text = Color(0xFFF3F6FA)
    val Muted = Color(0xFFA3AFBC)
    val Disabled = Color(0xFF778390)
    val Track = Color(0xFF303943)
    val Danger = Color(0xFFFF6976)
    val Success = Color(0xFF90DD90)
    val Shape = RoundedCornerShape(6.dp)
}

@Composable
internal fun WorkspacePanel(
    modifier: Modifier = Modifier,
    inset: PaddingValues = PaddingValues(9.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier.clip(CinemaPalette.Shape)
            .background(CinemaPalette.Panel)
            .border(1.dp, CinemaPalette.Border, CinemaPalette.Shape)
            .padding(inset),
        verticalArrangement = Arrangement.spacedBy(7.dp),
        content = content,
    )
}

@Composable
internal fun WorkspaceHeading(title: String, detail: String? = null) {
    Row(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = CinemaPalette.Text, fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, color = CinemaPalette.Muted, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
internal fun WorkspaceText(label: String, modifier: Modifier = Modifier, color: Color = CinemaPalette.Muted) {
    Text(label, modifier, color = color, fontSize = 11.sp, lineHeight = 15.sp)
}

@Composable
internal fun WorkspaceValue(label: String, modifier: Modifier = Modifier, color: Color = CinemaPalette.Text) {
    Text(label, modifier, color = color, fontSize = 11.sp, fontFamily = FontFamily.Monospace, maxLines = 1)
}

@Composable
internal fun WorkspaceAction(
    label: String,
    modifier: Modifier = Modifier,
    icon: String? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = when {
        !enabled -> CinemaPalette.Disabled
        danger -> CinemaPalette.Danger
        active -> CinemaPalette.Accent
        else -> CinemaPalette.Text
    }
    Row(
        modifier.height(34.dp).clip(CinemaPalette.Shape)
            .background(if (active && enabled) CinemaPalette.Active else CinemaPalette.Control)
            .border(1.dp, if (active && enabled) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.Shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        if (icon != null) CinemaIcon(icon, Modifier.size(16.dp), tint)
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = tint,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun WorkspaceRail(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp), content = content)
}

@Composable
internal fun WorkspaceField(
    value: String,
    label: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier,
        label = { Text(label, fontSize = 11.sp) },
        singleLine = singleLine, shape = CinemaPalette.Shape, textStyle = MaterialTheme.typography.bodySmall,
    )
}

@Composable
internal fun WorkspaceSlider(
    label: String,
    reading: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit,
    temperature: Boolean = false,
    onFinished:()->Unit={},
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            WorkspaceText(label, Modifier.weight(1f), CinemaPalette.Text)
            WorkspaceValue(reading)
        }
        CinemaSlider(value, range.start, range.endInclusive, label = label, temperature = temperature,onFinished=onFinished,onChange = onChange)
    }
}

@Composable
internal fun WorkspaceProgress(value: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(5.dp).clip(CinemaPalette.Shape).background(CinemaPalette.Track)) {
        Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).fillMaxHeight().background(
            Brush.horizontalGradient(listOf(Color(0xFF18779C), CinemaPalette.Accent)),
        ))
    }
}

@Composable
internal fun WorkspaceDivider(modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(1.dp)) {
        drawLine(CinemaPalette.Border, Offset(0f, center.y), Offset(size.width, center.y),
            strokeWidth = 1.dp.toPx(), cap = StrokeCap.Butt)
    }
}

@Composable
internal fun WorkspaceEmpty(message: String, action: String? = null, onAction: () -> Unit = {}) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        WorkspacePanel(Modifier.widthIn(max = 310.dp), PaddingValues(16.dp)) {
            WorkspaceText(message, color = CinemaPalette.Text)
            if (action != null) WorkspaceAction(action, icon = "folder", active = true, onClick = onAction)
        }
    }
}

internal fun cinemaTimeUs(us: Long): String {
    val seconds = us / 1_000_000
    return java.lang.String.format(
        java.util.Locale.ROOT, "%02d:%02d:%02d.%03d", seconds / 3600, seconds / 60 % 60,
        seconds % 60, us / 1000 % 1000,
    )
}
