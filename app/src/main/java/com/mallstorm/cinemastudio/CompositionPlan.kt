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
) {
    init {
        require(startUs >= 0 && durationUs > 0 && sourceOffsetUs >= 0)
        require(startUs <= Long.MAX_VALUE - durationUs && sourceOffsetUs <= Long.MAX_VALUE - durationUs)
        require(fadeInUs in 0..durationUs && fadeOutUs in 0..durationUs)
    }

    val endUs get() = startUs + durationUs
    fun contains(timeUs: Long) = timeUs in startUs until endUs

    fun opacityAtOffset(offsetUs: Long): Float {
        if (offsetUs !in 0 until durationUs) return 0f
        val entrance = if (fadeInUs == 0L) 1f else (offsetUs.toDouble() / fadeInUs).coerceAtMost(1.0).toFloat()
        val exit = if (fadeOutUs == 0L) 1f else ((durationUs - offsetUs).toDouble() / fadeOutUs).coerceAtMost(1.0).toFloat()
        return min(entrance, exit)
    }
}

data class RenderTrack(
    val id: String, val kind: String, val clips: List<RenderClip>,
    val placement: FramePlacement = FramePlacement.FULL,
)

data class CompositionPlan(val tracks: List<RenderTrack>) {
    val durationUs: Long get() = tracks.maxOfOrNull { track -> track.clips.maxOfOrNull { it.endUs } ?: 0L } ?: 0L

    fun activeAt(timeUs: Long) = tracks.flatMap { track -> track.clips.filter { it.contains(timeUs) } }

    companion object {
        fun from(store: ProjectStore, project: String) = from(store.tracks(project), store.timeline(project))

        internal fun from(tracks: List<ProjectStore.Track>, clips: List<ProjectStore.TimelineClip>): CompositionPlan {
            val byTrack = clips.groupBy { it.track }
            return CompositionPlan(tracks.map { track ->
                RenderTrack(track.id, track.kind, byTrack[track.id].orEmpty().sortedBy { it.start }.map {
                    RenderClip(it.id, it.path, it.track, it.start, it.duration, it.offset, it.fadeInUs, it.fadeOutUs)
                }, track.placement)
            })
        }
    }
}
