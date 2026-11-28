package com.mallstorm.cinemastudio

import kotlin.math.roundToInt

data class MixChannel(
 val pcm: ShortArray,
 val startFrame: Long = 0,
 val gain: Float = 1f,
 val pan: Float = 0f,
 val muted: Boolean = false,
 val solo: Boolean = false,
 val fadeInFrames: Long = 0,
 val fadeOutFrames: Long = 0
) {
 init {
 require(pcm.size % 2 == 0)
 require(startFrame >= 0 && gain.isFinite() && gain in 0f..4f)
 require(pan.isFinite() && pan in -1f..1f)
 require(fadeInFrames >= 0 && fadeOutFrames >= 0)
 }
 val frames: Long get() = pcm.size.toLong()/2
}

/** Interleaved stereo PCM16 at a common sample rate. Caller handles decoding/resampling. */
object AudioMixer {
 fun mix(channels: List<MixChannel>, firstFrame: Long, frameCount: Int): ShortArray {
 require(firstFrame >= 0 && frameCount in 0..480000)
 require(firstFrame <= Long.MAX_VALUE-frameCount)
 val active = channels.filter { !it.muted && (!channels.any { c -> c.solo && !c.muted } || it.solo) }
 val out = ShortArray(frameCount*2)
 for(i in 0 until frameCount) {
 val frame = firstFrame+i
 var left = 0.0
 var right = 0.0
 for(c in active) {
 val local = frame-c.startFrame
 if(local < 0 || local >= c.frames) continue
 val fadeIn = if(c.fadeInFrames==0L) 1.0 else (local.toDouble()/c.fadeInFrames).coerceIn(0.0,1.0)
 val fadeOut = if(c.fadeOutFrames==0L) 1.0 else ((c.frames-1-local).toDouble()/c.fadeOutFrames).coerceIn(0.0,1.0)
 val gain = c.gain*minOf(fadeIn,fadeOut)
 val index = (local*2).toInt()
 left += c.pcm[index]*gain*(1f-c.pan.coerceAtLeast(0f))
 right += c.pcm[index+1]*gain*(1f+c.pan.coerceAtMost(0f))
 }
 out[i*2]=left.coerceIn(-32768.0,32767.0).roundToInt().toShort()
 out[i*2+1]=right.coerceIn(-32768.0,32767.0).roundToInt().toShort()
 }
 return out
 }
}
