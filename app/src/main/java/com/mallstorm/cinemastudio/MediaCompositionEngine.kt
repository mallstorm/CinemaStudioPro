package com.mallstorm.cinemastudio

import android.net.Uri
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
    if(track.kind=="audio") builder.setRemoveVideo(true)
    else {
     if(settings?.getBoolean("mute_"+track.id,false)==true || (solo&&settings?.getBoolean("solo_"+track.id,false)!=true)) builder.setRemoveAudio(true)
     val brightness=settings?.getFloat("brightness_"+clip.id,0f)?:0f
     val contrast=settings?.getFloat("contrast_"+clip.id,0f)?:0f
     val saturation=settings?.getFloat("saturation_"+clip.id,0f)?:0f
     builder.setEffects(Effects(emptyList(),listOf(Presentation.createForHeight(height),androidx.media3.effect.Brightness(brightness),androidx.media3.effect.Contrast(contrast),androidx.media3.effect.HslAdjustment.Builder().adjustSaturation(saturation*100f).build())))
    }
    builder.build()
   }
   EditedMediaItemSequence(items)
  }
  return Composition.Builder(sequences).build()
 }
}
