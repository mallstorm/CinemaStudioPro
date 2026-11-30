package com.mallstorm.cinemastudio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sqrt

internal data class PcmFormat(val rate:Int,val channels:Int,val encoding:Int)
internal suspend fun decodePcm(path:String,startUs:Long=0,stopUs:Long=Long.MAX_VALUE,
    samples:(ByteBuffer,PcmFormat,Long)->Unit) {
    val extractor=MediaExtractor()
    var decoder:MediaCodec?=null
    try {
        extractor.setDataSource(path)
        val track=(0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true
        } ?: return
        val format=extractor.getTrackFormat(track)
        extractor.selectTrack(track)
        if(startUs>0) extractor.seekTo(startUs,MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        val codec=MediaCodec.createDecoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
        decoder=codec
        codec.configure(format,null,null,0);codec.start()
        var endedInput=false
        var endedOutput=false
        var pcm=PcmFormat(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),format.getInteger(MediaFormat.KEY_CHANNEL_COUNT),2)
        val info=MediaCodec.BufferInfo()
        var idle=0
        while(!endedOutput) {
            currentCoroutineContext().ensureActive()
            if(!endedInput) {
                val index=codec.dequeueInputBuffer(10_000)
                if(index>=0) {
                    val buffer=requireNotNull(codec.getInputBuffer(index))
                    val size=extractor.readSampleData(buffer,0)
                    if(size<0 || extractor.sampleTime>stopUs) {
                        codec.queueInputBuffer(index,0,0,0,MediaCodec.BUFFER_FLAG_END_OF_STREAM);endedInput=true
                    } else {
                        codec.queueInputBuffer(index,0,size,extractor.sampleTime,0);extractor.advance()
                    }
                }
            }
            when(val index=codec.dequeueOutputBuffer(info,10_000)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED-> {
                    val output=codec.outputFormat
                    pcm=PcmFormat(output.getInteger(MediaFormat.KEY_SAMPLE_RATE),output.getInteger(MediaFormat.KEY_CHANNEL_COUNT),
                        if(output.containsKey(MediaFormat.KEY_PCM_ENCODING))output.getInteger(MediaFormat.KEY_PCM_ENCODING) else 2)
                }
                MediaCodec.INFO_TRY_AGAIN_LATER->{idle++;check(idle<1000){uiText(R.string.ui_6dfa55e6b7ec)}}
                else->if(index>=0) {
                    idle=0
                    if(info.size>0) codec.getOutputBuffer(index)?.let {buffer->
                        buffer.position(info.offset);buffer.limit(info.offset+info.size)
                        samples(buffer.slice().order(ByteOrder.nativeOrder()),pcm,info.presentationTimeUs)
                    }
                    endedOutput=info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM!=0
                    codec.releaseOutputBuffer(index,false)
                }
            }
        }
    } finally {
        decoder?.let {runCatching {it.stop()};it.release()}
        extractor.release()
    }
}

internal data class Waveform(val duration:Long,val peaks:List<Float>)
internal object MediaCache {
    private fun file(context:Context,path:String,suffix:String):File {
        val source=File(path)
        val identity="$path:${source.length()}:${source.lastModified()}"
        val hash=MessageDigest.getInstance("SHA-256").digest(identity.toByteArray()).joinToString(""){"%02x".format(it)}
        return File(context.cacheDir,"media-cache/$hash.$suffix").also {it.parentFile?.mkdirs()}
    }
    private val waveLocks=java.util.concurrent.ConcurrentHashMap<String,kotlinx.coroutines.sync.Mutex>()
    suspend fun waveform(context:Context,path:String):Waveform =
        waveLocks.getOrPut(path){kotlinx.coroutines.sync.Mutex()}.withLock {loadWaveform(context,path)}
    private suspend fun loadWaveform(context:Context,path:String):Waveform {
        val cache=file(context,path,"wave.json")
        if(cache.isFile) runCatching {
            val value=JSONObject(cache.readText());val peaks=value.getJSONArray("peaks")
            require(peaks.length()==512 && value.getLong("duration")>=0)
            require((0 until peaks.length()).all {peaks.getDouble(it).isFinite() && peaks.getDouble(it) in 0.0..1.0})
            return Waveform(value.getLong("duration"),(0 until peaks.length()).map {peaks.getDouble(it).toFloat()})
        }
        val extractor=MediaExtractor()
        val duration=try {
            extractor.setDataSource(path)
            (0 until extractor.trackCount).map(extractor::getTrackFormat)
                .filter {it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/")==true}
                .maxOfOrNull {if(it.containsKey(MediaFormat.KEY_DURATION))it.getLong(MediaFormat.KEY_DURATION) else 0} ?: 0
        } finally {extractor.release()}
        val peaks=FloatArray(512)
        if(duration>0) decodePcm(path) {buffer,format,time->
            val bytes=if(format.encoding==4)4 else 2
            var frame=0L
            while(buffer.remaining()>=bytes*format.channels) {
                var peak=0f
                repeat(format.channels) {peak=max(peak,abs(if(format.encoding==4)buffer.float else buffer.short/32768f))}
                val index=((time+frame*1_000_000/format.rate).coerceAtLeast(0)*peaks.size/duration).toInt().coerceIn(peaks.indices)
                peaks[index]=max(peaks[index],peak.coerceIn(0f,1f));frame++
            }
        }
        val result=Waveform(duration,peaks.toList())
        val temporary=File.createTempFile("wave-",".tmp",cache.parentFile)
        temporary.writeText(JSONObject().put("duration",duration).put("peaks",JSONArray(result.peaks)).toString())
        if(!temporary.renameTo(cache)) temporary.delete()
        return result
    }
    fun thumbnail(context:Context,path:String):Bitmap? {
        val cache=file(context,path,"thumb.png")
        if(cache.isFile) BitmapFactory.decodeFile(cache.absolutePath)?.let {return it}
        val bitmap=if(path.substringAfterLast('.').lowercase() in listOf("png","jpg","jpeg"))
            BitmapFactory.decodeFile(path,BitmapFactory.Options().apply {
                val bounds=BitmapFactory.Options().apply {inJustDecodeBounds=true}
                BitmapFactory.decodeFile(path,bounds)
                var sample=1
                while(bounds.outWidth/sample>320 || bounds.outHeight/sample>320)sample*=2
                inSampleSize=sample
            })
        else MediaMetadataRetriever().let {reader->
            try {reader.setDataSource(path);if(android.os.Build.VERSION.SDK_INT>=27)reader.getScaledFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,160,160)
                else reader.getFrameAtTime(0,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)}
            finally {reader.release()}
        } ?: return null
        val height=(bitmap.height*160f/bitmap.width).toInt().coerceAtLeast(1)
        val small=Bitmap.createScaledBitmap(bitmap,160,height,true)
        if(small!==bitmap)bitmap.recycle()
        cache.outputStream().use {small.compress(Bitmap.CompressFormat.PNG,100,it)}
        return small
    }
}

private const val STRIP_FRAMES=12
private val stripCache=android.util.LruCache<String,List<Bitmap>>(8)
private val stripLocks=java.util.concurrent.ConcurrentHashMap<String,Any>()
/** Evenly spaced frames of the whole source; a still image yields a single frame. */
internal fun MediaCache.filmstrip(context:Context,path:String):List<Bitmap> =
    // Several clips may share one source: decode it once and let the rest read the cache.
    synchronized(stripLocks.getOrPut(path){Any()}) {loadFilmstrip(context,path)}
private fun MediaCache.loadFilmstrip(context:Context,path:String):List<Bitmap> {
    val source=File(path)
    val key="$path:${source.length()}:${source.lastModified()}"
    stripCache.get(key)?.let {return it}
    val still=path.substringAfterLast('.').lowercase() in listOf("png","jpg","jpeg")
    val frames=if(still) listOfNotNull(thumbnail(context,path)) else MediaMetadataRetriever().let {reader->
        try {
            reader.setDataSource(path)
            val durationMs=reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (0 until STRIP_FRAMES).mapNotNull {index->
                val timeUs=durationMs*1000*(2*index+1)/(2*STRIP_FRAMES)
                if(android.os.Build.VERSION.SDK_INT>=27)
                    reader.getScaledFrameAtTime(timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC,160,160)
                else reader.getFrameAtTime(timeUs,MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let {full->
                    Bitmap.createScaledBitmap(full,160,(full.height*160f/full.width).toInt().coerceAtLeast(1),true)
                        .also {if(it!==full)full.recycle()}
                }
            }
        } finally {reader.release()}
    }
    if(frames.isNotEmpty()) stripCache.put(key,frames)
    return frames
}

@Composable
internal fun ClipCachePreview(clip:ProjectStore.TimelineClip,audio:Boolean,modifier:Modifier=Modifier) {
    val context=LocalContext.current
    var wave by remember(clip.path){mutableStateOf<Waveform?>(null)}
    var strip by remember(clip.path){mutableStateOf<Pair<List<Bitmap>,Long>?>(null)}
    LaunchedEffect(clip.path,audio) {
        withContext(Dispatchers.IO) {
            if(audio) runCatching {MediaCache.waveform(context,clip.path)}.onSuccess {wave=it}
            else runCatching {
                // The cached poster appears at once; the full strip replaces it when decoded.
                MediaCache.thumbnail(context,clip.path)?.let {strip=listOf(it) to 0L}
                val frames=MediaCache.filmstrip(context,clip.path).ifEmpty {strip?.first.orEmpty()}
                val reader=MediaMetadataRetriever()
                val durationUs=try {
                    reader.setDataSource(clip.path)
                    (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L)*1000
                } catch(_:RuntimeException) {0L} finally {reader.release()}
                frames to durationUs
            }.onSuccess {strip=it}
        }
    }
    if(audio) Canvas(modifier) {
        val data=wave ?: return@Canvas
        if(data.duration<=0)return@Canvas
        val step=3.dp.toPx()
        val bars=(size.width/step).toInt().coerceIn(1,1500)
        fun peakIndex(bar:Int)=((clip.offset+clip.duration*bar/bars)*data.peaks.size/data.duration)
            .toInt().coerceIn(data.peaks.indices)
        for(i in 0 until bars) {
            var peak=0f
            for(index in peakIndex(i)..peakIndex(i+1)) peak=max(peak,data.peaks[index])
            // Square root keeps quiet speech visible without hiding the difference in loudness.
            val height=max(sqrt(peak)*size.height*.42f,.5.dp.toPx())
            val x=size.width*(i+.5f)/bars
            drawLine(Color(0xFF6ADDAD),Offset(x,center.y-height),Offset(x,center.y+height),size.width/bars*.6f)
        }
    } else Canvas(modifier.clipToBounds()) {
        val (frames,sourceUs)=strip ?: return@Canvas
        if(frames.isEmpty())return@Canvas
        val tileHeight=size.height.toInt().coerceAtLeast(1)
        val tileWidth=(tileHeight*frames[0].width/frames[0].height.toFloat()).toInt().coerceAtLeast(1)
        var left=0
        while(left<size.width) {
            val time=clip.offset+(clip.duration*((left+tileWidth/2f)/size.width).coerceIn(0f,1f)).toLong()
            val index=if(sourceUs>0)(time*frames.size/sourceUs).toInt().coerceIn(frames.indices) else 0
            drawImage(frames[index].asImageBitmap(),dstOffset=IntOffset(left,0),dstSize=IntSize(tileWidth,tileHeight))
            left+=tileWidth
        }
    }
}
