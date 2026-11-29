package com.mallstorm.cinemastudio

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.*

internal data class MasterReading(val peak:Float=0f,val rms:Float=0f,val limited:Boolean=false,val time:Long=0)
internal object MasterMeters {
    private val values=ConcurrentHashMap<String,MasterReading>()
    fun set(project:String,reading:MasterReading){values[project]=reading}
    fun read(project:String):MasterReading = values[project]?.takeIf {android.os.SystemClock.elapsedRealtime()-it.time<800} ?: MasterReading()
}
@androidx.annotation.OptIn(UnstableApi::class)
internal class MasterAudio(private val project:String,private val gain:Float,private val limiter:Boolean):BaseAudioProcessor() {
    private var envelope=1f
    override fun onConfigure(format:AudioProcessor.AudioFormat):AudioProcessor.AudioFormat {
        if(format.encoding!=C.ENCODING_PCM_16BIT && format.encoding!=C.ENCODING_PCM_FLOAT)
            throw AudioProcessor.UnhandledAudioFormatException(format)
        return AudioProcessor.AudioFormat(format.sampleRate,format.channelCount,C.ENCODING_PCM_16BIT)
    }
    override fun onFlush(metadata:AudioProcessor.StreamMetadata){envelope=1f}
    override fun queueInput(inputBuffer:ByteBuffer) {
        val frames=inputBuffer.remaining()/inputAudioFormat.bytesPerFrame
        val output=replaceOutputBuffer(frames*inputAudioFormat.channelCount*2)
        val samples=FloatArray(inputAudioFormat.channelCount)
        var peak=0f;var square=0.0;var limited=false
        repeat(frames) {
            var sourcePeak=0f
            for(channel in samples.indices) {
                samples[channel]=(if(inputAudioFormat.encoding==C.ENCODING_PCM_FLOAT)inputBuffer.float else inputBuffer.short/32768f)*gain
                sourcePeak=max(sourcePeak,abs(samples[channel]))
            }
            val target=if(limiter && sourcePeak>.98f) .98f/sourcePeak else 1f
            envelope=if(target<envelope)target else min(1f,envelope+1f/(inputAudioFormat.sampleRate*.08f))
            limited=limited || sourcePeak>.98f && limiter
            samples.forEach {sample->
                val value=(sample*(if(limiter)envelope else 1f)).coerceIn(-1f,1f)
                peak=max(peak,abs(value));square+=value*value
                output.putShort((value*32767).roundToInt().toShort())
            }
        }
        output.flip()
        MasterMeters.set(project,MasterReading(peak,sqrt(square/(frames*inputAudioFormat.channelCount).coerceAtLeast(1)).toFloat(),
            limited,android.os.SystemClock.elapsedRealtime()))
    }
}
