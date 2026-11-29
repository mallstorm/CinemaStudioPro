package com.mallstorm.cinemastudio

import android.content.res.AssetManager
import org.json.JSONObject

internal const val CONTROL_PROJECT_ID = "studio-control-project-v1"
internal const val CONTROL_ASSET_DIR = "control-project"

internal data class ControlClip(
    val file: String,
    val startUs: Long,
    val durationUs: Long,
    val fadeInUs: Long,
    val fadeOutUs: Long,
)

internal data class ControlTrack(
    val name: String,
    val kind: String,
    val placement: FramePlacement,
    val clips: List<ControlClip>,
)

internal data class ControlProject(val name: String, val tracks: List<ControlTrack>) {
    companion object {
        fun load(assets: AssetManager): ControlProject {
            val document = assets.open("$CONTROL_ASSET_DIR/project.json").bufferedReader().use {
                JSONObject(it.readText())
            }
            val tracks = document.getJSONArray("tracks")
            return ControlProject(document.getString("name"), List(tracks.length()) { index ->
                val track = tracks.getJSONObject(index)
                val clips = track.getJSONArray("clips")
                ControlTrack(track.getString("name"), track.getString("kind"),
                    FramePlacement.from(track.optString("placement")), List(clips.length()) { clipIndex ->
                        val clip = clips.getJSONObject(clipIndex)
                        ControlClip(
                            clip.getString("file"), clip.getLong("start") * 1000, clip.getLong("duration") * 1000,
                            clip.optLong("fadeIn") * 1000, clip.optLong("fadeOut") * 1000,
                        )
                    })
            })
        }
    }
}
