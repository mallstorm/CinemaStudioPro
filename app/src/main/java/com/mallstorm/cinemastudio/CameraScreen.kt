package com.mallstorm.cinemastudio

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.io.File

@Composable
fun CameraScreen(store:ProjectStore, project:Project, onSaved:()->Unit) {
 val context=LocalContext.current
 val owner=LocalLifecycleOwner.current
 val executor=remember { ContextCompat.getMainExecutor(context) }
 var permitted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) }
 var audio by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
 val permissions=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
 permitted=ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
 audio=ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
 }
 var silent by remember { mutableStateOf(false) }
 var status by remember { mutableStateOf("Подготовка камеры") }
 var capture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
 var recording by remember { mutableStateOf<Recording?>(null) }
 var busy by remember { mutableStateOf(false) }
 val tracks=remember(project.id){store.videoTracks(project.id)}
 var track by remember(project.id){mutableStateOf(tracks.firstOrNull()?.first)}
 var boundCamera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
 var front by remember { mutableStateOf(false) }
 var torch by remember { mutableStateOf(false) }
 var grid by remember { mutableStateOf(true) }
 val view=remember { PreviewView(context).apply { implementationMode=PreviewView.ImplementationMode.COMPATIBLE; scaleType=PreviewView.ScaleType.FIT_CENTER } }
 if(!permitted) {
 Button(onClick={permissions.launch(arrayOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO))}){Text("Разрешить камеру и микрофон")}
 return
 }
 DisposableEffect(owner,view,front) {
  val future=ProcessCameraProvider.getInstance(context)
  var disposed=false
  var provider:ProcessCameraProvider?=null
  future.addListener({
   if(!disposed) try {
    provider=future.get()
    val preview=Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
    val recorder=Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.FHD,FallbackStrategy.lowerQualityOrHigherThan(Quality.FHD))).build()
    val video=VideoCapture.withOutput(recorder)
    boundCamera=provider!!.bindToLifecycle(owner,if(front)CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,preview,video)
    capture=video
    status="Готово • FHD или доступная замена"
   } catch(e:Exception){status=e.message ?: "Ошибка камеры"}
  },executor)
  onDispose { disposed=true; recording?.stop(); boundCamera?.cameraControl?.enableTorch(false); provider?.unbindAll(); capture=null; boundCamera=null; torch=false }
 }
 Row(Modifier.fillMaxSize().background(Color.Black)) {
 Box(Modifier.weight(1f).fillMaxHeight()) {
 AndroidView(factory={view},modifier=Modifier.fillMaxSize())
 if(grid) Canvas(Modifier.fillMaxSize()) { for(i in 1..2) { val x=size.width*i/3; val y=size.height*i/3; drawLine(Color.White.copy(alpha=.35f),Offset(x,0f),Offset(x,size.height)); drawLine(Color.White.copy(alpha=.35f),Offset(0f,y),Offset(size.width,y)) } }
 Text(status,modifier=Modifier.align(Alignment.TopStart).background(Color.Black.copy(alpha=.7f)).padding(8.dp),fontSize=12.sp,color=Color.White)
 }
 Column(Modifier.width(150.dp).fillMaxHeight().background(Color(0xFF171B21)).padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
 Text("СЪЁМКА",fontSize=11.sp,color=Color.LightGray)
 TextButton(enabled=!busy,onClick={front=!front}){Text(if(front)"Фронтальная" else "Задняя",fontSize=11.sp)}
 TextButton(enabled=boundCamera?.cameraInfo?.hasFlashUnit()==true,onClick={val next=!torch;boundCamera?.cameraControl?.enableTorch(next)?.addListener({torch=boundCamera?.cameraInfo?.torchState?.value==androidx.camera.core.TorchState.ON},executor)}){Text(if(torch)"Свет: ВКЛ" else "Свет: ВЫКЛ",fontSize=11.sp)}
 TextButton(onClick={grid=!grid}){Text(if(grid)"Сетка: ВКЛ" else "Сетка: ВЫКЛ",fontSize=11.sp)}
 Column {
 tracks.forEach { (id,name)-> TextButton(enabled=!busy,onClick={track=id}){Text(if(track==id)"● "+name else name)} }
 TextButton(enabled=!busy,onClick={track=null}){Text("Только медиатека")}
 }
 Column(horizontalAlignment=Alignment.CenterHorizontally) {
 if(!audio) {
 TextButton(onClick={permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))}){Text("Микрофон")}
 Checkbox(checked=silent,onCheckedChange={silent=it},enabled=!busy)
 Text("Без звука")
 }
 Button(enabled=recording!=null || (!busy && capture!=null && (audio||silent)),onClick={
 val active=recording
 if(active!=null){active.stop();recording=null;status="Сохранение…"}
 else {
 val file=store.newTake(project.id)
 val destination=track
 if(file.parentFile!!.usableSpace<100L*1024*1024){status="Недостаточно места";return@Button}
 try {
 busy=true
 var pending=capture!!.output.prepareRecording(context,FileOutputOptions.Builder(file).build())
 if(audio&&!silent) pending=pending.withAudioEnabled()
 recording=pending.start(executor){event ->
 when(event){
 is VideoRecordEvent.Start -> status="● REC"
 is VideoRecordEvent.Finalize -> {
 recording=null;busy=false
 if(event.hasError()) status="Ошибка записи: "+event.error
 else try {store.register(project.id,file,destination);status="Дубль сохранён";onSaved()} catch(e:Exception){status="Ошибка регистрации: "+e.message}
 }
 }
 }
 }catch(e:Exception){busy=false;status=e.message ?: "Ошибка записи"}
 }
 },colors=ButtonDefaults.buttonColors(containerColor=Color(0xFFC83D42),contentColor=Color.White)){Text(if(recording!=null)"СТОП" else "REC")}
 }
 }
}
}
