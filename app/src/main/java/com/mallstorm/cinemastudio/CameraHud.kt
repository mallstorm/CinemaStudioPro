package com.mallstorm.cinemastudio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val HudFill = Color(0xB30A0D11)

/** Square tool of the left camera rail: either an icon or a large value with a caption. */
@Composable
internal fun RailTile(
    modifier: Modifier = Modifier,
    title: String? = null,
    caption: String? = null,
    icon: String? = null,
    active: Boolean = false,
    enabled: Boolean = true,
    dimmed: Boolean = false,
    label: String = title ?: icon.orEmpty(),
    onClick: () -> Unit,
) {
    val shape = CinemaPalette.Shape
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(if (active) CinemaPalette.ActiveFill else CinemaPalette.IdleFill)
            .border(1.dp, if (active) CinemaPalette.Accent.copy(alpha = .75f) else CinemaPalette.Border, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        val tint = if (dimmed || (!enabled && caption == null)) CinemaPalette.Disabled else CinemaPalette.Text
        if (icon != null) CinemaIcon(icon, Modifier.size(22.dp), if (active) CinemaPalette.Accent else tint)
        if (title != null) Text(title, fontSize = if (caption != null) 15.sp else 13.sp, lineHeight = 17.sp,
            fontWeight = FontWeight.Bold, color = tint, maxLines = 1)
        if (caption != null) Text(caption, fontSize = 7.sp, lineHeight = 9.sp, fontWeight = FontWeight.Medium,
            color = if (dimmed) CinemaPalette.Disabled else Color(0xFFD5DDE5), maxLines = 1)
    }
}

@Composable
internal fun HudPill(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.height(22.dp).clip(RoundedCornerShape(11.dp)).background(HudFill).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        content = content,
    )
}

@Composable
internal fun HudText(text: String, color: Color = Color.White, size: Int = 11, bold: Boolean = false) {
    Text(text, color = color, fontSize = size.sp, lineHeight = (size + 3).sp,
        fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Two segmented bars: current microphone level and held peak, both from the recorded PCM stream. */
@Composable
internal fun HudMeter(level: Float, peakDb: Float, reading: String, modifier: Modifier = Modifier) {
    val db = if (level > 0f) 20f * kotlin.math.log10(level) else -120f
    Row(modifier.height(28.dp).clip(RoundedCornerShape(10.dp)).background(HudFill).padding(horizontal = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(db, peakDb).forEach { value ->
                Canvas(Modifier.size(96.dp, 6.dp)) {
                    val count = 24
                    val lit = (((value + 60f) / 60f).coerceIn(0f, 1f) * count).toInt()
                    val step = size.width / count
                    repeat(count) { i ->
                        val color = if (i >= lit) Color(0xFF454C55) else if (i < 15) Color(0xFF64E321)
                            else if (i < 21) Color(0xFFD8D12C) else Color(0xFFF08A2C)
                        drawRect(color, Offset(i * step, 0f), Size(step * .72f, size.height))
                    }
                }
            }
        }
        Text(reading, Modifier.width(40.dp), color = Color.White, fontSize = 7.sp, lineHeight = 9.sp,
            fontWeight = FontWeight.Medium, maxLines = 2)
    }
}

@Composable
internal fun PanelTabs(items: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(27.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEachIndexed { index, title ->
            val active = index == selected
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CinemaPalette.Shape)
                    .background(if (active) CinemaPalette.ActiveFill else CinemaPalette.IdleFill)
                    .border(1.dp, if (active) CinemaPalette.Accent else Color.Transparent, CinemaPalette.Shape)
                    .clickable(enabled = enabled, role = Role.Tab) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(title, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    color = if (active) CinemaPalette.Accent else CinemaPalette.Muted, maxLines = 1)
            }
        }
    }
}

/** Exposure row of the reference: label left, large value right, slider underneath. */
@Composable
internal fun CameraParameter(
    label: String,
    reading: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    temperature: Boolean = false,
    onChange: (Float) -> Unit,
) {
    Column(modifier.fillMaxWidth().padding(horizontal = 5.dp), verticalArrangement = Arrangement.Center) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 10.sp, lineHeight = 14.sp, color = CinemaPalette.Text, maxLines = 1)
            Text(reading, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold,
                color = if (enabled) CinemaPalette.Text else CinemaPalette.Muted, maxLines = 1)
        }
        Box(Modifier.fillMaxWidth().padding(start = if (temperature) 0.dp else 58.dp)) {
            CinemaSlider(value, range.start, range.endInclusive, Modifier.fillMaxWidth(), label = label,
                temperature = temperature) { if (enabled) onChange(it) }
            if (!enabled) Box(Modifier.matchParentSize().background(CinemaPalette.Panel.copy(alpha = .5f)))
        }
    }
}

@Composable
internal fun QuickButton(
    icon: String, label: String, modifier: Modifier = Modifier, text: String? = null,
    active: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) {
    Row(
        modifier.fillMaxHeight().clip(CinemaPalette.Shape)
            .background(if (active) CinemaPalette.Active else Color.Transparent)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        val tint = if (!enabled) CinemaPalette.Disabled else if (active) CinemaPalette.Accent else CinemaPalette.Text
        CinemaIcon(icon, Modifier.size(20.dp), tint)
        if (text != null) Text(text, fontSize = 11.sp, color = tint, maxLines = 1)
    }
}

@Composable
internal fun RoundCameraButton(icon: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(CinemaPalette.IdleFill)
            .border(1.dp, Color(0xFF3D414B), CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { CinemaIcon(icon, Modifier.size(23.dp), if (enabled) CinemaPalette.Text else CinemaPalette.Disabled) }
}

@Composable
internal fun RecordButton(recording: Boolean, enabled: Boolean, label: String, size: Dp = 74.dp, onClick: () -> Unit) {
    Box(
        Modifier.size(size).clip(CircleShape).semantics { contentDescription = label }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .border(3.dp, if (enabled) Color.White else Color(0xFF7B848D), CircleShape).padding(6.dp).clip(CircleShape)
            .background(SolidColor(if (enabled) CinemaPalette.Record else Color(0xFF6E2A30))),
        contentAlignment = Alignment.Center,
    ) {
        if (recording) Box(Modifier.size(22.dp).background(Color(0xFFFF9A9E), RoundedCornerShape(5.dp)))
    }
}

/** Slide-over sheet used for camera options instead of a system dialog. */
@Composable
internal fun CameraSheet(
    title: String, closeLabel: String, onClose: () -> Unit, modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color(0x66000000))
        .clickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
            indication = null, onClick = onClose)) {
        Column(
            modifier.align(Alignment.CenterEnd).fillMaxHeight().width(330.dp).clip(CinemaPalette.PanelShape)
                .background(CinemaPalette.Panel).border(1.dp, CinemaPalette.Border, CinemaPalette.PanelShape)
                .clickable(interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                    indication = null) {}
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { WorkspaceHeading(title) }
                QuickButton("close", closeLabel, Modifier.size(30.dp), onClick = onClose)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
    }
}

@Composable
internal fun SheetSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(CinemaPalette.PanelShape).background(Color(0xFF16181D)).padding(9.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(title.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = CinemaPalette.Accent)
        content()
    }
}
