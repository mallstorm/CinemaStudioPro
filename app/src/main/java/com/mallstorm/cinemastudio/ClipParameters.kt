package com.mallstorm.cinemastudio

import android.content.SharedPreferences
import androidx.media3.common.Effect
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.RgbMatrix
import kotlin.math.pow

internal val CLIP_PARAMETER_DEFAULTS=linkedMapOf(
    "brightness" to 0f,"contrast" to 0f,"saturation" to 0f,"exposure" to 0f,
    "shadows" to 0f,"highlights" to 0f,"temperature" to 0f,"tint" to 0f,
    "scale" to 1f,"x" to 0f,"y" to 0f,"rotation" to 0f,"opacity" to 1f,"clipGain" to 1f,
    "look" to 0f,"lookStrength" to 1f,
)
internal fun clipParameter(settings:SharedPreferences?,id:String,key:String):Float =
    settings?.getFloat("${key}_$id",CLIP_PARAMETER_DEFAULTS.getValue(key))?.takeIf {it.isFinite()}
        ?: CLIP_PARAMETER_DEFAULTS.getValue(key)

@androidx.annotation.OptIn(UnstableApi::class)
internal fun clipColorEffects(settings:SharedPreferences,id:String):List<Effect> =
    colorEffectsFromValues(CLIP_PARAMETER_DEFAULTS.keys.associateWith {clipParameter(settings,id,it)})+
        settings.getString("lut_$id",null)?.let {listOf(readCubeLut(java.io.File(it)))}.orEmpty()

@androidx.annotation.OptIn(UnstableApi::class)
internal fun colorEffectsFromValues(values:Map<String,Float>):List<Effect> {
    fun value(key:String)=values[key] ?: CLIP_PARAMETER_DEFAULTS.getValue(key)
    val exposure=value("exposure").coerceIn(-4f,4f)
    val shadows=value("shadows").coerceIn(-1f,1f)
    val highlights=value("highlights").coerceIn(-1f,1f)
    val temperature=value("temperature").coerceIn(-1f,1f)
    val tint=value("tint").coerceIn(-1f,1f)
    val brightness=value("brightness").coerceIn(-1f,1f)
    val gain=2.0.pow(exposure.toDouble()).toFloat()*(1+highlights*.4f-shadows*.2f)
    val lift=shadows*.12f+brightness
    val matrix=floatArrayOf(gain*(1+temperature*.25f),0f,0f,0f,
        0f,gain*(1-tint*.2f),0f,0f,0f,0f,gain*(1-temperature*.25f),0f,lift,lift,lift,1f)
    return buildList {
        if(exposure!=0f || shadows!=0f || highlights!=0f || temperature!=0f || tint!=0f || brightness!=0f)
            add(object:RgbMatrix {override fun getMatrix(presentationTimeUs:Long,useHdr:Boolean)=matrix})
        val contrast=value("contrast").coerceIn(-1f,.99f)
        val saturation=value("saturation").coerceIn(-1f,1f)
        if(contrast!=0f) add(Contrast(contrast))
        if(saturation!=0f) add(HslAdjustment.Builder().adjustSaturation(saturation*100).build())
        val look=StudioLook.from(value("look"))
        if(look!=StudioLook.NONE && value("lookStrength")>0f) add(LookEffect(look,value("lookStrength")))
    }
}
internal fun copyClipParameters(settings:SharedPreferences,from:String,to:String) {
    val edit=settings.edit()
    CLIP_PARAMETER_DEFAULTS.forEach {(key,default)->edit.putFloat("${key}_$to",settings.getFloat("${key}_$from",default))}
    edit.putString("lut_$to",settings.getString("lut_$from",null))
    check(edit.commit()){uiText(R.string.ui_55eb6c94e3d1)}
}
