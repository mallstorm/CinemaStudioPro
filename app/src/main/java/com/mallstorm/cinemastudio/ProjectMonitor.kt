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
import androidx.media3.common.util.Size
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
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
        if (prepared != null) delay(350)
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
    val format = remember(composition) { projectPreviewFormat(settings, project.mode) }
    var resumePlayback by remember(project.id){mutableStateOf(false)}
    var attempt by remember(composition) { mutableIntStateOf(0) }
    val player = remember(context, composition, attempt) {
        CompositionPlayer.Builder(context).setAudioMixerFactory(StudioMixerFactory(settings)).setVideoGraphFactory(MultipleInputVideoGraph.Factory()).build()
    }
    var playing by remember(player) { mutableStateOf(false) }
    var failure by remember(player) { mutableStateOf<String?>(null) }
    var surface by remember(player) { mutableStateOf<Pair<Surface, Size>?>(null) }
    var ready by remember(player) { mutableStateOf(false) }
    fun report(message: String?) {
        // A GPU stall while the pipeline starts is transient: rebuild once before showing an error.
        if (attempt == 0) attempt = 1 else failure = message ?: uiText(R.string.ui_dcd8d028d74c)
    }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onEvents(source: Player, events: Player.Events) {
                playing = source.playWhenReady && (source.playbackState == Player.STATE_READY ||
                    source.playbackState == Player.STATE_BUFFERING)
            }
            override fun onPlayerError(error: PlaybackException) { report(error.localizedMessage) }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        onDispose {
            resumePlayback=player.isPlaying
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }
    // The composition is prepared only once the output surface exists, so the video graph
    // never has to swap its output while the first frames are in flight.
    LaunchedEffect(player, surface) {
        val output = surface ?: return@LaunchedEffect
        try {
            player.setVideoSurface(output.first, output.second)
            if (!ready) {
                player.setComposition(composition, cursorUs.coerceIn(0L, plan.durationUs - 1) / 1000)
                player.prepare()
                ready = true
                if(resumePlayback)player.play()
            }
        } catch (error: Exception) {
            report(error.localizedMessage)
        }
    }
    LaunchedEffect(player, seek) {
        if (seek != null && failure == null && ready) player.seekTo(seek.positionUs.coerceIn(0L, plan.durationUs - 1) / 1000)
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
            icon = if (playing) "pause" else "play", enabled = failure == null && ready) {
            if (player.playWhenReady) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }
    }) { area ->
        BoxWithConstraints(area.background(Color.Black), contentAlignment = Alignment.Center) {
            val frame = cameraFrame(maxWidth.value, maxHeight.value, format.size.width.toFloat() / format.size.height)
            key(player) {
                AndroidView(
                    factory = { viewContext ->
                        SurfaceView(viewContext).apply {
                            // A fixed buffer size keeps layout changes from reconfiguring the GPU output.
                            holder.setFixedSize(format.size.width, format.size.height)
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                                override fun surfaceChanged(holder: SurfaceHolder, pixelFormat: Int, width: Int, height: Int) {
                                    if (width > 0 && height > 0) surface = holder.surface to Size(width, height)
                                }
                                override fun surfaceDestroyed(holder: SurfaceHolder) {
                                    surface = null
                                    runCatching { player.clearVideoSurface() }
                                }
                            })
                        }
                    },
                    modifier = Modifier.size(frame.width.dp, frame.height.dp),
                )
            }
        }
    }
}
