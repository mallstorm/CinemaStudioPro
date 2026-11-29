package com.mallstorm.cinemastudio

import kotlin.math.min

enum class FramePlacement(val key: String, val scale: Float, val x: Float, val y: Float) {
    FULL("full", 1f, 0f, 0f),
    TOP_LEFT("top_left", .36f, -.59f, .57f),
    TOP_RIGHT("top_right", .36f, .59f, .57f),
    BOTTOM_RIGHT("bottom_right", .36f, .59f, -.57f);

    companion object {
        fun from(key: String) = entries.firstOrNull { it.key == key } ?: FULL
    }
}

data class RenderClip(
    val id: String,
    val path: String,
    val track: String,
    val startUs: Long,
    val durationUs: Long,
    val sourceOffsetUs: Long,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
    val embeddedAudio: Boolean = true,
    val envelopeOffsetUs: Long = 0,
    val envelopeDurationUs: Long = durationUs,
    val scale:Float=1f,val x:Float=0f,val y:Float=0f,val rotation:Float=0f,val opacity:Float=1f,val gain:Float=1f,
) {
    init {
        require(startUs >= 0 && durationUs > 0 && sourceOffsetUs >= 0)
        require(startUs <= Long.MAX_VALUE - durationUs && sourceOffsetUs <= Long.MAX_VALUE - durationUs)
        require(envelopeOffsetUs >= 0 && durationUs <= envelopeDurationUs - envelopeOffsetUs)
        require(fadeInUs in 0..envelopeDurationUs && fadeOutUs in 0..envelopeDurationUs)
    }

    val endUs get() = startUs + durationUs
    fun contains(timeUs: Long) = timeUs in startUs until endUs

    fun opacityAtOffset(offsetUs: Long): Float {
        if (offsetUs !in 0 until durationUs) return 0f
        val envelopeTime = envelopeOffsetUs + offsetUs
        val entrance = if (fadeInUs == 0L) 1f else (envelopeTime.toDouble() / fadeInUs).coerceAtMost(1.0).toFloat()
        val exit = if (fadeOutUs == 0L) 1f else ((envelopeDurationUs - envelopeTime).toDouble() / fadeOutUs).coerceAtMost(1.0).toFloat()
        return min(entrance, exit)
    }
}

data class RenderTrack(
    val id: String, val kind: String, val clips: List<RenderClip>,
    val placement: FramePlacement = FramePlacement.FULL,
    val visible:Boolean=true,
)

data class CompositionPlan(val tracks: List<RenderTrack>, private val windowDurationUs: Long? = null) {
    val durationUs: Long = windowDurationUs ?: (tracks.maxOfOrNull {
        track -> track.clips.maxOfOrNull { it.endUs } ?: 0L
    } ?: 0L)

    fun window(startUs: Long, endUs: Long): CompositionPlan {
        require(startUs >= 0 && startUs < endUs && endUs <= durationUs) { "Диапазон за пределами проекта" }
        val windowTracks = tracks.map { track ->
            track.copy(clips = track.clips.mapNotNull { clip ->
                val start = maxOf(startUs, clip.startUs)
                val end = minOf(endUs, clip.endUs)
                if (end <= start) null else {
                    val skipped = start - clip.startUs
                    clip.copy(startUs = start - startUs, durationUs = end - start,
                        sourceOffsetUs = clip.sourceOffsetUs + skipped,
                        envelopeOffsetUs = clip.envelopeOffsetUs + skipped)
                }
            })
        }
        return CompositionPlan(windowTracks, endUs - startUs)
    }

    fun activeAt(timeUs: Long) = tracks.flatMap { track -> track.clips.filter { it.contains(timeUs) } }

    companion object {
        fun from(store: ProjectStore, project: String) = from(store.tracks(project), store.timeline(project))

        internal fun from(tracks: List<ProjectStore.Track>, clips: List<ProjectStore.TimelineClip>): CompositionPlan {
            val byTrack = clips.groupBy { it.track }
            return CompositionPlan(tracks.map { track ->
                RenderTrack(track.id, track.kind, byTrack[track.id].orEmpty().sortedBy { it.start }.map {
                    RenderClip(it.id, it.path, it.track, it.start, it.duration, it.offset, it.fadeInUs, it.fadeOutUs, it.embeddedAudio)
                }, track.placement,!track.hidden)
            })
        }
    }
}
