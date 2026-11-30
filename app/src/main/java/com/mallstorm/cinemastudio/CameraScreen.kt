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
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectDragGestures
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
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private val recordingFinalizer = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

private data class CameraReadings(val iso:Int?,val exposureNs:Long?,val frameNs:Long?=null,
 val aeLocked:Boolean?=null,val wbLocked:Boolean?=null,val wbMode:Int?=null,val focus:Float?=null)

@androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
@kotlin.OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CameraScreen(
 store:ProjectStore, project:Project, cursorUs:Long?, preferredTrack:String?,
 onEditor:(String?)->Unit, onBusy:(Boolean)->Unit, onLighting:()->Unit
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
 var status by remember { mutableStateOf(uiText(R.string.ui_7ca3c076ad91)) }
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
 val projectSettings=remember(project.id){StudioSettings.prefs(context,project.id)}
 var prompter by remember {mutableStateOf(projectSettings.getString("prompter_text","").orEmpty())}
 var prompterOn by remember {mutableStateOf(false)}
 var prompterSpeed by remember {mutableFloatStateOf(projectSettings.getFloat("prompter_speed",20f))}
 var cameraId by remember {mutableStateOf<String?>(null)}
 var cameras by remember {mutableStateOf(emptyList<Pair<String,String>>())}
 var limits by remember {mutableStateOf<CameraLimits?>(null)}
 var manual by remember {mutableStateOf(ManualCameraSettings())}
 var manualOpen by remember {mutableStateOf(false)}
 var guidesOpen by remember {mutableStateOf(false)}
 var notice by remember {mutableStateOf("")}
 LaunchedEffect(notice){if(notice.isNotEmpty()){delay(2600);notice=""}}
 var targetFps by remember {mutableIntStateOf(projectFrameRate(projectSettings,project.mode))}
 var profile by remember {mutableFloatStateOf(0f)}
 var canvasFormat by remember {mutableStateOf(CanvasFormat.from(projectSettings.getString("export_canvas",null)))}
 var selectedScene by remember {mutableStateOf(projectSettings.getString("camera_scene","").orEmpty())}
 var sceneList by remember {mutableStateOf(store.scenes(project.id))}
 var sceneOpen by remember {mutableStateOf(false)}
 var audioTrack by remember {mutableStateOf<String?>(null)}
 var takeNumber by remember {mutableStateOf((store.takes(project.id).count {store.takeInfo(it.id).scene==selectedScene}+1).toString())}
 var countdown by remember {mutableIntStateOf(0)}
 var counting by remember {mutableIntStateOf(0)}
 var countdownJob by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
 var safeZones by remember {mutableStateOf(project.mode=="Шоу")}
 var zebra by remember {mutableStateOf(false)}
 var histogram by remember {mutableStateOf(false)}
 var zebraCells by remember {mutableStateOf(emptyList<Pair<Int,Int>>())}
 var histogramBins by remember {mutableStateOf(List(3){List(32){0}})}
 var peakDb by remember {mutableFloatStateOf(-120f)}
 var replacement by remember {mutableStateOf("")}
 val screenScope=rememberCoroutineScope()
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
    stopRecording(uiText(R.string.ui_7cad2f0cadc8))
    boundCamera?.cameraControl?.enableTorch(false)
    torch = false
   }
  }
  owner.lifecycle.addObserver(observer)
  onDispose {
   screenActive = false
   owner.lifecycle.removeObserver(observer)
   stopRecording(uiText(R.string.ui_7cad2f0cadc8))
   latestBusy(false)
  }
 }
 var exposure by remember { mutableStateOf(0) }
 var focusPoint by remember { mutableStateOf<Offset?>(null) }
 var trackMenu by remember { mutableStateOf(false) }
 var toolsOpen by remember { mutableStateOf(false) }
 var toolsTab by remember { mutableIntStateOf(0) }
 var histogramAt by remember { mutableStateOf(Offset(8f,38f)) }
 var histogramLarge by remember { mutableStateOf(false) }
 var unplacedTakeId by remember { mutableStateOf<String?>(null) }
 var bindingAttempt by remember { mutableIntStateOf(0) }
 var evOpen by remember { mutableStateOf(false) }
 var grid by remember { mutableStateOf(true) }
 val view=remember { PreviewView(context).apply { implementationMode=PreviewView.ImplementationMode.COMPATIBLE; scaleType=PreviewView.ScaleType.FILL_CENTER } }
 if(!permitted) {
 WorkspaceEmpty(uiText(R.string.ui_e2d1c9df0477), uiText(R.string.ui_81c8e5cfd9b2)) { permissions.launch(arrayOf(Manifest.permission.CAMERA)) }
 return
 }
 DisposableEffect(owner,view,front,quality,bindingAttempt,cameraId,targetFps) {
  val future=ProcessCameraProvider.getInstance(context)
  var disposed=false
  var provider:ProcessCameraProvider?=null
  future.addListener({
   if(!disposed) try {
    provider=future.get()
    cameras=provider!!.availableCameraInfos.map {CameraLimits(it).let {cap->cap.id to cap.label}}
    val selector=if(cameraId!=null) CameraSelector.Builder().addCameraFilter {all->
      all.filter {androidx.camera.camera2.interop.Camera2CameraInfo.from(it).cameraId==cameraId}
    }.build() else if(front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
    canSwitch=provider!!.hasCamera(if(front) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA)
    val info=selector.filter(provider!!.availableCameraInfos).firstOrNull() ?: error(uiText(R.string.ui_0a58fceb524b))
    limits=CameraLimits(info)
    available=QualitySelector.getSupportedQualities(info)
    val effective=quality.takeIf { it in available } ?: available.firstOrNull { it==Quality.FHD }
      ?: available.firstOrNull() ?: error(uiText(R.string.ui_59d86d04e377))
    val nominalSize=QualitySelector.getResolution(info,effective)
    val previewRatio=if(nominalSize!=null && nominalSize.width.toFloat()/nominalSize.height<1.6f)
      androidx.camera.core.AspectRatio.RATIO_4_3 else androidx.camera.core.AspectRatio.RATIO_16_9
    val builder=Preview.Builder().setTargetAspectRatio(previewRatio)
    Camera2Interop.Extender(builder).setSessionCaptureCallback(object : CameraCaptureSession.CaptureCallback() {
      override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
        val now=SystemClock.elapsedRealtime()
        if (now-lastReadAt < 250L) return
        lastReadAt=now
        val values=CameraReadings(result.get(CaptureResult.SENSOR_SENSITIVITY), result.get(CaptureResult.SENSOR_EXPOSURE_TIME),result.get(CaptureResult.SENSOR_FRAME_DURATION),
        result.get(CaptureResult.CONTROL_AE_LOCK),result.get(CaptureResult.CONTROL_AWB_LOCK),
        result.get(CaptureResult.CONTROL_AWB_MODE),result.get(CaptureResult.LENS_FOCUS_DISTANCE))
        executor.execute { if(!disposed) readings=values }
      }
      private var lastReadAt=0L
    })
    val preview=builder.build().also { it.setSurfaceProvider(view.surfaceProvider) }
    val recorder=Recorder.Builder().setQualitySelector(QualitySelector.from(effective)).build()
    val video=VideoCapture.Builder(recorder).setTargetFrameRate(limits?.range(targetFps) ?: android.util.Range(30,30)).build()
    boundCamera=provider!!.bindToLifecycle(owner,selector,preview,video)
    capture=video
    actualQuality=effective
    profileSize=QualitySelector.getResolution(info,effective)
    exposure=boundCamera!!.cameraInfo.exposureState.exposureCompensationIndex
    status=uiText(R.string.ui_ef05d57959cf)
   } catch(e:Exception){
    status=e.message ?: uiText(R.string.ui_d6ee365f765a)
    if(targetFps>30){replacement=uiText(R.string.ui_1f5bb91a8f2f);targetFps=30}
    else if(quality==Quality.UHD && Quality.FHD in available){replacement=uiText(R.string.ui_6db8ddcd4f41);quality=Quality.FHD}
    else if(quality==Quality.FHD && Quality.HD in available){replacement=uiText(R.string.ui_f4a77768735a);quality=Quality.HD}
   }
  },executor)
  onDispose { disposed=true; stopRecording(uiText(R.string.ui_7cad2f0cadc8)); boundCamera?.cameraControl?.enableTorch(false); provider?.unbindAll(); capture=null; boundCamera=null; torch=false; readings=null; actualQuality=null; profileSize=null; focusPoint=null }
 }
 val fpsRanges=limits?.fps.orEmpty().map {it.lower to it.upper}
 val manualSensor=manual.manual && limits?.manual==true
 val cameraFps=deliveredFrameRate(targetFps,fpsRanges,manualSensor)
 val fpsChoices=CAMERA_FRAME_RATES.filter {deliveredFrameRate(it,fpsRanges,manualSensor)==it}
 val fpsReplaced=uiText(R.string.hud_fps_replaced,targetFps,cameraFps)
 LaunchedEffect(boundCamera,cameraFps!=targetFps){if(boundCamera!=null && cameraFps!=targetFps)notice=fpsReplaced}
 LaunchedEffect(boundCamera,manual,targetFps) {
  val camera=boundCamera;val support=limits
  if(camera!=null && support!=null) applyCameraSettings(camera,support,manual,targetFps,executor){status=it}
 }
 LaunchedEffect(zebra,histogram,view) {
  while(zebra||histogram) {
   delay(500)
   val bitmap=view.bitmap ?: continue
   try {
    val analysis=withContext(Dispatchers.Default) {
     val bins=Array(3){IntArray(32)}
     val cells=mutableListOf<Pair<Int,Int>>()
     for(y in 0 until 18) for(x in 0 until 32) {
      val pixel=bitmap.getPixel((x*bitmap.width/32).coerceAtMost(bitmap.width-1),(y*bitmap.height/18).coerceAtMost(bitmap.height-1))
      val r=android.graphics.Color.red(pixel);val g=android.graphics.Color.green(pixel);val b=android.graphics.Color.blue(pixel)
      bins[0][r/8]++;bins[1][g/8]++;bins[2][b/8]++
      if((r*299+g*587+b*114)/1000>235) cells.add(x to y)
     }
     cells to bins.map {it.toList()}
    }
    zebraCells=analysis.first;histogramBins=analysis.second
   } finally {bitmap.recycle()}
  }
 }
 fun startRecording() {
    if(busy||recording!=null) return
    val session = capture ?: return
    val destination=TakeDestination(track,cursorUs.takeIf {atCursor && track!=null},audioTrack)
    val info=org.json.JSONObject().put("scene",selectedScene).put("take",takeNumber.toIntOrNull()?.coerceAtLeast(1) ?: 1)
      .put("camera",limits?.id).put("requestedFps",targetFps).put("cameraFps",cameraFps).put("profileTemperature",profile)
      .put("sensorFpsAtStart",readings?.frameNs?.takeIf {it>0}?.let {1_000_000_000.0/it})
      .put("isoAtStart",readings?.iso).put("exposureNsAtStart",readings?.exposureNs)
      .put("wbModeAtStart",readings?.wbMode).put("focusAtStart",readings?.focus)
      .put("aeLockAtStart",readings?.aeLocked).put("awbLockAtStart",readings?.wbLocked)
      .put("width",profileSize?.width).put("height",profileSize?.height).put("replacement",replacement)
    projectSettings.edit().putString("camera_scene",selectedScene).apply()
    val journal = try {
        store.reserveTake(project.id,destination,info.toString())
    } catch (error: Exception) {
        status = error.message ?: uiText(R.string.ui_a13ae496bd0b)
        return
    }
    val withSound = audio && !silent
    try {
        busy=true
        elapsed=0
        amplitude=0f
        peakDb=-120f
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
                    amplitude=if(withSound) (event.recordingStats.audioStats.audioAmplitude.toFloat().takeIf {it.isFinite()} ?: 0f).coerceIn(0f,1f) else 0f
                    val db=if(amplitude>0)(20*kotlin.math.log10(amplitude)).coerceAtLeast(-120f) else -120f
                    peakDb=maxOf(peakDb,db)
                    val now=SystemClock.elapsedRealtime()
                    if(now-storageCheckedAt>=1_000L){
                        storageCheckedAt=now
                        if((journal.file.parentFile?.usableSpace ?: 0L)<STOP_RECORDING_SPACE){
                            stopRecording(uiText(R.string.ui_0fc67c9adbad))
                        }
                    }
                }
                is VideoRecordEvent.Finalize -> {
                    recording=null
                    status=uiText(R.string.ui_7cad2f0cadc8)
                    recordingFinalizer.launch {
                        val result=runCatching { withContext(Dispatchers.IO){store.finishTake(journal)} }
                        if(screenActive){
                            busy=false
                            result.onSuccess { finished ->
                                if(finished.take!=null)takeNumber=(info.optInt("take",1).coerceIn(1,Int.MAX_VALUE-1)+1).toString()
                                status=when(finished.placement){
                                    TakePlacement.TIMELINE -> uiText(R.string.ui_06279db87f9b)
                                    TakePlacement.LIBRARY -> uiText(R.string.ui_984f47b7eda4)
                                    TakePlacement.TARGET_UNAVAILABLE -> uiText(R.string.ui_8f207fed5130)
                                    TakePlacement.UNREADABLE -> if(event.hasError()) uiText(R.string.ui_b9b017a45c01 ,event.error) else uiText(R.string.ui_079824318797)
                                }
                                if(finished.placement==TakePlacement.TARGET_UNAVAILABLE) {
                                    unplacedTakeId = finished.take?.id
                                    toolsTab = 0
                                    toolsOpen = true
                                }
                                if(finished.placement==TakePlacement.TIMELINE &&
                                    owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)){
                                    latestEditor(finished.take?.id)
                                }
                            }.onFailure { status=uiText(R.string.ui_4b6f06cfd8b6 ,it.message.orEmpty()) }
                        }
                    }
                }
            }
        }
    } catch(error: Exception){
        status=error.message ?: uiText(R.string.ui_4c8319de735b)
        recordingFinalizer.launch {
            runCatching { withContext(Dispatchers.IO){store.finishTake(journal)} }
            if(screenActive) busy=false
        }
    }
 }
 fun beginWithCountdown() {
  if(countdown==0) {startRecording();return}
  countdownJob=screenScope.launch {
   try {
    busy=true
    for(second in countdown downTo 1){counting=second;delay(1000)}
    busy=false;counting=0
    if(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) startRecording()
   } finally {counting=0;if(recording==null)busy=false}
  }
 }
 LaunchedEffect(startAfterPermission) {
  if(startAfterPermission) {
   startAfterPermission=false
   beginWithCountdown()
  }
 }
 if(microphoneChoice) AlertDialog(
  onDismissRequest={microphoneChoice=false},
  title={Text(uiText(R.string.ui_ee67c58cf8f9))},
  text={Column {
   Text(uiText(R.string.ui_3dfdce2074d1))
   TextButton(onClick={
    microphoneChoice=false
    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:"+context.packageName)))
   }) { Text(uiText(R.string.ui_44d3f6a859e1)) }
  }},
  confirmButton={TextButton(onClick={microphoneChoice=false;silent=true;beginWithCountdown()}){Text(uiText(R.string.ui_dba3db552c29))}},
  dismissButton={TextButton(onClick={microphoneChoice=false}){Text(uiText(R.string.ui_8fbe9b75cbdf))}},
 )
 val batteryService=remember {context.getSystemService(BatteryManager::class.java)}
 var battery by remember {mutableIntStateOf(batteryService?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1)}
 var freeBytes by remember {mutableLongStateOf(context.filesDir.usableSpace)}
 LaunchedEffect(Unit) {
   while(true) {
     freeBytes=withContext(Dispatchers.IO){context.filesDir.usableSpace}
     battery=batteryService?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
     delay(1000)
   }
 }
 val free=freeBytes/1073741824.0
 val qLabel=when(actualQuality){Quality.UHD->"4K";Quality.FHD->"1080p";Quality.HD->"720p";Quality.SD->"SD";else->"—"}
 val resolutionLabel=profileSize?.let { "${it.width}×${it.height}" } ?: uiText(R.string.ui_d541bc04bcf7)
 val expState=boundCamera?.cameraInfo?.exposureState
 val usableBytes=(freeBytes-STOP_RECORDING_SPACE).coerceAtLeast(0)
 // Before REC the remaining time uses a nominal bitrate; during REC the measured one.
 val bytesPerSecond=if(recording!=null&&elapsed>0&&bytesRecorded>0)bytesRecorded/elapsed
   else when(actualQuality){Quality.UHD->6_000_000L;Quality.HD->1_300_000L;Quality.SD->600_000L;else->2_600_000L}
 val remaining=formatCinemaTime(usableBytes/bytesPerSecond.coerceAtLeast(1))
 val manualActive=manual.manual||manual.focus!=null||manual.kelvin!=null
 val sensorIso=limits?.iso
 val sensorExposure=limits?.exposure
 val canExpose=limits?.manual==true&&sensorIso!=null&&sensorExposure!=null
 // Switching to manual exposure starts from the values the sensor is using right now.
 fun manualExposure():ManualCameraSettings=if(manual.manual)manual else manual.copy(manual=true,
   iso=readings?.iso ?: manual.iso,
   exposureNs=minOf(readings?.exposureNs ?: manual.exposureNs,longestExposureNs(cameraFps)))
 val isoValue=if(manual.manual)manual.iso else readings?.iso
 val exposureValue=if(manual.manual)minOf(manual.exposureNs,longestExposureNs(cameraFps)) else readings?.exposureNs
 val shutterText=exposureValue?.takeIf {it>0}?.let {
   if(it<1_000_000_000L) "1/"+(1_000_000_000.0/it).roundToInt()
   else String.format(Locale.ROOT,uiText(R.string.ui_cd7165d2c94d),it/1_000_000_000.0)
 } ?: uiText(R.string.ui_767739fab295)
 fun saveStill() {
  val bitmap=view.bitmap
  if(bitmap==null){notice=uiText(R.string.hud_still_failed);return}
  screenScope.launch {
   val saved=withContext(Dispatchers.IO){runCatching {savePreviewStill(context,bitmap)}.also {bitmap.recycle()}}
   notice=uiText(if(saved.isSuccess)R.string.hud_still_saved else R.string.hud_still_failed)
  }
 }
 fun onRecordClick() {
  if(counting>0) countdownJob?.cancel()
  else if(recording!=null) stopRecording(uiText(R.string.ui_7cad2f0cadc8))
  else if(audio||silent) beginWithCountdown()
  else {
   awaitingMicrophone=true
   permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
  }
 }
 Box(Modifier.fillMaxSize().background(CinemaPalette.Background)) {
 CameraWorkLayout(Modifier.fillMaxSize().padding(start=7.dp,end=16.dp,top=6.dp,bottom=11.dp)) {
 Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
  val tile=Modifier.height(42.dp)
  RailTile(tile,icon="switch",enabled=!busy&&canSwitch,label=uiText(R.string.ui_e8c1f2520aa8)){cameraId=null;front=!front;manual=ManualCameraSettings();focusPoint=null}
  RailTile(tile,title=qLabel,caption=resolutionLabel,active=actualQuality!=null,enabled=!busy&&available.size>1){
    quality=available[((actualQuality?.let(available::indexOf) ?: -1)+1)%available.size]
  }
  // Only rates this camera can deliver are offered; the tile never shows one it will not record.
  RailTile(tile,title="$cameraFps",caption="FPS",active=true,enabled=!busy){
    val next=fpsChoices.firstOrNull {it>cameraFps} ?: fpsChoices.firstOrNull() ?: cameraFps
    if(next==cameraFps) notice=uiText(R.string.hud_fps_only,cameraFps) else targetFps=next
  }
  // LOG and HDR keep their reference places but stay off: the recording pipeline is SDR only.
  RailTile(tile,title="LOG",dimmed=true){notice=uiText(R.string.hud_log_unavailable)}
  RailTile(tile,title="HDR",dimmed=true){notice=uiText(if(limits?.tenBit==true)R.string.hud_hdr_not_built else R.string.hud_hdr_unavailable)}
  RailTile(tile,icon="audio",active=silent,label=uiText(R.string.hud_audio)){toolsTab=2;toolsOpen=true}
  RailTile(tile,icon="histogram",active=histogram,label=uiText(R.string.ui_9593ff4ab956)){histogram=!histogram}
 }
 Box(contentAlignment=Alignment.Center){
 // The 16:9 viewfinder hugs the recorded frame, so the HUD sits on the picture instead of black bars.
 val viewfinder=if(canvasFormat==CanvasFormat.WIDE)Modifier.aspectRatio(16f/9f) else Modifier.fillMaxSize()
 BoxWithConstraints(viewfinder.clip(CinemaPalette.Shape).background(Color.Black)){
  val bounds=cameraFrame(maxWidth.value,maxHeight.value,canvasFormat.aspect.toFloat())
  AndroidView(factory={view},modifier=Modifier.align(Alignment.Center).size(bounds.width.dp,bounds.height.dp),update={preview->
   preview.scaleType=if(canvasFormat==CanvasFormat.WIDE)PreviewView.ScaleType.FIT_CENTER else PreviewView.ScaleType.FILL_CENTER
   val matrix=android.graphics.ColorMatrix(floatArrayOf(1+profile*.25f,0f,0f,0f,0f,0f,1f,0f,0f,0f,
      0f,0f,1-profile*.25f,0f,0f,0f,0f,0f,1f,0f))
   preview.setLayerType(android.view.View.LAYER_TYPE_HARDWARE,android.graphics.Paint().apply {
      colorFilter=android.graphics.ColorMatrixColorFilter(matrix)
   })
  })
  if(prompterOn && prompter.isNotBlank()) CameraPrompter(prompter,prompterSpeed,recording!=null,
    Modifier.align(Alignment.Center).fillMaxWidth(.78f).fillMaxHeight(.38f))
  Canvas(Modifier.fillMaxSize().pointerInput(boundCamera,canvasFormat){detectTapGestures{p->
    val frame=cameraFrame(size.width.toFloat(),size.height.toFloat(),canvasFormat.aspect.toFloat())
    if(frame.contains(p.x,p.y)) {
      focusPoint=p
      boundCamera?.cameraControl?.startFocusAndMetering(FocusMeteringAction.Builder(
        view.meteringPointFactory.createPoint(p.x-frame.left,p.y-frame.top)).build())
    }
  }}){
   val frame=cameraFrame(size.width,size.height,canvasFormat.aspect.toFloat())
   if(grid)for(i in 1..2){
     val x=frame.left+frame.width*i/3;val y=frame.top+frame.height*i/3
     drawLine(Color.White.copy(alpha=.5f),Offset(x,frame.top),Offset(x,frame.top+frame.height))
     drawLine(Color.White.copy(alpha=.5f),Offset(frame.left,y),Offset(frame.left+frame.width,y))
   }
   if(safeZones) drawRect(Color.White.copy(alpha=.45f),Offset(frame.left+frame.width*.05f,frame.top+frame.height*.05f),
     androidx.compose.ui.geometry.Size(frame.width*.9f,frame.height*.9f),style=androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
   if(zebra) zebraCells.forEach {(cx,cy)->
     val left=frame.left+frame.width*cx/32;val top=frame.top+frame.height*cy/18;val width=frame.width/32;val height=frame.height/18
     clipRect(left,top,left+width,top+height) {
       for(i in -2..5) drawLine(Color.Yellow.copy(alpha=.6f),Offset(left+i*8.dp.toPx(),top),Offset(left+i*8.dp.toPx()+height,top+height),3.dp.toPx())
     }
   }
   val p=center; val d=11.dp.toPx()
   drawLine(Color.White.copy(alpha=.85f),Offset(p.x-d,p.y),Offset(p.x+d,p.y),1.2.dp.toPx())
   drawLine(Color.White.copy(alpha=.85f),Offset(p.x,p.y-d),Offset(p.x,p.y+d),1.2.dp.toPx())
   focusPoint?.let{f->val a=30.dp.toPx();val k=11.dp.toPx();for(x in listOf(-1,1))for(y in listOf(-1,1)){val corner=Offset(f.x+x*a,f.y+y*a);drawLine(CinemaPalette.Focus,corner,Offset(corner.x-x*k,corner.y),2.dp.toPx());drawLine(CinemaPalette.Focus,corner,Offset(corner.x,corner.y-y*k),2.dp.toPx())}}
  }
  HudPill(Modifier.align(Alignment.TopStart).padding(8.dp)){
   Box(Modifier.size(10.dp).clip(CircleShape).background(if(recording!=null)CinemaPalette.Record else Color(0xFF8A939C)))
   HudText(if(counting>0)uiText(R.string.ui_968d7ae7b2c3 ,counting) else "REC",
     color=if(recording!=null)CinemaPalette.Danger else Color.White,size=13,bold=true)
   HudText(formatCinemaTime(elapsed),size=13,bold=true)
  }
  Row(Modifier.align(Alignment.TopEnd).padding(8.dp),horizontalArrangement=Arrangement.spacedBy(10.dp)){
   HudPill{CinemaIcon("disk",Modifier.size(13.dp));HudText(String.format(Locale.US,uiText(R.string.ui_20e99150188a),free))}
   HudPill{CinemaIcon("battery",Modifier.size(15.dp));HudText(if(battery>=0)"$battery%" else "—")}
  }
  // The histogram is a small plate: drag it away from the subject, tap to change its size.
  val plateWidth=if(histogramLarge)150f else 96f
  val plateHeight=if(histogramLarge)68f else 44f
  val roomX=(maxWidth.value-plateWidth).coerceAtLeast(0f)
  val roomY=(maxHeight.value-plateHeight).coerceAtLeast(0f)
  if(histogram) Canvas(Modifier.offset(histogramAt.x.coerceIn(0f,roomX).dp,histogramAt.y.coerceIn(0f,roomY).dp)
    .size(plateWidth.dp,plateHeight.dp)
    .pointerInput(Unit){detectTapGestures {histogramLarge=!histogramLarge}}
    .pointerInput(roomX,roomY){detectDragGestures {change,amount->
      change.consume()
      histogramAt=Offset((histogramAt.x.coerceIn(0f,roomX)+amount.x/density).coerceIn(0f,roomX),
        (histogramAt.y.coerceIn(0f,roomY)+amount.y/density).coerceIn(0f,roomY))
    }}
    .clip(CinemaPalette.Shape).background(Color(0x990A0D11)).padding(5.dp)) {
   val colors=listOf(Color.Red,Color.Green,Color.Cyan)
   histogramBins.forEachIndexed {channel,bins->
    val maximum=(bins.maxOrNull() ?: 1).coerceAtLeast(1)
    for(i in 0 until bins.lastIndex) drawLine(colors[channel],
      Offset(size.width*i/31,size.height*(1-bins[i].toFloat()/maximum)),
      Offset(size.width*(i+1)/31,size.height*(1-bins[i+1].toFloat()/maximum)),1.5.dp.toPx())
   }
  }
  // Rebinding after a resolution, rate or lens change leaves the viewfinder black for a moment.
  if(readings==null && status!=uiText(R.string.ui_d6ee365f765a)) HudPill(Modifier.align(Alignment.Center)){
   androidx.compose.material3.CircularProgressIndicator(Modifier.size(13.dp),CinemaPalette.Accent,2.dp)
   HudText(uiText(R.string.camera_switching))
  }
  val statusVisible=status!=uiText(R.string.ui_ef05d57959cf)&&status!="REC"
  val message=notice.ifEmpty {if(statusVisible)status else ""}
  if(message.isNotEmpty()) HudPill(Modifier.align(Alignment.BottomCenter).padding(start=12.dp,end=12.dp,bottom=44.dp)){
   HudText(message)
   if(capture==null&&statusVisible) Box(Modifier.clickable {status=uiText(R.string.ui_7ca3c076ad91);bindingAttempt++}){
     HudText(uiText(R.string.ui_557ca639e930),color=CinemaPalette.Accent,bold=true)
   }
  }
  val wideHud=maxWidth>=520.dp
  Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal=8.dp,vertical=8.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   HudMeter(amplitude,peakDb,if(audio&&!silent)"${if(amplitude>0)(20*kotlin.math.log10(amplitude)).roundToInt() else -120} dB\nPK ${peakDb.roundToInt()}" else "MIC\nOFF")
   if(wideHud) HudPill{
    HudText("$qLabel $cameraFps");HudText("|",CinemaPalette.Muted);HudText("H.264");HudText("|",CinemaPalette.Muted)
    HudText(if(silent||!audio)uiText(R.string.ui_b50aa55c0b78) else "AAC")
   }
   if(wideHud) Box(Modifier.border(1.dp,Color.White,RoundedCornerShape(4.dp)).background(Color(0x990A0D11))
     .padding(horizontal=8.dp,vertical=2.dp)){HudText("SDR",bold=true)}
   HudPill{CinemaIcon("clock",Modifier.size(14.dp));HudText(if(recording!=null)remaining else "≈ $remaining",size=12)}
  }
 }
 }
 BoxWithConstraints {
 val compact=maxHeight<330.dp
 Column(Modifier.fillMaxSize()){
  Column(Modifier.weight(1f).fillMaxWidth().clip(CinemaPalette.PanelShape).background(CinemaPalette.Panel)
    .border(1.dp,CinemaPalette.Border,CinemaPalette.PanelShape).padding(4.dp)){
   PanelTabs(listOf(uiText(R.string.ui_2a3fe0963579),uiText(R.string.ui_8dca2f783130),uiText(R.string.ui_15fd286fa9c5)),
     if(manualOpen)2 else if(manualActive)0 else 1,true){tab->
    when(tab){
     0->if(canExpose)manual=manualExposure() else {notice=uiText(R.string.hud_manual_unavailable)}
     1->manual=ManualCameraSettings()
     else->manualOpen=true
    }
   }
   Column(Modifier.weight(1f).verticalScroll(rememberScrollState())){
    val row=Modifier.height(if(compact)42.dp else 45.dp)
    val isoRange=if(sensorIso!=null)sensorIso.lower.toFloat()..sensorIso.upper.toFloat() else 100f..3200f
    CameraParameter("ISO",isoValue?.toString() ?: uiText(R.string.ui_767739fab295),
      (isoValue?.toFloat() ?: isoRange.start).coerceIn(isoRange),isoRange,canExpose,row){
      manual=manualExposure().copy(iso=it.roundToInt())
    }
    val shutterMin=kotlin.math.ln((sensorExposure?.lower ?: 100_000L).coerceAtLeast(100_000L).toDouble()).toFloat()
    val shutterMax=kotlin.math.ln((sensorExposure?.upper ?: 100_000_000L).coerceAtMost(longestExposureNs(cameraFps)).toDouble()).toFloat()
      .coerceAtLeast(shutterMin+.01f)
    CameraParameter(uiText(R.string.ui_9786e245c180),shutterText,
      kotlin.math.ln((exposureValue ?: 20_000_000L).coerceAtLeast(1L).toDouble()).toFloat().coerceIn(shutterMin,shutterMax),
      shutterMin..shutterMax,canExpose,row){
      manual=manualExposure().copy(exposureNs=kotlin.math.exp(it.toDouble()).toLong())
    }
    CameraParameter(uiText(R.string.ui_d6ca50e37a82),
      manual.kelvin?.let {"$it K"} ?: if(readings?.wbLocked==true)"LOCK" else uiText(R.string.ui_767739fab295),
      (manual.kelvin ?: 5600).toFloat(),2500f..9000f,limits?.wb==true,row,temperature=true){
      manual=manual.copy(kelvin=(it/100).roundToInt()*100)
    }
    val focusLimit=limits?.focus ?: 0f
    Row(Modifier.fillMaxWidth().height(34.dp).padding(horizontal=5.dp),verticalAlignment=Alignment.CenterVertically,
      horizontalArrangement=Arrangement.spacedBy(6.dp)){
     Text(uiText(R.string.ui_1913a1d2e9a9),fontSize=10.sp,color=CinemaPalette.Text)
     if(manual.focus!=null&&focusLimit>0) CinemaSlider(manual.focus!!.coerceIn(0f,focusLimit),0f,focusLimit,
       Modifier.weight(1f),label=uiText(R.string.hud_focus_distance)){manual=manual.copy(focus=it)}
     else Spacer(Modifier.weight(1f))
     Box(Modifier.width(110.dp)){
      PanelTabs(listOf("AF","MF"),if(manual.focus!=null)1 else 0,true){index->
       if(index==0)manual=manual.copy(focus=null)
       else if(focusLimit>0)manual=manual.copy(focus=(readings?.focus ?: 0f).coerceIn(0f,focusLimit))
       else notice=uiText(R.string.hud_mf_unavailable)
      }
     }
    }
   }
   if(evOpen&&expState?.isExposureCompensationSupported==true){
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
   WorkspaceDivider()
   Row(Modifier.fillMaxWidth().height(36.dp),horizontalArrangement=Arrangement.spacedBy(3.dp)){
    QuickButton("ev",uiText(R.string.ui_c8291c734e7c),Modifier.weight(1.35f),
      text=expState?.exposureCompensationStep?.toFloat()?.times(exposure)?.let{String.format(Locale.ROOT,"%+.1f",it)} ?: "—",
      active=evOpen,enabled=expState?.isExposureCompensationSupported==true){evOpen=!evOpen}
    QuickButton("sun",uiText(R.string.hud_torch),Modifier.weight(1f),active=torch,enabled=boundCamera?.cameraInfo?.hasFlashUnit()==true){
      val next=!torch
      boundCamera?.cameraControl?.enableTorch(next)?.addListener({torch=boundCamera?.cameraInfo?.torchState?.value==androidx.camera.core.TorchState.ON},executor)
    }
    QuickButton("frame",uiText(R.string.hud_guides),Modifier.weight(1f),active=guidesOpen){guidesOpen=true}
    QuickButton("more",uiText(R.string.ui_826af7917a84),Modifier.weight(1f),active=toolsOpen){toolsTab=0;toolsOpen=true}
   }
  }
  Row(Modifier.fillMaxWidth().height(if(compact)88.dp else 110.dp).padding(horizontal=8.dp),
    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){
   RoundCameraButton("camera",uiText(R.string.hud_still),boundCamera!=null){saveStill()}
   RecordButton(recording!=null,recording!=null||counting>0||(!busy&&capture!=null),
     if(recording!=null) uiText(R.string.ui_93d003133c0f) else uiText(R.string.ui_10b7c794e64d),
     if(compact)68.dp else 74.dp){onRecordClick()}
   RoundCameraButton("film",uiText(R.string.ui_e875e94a5115),!busy){onEditor(null)}
  }
 }
 }
 }
 if(guidesOpen) CameraSheet(uiText(R.string.hud_guides),{guidesOpen=false}){
  SheetSection(uiText(R.string.ui_53290f88fc89)){
   Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
    listOf(CanvasFormat.WIDE,CanvasFormat.CINEMA).forEach {format->
     WorkspaceAction(format.label,Modifier.weight(1f),active=canvasFormat==format,enabled=!busy){
      canvasFormat=format
      projectSettings.edit().putString("export_canvas",format.name).apply()
     }
    }
   }
  }
  SheetSection(uiText(R.string.hud_overlays)){
   WorkspaceAction(uiText(R.string.hud_grid),Modifier.fillMaxWidth(),icon="grid",active=grid){grid=!grid}
   WorkspaceAction(uiText(R.string.ui_a370eb4c5d3d),Modifier.fillMaxWidth(),icon="sun",active=zebra){zebra=!zebra}
   WorkspaceAction(uiText(R.string.ui_f2ec5cf63b82),Modifier.fillMaxWidth(),icon="frame",active=safeZones){safeZones=!safeZones}
  }
  SheetSection(uiText(R.string.ui_9643e94e507a)){
   Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
    listOf(0f to uiText(R.string.ui_8b3362ae1711),.4f to uiText(R.string.ui_6776211f73e2),-.4f to uiText(R.string.ui_a7df0bbd9c58)).forEach {(value,label)->
     WorkspaceAction(label,Modifier.weight(1f),active=profile==value){profile=value}
    }
   }
   WorkspaceText(uiText(R.string.ui_9732e14cf34b))
  }
 }
 if(manualOpen) CameraSheet(uiText(R.string.ui_a2456c962505),{manualOpen=false}){
  ManualCameraControls(limits,manual,{manual=it},projectSettings,cameraFps)
 }
 if(toolsOpen) StudioDrawer(uiText(R.string.ui_826af7917a84),{toolsOpen=false},width=320.dp,
   tabs=listOf(uiText(R.string.drawer_tab_take),uiText(R.string.drawer_tab_video),uiText(R.string.drawer_tab_sound),uiText(R.string.drawer_tab_prompter)),
   tab=toolsTab,onTab={toolsTab=it}){
  when(toolsTab){
   0->{
  WorkspaceAction(uiText(R.string.light_scheme),Modifier.fillMaxWidth(),icon="sun",enabled=!busy){toolsOpen=false;onLighting()}
  SheetSection(uiText(R.string.hud_destination)){
   // The list unfolds inside the drawer instead of opening a floating menu.
   WorkspaceAction(tracks.firstOrNull{it.first==track}?.second?:uiText(R.string.ui_0a20ddc9928f),Modifier.fillMaxWidth(),icon="tracks",active=trackMenu,enabled=!busy){trackMenu=!trackMenu}
   if(trackMenu)(tracks.map{it.first as String? to it.second}+(null to uiText(R.string.ui_0a20ddc9928f))).filter{it.first!=track}.forEach{(id,name)->
    WorkspaceAction(name,Modifier.fillMaxWidth(),enabled=!busy){track=id;trackMenu=false}
   }
   if (track != null && cursorUs != null) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
     WorkspaceAction(uiText(R.string.ui_cac5d9843739),Modifier.weight(1f),active=atCursor,enabled=!busy){atCursor=true}
     WorkspaceAction(uiText(R.string.ui_64531cb1d534),Modifier.weight(1f),active=!atCursor,enabled=!busy){atCursor=false}
    }
    if(atCursor) WorkspaceValue(cinemaTimeUs(cursorUs))
   }
   unplacedTakeId?.let { takeId ->
    WorkspaceText(uiText(R.string.ui_26ed1bfce5d3))
    WorkspaceAction(uiText(R.string.ui_49f27cffa5d2), Modifier.fillMaxWidth(), enabled=!busy && track!=null){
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
       } else status=uiText(R.string.ui_8f207fed5130)
      }
     }
    }
   }
  }
  SheetSection(uiText(R.string.ui_252c8d47775f)){
   WorkspaceAction(uiText(R.string.ui_94a31bf35613),Modifier.fillMaxWidth(),active=selectedScene.isBlank()){selectedScene=""}
   sceneList.forEach {scene->WorkspaceAction(scene.name,Modifier.fillMaxWidth(),active=selectedScene==scene.id){
     selectedScene=scene.id;takeNumber=(store.takes(project.id).count {store.takeInfo(it.id).scene==scene.id}+1).toString()
   }}
   WorkspaceAction(uiText(R.string.ui_3f6860d7baba),Modifier.fillMaxWidth(),enabled=!busy){sceneOpen=true}
   WorkspaceField(takeNumber,uiText(R.string.ui_8c5ef435822b),{takeNumber=it.filter(Char::isDigit)},Modifier.fillMaxWidth())
  }
  SheetSection(uiText(R.string.hud_countdown)){
   Row(horizontalArrangement=Arrangement.spacedBy(4.dp)){listOf(0,3,5,10).forEach {seconds->
     WorkspaceAction(uiText(R.string.ui_52f7bfa49bd5 ,seconds),Modifier.weight(1f),active=countdown==seconds,enabled=!busy){countdown=seconds}
   }}
  }
   }
   1->{
  SheetSection(uiText(R.string.ui_ac9b1450af7a)){
   cameras.forEach {(id,label)->WorkspaceAction(label,Modifier.fillMaxWidth(),icon="camera",active=limits?.id==id,enabled=!busy){cameraId=id;manual=ManualCameraSettings()}}
   WorkspaceAction(uiText(R.string.ui_18b5d6956dae),Modifier.fillMaxWidth(),active=projectSettings.getBoolean("capture_portrait",false),enabled=!busy) {
     val next=!projectSettings.getBoolean("capture_portrait",false)
     canvasFormat=if(next)CanvasFormat.PORTRAIT else CanvasFormat.WIDE
     projectSettings.edit().putBoolean("capture_portrait",next).putString("export_canvas",canvasFormat.name).apply()
     toolsOpen=false
   }
   WorkspaceText(uiText(R.string.ui_0603c03c657f ,targetFps))
   WorkspaceText(uiText(R.string.ui_62d588f3796d)+limits?.fps?.joinToString().orEmpty())
   limits?.range(targetFps)?.takeIf {it.lower!=targetFps||it.upper!=targetFps}?.let {
     WorkspaceText(uiText(R.string.ui_fdc641ae98da ,it.lower,it.upper))
   }
   if(cameraFps!=targetFps) WorkspaceText(fpsReplaced,color=CinemaPalette.Accent)
   if(replacement.isNotEmpty()) WorkspaceText(replacement)
   WorkspaceText(uiText(R.string.ui_9732e14cf34b))
  }
   }
   2->{
  SheetSection(uiText(R.string.hud_audio)){
   if(!audio)WorkspaceAction(uiText(R.string.ui_f03841529528),Modifier.fillMaxWidth(),icon="mic"){permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO))}
   WorkspaceAction(if(silent)uiText(R.string.ui_b50aa55c0b78) else uiText(R.string.ui_6a40ca96136a),Modifier.fillMaxWidth(),icon="mic",active=!silent,enabled=!busy){silent=!silent}
  }
  SheetSection(uiText(R.string.drawer_audio_track)){
   WorkspaceText(uiText(R.string.ui_8643d91d3e51))
   WorkspaceAction(uiText(R.string.ui_353cf589e95b),Modifier.fillMaxWidth(),active=audioTrack==null){audioTrack=null}
   store.tracks(project.id).filter {it.kind=="audio"&&!it.locked}.forEach {channel->
     WorkspaceAction(channel.name,Modifier.fillMaxWidth(),icon="audio",active=audioTrack==channel.id){audioTrack=channel.id}
   }
  }
   }
   else->{
  SheetSection(uiText(R.string.ui_e399c7e612ad)){
   WorkspaceField(prompter,uiText(R.string.ui_3091aca226ef),{prompter=it;projectSettings.edit().putString("prompter_text",it).apply()},Modifier.fillMaxWidth(),singleLine=false)
   WorkspaceAction(uiText(R.string.ui_ff520a973c03),Modifier.fillMaxWidth(),active=prompterOn,enabled=prompter.isNotBlank()){prompterOn=!prompterOn}
   WorkspaceSlider(uiText(R.string.ui_64dbfe55dc69),uiText(R.string.ui_3bab5f90e3cb ,prompterSpeed.roundToInt()),prompterSpeed,5f..60f,{
     prompterSpeed=it;projectSettings.edit().putFloat("prompter_speed",it).apply()
   })
  }
   }
  }
 }
 if(sceneOpen) ProjectSettingsDialog(store,project,{sceneOpen=false;sceneList=store.scenes(project.id)},{})
 }
}

@Composable
internal fun CinemaSlider(
    value: Float,
    min: Float,
    max: Float,
    modifier: Modifier = Modifier,
    label: String = uiText(R.string.ui_c8291c734e7c),
    temperature: Boolean = false,
    onFinished:()->Unit={},
    onChange: (Float) -> Unit,
) {
    val callback by rememberUpdatedState(onChange)
    val finished by rememberUpdatedState(onFinished)
    val current = value.coerceIn(min, max)
    Canvas(modifier.fillMaxWidth().height(25.dp)
        .systemGestureExclusion()
        .semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(current, min..max)
            setProgress { callback(it.coerceIn(min, max));finished();true }
        }
        .pointerInput(min, max) {
            val inset = 5.dp.toPx()
            detectTapGestures { p ->
                val progress = ((p.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                callback(min + (max - min) * progress)
                finished()
            }
        }
        .pointerInput(min, max) {
            val inset = 5.dp.toPx()
            detectHorizontalDragGestures(onDragEnd={finished()},onDragCancel={finished()}) { change, _ ->
                val progress = ((change.position.x - inset) / (size.width - 2 * inset).coerceAtLeast(1f)).coerceIn(0f, 1f)
                callback(min + (max - min) * progress)
                change.consume()
            }
        }) {
        val inset = 5.dp.toPx()
        val x = inset + (if(max>min)(current-min)/(max-min) else 0f) * (size.width - 2 * inset).coerceAtLeast(0f)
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

private fun formatCinemaTime(s:Long)=String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
