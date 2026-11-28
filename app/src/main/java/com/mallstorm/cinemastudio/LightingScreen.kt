package com.mallstorm.cinemastudio

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LightingScreen(project:Project) {
 val context=LocalContext.current
 val prefs=remember(project.id){context.getSharedPreferences("lighting_"+project.id,Context.MODE_PRIVATE)}
 Text("Схема света",style=MaterialTheme.typography.titleMedium)
 Text("Ручные параметры площадки • не управление светильниками",fontSize=11.sp)
 Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
  listOf("Ключевой","Заполняющий","Контровой").forEachIndexed { i,title ->
   key(i,project.id) {
    var power by remember { mutableStateOf(prefs.getInt("power$i",50).coerceIn(0,100).toFloat()) }
    var temp by remember { mutableStateOf(prefs.getInt("temp$i",5600).coerceIn(2700,7500).toFloat()) }
    var position by remember { mutableStateOf(prefs.getString("position$i","")?:"") }
    var note by remember { mutableStateOf(prefs.getString("note$i","")?:"") }
    Card(Modifier.weight(1f)) {
     Column(Modifier.padding(8.dp)) {
      Text(title,style=MaterialTheme.typography.titleSmall)
      Text("Мощность: ${power.toInt()}%",fontSize=12.sp)
      Slider(power,{power=it},valueRange=0f..100f,onValueChangeFinished={prefs.edit().putInt("power$i",power.toInt()).apply()})
      Text("Температура: ${temp.toInt()} K",fontSize=12.sp)
      Slider(temp,{temp=it},valueRange=2700f..7500f,onValueChangeFinished={prefs.edit().putInt("temp$i",temp.toInt()).apply()})
      OutlinedTextField(position,{position=it;prefs.edit().putString("position$i",it).apply()},label={Text("Расположение")},singleLine=true,modifier=Modifier.fillMaxWidth())
      OutlinedTextField(note,{note=it;prefs.edit().putString("note$i",it).apply()},label={Text("Заметка")},modifier=Modifier.fillMaxWidth())
     }
    }
   }
  }
 }
}
