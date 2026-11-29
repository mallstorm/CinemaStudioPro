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

private val lightingNames = listOf("Ключевой", "Заполняющий", "Контровой")

@Composable
internal fun LightingScreen(project: Project) {
    val context = LocalContext.current
    val prefs = remember(project.id) { context.getSharedPreferences("lighting_${project.id}", Context.MODE_PRIVATE) }
    val scope=rememberCoroutineScope()
    var selected by rememberSaveable { mutableIntStateOf(0) }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(116.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
            lightingNames.forEachIndexed { index, name ->
                WorkspaceAction(name, Modifier.fillMaxWidth(), icon = "sun", active = index == selected) {
                    selected = index
                }
            }
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            WorkspaceHeading("Схема света", "Вид сверху")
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
                    drawCircle(Color(0xFF213F4D), 15.dp.toPx(), center)
                    drawCircle(CinemaPalette.Text, 3.dp.toPx(), center)
                }
                WorkspaceText("Объект", Modifier.align(Alignment.Center).offset(y = 24.dp))
                points.forEachIndexed { index, (x, y) ->
                    CinemaTool("sun", Modifier.offset(x = maxWidth * x - nodeSize / 2,
                        y = (maxHeight * y - nodeSize / 2).coerceAtLeast(0.dp)).size(nodeSize),
                        active = selected == index, label = lightingNames[index]) { selected = index }
                }
            }
            WorkspaceText("План расстановки · значения задаются вручную")
        }
        WorkspacePanel(Modifier.weight(.78f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            key(selected) {
                val index = selected
                var power by remember { mutableFloatStateOf(prefs.getInt("power$index", 50).coerceIn(0, 100).toFloat()) }
                var temperature by remember { mutableFloatStateOf(prefs.getInt("temp$index", 5600).coerceIn(2700, 7500).toFloat()) }
                var position by remember { mutableStateOf(prefs.getString("position$index", "").orEmpty()) }
                var note by remember { mutableStateOf(prefs.getString("note$index", "").orEmpty()) }
                WorkspaceHeading(lightingNames[index])
                WorkspaceSlider("Мощность", "${power.roundToInt()}%", power, 0f..100f, {
                    power = it
                    prefs.edit().putInt("power$index", it.roundToInt()).apply()
                })
                WorkspaceSlider("Температура", "${temperature.roundToInt()} K", temperature, 2700f..7500f, {
                    temperature = it
                    prefs.edit().putInt("temp$index", it.roundToInt()).apply()
                }, temperature = true)
                WorkspaceField(position, "Расположение", {
                    position = it
                    prefs.edit().putString("position$index", it).apply()
                }, Modifier.fillMaxWidth())
                WorkspaceField(note, "Заметка", {
                    note = it
                    prefs.edit().putString("note$index", it).apply()
                }, Modifier.fillMaxWidth(), singleLine = false)
                var host by remember {mutableStateOf(prefs.getString("host$index","").orEmpty())}
                var universe by remember {mutableStateOf(prefs.getInt("universe$index",0).toString())}
                var dimmer by remember {mutableStateOf(prefs.getInt("dimmer$index",1+index*2).toString())}
                var cct by remember {mutableStateOf(prefs.getInt("cct$index",2+index*2).toString())}
                var result by remember {mutableStateOf("")}
                var sending by remember {mutableStateOf(false)}
                WorkspaceHeading("Art-Net / DMX")
                WorkspaceText("Требуется Art-Net узел и соответствующий профиль светильника. Universe от 0. CCT: 0 = 2700 K, 255 = 7500 K. Остальные DMX-каналы = 0.")
                WorkspaceField(host,"IPv4 узла",{host=it},Modifier.fillMaxWidth())
                WorkspaceField(universe,"Universe",{universe=it},Modifier.fillMaxWidth())
                WorkspaceField(dimmer,"DMX мощность",{dimmer=it},Modifier.fillMaxWidth())
                WorkspaceField(cct,"DMX температура",{cct=it},Modifier.fillMaxWidth())
                WorkspaceAction(if(sending)"Отправка…" else "Отправить DMX",Modifier.fillMaxWidth(),enabled=!sending&&host.isNotBlank()) {
                    sending=true
                    scope.launch {
                        runCatching {kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO){
                            val u=universe.toInt();val d=dimmer.toInt();val t=cct.toInt()
                            sendArtDmx(host,u,d,t,power,temperature)
                            prefs.edit().putString("host$index",host).putInt("universe$index",u).putInt("dimmer$index",d).putInt("cct$index",t).commit()
                        }}.onSuccess {result="UDP-пакет отправлен. Подтверждение от светильника протоколом не предусмотрено"}
                            .onFailure {result=it.message ?: "Ошибка отправки"}
                        sending=false
                    }
                }
                if(result.isNotEmpty())WorkspaceText(result)
            }
        }
    }
}
