package com.mallstorm.cinemastudio

data class RenderClip(val id:String,val path:String,val track:String,val startUs:Long,val durationUs:Long,val sourceOffsetUs:Long) {
 init { require(startUs>=0 && durationUs>0 && sourceOffsetUs>=0); require(startUs<=Long.MAX_VALUE-durationUs); require(sourceOffsetUs<=Long.MAX_VALUE-durationUs) }
 val endUs get()=startUs+durationUs
}
data class RenderTrack(val id:String,val kind:String,val clips:List<RenderClip>)
data class CompositionPlan(val tracks:List<RenderTrack>) {
 val durationUs:Long get()=tracks.flatMap{it.clips}.maxOfOrNull{it.endUs}?:0L
 fun activeAt(timeUs:Long):List<RenderClip> = tracks.flatMap{it.clips}.filter{timeUs>=it.startUs && timeUs<it.endUs}
 fun sequentialVideo():List<RenderClip> {
  require(tracks.filter{it.kind!="video"}.all{it.clips.isEmpty()}){"Многослойный звук и графика пока не поддерживаются экспортом"}
  val clips=tracks.filter{it.kind=="video"}.flatMap{it.clips}.sortedBy{it.startUs}
  require(clips.isNotEmpty()){"Нет видео"}
  var end=0L
  clips.forEach{require(it.startUs==end){"Перекрытия и пустые интервалы пока не поддерживаются"};end=it.endUs}
  return clips
 }
 companion object {
  fun from(store:ProjectStore,project:String):CompositionPlan {
   val clips=store.timeline(project)
   return CompositionPlan(store.tracks(project).map{t->RenderTrack(t.id,t.kind,clips.filter{it.track==t.id}.map{RenderClip(it.id,it.path,it.track,it.start,it.duration,it.offset)})})
  }
 }
}
