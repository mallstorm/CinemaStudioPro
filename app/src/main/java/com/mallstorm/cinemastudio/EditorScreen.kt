package com.mallstorm.cinemastudio
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun EditorScreen(store:ProjectStore,project:Project,onCamera:()->Unit) {
 var clips by remember(project.id){mutableStateOf(store.timeline(project.id))}
 var tracks by remember(project.id){mutableStateOf(store.tracks(project.id))}
 var selected by remember(project.id){mutableStateOf<String?>(null)}
 var cursor by remember(project.id){mutableStateOf(0L)}
 var zoom by remember{mutableStateOf(32f)}
 var status by remember{mutableStateOf("")}
 val scope=rememberCoroutineScope()
 var importing by remember { mutableStateOf(false) }
 var importTrack by remember { mutableStateOf<ProjectStore.Track?>(null) }
 var importDialog by remember { mutableStateOf(false) }
 val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
  val target=importTrack
  if(uri!=null && target!=null){
   importing=true
   scope.launch {
    try {
     withContext(Dispatchers.IO){store.importMedia(project.id,uri,target.id,target.kind)}
     clips=store.timeline(project.id);status="Материал добавлен"
    }catch(e:Exception){status=e.message?:"Ошибка импорта"}
    finally{importing=false}
   }
  }
 }
 if(importDialog) AlertDialog(onDismissRequest={importDialog=false},title={Text("Импорт на дорожку")},text={
  Column(Modifier.heightIn(max=220.dp).verticalScroll(rememberScrollState())){
   tracks.filter{!it.locked && it.kind in listOf("audio","video")}.forEach{t->
    TextButton(onClick={importTrack=t;importDialog=false;picker.launch(arrayOf(t.kind+"/*"))}){Text(t.name)}
   }
  }
 },confirmButton={TextButton(onClick={importDialog=false}){Text("Отмена")}})
 var inspector by remember { mutableStateOf(false) }
 var trackDialog by remember { mutableStateOf(false) }
 val clip=clips.firstOrNull{it.id==selected}
 val end=(clips.maxOfOrNull{it.start+it.duration}?:0L).coerceAtLeast(1000000L)
 if(inspector && clip!=null) {
  var start by remember(clip.id){mutableStateOf((clip.start/1000).toString())}
  var offset by remember(clip.id){mutableStateOf((clip.offset/1000).toString())}
  var duration by remember(clip.id){mutableStateOf((clip.duration/1000).toString())}
  var target by remember(clip.id){mutableStateOf(clip.track)}
  val kind=tracks.firstOrNull{it.id==clip.track}?.kind
  fun applyEdit(duplicate:Boolean) {
   runCatching { store.editClip(clip.id,target,Math.multiplyExact(start.toLong(),1000L),Math.multiplyExact(offset.toLong(),1000L),Math.multiplyExact(duration.toLong(),1000L),duplicate) }
    .onSuccess{selected=it;clips=store.timeline(project.id);inspector=false;status="Сохранено"}
    .onFailure{status=it.message?:"Ошибка"}
  }
  AlertDialog(onDismissRequest={inspector=false},title={Text("Параметры клипа")},text={
   Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState())) {
    OutlinedTextField(start,{start=it},label={Text("Позиция, мс")},singleLine=true)
    OutlinedTextField(offset,{offset=it},label={Text("Начало исходника, мс")},singleLine=true)
    OutlinedTextField(duration,{duration=it},label={Text("Длительность, мс")},singleLine=true)
    tracks.filter{it.kind==kind&&!it.locked}.forEach{t->TextButton(onClick={target=t.id}){Text((if(target==t.id)"● " else "")+t.name)}}
    Text(status)
   }
  },confirmButton={TextButton(onClick={applyEdit(false)}){Text("Сохранить")}},dismissButton={TextButton(onClick={applyEdit(true)}){Text("Дублировать")}})
 }
 if(trackDialog) {
  var name by remember{mutableStateOf("")}
  var kind by remember{mutableStateOf("video")}
  var rename by remember{mutableStateOf<String?>(null)}
  AlertDialog(onDismissRequest={trackDialog=false},title={Text("Дорожки")},text={
   Column(Modifier.heightIn(max=260.dp).verticalScroll(rememberScrollState())){
    OutlinedTextField(name,{name=it},label={Text("Название")})
    Row{listOf("video" to "Видео","graphic" to "Графика","audio" to "Звук").forEach{(k,n)->TextButton(onClick={kind=k;rename=null}){Text((if(kind==k&&rename==null)"● " else "")+n)}}}
    tracks.forEach{t->TextButton(onClick={rename=t.id;name=t.name}){Text("Переименовать: "+t.name)}}
   }
  },confirmButton={TextButton(enabled=name.isNotBlank(),onClick={val id=rename;if(id==null)store.addTrack(project.id,name,kind) else store.renameTrack(id,name);tracks=store.tracks(project.id);trackDialog=false}){Text("Сохранить")}},dismissButton={TextButton(onClick={trackDialog=false}){Text("Отмена")}})
 }
 Column(Modifier.fillMaxSize()) {
 Row(Modifier.fillMaxWidth().height(40.dp).horizontalScroll(rememberScrollState()),verticalAlignment=Alignment.CenterVertically) {
 Button(onClick=onCamera){Text("Снять")}
 TextButton(enabled=!importing,onClick={importDialog=true}){Text(if(importing)"Импорт…" else "Импорт")}
 TextButton(enabled=clip!=null,onClick={
 runCatching{store.split(clip!!.id,cursor)}.onSuccess{clips=store.timeline(project.id)}.onFailure{status="Разрез невозможен: "+it.message}
 }){Text("Разрез")}
 TextButton(enabled=clip!=null,onClick={store.deleteClip(clip!!.id);clips=store.timeline(project.id);selected=null}){Text("Удалить")}
 TextButton(enabled=clip!=null,onClick={inspector=true}){Text("Клип")}
 TextButton(onClick={trackDialog=true}){Text("+ Дорожка")}
 Text(" ${cursor/1000} мс")
 }
 if(clip!=null) key(clip.id) {
 AndroidView(factory={ctx->VideoView(ctx).apply{setVideoPath(clip.path);setOnPreparedListener{seekTo((clip.offset/1000).toInt());start()}}},modifier=Modifier.weight(1f).fillMaxWidth(),onRelease={it.stopPlayback()})
 } else Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black))
 Text("Исходник • "+status,fontSize=10.sp)
 Slider(value=(cursor.toDouble()/end).toFloat().coerceIn(0f,1f),onValueChange={cursor=(it*end).toLong()},modifier=Modifier.height(26.dp))
 Row(Modifier.height(28.dp),verticalAlignment=Alignment.CenterVertically) { Text("TIMELINE",fontSize=11.sp); Spacer(Modifier.weight(1f)); Text("Масштаб",fontSize=11.sp); Slider(value=zoom,onValueChange={zoom=it},valueRange=8f..100f,modifier=Modifier.width(130.dp).height(26.dp)) }
 val scroll=rememberScrollState()
 Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
 tracks.forEach { track ->
 Row(Modifier.height(30.dp),verticalAlignment=Alignment.CenterVertically) {
 TextButton(onClick={store.lockTrack(track.id,!track.locked);tracks=store.tracks(project.id)},modifier=Modifier.width(105.dp).height(30.dp),contentPadding=PaddingValues(2.dp)){Text((if(track.locked)"🔒 " else "")+track.name,maxLines=1,fontSize=10.sp)}
 Row(Modifier.weight(1f).horizontalScroll(scroll)) {
 Box(Modifier.width((end/1000000.0*zoom).toFloat().coerceIn(100f,100000f).dp).height(28.dp).background(Color(0xFF272B30))) {
 clips.filter{it.track==track.id}.forEach { c ->
 Box(Modifier.offset(x=(c.start/1000000.0*zoom).toFloat().coerceAtMost(100000f).dp).width((c.duration/1000000.0*zoom).toFloat().coerceIn(1f,100000f).dp).fillMaxHeight().background(if(selected==c.id)Color(0xFF438EAF) else if(track.kind=="audio")Color(0xFF326C55) else if(track.kind=="graphic")Color(0xFF76568C) else Color(0xFF355D72)).clickable{selected=c.id;cursor=c.start}) { Text("Дубль",maxLines=1,fontSize=10.sp) }
 }
 }
 }
 }
 }
 }
 }
}
