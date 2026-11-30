package com.mallstorm.cinemastudio

import androidx.compose.ui.graphics.Color
import androidx.media3.common.VideoSize
import android.view.SurfaceView
import android.view.SurfaceHolder
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.util.EventLogger
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import java.io.File

internal data class MonitorSource(val path: String, val offsetUs: Long = 0, val durationUs: Long? = null)
internal data class MonitorSeek(val positionUs: Long)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun ClipMonitor(
    source: MonitorSource?,
    modifier: Modifier = Modifier,
    effects: List<Effect> = emptyList(),
    seek: MonitorSeek? = null,
    audioOnly: Boolean = false,
    imageOnly: Boolean = false,
    side: (@Composable ColumnScope.() -> Unit)? = null,
    graded: Boolean = false,
    onPosition: ((Long) -> Unit)? = null,
    bar: (@Composable RowScope.() -> Unit)? = null,
) {
    if (source == null) {
        MonitorLayout(modifier, side, {}) {
            Box(it.background(CinemaPalette.Background), contentAlignment = Alignment.Center) {
                WorkspaceText(uiText(R.string.ui_e047276130f0))
            }
        }
        return
    }

    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val reportPosition by rememberUpdatedState(onPosition)
    // Media3 does not re-render a paused frame with new effects, so a changed grade gets a fresh
    // player that resumes at the same place. The delay keeps a slider drag from rebuilding it on
    // every step.
    var applied by remember(source) { mutableStateOf(effects) }
    LaunchedEffect(source, effects) {
        if (audioOnly || applied === effects) return@LaunchedEffect
        delay(150)
        applied = effects
    }
    val resume = remember(source) { PlaybackResume() }
    val player = remember(context, source, applied) { ExoPlayer.Builder(context).build() }
    var playing by remember(player) { mutableStateOf(false) }
    var rendered by remember(player) { mutableStateOf(false) }
    var error by remember(player) { mutableStateOf<String?>(null) }
    // One surface serves every rebuilt player of this clip.
    var output by remember(source) { mutableStateOf<SurfaceHolder?>(null) }
    var aspect by remember(source) { mutableFloatStateOf(16f / 9f) }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onRenderedFirstFrame() { rendered = true }
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
            override fun onPlayerError(failure: PlaybackException) {
                error = failure.localizedMessage ?: uiText(R.string.ui_f53ab5548622)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) player.pause()
        }
        lifecycle.addObserver(observer)
        player.addListener(listener)
        if (graded) player.addAnalyticsListener(EventLogger("ClipPreview"))
        val media = MediaItem.Builder().setUri(Uri.fromFile(File(source.path)))
        if (imageOnly) {
            media.setImageDurationMs(((source.durationUs ?: 5_000_000L) / 1000).coerceAtLeast(1L))
        } else if (source.durationUs != null) {
            val startMs = source.offsetUs / 1000
            val endMs = ((source.offsetUs + source.durationUs) / 1000).coerceAtLeast(startMs + 1)
            media.setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(startMs).setEndPositionMs(endMs).build())
        }
        // The effects pipeline has to exist before prepare, even while the list is still empty.
        if (!audioOnly && (graded || applied.isNotEmpty())) player.setVideoEffects(applied)
        player.setMediaItem(media.build(), resume.positionMs)
        player.playWhenReady = resume.playing
        if (!graded) player.prepare()
        onDispose {
            resume.positionMs = player.currentPosition
            resume.playing = player.playWhenReady && player.playbackState != Player.STATE_ENDED
            lifecycle.removeObserver(observer)
            player.removeListener(listener)
            player.release()
        }
    }

    // With effects the first frame is lost if it is produced before the output surface exists.
    LaunchedEffect(player, output) {
        val holder = output
        if (graded && holder != null) {
            player.setVideoSurfaceHolder(holder)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
        }
    }
    LaunchedEffect(player, seek) {
        if (seek != null && resume.handledSeek !== seek) {
            resume.handledSeek = seek
            player.seekTo(seek.positionUs / 1000)
        }
    }
    LaunchedEffect(player, playing) {
        while (playing) {
            reportPosition?.invoke(player.currentPosition * 1000)
            delay(80)
        }
    }

    MonitorLayout(modifier, side, bar = bar, transport = {
        if (error != null) WorkspaceText(error.orEmpty(), color = CinemaPalette.Danger)
        WorkspaceAction(if (playing) uiText(R.string.ui_65530fd463ea) else uiText(R.string.ui_bdd37eb21746),
            Modifier.then(if (side != null || bar != null) Modifier.fillMaxWidth() else Modifier),
            icon = if (playing) "pause" else "play", enabled = error == null) {
            if (playing) player.pause() else {
                if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
                player.play()
            }
        }
    }) { area ->
        if (audioOnly) {
            Box(area.background(CinemaPalette.Background), contentAlignment = Alignment.Center) {
                CinemaIcon("audio", Modifier.size(36.dp), CinemaPalette.Accent)
            }
        } else if (graded) {
            BoxWithConstraints(area.background(Color.Black), contentAlignment = Alignment.Center) {
                val frame = cameraFrame(maxWidth.value, maxHeight.value, aspect)
                AndroidView(
                    factory = { viewContext ->
                        SurfaceView(viewContext).also { view ->
                            view.holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                    if (width > 0 && height > 0) output = holder
                                }
                                override fun surfaceDestroyed(holder: SurfaceHolder) { output = null }
                            })
                        }
                    },
                    modifier = Modifier.size(frame.width.dp, frame.height.dp),
                )
                // The old picture stays on screen while the new grade starts, so say that it is coming.
                if ((applied !== effects || !rendered) && error == null) HudPill(Modifier.align(Alignment.TopStart).padding(7.dp)) {
                    androidx.compose.material3.CircularProgressIndicator(Modifier.size(12.dp), CinemaPalette.Accent, 2.dp)
                    HudText(uiText(R.string.look_applying))
                }
            }
        } else key(player) {
            AndroidView(
                factory = { PlayerView(it).apply {
                    useController = false
                    this.player = player
                } },
                modifier = area,
                onRelease = { it.player = null },
            )
        }
    }
}

private class PlaybackResume {
    var positionMs = 0L
    var playing = false
    var handledSeek: MonitorSeek? = null
}
