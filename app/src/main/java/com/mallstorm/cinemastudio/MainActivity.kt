package com.mallstorm.cinemastudio
import android.os.Bundle
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraCharacteristics
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) {
 super.onCreate(savedInstanceState)
 val manager = getSystemService(CameraManager::class.java)
 val diagnostics = runCatching { manager.cameraIdList.map { id ->
 val c = manager.getCameraCharacteristics(id)
 val fps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString() ?: "—"
 val iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
 val exposure = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
 "Камера $id | FPS: $fps\nISO: $iso | Выдержка (нс): $exposure | Свет: ${c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)}"
 } }.getOrElse { listOf("Диагностика недоступна: ${it.message}") }
 setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE6AD62), background = Color(0xFF141619), surface = Color(0xFF202328))) { Studio(diagnostics, remember { ProjectStore(applicationContext) }) } }
 }
}
@Composable fun Studio(diagnostics: List<String>, store: ProjectStore) {
 val modules = listOf("Проекты","Камера","Монтаж","Звук","Лаборатория","Свет","Экспорт","Cinema 3D")
 var selected by remember { mutableStateOf(0) }
 var projects by remember { mutableStateOf(store.projects()) }
 var project by remember { mutableStateOf(projects.firstOrNull()) }
 var name by remember { mutableStateOf("") }
 var mode by remember { mutableStateOf("Фильм") }
 var takes by remember { mutableStateOf(project?.let { store.takes(it.id) } ?: emptyList()) }
 Surface(Modifier.fillMaxSize()) {
 Row(Modifier.fillMaxSize().padding(12.dp)) {
 Column(Modifier.width(150.dp).verticalScroll(rememberScrollState())) {
 Text("CINEMA STUDIO", style = MaterialTheme.typography.titleMedium)
 modules.forEachIndexed { index, label -> TextButton(onClick = { selected = index }) { Text(label, color = if (selected == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) } }
 }
 Column(Modifier.weight(1f).padding(16.dp).then(if(selected==1 || selected==2) Modifier else Modifier.verticalScroll(rememberScrollState()))) {
 Text(modules[selected], style = MaterialTheme.typography.headlineMedium)
 Spacer(Modifier.height(16.dp))
 when(selected) {
 0 -> {
 OutlinedTextField(value=name,onValueChange={name=it},label={Text("Название проекта")})
 Row { listOf("Фильм","Шоу").forEach { m -> TextButton(onClick={mode=m}){Text(if(mode==m)"● "+m else m)} } }
 Button(enabled=name.isNotBlank(),onClick={project=store.create(name,mode);projects=store.projects();takes=emptyList();name=""}){Text("Создать проект")}
 projects.forEach { p -> TextButton(onClick={project=p;takes=store.takes(p.id)}){Text((if(project==p)"● " else "")+p.name+" • "+p.mode)} }
 Text("Медиатека")
 takes.forEach { Text(it.id+" • "+it.durationUs/1000000+" с") }
 }
 1 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { CameraScreen(store,current){takes=store.takes(current.id)} } }
 2 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { EditorScreen(store,current){selected=1} } }
 6 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { ExportScreen(store,current) } }
 7 -> Text("Павильон / Конструктор 3D-фильмов\nДвижок ещё не подключён.")
 else -> Text("Модуль в разработке. Функциональность пока недоступна.")
 }
 }
 }
 }
}
