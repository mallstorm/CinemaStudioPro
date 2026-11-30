package com.mallstorm.cinemastudio

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class DrawerSide { LEFT, RIGHT }

/**
 * The one slide-out plate of the app. It enters from [side], closes by the cross, a swipe back
 * to its edge, a tap outside or the system Back gesture. The caller composes it only while open;
 * [onClose] arrives after the plate has left the screen. Place it last inside a full-size Box.
 */
@Composable
internal fun StudioDrawer(
    title: String,
    onClose: () -> Unit,
    side: DrawerSide = DrawerSide.RIGHT,
    width: Dp = 300.dp,
    dim: Boolean = true,
    locked: Boolean = false,
    tabs: List<String> = emptyList(),
    tab: Int = 0,
    onTab: (Int) -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val visible = remember { MutableTransitionState(false).apply { targetState = true } }
    val close by rememberUpdatedState(onClose)
    val isLocked by rememberUpdatedState(locked)
    fun dismiss() { if (!isLocked) visible.targetState = false }
    LaunchedEffect(visible.currentState, visible.targetState, visible.isIdle) {
        if (visible.isIdle && !visible.currentState && !visible.targetState) close()
    }
    BackHandler { dismiss() }
    val left = side == DrawerSide.LEFT
    val direction = if (left) -1 else 1
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(visible, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
            Box(Modifier.fillMaxSize().background(if (dim) Color(0x80000000) else Color.Transparent)
                .clickable(remember { MutableInteractionSource() }, null) { dismiss() })
        }
        AnimatedVisibility(
            visible, Modifier.align(if (left) Alignment.CenterStart else Alignment.CenterEnd),
            enter = slideInHorizontally(tween(220)) { it * direction },
            exit = slideOutHorizontally(tween(180)) { it * direction },
        ) {
            val shape = if (left) RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
                else RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
            Row(Modifier.width(width).fillMaxHeight().clip(shape).background(CinemaPalette.Panel)
                .border(1.dp, CinemaPalette.Border, shape)
                .clickable(remember { MutableInteractionSource() }, null) {}
                .pointerInput(left) {
                    var travelled = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { travelled = 0f },
                        onDragEnd = { if (travelled * direction > 60.dp.toPx()) dismiss() },
                    ) { change, amount -> travelled += amount; change.consume() }
                }) {
                if (!left) DrawerGrip()
                Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 9.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { WorkspaceHeading(title) }
                        QuickButton("close", uiText(R.string.ui_a7a4033657e8), Modifier.size(30.dp),
                            enabled = !locked) { dismiss() }
                    }
                    if (tabs.isNotEmpty()) PanelTabs(tabs, tab, true, onTab)
                    key(tab) {
                        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
                    }
                    footer?.let { Column(verticalArrangement = Arrangement.spacedBy(5.dp), content = it) }
                }
                if (left) DrawerGrip()
            }
        }
    }
}

@Composable
private fun DrawerGrip() {
    Box(Modifier.width(9.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
        Box(Modifier.size(3.dp, 44.dp).clip(RoundedCornerShape(2.dp)).background(CinemaPalette.Track))
    }
}

/** A large touch row of a drawer: icon, title and an optional explanation. */
@Composable
internal fun DrawerChoice(
    icon: String, title: String, detail: String? = null, enabled: Boolean = true, active: Boolean = false,
    onClick: () -> Unit,
) {
    val tint = if (enabled) CinemaPalette.Text else CinemaPalette.Disabled
    Row(
        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(CinemaPalette.PanelShape)
            .background(if (active) CinemaPalette.ActiveFill else CinemaPalette.IdleFill)
            .border(1.dp, if (active) CinemaPalette.Accent else CinemaPalette.Border, CinemaPalette.PanelShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        CinemaIcon(icon, Modifier.size(21.dp), if (enabled) CinemaPalette.Accent else CinemaPalette.Disabled)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, color = tint,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, fontSize = 9.sp, lineHeight = 12.sp, color = CinemaPalette.Muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Header of a lower plate; tapping it slides the plate down to give the picture the room. */
@Composable
internal fun DeckHandle(title: String, open: Boolean, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    Row(
        modifier.height(26.dp).clip(CinemaPalette.Shape).clickable(role = Role.Button, onClick = onToggle),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(if (open) "▾" else "▴", fontSize = 14.sp, color = CinemaPalette.Accent)
        Text(title, fontSize = 11.sp, color = CinemaPalette.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
