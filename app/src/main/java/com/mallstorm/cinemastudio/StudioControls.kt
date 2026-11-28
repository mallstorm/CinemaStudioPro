package com.mallstorm.cinemastudio
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object StudioSettings {
 fun prefs(context:Context,project:String)=context.getSharedPreferences("studio_fx_"+project,Context.MODE_PRIVATE)
}
@Composable fun SoundScreen(store:ProjectStore,project:Project){
 val prefs=StudioSettings.prefs(LocalContext.current,project.id)
 Text("МИКШЕР • параметры экспорта",fontSize=13.sp)
 Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
  store.tracks(project.id).filter{it.kind=="audio"||it.kind=="video"}.forEach{t->key(t.id){
   var mute by remember{mutableStateOf(prefs.getBoolean("mute_"+t.id,false))}
   var solo by remember{mutableStateOf(prefs.getBoolean("solo_"+t.id,false))}
   var gain by remember{mutableStateOf(prefs.getFloat("gain_"+t.id,1f))}
   Card(Modifier.width(120.dp),colors=CardDefaults.cardColors(containerColor=Color(0xFF141C25))){
    Column(Modifier.padding(8.dp),horizontalAlignment=Alignment.CenterHorizontally){
     Text(t.name,fontSize=11.sp,maxLines=2)
     Text("${(gain*100).toInt()}%",fontSize=18.sp)
     Slider(gain,{gain=it;prefs.edit().putFloat("gain_"+t.id,it).apply()},valueRange=0f..2f,modifier=Modifier.height(30.dp))
     Row{FilterChip(mute,{mute=!mute;prefs.edit().putBoolean("mute_"+t.id,mute).apply()},label={Text("M",fontSize=10.sp)});Spacer(Modifier.width(4.dp));FilterChip(solo,{solo=!solo;prefs.edit().putBoolean("solo_"+t.id,solo).apply()},label={Text("S",fontSize=10.sp)})}
     Text("MUTE / SOLO",fontSize=9.sp,color=Color.Gray)
    }
   }
  }}
 }
 Text("Mute и Solo применяются при экспорте. Громкость сохранена, обработка усиления пока не подключена.",fontSize=11.sp)
}
@Composable fun LaboratoryScreen(store:ProjectStore,project:Project){
 val prefs=StudioSettings.prefs(LocalContext.current,project.id)
 val clips=store.timeline(project.id).filter{c->store.tracks(project.id).any{it.id==c.track&&it.kind=="video"}}
 var selected by remember{mutableStateOf(clips.firstOrNull()?.id)}
 Text("ЦВЕТОКОРРЕКЦИЯ • параметры клипа",fontSize=13.sp)
 if(clips.isEmpty()){Text("Добавьте видео на монтажный стол");return}
 Row(Modifier.horizontalScroll(rememberScrollState())){clips.forEachIndexed{i,c->FilterChip(selected==c.id,{selected=c.id},label={Text("Клип "+(i+1))},modifier=Modifier.padding(end=4.dp))}}
 if(selected!=null) key(selected){
  val id=selected.orEmpty()
  val names=listOf("Яркость","Контраст","Насыщенность")
  val keys=listOf("brightness","contrast","saturation")
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
   keys.forEachIndexed{i,k->
    var value by remember{mutableStateOf(prefs.getFloat(k+"_"+id,0f))}
    Card(Modifier.weight(1f),colors=CardDefaults.cardColors(containerColor=Color(0xFF141C25))){
     Column(Modifier.padding(8.dp)){
      Text(names[i],fontSize=12.sp);Text("${(value*100).toInt()}",fontSize=20.sp)
      Slider(value,{value=it;prefs.edit().putFloat(k+"_"+id,it).apply()},valueRange=-1f..1f,modifier=Modifier.height(30.dp))
      TextButton(onClick={value=0f;prefs.edit().remove(k+"_"+id).apply()}){Text("Сброс")}
     }
    }
   }
  }
 }
 Text("Эффекты применяются при экспорте; интерактивный предпросмотр пока не подключён.",fontSize=11.sp)
}
