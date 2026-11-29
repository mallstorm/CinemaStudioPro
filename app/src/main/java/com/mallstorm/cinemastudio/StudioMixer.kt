package com.mallstorm.cinemastudio

import android.content.SharedPreferences
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioMixer
import androidx.media3.transformer.DefaultAudioMixer
import java.nio.ByteBuffer

/** Media3 requires PCM16 graph inputs. Reserve 12 dB there, restore it in the float mixer. */
internal const val MIX_HEADROOM=4f
@androidx.annotation.OptIn(UnstableApi::class)
internal class StudioMixerFactory(private val settings:SharedPreferences?=null):AudioMixer.Factory {
    override fun create():AudioMixer=StudioMixer(settings)
}
@androidx.annotation.OptIn(UnstableApi::class)
private class StudioMixer(settings:SharedPreferences?):AudioMixer {
    private val mixer=DefaultAudioMixer.Factory(false,false).create()
    private val master=MasterAudio(StudioSettings.projectKey(settings),settings?.getFloat("master_gain",1f) ?: 1f,
        settings?.getBoolean("master_limiter",true) ?: true)
    override fun configure(format:AudioProcessor.AudioFormat,bufferSizeMs:Int,startTimeUs:Long) {
        require(format.encoding==C.ENCODING_PCM_16BIT)
        val floating=AudioProcessor.AudioFormat(format.sampleRate,format.channelCount,C.ENCODING_PCM_FLOAT)
        mixer.configure(floating,bufferSizeMs,startTimeUs)
        master.configure(floating);master.flush()
    }
    override fun setEndTimeUs(endTimeUs:Long)=mixer.setEndTimeUs(endTimeUs)
    override fun supportsSourceAudioFormat(sourceFormat:AudioProcessor.AudioFormat)=mixer.supportsSourceAudioFormat(sourceFormat)
    override fun addSource(sourceFormat:AudioProcessor.AudioFormat,startTimeUs:Long):Int =
        mixer.addSource(sourceFormat,startTimeUs).also {mixer.setSourceVolume(it,MIX_HEADROOM)}
    override fun hasSource(sourceId:Int)=mixer.hasSource(sourceId)
    override fun setSourceVolume(sourceId:Int,volume:Float)=mixer.setSourceVolume(sourceId,volume*MIX_HEADROOM)
    override fun removeSource(sourceId:Int)=mixer.removeSource(sourceId)
    override fun queueInput(sourceId:Int,sourceBuffer:ByteBuffer)=mixer.queueInput(sourceId,sourceBuffer)
    override fun getOutput():ByteBuffer {
        val input=mixer.output
        if(!input.hasRemaining())return AudioProcessor.EMPTY_BUFFER
        master.queueInput(input)
        return master.output
    }
    override fun isEnded()=mixer.isEnded
    override fun reset(){mixer.reset();master.reset()}
}
