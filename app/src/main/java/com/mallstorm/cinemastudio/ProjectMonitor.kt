package com.mallstorm.cinemastudio

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.ExperimentalApi
import androidx.media3.effect.MultipleInputVideoGraph
import androidx.media3.transformer.Composition
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@androidx.annotation.OptIn(UnstableApi::class, ExperimentalApi::class)
@Composable
internal fun ProjectMonitor(
    project: Project,
    plan: CompositionPlan,
    cursorUs: Long,
    seek: MonitorSeek?,
    modifier: Modifier = Modifier,
    side: (@Composable ColumnScope.() -> Unit)? = null,
    onPosition: (Long) -> Unit,
) {
    if (plan.tracks.none { it.clips.isNotEmpty() }) {
        MonitorLayout(modifier, side, {}) { Box(it) { WorkspaceEmpty(uiText(R.string.ui_cf7bc13bfd6a)) } }
        return
    }

    val context = LocalContext.current
    val settings=remember(project.id){StudioSettings.prefs(context,project.id)}
    var version by remember {mutableIntStateOf(0)}
    DisposableEffect(settings) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,key->
            val prefixes=CLIP_PARAMETER_DEFAULTS.keys+listOf("gain","mute","solo","master","export","lut","proxy")
            if(prefixes.any {key?.startsWith(it+"_")==true}) version++
        }
        settings.registerOnSharedPreferenceChangeListener(listener)
        onDispose {settings.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    var prepared by remember(plan, project.id) { mutableStateOf<Result<Composition>?>(null) }
    LaunchedEffect(plan,project.id,version) {
        prepared = try {
            withContext(Dispatchers.IO) {
                val settings = StudioSettings.prefs(context, project.id)
                Result.success(MediaCompositionEngine.build(context, previewSources(plan,settings), projectPreviewFormat(settings, project.mode), settings))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    val composition = prepared?.getOrNull()
    if (composition == null) {
        val message = if (prepared == null) uiText(R.string.ui_32e954866209) else
            prepared?.exceptionOrNull()?.localizedMessage ?: uiText(R.string.ui_5c4d4d0c64e1)
        MonitorLayout(modifier, side, {}) { Box(it) { WorkspaceEmpty(message) } }
        return
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val callback by rememberUpdatedState(onPosition)
    var resumePlayback by remember(project.id){mutableStateOf(false)}
    val player = remember(context, composition) {
        CompositionPlayer.Builder(context).setAudioMixerFactory(StudioMixerFactory(settings)).setVideoGraphFactory(MultipleInputVideoGraph.Factory()).build()
    }
    var playing by remember(player) { mutableStateOf(false) }
    var failure by remember(player) { mutableStateOf<String?>(null) }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlayerError(error: PlaybackException) {
                failure = error.localizedMessage ?: uiText(R.string.ui_dcd8d028d74c)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        try {
            player.setComposition(composition, cursorUs.coerceIn(0L, plan.durationUs - 1) / 1000)
            player.prepare()
            if(resumePlayback)player.play()
        } catch (error: Exception) {
            failure = error.localizedMessage ?: uiText(R.string.ui_dcd8d028d74c)
        }
        onDispose {
            resumePlayback=player.isPlaying
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player, seek) {
        if (seek != null && failure == null) player.seekTo(seek.positionUs.coerceIn(0L, plan.durationUs - 1) / 1000)
    }
    LaunchedEffect(player, playing) {
        while (playing) {
            callback(player.currentPosition * 1000)
            delay(80)
        }
    }

    MonitorLayout(modifier, side, transport = {
        if (failure != null) WorkspaceText(failure.orEmpty(), color = CinemaPalette.Danger)
        WorkspaceAction(if (playing) uiText(R.string.ui_65530fd463ea) else uiText(R.string.ui_24da02f006ac),
            Modifier.then(if (side != null) Modifier.fillMaxWidth() else Modifier),
            icon = if (playing) "pause" else "play", enabled = failure == null) {
            if (player.playWhenReady) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }
    }) { area ->
        key(player) {
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; this.player = player } },
                modifier = area,
                onRelease = { it.player = null },
            )
        }
    }
}
