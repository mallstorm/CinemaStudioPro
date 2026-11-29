package com.mallstorm.cinemastudio

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val recordingFinalizer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

private data class CameraReadings(val iso: Int?, val exposureNs: Long?)

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@Composable
internal fun CameraScreen(
 store:ProjectStore, project:Project, cursorUs:Long?, preferredTrack:String?,
 onEditor:(String?)->Unit, onBusy:(Boolean)->Unit
) {
 val context=LocalContext.current
 val owner=LocalLifecycleOwner.current
 val executor=remember { ContextCompat.getMainExecutor(context) }
 var permitted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED) }
 var audio by remember { mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
 var awaitingMicrophone by remember { mutableStateOf(false) }
 var startAfterPermission by remember { mutableStateOf(false) }
 var microphoneChoice by remember { mutableStateOf(false) }
 val permissions=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
 permitted=ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
 audio=ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
 if(awaitingMicrophone) {
  awaitingMicrophone=false
  if(audio) startAfterPermission=true else microphoneChoice=true
 }
 }
 var silent by remember { mutableStateOf(false) }
 var status by remember { mutableStateOf("Подготовка камеры") }
 var capture by remember { mutableStateOf<VideoCapture<Recorder>?>(null) }
 var recording by remember { mutableStateOf<Recording?>(null) }
 var busy by remember { mutableStateOf(false) }
 val tracks=remember(project.id){store.videoTracks(project.id)}
 var track by remember(project.id, preferredTrack) {
  mutableStateOf(tracks.firstOrNull { it.first == preferredTrack }?.first ?: tracks.firstOrNull()?.first)
 }
 var atCursor by remember(project.id, cursorUs) { mutableStateOf(false) }
 var storageCheckedAt by remember { mutableLongStateOf(0L) }
 var screenActive by remember { mutableStateOf(false) }
 val latestEditor by rememberUpdatedState(onEditor)
 var boundCamera by remember { mutableStateOf<androidx.camera.core.Camera?>(null) }
 var front by remember { mutableStateOf(false) }
 var torch by remember { mutableStateOf(false) }
 var bytesRecorded by remember { mutableStateOf(0L) }
 var elapsed by remember { mutableStateOf(0L) }
 var amplitude by remember { mutableStateOf(0f) }
 var quality by remember { mutableStateOf(Quality.FHD) }
 var available by remember { mutableStateOf(emptyList<Quality>()) }
 var actualQuality by remember { mutableStateOf<Quality?>(null) }
 var profileSize by remember { mutableStateOf<android.util.Size?>(null) }
 var canSwitch by remember { mutableStateOf(false) }
 var readings by remember { mutableStateOf<CameraReadings?>(null) }
 val latestBusy by rememberUpdatedState(onBusy)
 SideEffect { latestBusy(busy) }
 fun stopRecording(message: String) {
  val active = recording ?: return
  recording = null
  status = message
  active.stop()
 }
 DisposableEffect(owner) {
  screenActive = true
  val observer = LifecycleEventObserver { _, event ->
   if (event == Lifecycle.Event.ON_RESUME) {
    permitted=ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED
    audio=ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED
   }
   if (event == Lifecycle.Event.ON_STOP) {
    stopRecording("Сохранение дубля…")
    boundCamera?.cameraControl?.enableTorch(false)
    torch = false
   }
  }
  owner.lifecycle.addObserver(observer)
  onDispose {
   screenActive = false
   owner.lifecycle.removeObserver(observer)
   stopRecording("Сохранение дубля…")
   latestBusy(false)
  }
 }
 var exposure by remember { mutableStateOf(0) }
 var focusPoint by remember { mutableStateOf<Offset?>(null) }
 var trackMenu by remember { mutableStateOf(false) }
 var toolsOpen by remember { mutableStateOf(false) }
 var unplacedTakeId by remember { mutableStateOf<String?>(null) }
 var bindingAttempt by remember { mutableIntStateOf(0) }
 var evOpen by remember { mutableStateOf(false) }
 var grid by remember { mutableStateOf(true) }
 val view=remember { PreviewView(context).apply { implementationMode=PreviewView.ImplementationMode.COMPATIBLE; scaleType=PreviewView.ScaleType.FILL_CENTER } }
 if(!permitted) {
 WorkspaceEmpty("Разрешите доступ к камере для съёмки", "Разрешить камеру") { permissions.launch(arrayOf(Manifest.permission.CAMERA)) }
 return
 }
 DisposableEffect(owner,view,front,quality,bindingAttempt) {
  val future=ProcessCameraProvider.getInstance(context)
  var disposed=false
  var provider:ProcessCameraProvider?=null
  future.addListener({
   if(!disposed) try {
    provider=future.get()
    val selector=if(front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    canSwitch=provider!!.hasCamera(if(front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA)
    val info=selector.filter(provider!!.availableCameraInfos).firstOrNull() ?: error("Камера недоступна")
    available=QualitySelector.getSupportedQualities(info)
    val effective=quality.takeIf { it in available } ?: available.firstOrNull { it==Quality.FHD }
      ?: available.firstOrNull() ?: error("Нет поддерживаемых режимов записи")
    val builder=Preview.Builder().setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_16_9)
    Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
      override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
        val now=SystemClock.elapsedRealtime()
        if (now-lastReadAt < 250L) return
        lastReadAt=now
        val values=CameraReadings(result.get(CaptureResult.SENSOR_SENSITIVITY), result.get(CaptureResult.SENSOR_EXPOSURE_TIME))
        executor.execute { if(!disposed) readings=values }
      }
      private var lastReadAt=0L
    })
    val preview=builder.build().also { it.setSurfaceProvider(view.surfaceProvider) }
    val recorder=Recorder.Builder().setQualitySelector(QualitySelector.from(effective)).build()
    val video=VideoCapture.withOutput(recorder)
    boundCamera=provider!!.bindToLifecycle(owner,selector,preview,video)
    capture=video
    actualQuality=effective
    profileSize=QualitySelector.getResolution(info,effective)
    exposure=boundCamera!!.cameraInfo.exposureState.exposureCompensationIndex
    status="Готово"
   } catch(e:Exception){status=e.message ?: "Ошибка камеры"}
  },executor)
  onDispose { disposed=true; stopRecording("Сохранение дубля…"); boundCamera?.cameraControl?.enableTorch(false); provider?.unbindAll(); capture=null; boundCamera=null; torch=false; readings=null; actualQuality=null; profileSize=null; focusPoint=null }
 }
 fun startRecording() {
    if(busy||recording!=null) return
    val session = capture ?: return
    val destination = TakeDestination(track, cursorUs.takeIf { atCursor && track != null })
    val journal = try {
        store.reserveTake(project.id, destination)
    } catch (error: Exception) {
        status = error.message ?: "Не удалось начать запись"
        return
    }
    val withSound = audio && !silent
    try {
        busy=true
        elapsed=0
        amplitude=0f
        bytesRecorded=0
        storageCheckedAt=SystemClock.elapsedRealtime()
        var pending=session.output.prepareRecording(context,FileOutputOptions.Builder(journal.file).build())
        if(withSound) pending=pending.withAudioEnabled()
        recording=pending.start(executor){event ->
            when(event){
                is VideoRecordEvent.Start -> if(recording!=null) status="REC"
                is VideoRecordEvent.Status -> {
                    bytesRecorded=event.recordingStats.numBytesRecorded
                    elapsed=event.recordingStats.recordedDurationNanos/1_000_000_000L
                    amplitude=if(withSound) event.recordingStats.audioStats.audioAmplitude.toFloat().coerceIn(0f,1f) else 0f
                    val now=SystemClock.elapsedRealtime()
                    if(now-storageCheckedAt>=1_000L){
                        storageCheckedAt=now
                        if((journal.file.parentFile?.usableSpace ?: 0L)<STOP_RECORDING_SPACE){
                            stopRecording("Мало места. Сохранение дубля…")
                        }
                    }
                }
                is VideoRecordEvent.Finalize -> {
                    recording=null
                    status="Сохранение дубля…"
                    recordingFinalizer.launch {
                        val result=runCatching { withContext(Dispatchers.IO){store.finishTake(journal)} }
                        if(screenActive){
                            busy=false
                            result.onSuccess { finished ->
                                status=when(finished.placement){
                                    TakePlacement.TIMELINE -> "Дубль добавлен"
                                    TakePlacement.LIBRARY -> "Сохранено в медиатеке"
                                    TakePlacement.TARGET_UNAVAILABLE -> "Интервал или дорожка недоступны. Дубль в медиатеке"
                                    TakePlacement.UNREADABLE -> if(event.hasError()) "Ошибка записи: ${event.error}" else "Дубль не читается"
                                }
                                if(finished.placement==TakePlacement.TARGET_UNAVAILABLE) {
                                    unplacedTakeId = finished.take?.id
                                    toolsOpen = true
                                }
                                if(finished.placement==TakePlacement.TIMELINE &&
                                    owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){
                                    latestEditor(finished.take?.id)
                                }
                            }.onFailure { status="Не удалось оформить дубль: ${it.message.orEmpty()}" }
                        }
                    }
                }
            }
        }
    } catch(error: Exception){
        status=error.message ?: "Ошибка записи"
        recordingFinalizer.launch {
            runCatching { withContext(Dispatchers.IO){store.finishTake(journal)} }
            if(screenActive) busy=false
        }
    }
 }
 LaunchedEffect(startAfterPermission) {
  if(startAfterPermission) {
   startAfterPermission=false
   startRecording()
  }
 }
 if(microphoneChoice) AlertDialog(
  onDismissRequest={microphoneChoice=false},
  title={Text("Запись звука")},
  text={Column {
   Text("Микрофон недоступен. Разрешите доступ в настройках или запишите видео без звука.")
   TextButton(onClick={
    microphoneChoice=false
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)))
   }) { Text("Настройки микрофона") }
  }},
  confirmButton={TextButton(onClick={microphoneChoice=false;silent=true;startRecording()}){Text("Записать без звука")}},
  dismissButton={TextButton(onClick={microphoneChoice=false}){Text("Отмена")}},
 )
 val panel=CinemaPalette.Panel
 val battery=remember { context.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1 }
 val free=remember(busy){context.filesDir.usableSpace/1073741824.0}
 val qLabel=when(actualQuality){Quality.UHD->"4K";Quality.FHD->"1080";Quality.HD->"720";Quality.SD->"SD";else->"—"}
 val resolutionLabel=profileSize?.let { "${it.width}×${it.height}" } ?: "РАЗМЕР"
 val expState=boundCamera?.cameraInfo?.exposureState
 BoxWithConstraints(Modifier.fillMaxSize()) {
 val railWidth=maxWidth*0.053f
 val tileHeight=maxHeight*0.113f
 val captureBottomPadding=maxHeight*0.065f
 val controlWidth=maxWidth*0.245f
 Row(Modifier.fillMaxSize().background(Color(0xFF0B1017)).padding(start=7.dp,end=6.dp,top=5.dp,bottom=10.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
 Column(Modifier.width(railWidth).fillMaxHeight(),verticalArrangement=Arrangement.spacedBy(4.dp)){
  CinemaTool("camera",Modifier.fillMaxWidth().height(tileHeight),front,!busy&&canSwitch,
    label="Переключить камеру"){front=!front;focusPoint=null}
  CameraTile(qLabel+"\n"+resolutionLabel,actualQuality!=null,!busy&&available.size>1,tileHeight){
    quality=available[((actualQuality?.let(available::indexOf) ?: -1)+1)%available.size]
  }
  CameraTile("AUTO\nFPS",false,false,tileHeight){}
  CameraTile("LOG",false,false,tileHeight){}
  CameraTile("HDR",false,false,tileHeight){}
  CinemaTool("audio",Modifier.fillMaxWidth().height(tileHeight),false,true,label="Параметры записи"){toolsOpen=true}
  CinemaTool("histogram",Modifier.fillMaxWidth().height(tileHeight),false,false,label="RGB-гистограмма"){}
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
   Text(if(recording!=null)"● REC" else status,Modifier.widthIn(max=105.dp),color=if(recording!=null)CinemaPalette.Danger else Color.White,fontSize=11.sp,maxLines=1,overflow=TextOverflow.Ellipsis)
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
 Column(Modifier.width(controlWidth).fillMaxHeight().clip(CinemaPalette.Shape)
   .background(panel).border(1.dp,CinemaPalette.Border,CinemaPalette.Shape).padding(5.dp),
   verticalArrangement=Arrangement.spacedBy(5.dp)){
  Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
   Box(Modifier.weight(1f)){CameraTile("Ручной",false,false){}}
   Box(Modifier.weight(1f)){CameraTile("Авто",true,true){}}
   Box(Modifier.weight(1f)){CameraTile("Профи",false,false){}}
  }
  Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)){
   val shutter=readings?.exposureNs?.takeIf { it>0 }?.let {
     if(it<1_000_000_000L) "1/"+(1_000_000_000.0/it).roundToInt()
     else String.format(Locale.ROOT,"%.1f с",it/1_000_000_000.0)
   }
   listOf(
     "ISO" to (readings?.iso?.toString() ?: "АВТО"),
     "Выдержка" to (shutter ?: "АВТО"),
     "Баланс белого" to "АВТО",
   ).forEach { (label,value) ->
     Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
       WorkspaceText(label,Modifier.weight(1f),CinemaPalette.Text)
       WorkspaceValue(value)
     }
     WorkspaceDivider()
   }
   Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically){
     WorkspaceText("Фокус",Modifier.weight(1f),CinemaPalette.Text)
     WorkspaceValue(if(boundCamera!=null) "AF" else "—")
   }
   Row(Modifier.fillMaxWidth().height(40.dp).border(1.dp,Color(0xFF26323E),RoundedCornerShape(6.dp)).padding(3.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)){Box(Modifier.weight(1f)){CameraTile("EV "+(expState?.exposureCompensationStep?.toFloat()?.times(exposure)
     ?.let{String.format(Locale.ROOT,"%+.1f",it)} ?: "—"),evOpen,expState?.isExposureCompensationSupported==true){evOpen=!evOpen}};CinemaTool("sun",Modifier.weight(1f).fillMaxHeight(),torch,boundCamera?.cameraInfo?.hasFlashUnit()==true){val next=!torch;boundCamera?.cameraControl?.enableTorch(next)?.addListener({torch=boundCamera?.cameraInfo?.torchState?.value==androidx.camera.core.TorchState.ON},executor)};CinemaTool("grid",Modifier.weight(1f).fillMaxHeight(),grid){grid=!grid};CinemaTool("more",Modifier.weight(1f).fillMaxHeight()){toolsOpen=true}}
   if(evOpen)
   if(expState?.isExposureCompensationSupported==true){
    val range=expState.exposureCompensationRange
    if(range.lower<range.upper)CinemaSlider(exposure.toFloat(),range.lower.toFloat(),range.upper.toFloat()){ value ->
      val camera=boundCamera
      val next=value.roundToInt()
      if(camera!=null && next!=exposure){
        val change=camera.cameraControl.setExposureCompensationIndex(next)
        change.addListener({ if(boundCamera===camera) exposure=camera.cameraInfo.exposureState.exposureCompensationIndex },executor)
      }
    }
   }
   if(toolsOpen) AlertDialog(onDismissRequest={toolsOpen=false},title={Text("Параметры записи")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
   Box{
    CameraTile(tracks.firstOrNull{it.first==track}?.second?:"Медиатека",false,!busy){trackMenu=true}
    DropdownMenu(trackMenu,{trackMenu=false}){tracks.forEach{(id,name)->DropdownMenuItem(text={Text(name)},onClick={track=id;trackMenu=false})};DropdownMenuItem(text={Text("Медиатека")},onClick={track=null;trackMenu=false})}
   }
   if (track != null && cursorUs != null) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
     WorkspaceAction("По курсору",Modifier.weight(1f),active=atCursor,enabled=!busy){atCursor=true}
     WorkspaceAction("В конец",Modifier.weight(1f),active=!atCursor,enabled=!busy){atCursor=false}
    }
    if(atCursor) WorkspaceValue(cinemaTimeUs(cursorUs))
   }
   unplacedTakeId?.let { takeId ->
    WorkspaceText("Дубль сохранён в медиатеке. Выберите дорожку или вставку в конец.")
    WorkspaceAction("Добавить сохранённый дубль", Modifier.fillMaxWidth(), enabled=!busy && track!=null){
     busy=true
     val target = TakeDestination(track, cursorUs.takeIf { atCursor })
     recordingFinalizer.launch {
      val placement = runCatching { withContext(Dispatchers.IO){store.placeSavedTake(project.id, takeId, target)} }
      if (screenActive) {
       busy=false
       if (placement.getOrNull()==TakePlacement.TIMELINE) {
        unplacedTakeId=null
        toolsOpen=false
        latestEditor(takeId)
       } else status="Интервал или дорожка недоступны. Дубль в медиатеке"
      }
     }
    }
   }
   if(!audio)TextButton(onClick={permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))}){Text("Микрофон",fontSize=10.sp)}
   CameraTile(if(silent)"Без звука" else "Звук",silent,!busy){silent=!silent}
   }},confirmButton={TextButton(onClick={toolsOpen=false}){Text("Готово")}})
  }
  if(recording==null && status!="Готово" && status!="Подготовка камеры") {
   Text(status,Modifier.fillMaxWidth(),fontSize=10.sp,color=CinemaPalette.Text)
   if(capture==null) TextButton(onClick={status="Подготовка камеры";bindingAttempt++}) { Text("Повторить подключение") }
  }
  Row(Modifier.fillMaxWidth().padding(bottom=captureBottomPadding),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   CinemaTool("camera",Modifier.size(44.dp),false,false,round=true,label="Фотосъёмка"){}
   val enabled=recording!=null||(!busy&&capture!=null)
   Box(Modifier.size(68.dp).clip(CircleShape)
    .semantics { contentDescription=if(recording!=null) "Остановить запись" else "Начать запись" }
    .clickable(enabled=enabled){
 if(recording!=null) stopRecording("Сохранение дубля…")
 else {
    if(audio||silent) startRecording()
    else {
     awaitingMicrophone=true
     permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
    }
 }

   }.border(3.dp,Color.White,CircleShape).padding(6.dp).clip(CircleShape)
    .background(if(enabled)Color(0xFFDF2029) else Color(0xFF733438)),
    contentAlignment=Alignment.Center){if(recording!=null)Box(Modifier.size(19.dp).background(Color.White,RoundedCornerShape(3.dp))) else Box(Modifier.size(8.dp).background(Color(0xFFFF7777),CircleShape))}
   CinemaTool("film",Modifier.size(44.dp),false,!busy,round=true,label="Открыть монтаж"){onEditor(null)}
  }
 }
 }
}
}
@Composable private fun CameraTile(label:String,active:Boolean,enabled:Boolean,height:androidx.compose.ui.unit.Dp=28.dp,onClick:()->Unit){
 Box(Modifier.fillMaxWidth().height(height).clip(RoundedCornerShape(5.dp)).background(if(active)Color(0xFF163747) else Color(0xFF141C25)).border(1.dp,if(active)Color(0xFF38BCEB) else Color(0xFF26323E),RoundedCornerShape(5.dp)).clickable(enabled=enabled,onClick=onClick).padding(2.dp),contentAlignment=Alignment.Center){
 Column(horizontalAlignment=Alignment.CenterHorizontally){Text(label.substringBefore("\n"),fontSize=if(label.contains("\n"))15.sp else 12.sp,fontWeight=FontWeight.Bold,color=if(!enabled&&!active)Color.Gray else Color.White,maxLines=1);if(label.contains("\n"))Text(label.substringAfter("\n"),fontSize=8.sp,color=Color.LightGray,maxLines=1)}
 }
}

@Composable
internal fun CinemaSlider(
    value: Float,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier,
    label: String = "Компенсация экспозиции",
    temperature: Boolean = false,
    onChange: (Float) -> Unit,
) {
    val callback by rememberUpdatedState(onChange)
    val current = value.coerceIn(min, max)
    Canvas(modifier.fillMaxWidth().height(25.dp)
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(current, min..max)
            setProgress { callback(it.coerceIn(min, max)); true }
        }
        .pointerInput(min, max) {
            val inset = 5.dp.toPx()
            detectTapGestures { p ->
                val progress = ((p.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                callback(min + (max - min) * progress)
            }
        }
        .pointerInput(min, max) {
            val inset = 5.dp.toPx()
            detectHorizontalDragGestures { change, _ ->
                val progress = ((change.position.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                callback(min + (max - min) * progress)
                change.consume()
            }
        }) {
        val inset = 5.dp.toPx()
        val x = inset + ((current - min) / (max - min)) * (size.width - 2 * inset).coerceAtLeast(0f)
        val start = Offset(inset, center.y)
        val end = Offset((size.width - inset).coerceAtLeast(inset), center.y)
        val stroke = 3.dp.toPx()
        if (temperature) {
            drawLine(Brush.horizontalGradient(listOf(
                Color(0xFF3465E7), Color(0xFF59D5E9), Color.White, Color(0xFFFFAB48), Color(0xFFFF5D3E),
            )), start, end, strokeWidth = stroke, cap = StrokeCap.Round)
        } else {
            drawLine(CinemaPalette.Track, start, end, strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(CinemaPalette.Accent, start, Offset(x, center.y), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        drawCircle(CinemaPalette.Text, inset, Offset(x, center.y))
    }
}

@Composable private fun CinemaPill(icon:String,label:String){Row(Modifier.background(Color.Black.copy(alpha=.58f),RoundedCornerShape(20.dp)).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)){if(icon.isNotEmpty())CinemaIcon(icon,Modifier.size(13.dp));Text(label,fontSize=11.sp,color=Color.White)}}

private fun formatCinemaTime(s:Long)=String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
