package com.mallstorm.cinemastudio

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

@Composable
internal fun CameraPrompter(text:String,speed:Float,running:Boolean,modifier:Modifier) {
    val scroll=rememberScrollState()
    val density=LocalDensity.current.density
    LaunchedEffect(text){scroll.scrollTo(0)}
    LaunchedEffect(running,speed,text) {
        var position=scroll.value.toFloat()
        while(running) {
            delay(32)
            position=(position+speed*density*.032f).coerceAtMost(scroll.maxValue.toFloat())
            scroll.scrollTo(position.toInt())
        }
    }
    Text(text,modifier.background(Color.Black.copy(alpha=.58f)).verticalScroll(scroll).padding(12.dp),
        color=Color.White,fontSize=22.sp,lineHeight=30.sp)
}
