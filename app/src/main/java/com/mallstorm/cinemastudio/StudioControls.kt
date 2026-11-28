package com.mallstorm.cinemastudio

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal object StudioSettings {
    fun prefs(context: Context, project: String): SharedPreferences =
        context.getSharedPreferences("studio_fx_$project", Context.MODE_PRIVATE)
}

private data class MixerChannel(val gain: Float, val mute: Boolean, val solo: Boolean)

@Composable
internal fun SoundScreen(store: ProjectStore, project: Project) {
    val context = LocalContext.current
    val prefs = remember(project.id) { StudioSettings.prefs(context, project.id) }
    val tracks = remember(project.id) { store.tracks(project.id).filter { it.kind == "audio" || it.kind == "video" } }
    val activeTracks = remember(project.id) { store.timeline(project.id).map { it.track }.toSet() }
    var showAll by rememberSaveable { mutableStateOf(true) }
    var selectedId by rememberSaveable { mutableStateOf(tracks.firstOrNull { it.kind == "audio" }?.id ?: tracks.firstOrNull()?.id) }
    val visibleTracks = tracks.filter { showAll || it.id in activeTracks }
    val selected = visibleTracks.firstOrNull { it.id == selectedId } ?: visibleTracks.firstOrNull()
    var version by remember { mutableIntStateOf(0) }
    val channels = remember(version) {
        tracks.associate { track ->
            track.id to MixerChannel(
                prefs.getFloat("gain_${track.id}", 1f).coerceIn(0f, 2f),
                prefs.getBoolean("mute_${track.id}", false),
                prefs.getBoolean("solo_${track.id}", false),
            )
        }
    }
    val hasSolo = channels.any { (id, channel) -> id in activeTracks && channel.solo && !channel.mute }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspaceRail(Modifier.width(86.dp)) {
            WorkspaceAction("Все", Modifier.fillMaxWidth(), icon = "audio", active = showAll) { showAll = true }
            WorkspaceAction("С клипами", Modifier.fillMaxWidth(), icon = "film", active = !showAll) { showAll = false }
        }
        WorkspacePanel(Modifier.weight(1f).fillMaxHeight()) {
            WorkspaceHeading("Микшер", "${visibleTracks.size} дорожек")
            WorkspaceDivider()
            if (visibleTracks.isEmpty()) {
                WorkspaceEmpty("На дорожках пока нет клипов")
            } else {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    visibleTracks.forEach { track ->
                        val (gain, mute, solo) = channels.getValue(track.id)
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WorkspaceAction(track.name, Modifier.weight(1.35f),
                                icon = if (track.kind == "audio") "audio" else "film",
                                active = track.id == selected?.id) { selectedId = track.id }
                            WorkspaceProgress(gain / 2, Modifier.weight(.6f))
                            WorkspaceValue("${(gain * 100).roundToInt()}%", Modifier.width(36.dp))
                            WorkspaceAction("M", Modifier.width(32.dp), active = mute) {
                                prefs.edit().putBoolean("mute_${track.id}", !mute).apply()
                                version++
                            }
                            WorkspaceAction("S", Modifier.width(32.dp), active = solo) {
                                prefs.edit().putBoolean("solo_${track.id}", !solo).apply()
                                version++
                            }
                        }
                    }
                }
            }
        }
        WorkspacePanel(Modifier.weight(.55f).fillMaxHeight().verticalScroll(rememberScrollState())) {
            WorkspaceHeading("Параметры канала")
            if (selected != null) {
                key(selected.id) {
                    val (gain, muted, solo) = channels.getValue(selected.id)
                    WorkspaceText(selected.name, color = CinemaPalette.Text)
                    WorkspaceText(when {
                        selected.id !in activeTracks -> "Дорожка пуста"
                        muted -> "Звук выключен"
                        hasSolo && !solo -> "Приглушено режимом Solo"
                        else -> "Звук включён"
                    })
                    WorkspaceDivider()
                    WorkspaceSlider("Усиление", "${(gain * 100).roundToInt()}%", gain, 0f..2f, {
                        prefs.edit().putFloat("gain_${selected.id}", it).apply()
                        version++
                    })
                    WorkspaceAction("Сбросить усиление", Modifier.fillMaxWidth(), enabled = gain != 1f) {
                        prefs.edit().remove("gain_${selected.id}").apply()
                        version++
                    }
                }
            }
            WorkspaceDivider()
            WorkspaceText("M — выключить звук. S — оставить выбранные Solo-каналы.")
            WorkspaceText("Микс применяется к выходному MP4.")
        }
    }
}

@Composable
internal fun LaboratoryScreen(store: ProjectStore, project: Project) {
    val context = LocalContext.current
    val prefs = remember(project.id) { StudioSettings.prefs(context, project.id) }
    val clips = remember(project.id) {
        val videoTracks = store.tracks(project.id).filter { it.kind == "video" }.associateBy { it.id }
        store.timeline(project.id).mapNotNull { clip -> videoTracks[clip.track]?.let { clip to it.name } }
    }
    var selectedId by rememberSaveable { mutableStateOf(clips.firstOrNull()?.first?.id) }
    val current = clips.firstOrNull { it.first.id == selectedId } ?: clips.firstOrNull()

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        WorkspacePanel(Modifier.width(125.dp).fillMaxHeight(), PaddingValues(6.dp)) {
            WorkspaceHeading("Видеоклипы")
            WorkspaceDivider()
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                if (clips.isEmpty()) WorkspaceText("Добавьте видео в монтаже")
                clips.forEach { (clip, track) ->
                    WorkspaceAction(track, Modifier.fillMaxWidth(), icon = "film",
                        active = clip.id == current?.first?.id) { selectedId = clip.id }
                    WorkspaceValue(cinemaTimeUs(clip.start))
                }
            }
        }
        if (current == null) {
            Box(Modifier.weight(1f).fillMaxHeight()) { WorkspaceEmpty("На шкале нет видеоклипов") }
        } else key(current.first.id) {
            val (clip, trackName) = current
            var brightness by remember { mutableFloatStateOf(prefs.getFloat("brightness_${clip.id}", 0f)) }
            var contrast by remember { mutableFloatStateOf(prefs.getFloat("contrast_${clip.id}", 0f)) }
            var saturation by remember { mutableFloatStateOf(prefs.getFloat("saturation_${clip.id}", 0f)) }
            var compare by rememberSaveable { mutableStateOf(false) }
            val effects = remember(brightness, contrast, saturation, compare) {
                if (compare) emptyList() else colorEffects(brightness, contrast, saturation)
            }
            WorkspacePanel(Modifier.weight(1f).fillMaxHeight(), PaddingValues(6.dp)) {
                WorkspaceHeading(trackName, if (compare) "Исходник" else "Коррекция")
                ClipMonitor(MonitorSource(clip.path, clip.offset, clip.duration),
                    Modifier.weight(1f).fillMaxWidth(), effects = effects)
            }
            WorkspacePanel(Modifier.weight(.65f).fillMaxHeight().verticalScroll(rememberScrollState())) {
                WorkspaceHeading("Цветокоррекция")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WorkspaceAction("До", Modifier.weight(1f), active = compare) { compare = true }
                    WorkspaceAction("После", Modifier.weight(1f), active = !compare) { compare = false }
                }
                WorkspaceSlider("Яркость", "${(brightness * 100).roundToInt()}", brightness, -1f..1f, {
                    brightness = it
                    prefs.edit().putFloat("brightness_${clip.id}", it).apply()
                })
                WorkspaceSlider("Контраст", "${(contrast * 100).roundToInt()}", contrast, -1f..1f, {
                    contrast = it
                    prefs.edit().putFloat("contrast_${clip.id}", it).apply()
                })
                WorkspaceSlider("Насыщенность", "${(saturation * 100).roundToInt()}", saturation, -1f..1f, {
                    saturation = it
                    prefs.edit().putFloat("saturation_${clip.id}", it).apply()
                })
                WorkspaceAction("Сбросить", Modifier.fillMaxWidth(),
                    enabled = brightness != 0f || contrast != 0f || saturation != 0f) {
                    brightness = 0f
                    contrast = 0f
                    saturation = 0f
                    prefs.edit().remove("brightness_${clip.id}").remove("contrast_${clip.id}")
                        .remove("saturation_${clip.id}").apply()
                }
            }
        }
    }
}
