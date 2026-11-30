package com.mallstorm.cinemastudio

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Picture plus transport. With [side] controls and enough width the buttons move beside the
 * picture, so the video keeps the full height of its panel.
 */
@Composable
internal fun MonitorLayout(
    modifier: Modifier,
    side: (@Composable ColumnScope.() -> Unit)?,
    transport: @Composable ColumnScope.() -> Unit,
    bar: (@Composable RowScope.() -> Unit)? = null,
    picture: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (bar != null) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                picture(Modifier.weight(1f).fillMaxWidth())
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    bar()
                    Column(Modifier.width(150.dp), content = transport)
                }
            }
        } else if (side != null && maxWidth >= 430.dp) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(180.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    side()
                    Spacer(Modifier.weight(1f))
                    transport()
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                side?.invoke(this)
                picture(Modifier.weight(1f).fillMaxWidth())
                transport()
            }
        }
    }
}
