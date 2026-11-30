package com.mallstorm.cinemastudio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/**
 * Three explicit regions keep the viewfinder and REC panel measurable during rotation.
 * Landscape follows the reference artboard: rail 49, gap 8, preview, gap 7, controls 214.
 */
@Composable
internal fun CameraWorkLayout(modifier:Modifier=Modifier,content:@Composable ()->Unit) {
    Layout(content=content,modifier=modifier) {children,bounds->
        require(children.size==3)
        val width=bounds.maxWidth
        val height=bounds.maxHeight
        val portrait=height>width
        val rail=49.dp.roundToPx()
        val railGap=8.dp.roundToPx()
        val panelGap=7.dp.roundToPx()
        val controls=if(portrait)width else 214.dp.roundToPx()
        val controlsHeight=if(portrait)367.dp.roundToPx().coerceAtMost(height/2) else height
        val pictureHeight=if(portrait)height-panelGap-controlsHeight else height
        val pictureWidth=(width-rail-railGap-if(portrait)0 else controls+panelGap).coerceAtLeast(1)
        val tools=children[0].measure(Constraints.fixed(rail,pictureHeight.coerceAtLeast(1)))
        val preview=children[1].measure(Constraints.fixed(pictureWidth,pictureHeight.coerceAtLeast(1)))
        val panel=children[2].measure(Constraints.fixed(controls.coerceAtLeast(1),controlsHeight.coerceAtLeast(1)))
        layout(width,height) {
            tools.placeRelative(0,0)
            preview.placeRelative(rail+railGap,0)
            panel.placeRelative(if(portrait)0 else width-controls,if(portrait)pictureHeight+panelGap else 0)
        }
    }
}
