package com.mallstorm.cinemastudio
import android.os.Bundle
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
 WindowCompat.setDecorFitsSystemWindows(window,false)
 WindowInsetsControllerCompat(window,window.decorView).apply { systemBarsBehavior=WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.systemBars()) }
 val manager = getSystemService(CameraManager::class.java)
 val diagnostics = runCatching { manager.cameraIdList.map { id ->
 val c = manager.getCameraCharacteristics(id)
 val fps = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.joinToString() ?: "—"
 val iso = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
 val exposure = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
 "Камера $id | FPS: $fps\nISO: $iso | Выдержка (нс): $exposure | Свет: ${c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)}"
 } }.getOrElse { listOf("Диагностика недоступна: ${it.message}") }
 setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF76C9E8), background = Color(0xFF141619), surface = Color(0xFF171B21))) { Studio(diagnostics, remember { ProjectStore(applicationContext) }) } }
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
 Column(Modifier.fillMaxSize()) {
 if(false) Row(Modifier.fillMaxWidth().height(38.dp).background(Color(0xFF101318)).padding(horizontal=12.dp),verticalAlignment=Alignment.CenterVertically) {
 Text("CINEMA",fontSize=14.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
 Text(" / STUDIO",fontSize=12.sp,color=Color.LightGray)
 Spacer(Modifier.width(16.dp))
 Text(project?.name ?: "Нет проекта",fontSize=12.sp)
 Spacer(Modifier.weight(1f))
 Text(project?.mode ?: "LOCAL",fontSize=11.sp,color=Color.LightGray)
 }
 Row(Modifier.fillMaxWidth().height(42.dp).background(Color(0xFF20262E)).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
 Text("Cinema Studio Pro",fontSize=13.sp,fontWeight=FontWeight.Bold,modifier=Modifier.padding(horizontal=8.dp))
 modules.forEachIndexed { index,label ->
 Box(Modifier.height(42.dp).background(if(selected==index)Color(0xFF344957) else Color.Transparent).clickable{selected=index}.padding(horizontal=13.dp),contentAlignment=Alignment.Center) {
 Text(if(index==1)"CAM" else label,fontSize=12.sp,color=if(selected==index)MaterialTheme.colorScheme.primary else Color.LightGray)
 }
 }
 }
 Column(Modifier.weight(1f).fillMaxWidth().padding(if(selected==1)0.dp else 8.dp).then(if(selected==1||selected==2)Modifier else Modifier.verticalScroll(rememberScrollState()))) {
 when(selected) {
 0 -> Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
 Column(Modifier.weight(1f)) {
 Text("Новый проект",style=MaterialTheme.typography.titleMedium)
 OutlinedTextField(name,{name=it},label={Text("Название")},singleLine=true,modifier=Modifier.fillMaxWidth())
 Row { listOf("Фильм","Шоу").forEach { m -> FilterChip(selected=mode==m,onClick={mode=m},label={Text(m)},modifier=Modifier.padding(end=6.dp)) } }
 Button(enabled=name.isNotBlank(),onClick={project=store.create(name,mode);projects=store.projects();takes=emptyList();name=""}){Text("Создать проект")}
 var showDiagnostics by remember { mutableStateOf(false) }
 TextButton(onClick={showDiagnostics=!showDiagnostics}){Text("Диагностика камер")}
 if(showDiagnostics) diagnostics.forEach{Text(it,fontSize=11.sp)}
 Text("Проекты • "+projects.size,fontSize=12.sp)
 projects.forEach { p -> TextButton(onClick={project=p;takes=store.takes(p.id)}){Text((if(project==p)"● " else "")+p.name+" / "+p.mode)} }
 }
 Column(Modifier.weight(1f)) {
 Text("Медиатека",style=MaterialTheme.typography.titleMedium)
 Text("${takes.size} дублей",fontSize=12.sp,color=Color.LightGray)
 takes.forEachIndexed { i,t -> Card(Modifier.fillMaxWidth().padding(vertical=3.dp)){Row(Modifier.padding(8.dp)){Text("Дубль "+(i+1));Spacer(Modifier.weight(1f));Text("${t.durationUs/1000000} с")}} }
 if(takes.isEmpty()) Text("Снимите первый дубль в разделе Камера",fontSize=12.sp)
 }
 }
 1 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { CameraScreen(store,current){takes=store.takes(current.id)} } }
 2 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { EditorScreen(store,current){selected=1} } }
 3 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id){SoundScreen(store,current)} }
 4 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id){LaboratoryScreen(store,current)} }
 5 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id){LightingScreen(current)} }
 6 -> { val current=project; if(current==null) Text("Сначала создайте проект") else key(current.id) { ExportScreen(store,current) } }
 7 -> Text("Cinema 3D • Движок ещё не подключён")
 else -> Text(modules[selected]+" • Модуль пока недоступен")
 }
 }
 }
 }
}
