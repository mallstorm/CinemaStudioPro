package com.mallstorm.cinemastudio

data class LayerFrame(val clip:RenderClip,val sourceTimeUs:Long,val z:Int)
data class FramePlan(val timeUs:Long,val video:List<LayerFrame>,val audio:List<LayerFrame>)
class LayerScheduler(private val plan:CompositionPlan) {
 fun frameAt(timeUs:Long):FramePlan {
 require(timeUs>=0)
 val video=mutableListOf<LayerFrame>()
 val audio=mutableListOf<LayerFrame>()
 plan.tracks.forEachIndexed { z,track ->
 track.clips.filter { timeUs>=it.startUs && timeUs<it.endUs }.forEach { clip ->
 val frame=LayerFrame(clip,clip.sourceOffsetUs+(timeUs-clip.startUs),z)
 when(track.kind) {
 "video" -> {video.add(frame);audio.add(frame)}
 "graphic" -> video.add(frame)
 "audio" -> audio.add(frame)
 }
 }
 }
 return FramePlan(timeUs,video.toList(),audio.toList())
 }
 fun frameTimeUs(index:Long,fps:Int):Long {
 require(index>=0 && fps in 1..120)
 return Math.addExact(Math.multiplyExact(index/fps,1000000L),(index%fps)*1000000L/fps)
 }
}
