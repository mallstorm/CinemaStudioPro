package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun proxyKey(path:String):String {
    val file=File(path)
    return "proxy_"+MessageDigest.getInstance("SHA-256").digest("$path:${file.length()}:${file.lastModified()}".toByteArray()).joinToString(""){"%02x".format(it)}
}
internal fun previewSources(plan:CompositionPlan,settings:SharedPreferences):CompositionPlan {
    if(!settings.getBoolean("proxy_enabled",false))return plan
    return plan.copy(tracks=plan.tracks.map {track->if(track.kind!="video")track else track.copy(clips=track.clips.map {clip->
        val replacement=settings.getString(proxyKey(clip.path),null)?.let(::File)?.takeIf {it.isFile&&it.length()>0}
        if(replacement==null)clip else clip.copy(path=replacement.absolutePath)
    })})
}
@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun createStudioProxy(context:Context,path:String):File=withContext(Dispatchers.Main.immediate) {
    val destination=File(context.cacheDir,"proxies/${proxyKey(path)}.mp4").also {it.parentFile!!.mkdirs()}
    if(destination.isFile&&destination.length()>0)return@withContext destination
    require(context.cacheDir.usableSpace>256L*1024*1024){uiText(R.string.ui_35b9f2456293)}
    val temporary=File(destination.parentFile,destination.name+".partial.mp4").apply {delete()}
    suspendCancellableCoroutine {continuation->
        val composition=Composition.Builder(EditedMediaItemSequence.Builder(setOf(androidx.media3.common.C.TRACK_TYPE_AUDIO,androidx.media3.common.C.TRACK_TYPE_VIDEO))
            .addItem(EditedMediaItem.Builder(MediaItem.fromUri(File(path).toURI().toString()))
                .setEffects(Effects(emptyList(),listOf(Presentation.createForHeight(360)))).build()).build()).build()
        val transformer=Transformer.Builder(context).setMaxDelayBetweenMuxerSamplesMs(EXPORT_SAMPLE_TIMEOUT_MS)
            .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .addListener(object:Transformer.Listener {
                override fun onCompleted(composition:Composition,exportResult:ExportResult) {
                    if(!continuation.isActive){temporary.delete();return}
                    if(temporary.renameTo(destination))continuation.resume(destination)
                    else {temporary.delete();continuation.resumeWithException(IllegalStateException(uiText(R.string.ui_bb9c0950f5f5)))}
                }
                override fun onError(composition:Composition,exportResult:ExportResult,exportException:ExportException){
                    temporary.delete();if(continuation.isActive)continuation.resumeWithException(exportException)
                }
            }).build()
        continuation.invokeOnCancellation {android.os.Handler(android.os.Looper.getMainLooper()).post {transformer.cancel();temporary.delete()}}
        try {transformer.start(composition,temporary.absolutePath)}catch(error:Exception){temporary.delete();if(continuation.isActive)continuation.resumeWithException(error)}
    }
}
