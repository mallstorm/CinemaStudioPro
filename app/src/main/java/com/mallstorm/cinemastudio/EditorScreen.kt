package com.mallstorm.cinemastudio
import android.widget.VideoView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
 val clip=clips.firstOrNull{it.id==selected}
 val end=(clips.maxOfOrNull{it.start+it.duration}?:0L).coerceAtLeast(1000000L)
 Column(Modifier.fillMaxSize()) {
 Row {
 Button(onClick=onCamera){Text("Снять")}
 TextButton(enabled=clip!=null,onClick={
 runCatching{store.split(clip!!.id,cursor)}.onSuccess{clips=store.timeline(project.id)}.onFailure{status="Разрез невозможен: "+it.message}
 }){Text("Разрез")}
 TextButton(enabled=clip!=null,onClick={store.deleteClip(clip!!.id);clips=store.timeline(project.id);selected=null}){Text("Удалить")}
 Text(" ${cursor/1000} мс")
 }
 if(clip!=null) key(clip.id) {
 AndroidView(factory={ctx->VideoView(ctx).apply{setVideoPath(clip.path);setOnPreparedListener{seekTo((clip.offset/1000).toInt());start()}}},modifier=Modifier.weight(1f).fillMaxWidth(),onRelease={it.stopPlayback()})
 } else Box(Modifier.weight(1f).fillMaxWidth().background(Color.Black))
 Text("Предпросмотр исходника (не композиции) • "+status)
 Slider(value=(cursor.toDouble()/end).toFloat().coerceIn(0f,1f),onValueChange={cursor=(it*end).toLong()})
 Row { Text("Масштаб"); Slider(value=zoom,onValueChange={zoom=it},valueRange=8f..100f,modifier=Modifier.width(180.dp)) }
 val scroll=rememberScrollState()
 Column(Modifier.heightIn(max=160.dp).verticalScroll(rememberScrollState())) {
 tracks.forEach { track ->
 Row {
 TextButton(onClick={store.lockTrack(track.id,!track.locked);tracks=store.tracks(project.id)},modifier=Modifier.width(130.dp)){Text((if(track.locked)"🔒 " else "")+track.name,maxLines=1)}
 Row(Modifier.weight(1f).horizontalScroll(scroll)) {
 Box(Modifier.width((end/1000000.0*zoom).toFloat().coerceIn(100f,100000f).dp).height(36.dp).background(Color(0xFF272B30))) {
 clips.filter{it.track==track.id}.forEach { c ->
 Box(Modifier.offset(x=(c.start/1000000.0*zoom).toFloat().coerceAtMost(100000f).dp).width((c.duration/1000000.0*zoom).toFloat().coerceIn(1f,100000f).dp).fillMaxHeight().background(if(selected==c.id)Color(0xFFB88346) else Color(0xFF355D72)).clickable{selected=c.id;cursor=c.start}) { Text("Дубль",maxLines=1) }
 }
 }
 }
 }
 }
 }
 }
}
