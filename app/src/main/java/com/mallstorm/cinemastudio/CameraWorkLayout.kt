package com.mallstorm.cinemastudio

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** Three explicit regions keep the viewfinder and REC panel measurable during rotation. */
@Composable
internal fun CameraWorkLayout(modifier:Modifier=Modifier,content:@Composable ()->Unit) {
    Layout(content=content,modifier=modifier) {children,bounds->
        require(children.size==3)
        val width=bounds.maxWidth
        val height=bounds.maxHeight
        val gap=8.dp.roundToPx()
        val portrait=height>width
        val rail=if(portrait)48.dp.roundToPx() else (width*.053f).toInt()
        val controls=if(portrait)width else (width*.245f).toInt()
        val pictureHeight=if(portrait)((height-gap)*.64f).toInt() else height
        val controlsHeight=if(portrait)height-pictureHeight-gap else height
        val pictureWidth=(width-rail-gap-if(portrait)0 else controls+gap).coerceAtLeast(1)
        val tools=children[0].measure(Constraints.fixed(rail.coerceAtLeast(1),pictureHeight.coerceAtLeast(1)))
        val preview=children[1].measure(Constraints.fixed(pictureWidth,pictureHeight.coerceAtLeast(1)))
        val panel=children[2].measure(Constraints.fixed(controls.coerceAtLeast(1),controlsHeight.coerceAtLeast(1)))
        layout(width,height) {
            tools.placeRelative(0,0)
            preview.placeRelative(rail+gap,0)
            panel.placeRelative(if(portrait)0 else width-controls,if(portrait)pictureHeight+gap else 0)
        }
    }
}
