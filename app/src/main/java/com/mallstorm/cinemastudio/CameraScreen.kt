package com.mallstorm.cinemastudio

import android.Manifest
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.camera.core.FocusMeteringAction
import android.os.BatteryManager
import java.util.Locale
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
fun CameraScreen(store:ProjectStore, project:Project, onEditor:()->Unit, onSaved:()->Unit) {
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
 var bytesRecorded by remember { mutableStateOf(0L) }
 var elapsed by remember { mutableStateOf(0L) }
 var amplitude by remember { mutableStateOf(0f) }
 var quality by remember { mutableStateOf(Quality.FHD) }
 var available by remember { mutableStateOf(listOf(Quality.FHD)) }
 var exposure by remember { mutableStateOf(0) }
 var focusPoint by remember { mutableStateOf<Offset?>(null) }
 var trackMenu by remember { mutableStateOf(false) }
 var toolsOpen by remember { mutableStateOf(false) }
 var evOpen by remember { mutableStateOf(false) }
 var grid by remember { mutableStateOf(true) }
 val view=remember { PreviewView(context).apply { implementationMode=PreviewView.ImplementationMode.COMPATIBLE; scaleType=PreviewView.ScaleType.FILL_CENTER } }
 if(!permitted) {
 Button(onClick={permissions.launch(arrayOf(Manifest.permission.CAMERA,Manifest.permission.RECORD_AUDIO))}){Text("Разрешить камеру и микрофон")}
 return
 }
 DisposableEffect(owner,view,front,quality) {
  val future=ProcessCameraProvider.getInstance(context)
  var disposed=false
  var provider:ProcessCameraProvider?=null
  future.addListener({
   if(!disposed) try {
    provider=future.get()
    val preview=Preview.Builder().setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9).build().also { it.setSurfaceProvider(view.surfaceProvider) }
    val recorder=Recorder.Builder().setQualitySelector(QualitySelector.from(quality)).build()
    val video=VideoCapture.withOutput(recorder)
    boundCamera=provider!!.bindToLifecycle(owner,if(front)CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA,preview,video)
    capture=video
    available=QualitySelector.getSupportedQualities(boundCamera!!.cameraInfo)
    exposure=boundCamera!!.cameraInfo.exposureState.exposureCompensationIndex
    status="Готово"
   } catch(e:Exception){status=e.message ?: "Ошибка камеры"}
  },executor)
  onDispose { disposed=true; recording?.stop(); boundCamera?.cameraControl?.enableTorch(false); provider?.unbindAll(); capture=null; boundCamera=null; torch=false }
 }
 val panel=Color(0xFF0B1118)
 val accent=Color(0xFF38BCEB)
 val battery=remember { context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 }
 val free=remember(busy){context.filesDir.usableSpace/1073741824.0}
 val qLabel=when(quality){Quality.UHD->"4K";Quality.FHD->"1080";Quality.HD->"720";else->"SD"}
 val expState=boundCamera?.cameraInfo?.exposureState
 BoxWithConstraints(Modifier.fillMaxSize()) {
 val railWidth=maxWidth*0.053f
 val tileHeight=maxHeight*0.113f
 val captureBottomPadding=maxHeight*0.065f
 val controlWidth=maxWidth*0.245f
 Row(Modifier.fillMaxSize().background(Color(0xFF0B1017)).padding(start=7.dp,end=6.dp,top=5.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
 Column(Modifier.width(railWidth).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(4.dp)){
  CinemaTool("camera",Modifier.fillMaxWidth().height(tileHeight),front,!busy){front=!front}
  CameraTile(qLabel+"\n"+when(quality){Quality.UHD->"3840×2160";Quality.FHD->"1920×1080";Quality.HD->"1280×720";else->"SD"},true,!busy&&available.isNotEmpty(),tileHeight){quality=available[(available.indexOf(quality)+1)%available.size]}
  CameraTile("AUTO\nFPS",false,false,tileHeight){}
  CameraTile("LOG",false,false,tileHeight){}
  CameraTile("HDR",false,false,tileHeight){}
  CinemaTool("audio",Modifier.fillMaxWidth().height(tileHeight),false,true){toolsOpen=true}
  CinemaTool("histogram",Modifier.fillMaxWidth().height(tileHeight),false,false){}
 }
 Box(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(5.dp)).background(Color.Black)){
  AndroidView(factory={view},modifier=Modifier.fillMaxSize())
  Canvas(Modifier.fillMaxSize().pointerInput(boundCamera){detectTapGestures{p->focusPoint=p;boundCamera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(view.meteringPointFactory.createPoint(p.x,p.y)).build())}}){
   if(grid)for(i in 1..2){val x=size.width*i/3;val y=size.height*i/3;drawLine(Color.White.copy(alpha=.35f),Offset(x,0f),Offset(x,size.height));drawLine(Color.White.copy(alpha=.35f),Offset(0f,y),Offset(size.width,y))}
   val p=center; val d=10.dp.toPx()
   drawLine(Color.White.copy(alpha=.8f),Offset(p.x-d,p.y),Offset(p.x+d,p.y))
   drawLine(Color.White.copy(alpha=.8f),Offset(p.x,p.y-d),Offset(p.x,p.y+d))
   focusPoint?.let{f->val a=22.dp.toPx();val k=8.dp.toPx();for(x in listOf(-1,1))for(y in listOf(-1,1)){val corner=Offset(f.x+x*a,f.y+y*a);drawLine(Color(0xFFFFC447),corner,Offset(corner.x-x*k,corner.y),2.dp.toPx());drawLine(Color(0xFFFFC447),corner,Offset(corner.x,corner.y-y*k),2.dp.toPx())}}
  }
  Row(Modifier.align(Alignment.TopStart).padding(5.dp).background(Color.Black.copy(alpha=.65f),RoundedCornerShape(12.dp)).padding(horizontal=8.dp,vertical=4.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)){
   Text(if(recording!=null)"● REC" else status,color=if(recording!=null)Color.Red else Color.White,fontSize=11.sp)
   Text(String.format(Locale.US,"%02d:%02d:%02d",elapsed/3600,elapsed/60%60,elapsed%60),fontSize=13.sp,color=Color.White,fontWeight=FontWeight.Bold)
  }
  Row(Modifier.align(Alignment.TopEnd).padding(7.dp),horizontalArrangement=Arrangement.spacedBy(7.dp)){CinemaPill("disk",String.format(Locale.US,"%.1f ГБ",free));CinemaPill("battery",if(battery>=0)"$battery%" else "—")}
  Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   Row(Modifier.background(Color.Black.copy(alpha=.58f),RoundedCornerShape(20.dp)).padding(horizontal=7.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
    Text(if(audio&&!silent)"MIC" else "OFF",fontSize=8.sp,color=Color.White)
    Row(Modifier.padding(start=4.dp),horizontalArrangement=Arrangement.spacedBy(1.dp)){repeat(20){i->Box(Modifier.size(4.dp,8.dp).background(if(amplitude*20>i)when{ i<12->Color(0xFF8DE72A);i<17->Color(0xFFD9D93A);else->Color(0xFFF5A23A)}else Color(0xFF45494D)))}}
   }
   CinemaPill("film",qLabel+" · FPS AUTO")
   CinemaPill("","SDR")
   CinemaPill("clock",if(elapsed>0&&recording!=null&&bytesRecorded>0)formatCinemaTime((free*1073741824.0*elapsed/bytesRecorded).toLong()) else "—:—:—")
  }
 }
 Column(Modifier.width(controlWidth).fillMaxHeight().background(panel,RoundedCornerShape(5.dp)).padding(5.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
   Box(Modifier.weight(1f)){CameraTile("Ручной",false,false){}}
   Box(Modifier.weight(1f)){CameraTile("Авто",true,true){}}
   Box(Modifier.weight(1f)){CameraTile("Профи",false,false){}}
  }
  Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
   listOf("ISO","Выдержка","Баланс белого").forEach{label->
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){Text(label,fontSize=12.sp);Spacer(Modifier.weight(1f));Text("AUTO",fontSize=11.sp,color=Color.Gray)}
    Canvas(Modifier.fillMaxWidth().padding(start=if(label=="Баланс белого")0.dp else 58.dp).height(15.dp)){drawLine(if(label=="Баланс белого")Brush.horizontalGradient(listOf(Color(0xFF234BCB),Color.White,Color(0xFFE84621))) else Brush.horizontalGradient(listOf(Color(0xFF303943),Color(0xFF303943))),Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=3.dp.toPx(),cap=StrokeCap.Round)}
   }
   Row(verticalAlignment=Alignment.CenterVertically){Text("Фокус",fontSize=12.sp);Spacer(Modifier.weight(1f));Box(Modifier.width(44.dp)){CameraTile("AF",true,true){}};Spacer(Modifier.width(4.dp));Box(Modifier.width(44.dp)){CameraTile("MF",false,false){}}}
   Row(Modifier.fillMaxWidth().height(40.dp).border(1.dp,Color(0xFF26323E),RoundedCornerShape(6.dp)).padding(3.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){Box(Modifier.weight(1f)){CameraTile("EV "+exposure,evOpen,true){evOpen=!evOpen}};CinemaTool("sun",Modifier.weight(1f).fillMaxHeight(),torch,boundCamera?.cameraInfo?.hasFlashUnit()==true){val next=!torch;boundCamera?.cameraControl?.enableTorch(next)?.addListener({torch=boundCamera?.cameraInfo?.torchState?.value==androidx.camera.core.TorchState.ON},executor)};CinemaTool("grid",Modifier.weight(1f).fillMaxHeight(),grid){grid=!grid};CinemaTool("more",Modifier.weight(1f).fillMaxHeight()){toolsOpen=true}}
   if(evOpen)
   if(expState?.isExposureCompensationSupported==true){
    val range=expState.exposureCompensationRange
    if(range.lower<range.upper)CinemaSlider(exposure.toFloat(),range.lower.toFloat(),range.upper.toFloat()){exposure=it.toInt();boundCamera?.cameraControl?.setExposureCompensationIndex(exposure)}
   }
   if(toolsOpen) AlertDialog(onDismissRequest={toolsOpen=false},title={Text("Параметры записи")},text={Column{
   Box{
    CameraTile(tracks.firstOrNull{it.first==track}?.second?:"Медиатека",false,!busy){trackMenu=true}
    DropdownMenu(trackMenu,{trackMenu=false}){tracks.forEach{(id,name)->DropdownMenuItem(text={Text(name)},onClick={track=id;trackMenu=false})};DropdownMenuItem(text={Text("Медиатека")},onClick={track=null;trackMenu=false})}
   }
   if(!audio)TextButton(onClick={permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))}){Text("Микрофон",fontSize=10.sp)}
   CameraTile(if(silent)"Без звука" else "Звук",silent,!busy){silent=!silent}
   }},confirmButton={TextButton(onClick={toolsOpen=false}){Text("Готово")}})
  }
  Row(Modifier.fillMaxWidth().padding(bottom=captureBottomPadding),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   CinemaTool("camera",Modifier.size(44.dp),false,false,round=true){}
   val enabled=recording!=null||(!busy&&capture!=null&&(audio||silent))
   Box(Modifier.size(68.dp).border(3.dp,Color.White,CircleShape).padding(6.dp).clip(CircleShape).background(if(enabled)Color(0xFFDF2029) else Color(0xFF733438)).clickable(enabled=enabled){
 val active=recording
 if(active!=null){active.stop();recording=null;status="Сохранение…"}
 else {
 val file=store.newTake(project.id)
 val destination=track
 if(file.parentFile!!.usableSpace<100L*1024*1024){status="Недостаточно места";return@clickable}
 try {
 busy=true;elapsed=0;amplitude=0f;bytesRecorded=0
 var pending=capture!!.output.prepareRecording(context,FileOutputOptions.Builder(file).build())
 if(audio&&!silent) pending=pending.withAudioEnabled()
 recording=pending.start(executor){event ->
 when(event){
 is VideoRecordEvent.Start -> status="REC"
 is VideoRecordEvent.Status -> {bytesRecorded=event.recordingStats.numBytesRecorded;elapsed=event.recordingStats.recordedDurationNanos/1000000000L; amplitude=if(audio&&!silent) event.recordingStats.audioStats.audioAmplitude.toFloat().coerceIn(0f,1f) else 0f}
 is VideoRecordEvent.Finalize -> {
 recording=null;busy=false
 if(event.hasError()) status="Ошибка записи: "+event.error
 else try {store.register(project.id,file,destination);status="Дубль сохранён";onSaved()} catch(e:Exception){status="Ошибка регистрации: "+e.message}
 }
 }
 }
 }catch(e:Exception){busy=false;status=e.message ?: "Ошибка записи"}
 }

   },contentAlignment=Alignment.Center){if(recording!=null)Box(Modifier.size(19.dp).background(Color.White,RoundedCornerShape(3.dp))) else Box(Modifier.size(8.dp).background(Color(0xFFFF7777),CircleShape))}
   CinemaTool("film",Modifier.size(44.dp),false,!busy,round=true){onEditor()}
  }
 }
 }
}
}
@Composable private fun CameraTile(label:String,active:Boolean,enabled:Boolean,height:androidx.compose.ui.unit.Dp=28.dp,onClick:()->Unit){
 Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(5.dp)).background(if(active)Color(0xFF163747) else Color(0xFF141C25)).border(1.dp,if(active)Color(0xFF38BCEB) else Color(0xFF26323E),RoundedCornerShape(5.dp)).clickable(enabled=enabled,onClick=onClick).padding(2.dp),contentAlignment=Alignment.Center){
 Column(horizontalAlignment=Alignment.CenterHorizontally){Text(label.substringBefore("\n"),fontSize=if(label.contains("\n"))15.sp else 12.sp,fontWeight=FontWeight.Bold,color=if(!enabled)Color.Gray else Color.White,maxLines=1);if(label.contains("\n"))Text(label.substringAfter("\n"),fontSize=8.sp,color=Color.LightGray,maxLines=1)}
 }
}

@Composable private fun CinemaSlider(value:Float,min:Float,max:Float,onChange:(Float)->Unit){
 val callback by rememberUpdatedState(onChange)
 Canvas(Modifier.fillMaxWidth().height(24.dp).pointerInput(min,max){detectTapGestures{p->callback(min+(max-min)*(p.x/size.width).coerceIn(0f,1f))}}.pointerInput(min,max){detectDragGestures{change,_->callback(min+(max-min)*(change.position.x/size.width).coerceIn(0f,1f));change.consume()}}){
  val x=((value-min)/(max-min)).coerceIn(0f,1f)*size.width
  drawLine(Color(0xFF303943),Offset(0f,center.y),Offset(size.width,center.y),strokeWidth=3.dp.toPx(),cap=StrokeCap.Round)
  drawLine(Color(0xFF38BCEB),Offset(0f,center.y),Offset(x,center.y),strokeWidth=3.dp.toPx(),cap=StrokeCap.Round)
  drawCircle(Color.White,5.dp.toPx(),Offset(x,center.y))
 }
}

@Composable private fun CinemaPill(icon:String,label:String){Row(Modifier.background(Color.Black.copy(alpha=.58f),RoundedCornerShape(20.dp)).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){if(icon.isNotEmpty())CinemaIcon(icon,Modifier.size(13.dp));Text(label,fontSize=11.sp,color=Color.White)}}

private fun formatCinemaTime(s:Long)=String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
