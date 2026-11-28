package com.mallstorm.cinemastudio

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import java.io.File

@androidx.annotation.OptIn(UnstableApi::class)
object MediaCompositionEngine {
 fun build(plan:CompositionPlan,height:Int,settings:android.content.SharedPreferences?=null):Composition {
  require(height in listOf(720,1080))
  val tracks=plan.tracks.filter{it.clips.isNotEmpty()}
  require(tracks.any{it.kind=="video"}) {"Нет видео"}
  require(tracks.none{it.kind=="graphic"}) {"Графические слои пока не подключены"}
  val solo=tracks.any{settings?.getBoolean("solo_"+it.id,false)==true && settings.getBoolean("mute_"+it.id,false)==false}
  val sequences=tracks.filterNot{it.kind=="audio" && (settings?.getBoolean("mute_"+it.id,false)==true || (solo&&settings?.getBoolean("solo_"+it.id,false)!=true))}.map { track ->
   var end=0L
   val items=track.clips.sortedBy{it.startUs}.map { clip ->
    require(clip.startUs==end) {"Дорожка содержит разрыв или перекрытие: "+track.id}
    end=clip.endUs
    val media=MediaItem.Builder().setUri(Uri.fromFile(File(clip.path)))
     .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
      .setStartPositionMs(clip.sourceOffsetUs/1000)
      .setEndPositionMs((clip.sourceOffsetUs+clip.durationUs)/1000).build()).build()
    val builder=EditedMediaItem.Builder(media)
    val removeAudio=track.kind!="audio" && (settings?.getBoolean("mute_"+track.id,false)==true ||
      (solo && settings?.getBoolean("solo_"+track.id,false)!=true))
    if(track.kind=="audio") builder.setRemoveVideo(true)
    if(removeAudio) builder.setRemoveAudio(true)
    val gain=settings?.getFloat("gain_"+track.id,1f)?.coerceIn(0f,2f) ?: 1f
    val audioEffects=if(!removeAudio && gain!=1f) listOf(TrackGainProcessor(gain)) else emptyList()
    val videoEffects=if(track.kind=="audio") emptyList() else {
     val brightness=settings?.getFloat("brightness_"+clip.id,0f)?:0f
     val contrast=settings?.getFloat("contrast_"+clip.id,0f)?:0f
     val saturation=settings?.getFloat("saturation_"+clip.id,0f)?:0f
     listOf(Presentation.createForHeight(height)) + colorEffects(brightness,contrast,saturation)
    }
    builder.setEffects(Effects(audioEffects,videoEffects))
    builder.build()
   }
   EditedMediaItemSequence(items)
  }
  return Composition.Builder(sequences).build()
 }
}


@androidx.annotation.OptIn(UnstableApi::class)
internal fun colorEffects(brightness: Float, contrast: Float, saturation: Float): List<Effect> = buildList {
    if (brightness != 0f) add(Brightness(brightness.coerceIn(-1f, 1f)))
    if (contrast != 0f) add(Contrast(contrast.coerceIn(-1f, 1f)))
    if (saturation != 0f) add(HslAdjustment.Builder().adjustSaturation(saturation.coerceIn(-1f, 1f) * 100f).build())
}

@androidx.annotation.OptIn(UnstableApi::class)
private class TrackGainProcessor(private val gain: Float) : BaseAudioProcessor() {
    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val output = replaceOutputBuffer(inputBuffer.remaining())
        while (inputBuffer.remaining() >= Short.SIZE_BYTES) {
            val sample = (inputBuffer.short * gain).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.putShort(sample.toShort())
        }
        output.flip()
    }
}
