package com.mallstorm.cinemastudio
import android.content.ContentValues
import android.os.Build
import android.provider.MediaStore
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import androidx.media3.transformer.Composition
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun ExportScreen(store:ProjectStore,project:Project) {
 val context=LocalContext.current
 var height by remember{mutableStateOf(1080)}
 var status by remember{mutableStateOf("MP4 • H.264 / AAC • последовательное видео")}
 var progress by remember{mutableStateOf(0)}
 var transformer by remember{mutableStateOf<Transformer?>(null)}
 var output by remember{mutableStateOf<File?>(null)}
 var completed by remember{mutableStateOf<File?>(null)}
 var publishing by remember{mutableStateOf(false)}
 DisposableEffect(Unit){onDispose{transformer?.cancel();output?.delete()}}
 LaunchedEffect(transformer){
 val holder=ProgressHolder()
 while(transformer!=null){if(transformer?.getProgress(holder)==Transformer.PROGRESS_STATE_AVAILABLE)progress=holder.progress;delay(300)}
 }
 LaunchedEffect(completed){
 val file=completed ?: return@LaunchedEffect
 publishing=true
 try {
 val result=withContext(Dispatchers.IO){
 if(Build.VERSION.SDK_INT<29) {
 val dest=File(context.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: context.filesDir,file.name)
 file.copyTo(dest,overwrite=false)
 dest.absolutePath
 } else {
 val values=ContentValues().apply{put(MediaStore.Video.Media.DISPLAY_NAME,file.name);put(MediaStore.Video.Media.MIME_TYPE,"video/mp4");put(MediaStore.Video.Media.RELATIVE_PATH,"Movies/CinemaStudioPro");put(MediaStore.Video.Media.IS_PENDING,1)}
 val resolver=context.contentResolver
 val uri=resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI,values)?:error("MediaStore")
 try{
 resolver.openOutputStream(uri)?.use{out->file.inputStream().use{it.copyTo(out)}}?:error("Output")
 resolver.update(uri,ContentValues().apply{put(MediaStore.Video.Media.IS_PENDING,0)},null,null)
 uri.toString()
 }catch(e:Exception){resolver.delete(uri,null,null);throw e}
 }
 }
 status="Сохранено: "+result
 file.delete()
 }catch(e:Exception){status="Ошибка публикации: "+e.message+"; файл: "+file.absolutePath}
 finally{publishing=false;completed=null}
 }
 Column {
 Text(status)
 Row{listOf(720,1080).forEach{h->TextButton(enabled=transformer==null&&!publishing,onClick={height=h}){Text(if(height==h)"● "+h+"p" else h.toString()+"p")}}}
 LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth())
 Button(enabled=transformer==null&&!publishing&&completed==null,onClick={
 try{
 val clips=CompositionPlan.from(store,project.id).sequentialVideo()
 val items=clips.map{c->
 val media=MediaItem.Builder().setUri(Uri.fromFile(File(c.path))).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(c.sourceOffsetUs/1000).setEndPositionMs((c.sourceOffsetUs+c.durationUs)/1000).build()).build()
 EditedMediaItem.Builder(media).setEffects(Effects(emptyList(),listOf(Presentation.createForHeight(height)))).build()
 }
 val composition=Composition.Builder(EditedMediaItemSequence(items)).build()
 val file=File(context.cacheDir,"Cinema-"+UUID.randomUUID()+".mp4")
 output=file
 val t=Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC).addListener(object:Transformer.Listener{
 override fun onCompleted(composition:Composition,exportResult:ExportResult){transformer=null;output=null;progress=100;completed=file;status="Публикация…"}
 override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){transformer=null;output=null;file.delete();status="Ошибка: "+exportException.message}
 }).build()
 transformer=t;progress=0;status="Экспорт…";t.start(composition,file.absolutePath)
 }catch(e:Exception){transformer?.cancel();transformer=null;output?.delete();output=null;status=e.message?:"Ошибка"}
 }){Text("Экспортировать MP4")}
 TextButton(enabled=transformer!=null,onClick={transformer?.cancel();transformer=null;output?.delete();output=null;status="Отменено"}){Text("Отмена")}
 Text("Ограничение: без наложений, графики и отдельных звуковых дорожек.")
 }
}
