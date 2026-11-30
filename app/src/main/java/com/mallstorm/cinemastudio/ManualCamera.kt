@file:androidx.annotation.OptIn(androidx.camera.camera2.interop.ExperimentalCamera2Interop::class)
package com.mallstorm.cinemastudio

import kotlinx.coroutines.launch
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.ColorSpaceTransform
import android.hardware.camera2.params.RggbChannelVector
import android.util.Range
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.*

internal data class ManualCameraSettings(
    val manual:Boolean=false,val iso:Int=100,val exposureNs:Long=20_000_000,
    val focus:Float?=null,val kelvin:Int?=null,val aeLock:Boolean=false,val awbLock:Boolean=false,
    val stabilization:Boolean=false,
)
internal class CameraLimits(info:CameraInfo) {
    private val camera=Camera2CameraInfo.from(info)
    val id=camera.cameraId
    private val features=(camera.getCameraCharacteristic(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: intArrayOf())
    val manual=CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in features
    val tenBit=declaresTenBit(features)
    val iso=camera.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
    val exposure=camera.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
    val focus=if(CaptureRequest.CONTROL_AF_MODE_OFF in (camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: intArrayOf()))
        camera.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f else 0f
    val wb=CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING in features &&
        CaptureRequest.CONTROL_AWB_MODE_OFF in (camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES) ?: intArrayOf())
    val aeLock=camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_LOCK_AVAILABLE)==true
    val awbLock=camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AWB_LOCK_AVAILABLE)==true
    val stabilization=CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON in
        (camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES) ?: intArrayOf())
    val fps=camera.getCameraCharacteristic(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)?.toList().orEmpty()
    val label=when(camera.getCameraCharacteristic(CameraCharacteristics.LENS_FACING)) {
        CameraCharacteristics.LENS_FACING_FRONT->uiText(R.string.ui_3b1fa9ee9bf3 ,id)
        CameraCharacteristics.LENS_FACING_EXTERNAL->uiText(R.string.ui_ddcea203ebda ,id)
        else->uiText(R.string.ui_59e694c1c91f ,id)
    }
    fun range(requested:Int):Range<Int>? = fps.minByOrNull {abs(it.lower-requested)+abs(it.upper-requested)+if(it.lower!=it.upper)3 else 0}
}
/** Video cannot expose a frame longer than the frame interval without slowing the picture down. */
internal fun longestExposureNs(fps:Int):Long=1_000_000_000L/fps.coerceAtLeast(1)
private fun isSupersededRequest(error:Throwable):Boolean=generateSequence(error) {it.cause}.any {
    it is java.util.concurrent.CancellationException || it is androidx.camera.core.CameraControl.OperationCanceledException
}
/**
 * The rate the camera is expected to deliver. In auto exposure only a fixed range the camera declares
 * guarantees a rate; with a manual sensor the frame duration is set directly, up to 30 frames.
 */
internal fun deliveredFrameRate(requested:Int,ranges:List<Pair<Int,Int>>,manualSensor:Boolean):Int {
    if(manualSensor && requested<=30) return requested
    if(ranges.isEmpty() || requested to requested in ranges) return requested
    return ranges.minBy {(lower,upper)->abs(lower-requested)+abs(upper-requested)+if(lower!=upper)3 else 0}.second
}

internal val CAMERA_FRAME_RATES=listOf(24,25,30,60)

internal fun applyCameraSettings(camera:Camera,limits:CameraLimits,value:ManualCameraSettings,fps:Int,
    executor:java.util.concurrent.Executor,error:(String)->Unit) {
    val options=CaptureRequestOptions.Builder()
    if(value.manual && limits.manual && limits.iso!=null && limits.exposure!=null) {
        val duration=limits.exposure.clamp(minOf(value.exposureNs,longestExposureNs(fps)))
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_OFF)
        options.setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY,limits.iso.clamp(value.iso))
        options.setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME,duration)
        options.setCaptureRequestOption(CaptureRequest.SENSOR_FRAME_DURATION,maxOf(duration,1_000_000_000L/fps))
    } else {
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE,CaptureRequest.CONTROL_AE_MODE_ON)
        if(limits.aeLock) options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_LOCK,value.aeLock)
        limits.range(fps)?.let {options.setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,it)}
    }
    if(value.focus!=null && limits.focus>0) {
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_OFF)
        options.setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE,value.focus.coerceIn(0f,limits.focus))
    } else options.setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE,CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
    if(value.kelvin!=null && limits.wb) {
        val t=value.kelvin.coerceIn(2500,9000)/5600f
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_OFF)
        options.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_MODE,CaptureRequest.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
        options.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_GAINS,
            RggbChannelVector((2*t.pow(.7f)).coerceIn(1f,8f),1f,1f,(2/t.pow(.7f)).coerceIn(1f,8f)))
        options.setCaptureRequestOption(CaptureRequest.COLOR_CORRECTION_TRANSFORM,
            ColorSpaceTransform(intArrayOf(1,1,0,1,0,1,0,1,1,1,0,1,0,1,0,1,1,1)))
    } else {
        options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_MODE,CaptureRequest.CONTROL_AWB_MODE_AUTO)
        if(limits.awbLock) options.setCaptureRequestOption(CaptureRequest.CONTROL_AWB_LOCK,value.awbLock)
    }
    if(limits.stabilization) options.setCaptureRequestOption(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
        if(value.stabilization) CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_ON else CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
    val future=Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(options.build())
    future.addListener({runCatching {future.get()}.onFailure {
        // A newer set of options cancels the previous request; that is normal while a slider moves.
        if(!isSupersededRequest(it)) error(it.cause?.message ?: it.message ?: uiText(R.string.ui_d6ee365f765a))
    }},executor)
}

@Composable
internal fun ManualCameraControls(limits:CameraLimits?,value:ManualCameraSettings,change:(ManualCameraSettings)->Unit,settings:android.content.SharedPreferences?=null,fps:Int=24) {
    val scope=rememberCoroutineScope()
    var focusJob by remember {mutableStateOf<kotlinx.coroutines.Job?>(null)}
    val prefix="focus_${limits?.id}_"
    var focusA by remember(limits?.id){mutableStateOf(settings?.getFloat(prefix+"a",-1f)?.takeIf {it>=0})}
    var focusB by remember(limits?.id){mutableStateOf(settings?.getFloat(prefix+"b",-1f)?.takeIf {it>=0})}
    val latest by rememberUpdatedState(value)
    fun transition(target:Float) {
        focusJob?.cancel()
        focusJob=scope.launch {
            val from=latest.focus ?: 0f
            repeat(60){step->change(latest.copy(focus=(from+(target-from)*(step+1)/60).coerceIn(0f,limits?.focus ?: 0f)));kotlinx.coroutines.delay(16)}
        }
    }
        Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
            WorkspaceText(limits?.label ?: uiText(R.string.ui_26e1f7ab7cb3))
            WorkspaceAction(uiText(R.string.ui_70abd2117e38),active=value.manual,enabled=limits?.manual==true){change(value.copy(manual=!value.manual))}
            if(value.manual && limits?.iso!=null && limits.exposure!=null) {
                WorkspaceSlider("ISO",value.iso.toString(),value.iso.toFloat().coerceIn(limits.iso.lower.toFloat(),limits.iso.upper.toFloat()),
                    limits.iso.lower.toFloat()..limits.iso.upper.toFloat(),{change(value.copy(iso=it.roundToInt()))})
                val min=ln(limits.exposure.lower.coerceAtLeast(100_000).toDouble()).toFloat()
                val max=ln(limits.exposure.upper.coerceAtMost(longestExposureNs(fps)).toDouble()).toFloat()
                if(min<max) WorkspaceSlider(uiText(R.string.ui_9786e245c180),"1/${(1_000_000_000.0/value.exposureNs).roundToInt()}",
                    ln(value.exposureNs.toDouble()).toFloat().coerceIn(min,max),min..max,{change(value.copy(exposureNs=exp(it.toDouble()).toLong()))})
            }
            WorkspaceAction("AE Lock",active=value.aeLock,enabled=limits?.aeLock==true && !value.manual){change(value.copy(aeLock=!value.aeLock))}
            WorkspaceAction(if(value.focus==null)uiText(R.string.ui_7f6eb4e76c99) else uiText(R.string.ui_80d1c31328cc),active=value.focus!=null,enabled=(limits?.focus ?: 0f)>0){
                change(value.copy(focus=if(value.focus==null)0f else null))
            }
            if(value.focus!=null && (limits?.focus ?: 0f)>0) WorkspaceSlider(uiText(R.string.ui_1913a1d2e9a9),uiText(R.string.ui_fb5e6298a132).format(value.focus),
                value.focus,0f..limits!!.focus,{change(value.copy(focus=it))})
            if(value.focus!=null && (limits?.focus ?: 0f)>0) {
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    WorkspaceAction(uiText(R.string.ui_c1f0fb8b4c8c)){focusA=value.focus;settings?.edit()?.putFloat(prefix+"a",value.focus)?.apply()}
                    WorkspaceAction(uiText(R.string.ui_4b5b35772671)){focusB=value.focus;settings?.edit()?.putFloat(prefix+"b",value.focus)?.apply()}
                }
                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    WorkspaceAction("→ A",enabled=focusA!=null){transition(requireNotNull(focusA))}
                    WorkspaceAction("→ B",enabled=focusB!=null){transition(requireNotNull(focusB))}
                }
                WorkspaceText(uiText(R.string.ui_aa2c6c2eaaa1))
            }
            WorkspaceAction(uiText(R.string.ui_61d2fbe22104),active=value.kelvin!=null,enabled=limits?.wb==true){change(value.copy(kelvin=if(value.kelvin==null)5600 else null))}
            if(value.kelvin!=null) WorkspaceSlider(uiText(R.string.ui_fee2c79845cf),"${value.kelvin} K",value.kelvin.toFloat(),
                2500f..9000f,{change(value.copy(kelvin=it.roundToInt()))},temperature=true)
            else if(limits?.wb!=true) WorkspaceText(uiText(R.string.ui_3180f0fd1143))
            WorkspaceAction("WB Lock",active=value.awbLock,enabled=limits?.awbLock==true && value.kelvin==null){change(value.copy(awbLock=!value.awbLock))}
            WorkspaceAction(uiText(R.string.ui_63866d8a0112),active=value.stabilization,enabled=limits?.stabilization==true){change(value.copy(stabilization=!value.stabilization))}
        }
}
