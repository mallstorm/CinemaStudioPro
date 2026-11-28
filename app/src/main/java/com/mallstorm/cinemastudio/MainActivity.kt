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
 setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFFE6AD62), background = Color(0xFF141619), surface = Color(0xFF202328))) { Studio(diagnostics) } }
 }
}
@Composable fun Studio(diagnostics: List<String>) {
 val modules = listOf("Проекты","Камера","Монтаж","Звук","Лаборатория","Свет","Экспорт","Cinema 3D")
 var selected by remember { mutableStateOf(0) }
 Surface(Modifier.fillMaxSize()) {
 Row(Modifier.fillMaxSize().padding(12.dp)) {
 Column(Modifier.width(150.dp).verticalScroll(rememberScrollState())) {
 Text("CINEMA STUDIO", style = MaterialTheme.typography.titleMedium)
 modules.forEachIndexed { index, label -> TextButton(onClick = { selected = index }) { Text(label, color = if (selected == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface) } }
 }
 Column(Modifier.weight(1f).padding(16.dp).verticalScroll(rememberScrollState())) {
 Text(modules[selected], style = MaterialTheme.typography.headlineMedium)
 Spacer(Modifier.height(16.dp))
 when(selected) {
 0 -> Text("Cinema Studio Pro • 0.1.0 Alpha\nКаркас рабочих пространств. Создание проектов ещё не реализовано.")
 1 -> { Text("Диагностика Camera2"); diagnostics.forEach { Text(it, Modifier.padding(vertical = 8.dp)) }; Text("Запись и ручное управление ещё не реализованы.") }
 7 -> Text("Павильон / Конструктор 3D-фильмов\nДвижок ещё не подключён.")
 else -> Text("Модуль в разработке. Функциональность пока недоступна.")
 }
 }
 }
 }
}
