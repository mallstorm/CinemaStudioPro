package com.mallstorm.cinemastudio

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val lightingNames = listOf(uiText(R.string.ui_0c029b5d745d), uiText(R.string.ui_52a4fa06b046), uiText(R.string.ui_f67ce82160aa))

@Composable
internal fun LightingScreen(project: Project, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember(project.id) { context.getSharedPreferences("lighting_${project.id}", Context.MODE_PRIVATE) }
    val scope=rememberCoroutineScope()
    var selected by rememberSaveable { mutableIntStateOf(0) }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(116.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceAction(uiText(R.string.light_back), Modifier.fillMaxWidth(), icon = "back", onClick = onBack)
            lightingNames.forEachIndexed { index, name ->
                WorkspaceAction(name, Modifier.fillMaxWidth(), icon = "sun", active = index == selected) {
                    selected = index
                }
            }
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            WorkspaceHeading(uiText(R.string.ui_8c7b0af5dc6f), uiText(R.string.ui_51eed7690059))
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(CinemaPalette.Background)) {
                val points = listOf(.23f to .72f, .77f to .72f, .5f to .17f)
                val nodeSize = 34.dp
                Canvas(Modifier.fillMaxSize()) {
                    repeat(7) { index ->
                        val x = size.width * (index + 1) / 8
                        drawLine(CinemaPalette.Border.copy(alpha = .45f), Offset(x, 0f), Offset(x, size.height))
                    }
                    repeat(5) { index ->
                        val y = size.height * (index + 1) / 6
                        drawLine(CinemaPalette.Border.copy(alpha = .45f), Offset(0f, y), Offset(size.width, y))
                    }
                    points.forEachIndexed { index, (x, y) ->
                        drawLine(
                            if (selected == index) CinemaPalette.Accent else CinemaPalette.Border,
                            Offset(x * size.width, y * size.height), center, strokeWidth = 1.5.dp.toPx(),
                        )
                    }
                    drawCircle(Color(0xFF453719), 15.dp.toPx(), center)
                    drawCircle(CinemaPalette.Text, 3.dp.toPx(), center)
                }
                WorkspaceText(uiText(R.string.ui_cedecb919c3a), Modifier.align(Alignment.Center).offset(y = 24.dp))
                points.forEachIndexed { index, (x, y) ->
                    CinemaTool("sun", Modifier.offset(x = maxWidth * x - nodeSize / 2,
                        y = (maxHeight * y - nodeSize / 2).coerceAtLeast(0.dp)).size(nodeSize),
                        active = selected == index, label = lightingNames[index]) { selected = index }
                }
            }
            WorkspaceText(uiText(R.string.ui_1ee6e1e67337))
        }
        WorkspacePanel(Modifier.weight(.78f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            key(selected) {
                val index = selected
                var power by remember { mutableFloatStateOf(prefs.getInt("power$index", 50).coerceIn(0, 100).toFloat()) }
                var temperature by remember { mutableFloatStateOf(prefs.getInt("temp$index", 5600).coerceIn(2700, 7500).toFloat()) }
                var position by remember { mutableStateOf(prefs.getString("position$index", "").orEmpty()) }
                var note by remember { mutableStateOf(prefs.getString("note$index", "").orEmpty()) }
                WorkspaceHeading(lightingNames[index])
                WorkspaceSlider(uiText(R.string.ui_636a8acc121c), "${power.roundToInt()}%", power, 0f..100f, {
                    power = it
                    prefs.edit().putInt("power$index", it.roundToInt()).apply()
                })
                WorkspaceSlider(uiText(R.string.ui_8aa1d054af3f), "${temperature.roundToInt()} K", temperature, 2700f..7500f, {
                    temperature = it
                    prefs.edit().putInt("temp$index", it.roundToInt()).apply()
                }, temperature = true)
                WorkspaceField(position, uiText(R.string.ui_a70a9ff4fc1e), {
                    position = it
                    prefs.edit().putString("position$index", it).apply()
                }, Modifier.fillMaxWidth())
                WorkspaceField(note, uiText(R.string.ui_025e14681a4c), {
                    note = it
                    prefs.edit().putString("note$index", it).apply()
                }, Modifier.fillMaxWidth(), singleLine = false)
                var artnetOpen by rememberSaveable { mutableStateOf(false) }
                WorkspaceAction("Art-Net / DMX", Modifier.fillMaxWidth(), icon = "sliders", active = artnetOpen) { artnetOpen = !artnetOpen }
                if (artnetOpen) {
                var host by remember {mutableStateOf(prefs.getString("host$index","").orEmpty())}
                var universe by remember {mutableStateOf(prefs.getInt("universe$index",0).toString())}
                var dimmer by remember {mutableStateOf(prefs.getInt("dimmer$index",1+index*2).toString())}
                var cct by remember {mutableStateOf(prefs.getInt("cct$index",2+index*2).toString())}
                var result by remember {mutableStateOf("")}
                var sending by remember {mutableStateOf(false)}
                WorkspaceText(uiText(R.string.ui_2c9d4f7cfb8d))
                WorkspaceField(host,uiText(R.string.ui_7a10651a13b6),{host=it},Modifier.fillMaxWidth())
                WorkspaceField(universe,"Universe",{universe=it},Modifier.fillMaxWidth())
                WorkspaceField(dimmer,uiText(R.string.ui_c2f46de2b02c),{dimmer=it},Modifier.fillMaxWidth())
                WorkspaceField(cct,uiText(R.string.ui_af63cf55ab22),{cct=it},Modifier.fillMaxWidth())
                WorkspaceAction(if(sending)uiText(R.string.ui_b9516a6281a2) else uiText(R.string.ui_c64ebd30f1ec),Modifier.fillMaxWidth(),enabled=!sending&&host.isNotBlank()) {
                    sending=true
                    scope.launch {
                        runCatching {kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                            val u=universe.toInt();val d=dimmer.toInt();val t=cct.toInt()
                            require(d in 1..512 && t in 1..512 && d!=t){uiText(R.string.ui_de0541c8800a)}
                            check(prefs.edit().putString("host$index",host.trim()).putInt("universe$index",u).putInt("dimmer$index",d).putInt("cct$index",t).commit())
                            val levels=ByteArray(512)
                            val used=mutableSetOf<Int>()
                            repeat(3){lamp->
                                if(prefs.getString("host$lamp","")==host.trim() && prefs.getInt("universe$lamp",0)==u) {
                                    val dim=prefs.getInt("dimmer$lamp",1+lamp*2)
                                    val temp=prefs.getInt("cct$lamp",2+lamp*2)
                                    require(dim in 1..512 && temp in 1..512 && used.add(dim)&&used.add(temp)){uiText(R.string.ui_99bd3c0a5ff4)}
                                    levels[dim-1]=(prefs.getInt("power$lamp",50).coerceIn(0,100)*2.55f).roundToInt().toByte()
                                    levels[temp-1]=((prefs.getInt("temp$lamp",5600).coerceIn(2700,7500)-2700)/4800f*255).roundToInt().toByte()
                                }
                            }
                            sendArtDmx(host,u,levels)
                        }}.onSuccess {result=uiText(R.string.ui_cfb27f57bf79)}
                            .onFailure {result=it.message ?: uiText(R.string.ui_0d848870cfe6)}
                        sending=false
                    }
                }
                if(result.isNotEmpty())WorkspaceText(result)
                }
            }
        }
    }
}
