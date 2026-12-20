package com.picxora.app.ui.components

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.picxora.app.R
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.media.MediaCacheManager
import kotlinx.coroutines.delay
import java.lang.ref.WeakReference

private object PicxoraVideoFocusCoordinator {
    @Volatile
    private var activePlayerRef: WeakReference<ExoPlayer>? = null

    @Synchronized
    fun claimFocus(player: ExoPlayer) {
        val prev = activePlayerRef?.get()
        if (prev != null && prev !== player) {
            runCatching {
                prev.playWhenReady = false
                prev.pause()
                prev.volume = 0f
            }
        }
        activePlayerRef = WeakReference(player)
    }

    @Synchronized
    fun releaseFocus(player: ExoPlayer) {
        if (activePlayerRef?.get() === player) {
            activePlayerRef = null
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun PicxoraVideoPlayer(
    videoSource: String,
    posterSource: String = "",
    isPlaying: Boolean = true,
    muted: Boolean = false,
    cropFill: Boolean = true,
    repeat: Boolean = true,
    onProgress: (positionMs: Long, durationMs: Long, isPlayingNow: Boolean) -> Unit = { _, _, _ -> },
    onCompleted: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var firstFrameRendered by remember(videoSource) { mutableStateOf(false) }
    var isBuffering by remember(videoSource) { mutableStateOf(true) }
    var completedFired by remember(videoSource) { mutableStateOf(false) }
    var isLifecycleResumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val currentOnProgress by rememberUpdatedState(onProgress)
    val currentOnCompleted by rememberUpdatedState(onCompleted)

    val exoPlayer = remember(videoSource) {
        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(MediaCacheManager.buildCachedMediaSourceFactory(context))
            .setLoadControl(MediaCacheManager.createLowLatencyLoadControl())
            .setAudioAttributes(audioAttrs, true)
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(videoSource))
                repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                prepare()
            }
    }

    LaunchedEffect(exoPlayer, repeat) {
        exoPlayer.repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    DisposableEffect(lifecycleOwner, exoPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE,
                Lifecycle.Event.ON_STOP -> {
                    isLifecycleResumed = false
                    exoPlayer.playWhenReady = false
                    exoPlayer.pause()
                    exoPlayer.volume = 0f
                }
                Lifecycle.Event.ON_RESUME -> {
                    isLifecycleResumed = true
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, muted, isLifecycleResumed) {
        val activePlay = isPlaying && isLifecycleResumed
        if (activePlay) {
            PicxoraVideoFocusCoordinator.claimFocus(exoPlayer)
        } else {
            PicxoraVideoFocusCoordinator.releaseFocus(exoPlayer)
        }
        exoPlayer.playWhenReady = activePlay
        if (!activePlay) {
            exoPlayer.pause()
        }
        exoPlayer.volume = if (muted || !activePlay) 0f else 1f
    }

    LaunchedEffect(exoPlayer, videoSource) {
        while (true) {
            val dur = exoPlayer.duration
            val pos = exoPlayer.currentPosition
            if (dur > 0L) {
                currentOnProgress(pos, dur, exoPlayer.isPlaying)
            } else {
                currentOnProgress(0L, 0L, false)
            }
            delay(40L)
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrameRendered = true
                isBuffering = false
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY) {
                    isBuffering = false
                }
                if (playbackState == Player.STATE_ENDED && !repeat && !completedFired) {
                    completedFired = true
                    val dur = exoPlayer.duration.coerceAtLeast(1L)
                    currentOnProgress(dur, dur, false)
                    currentOnCompleted()
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            PicxoraVideoFocusCoordinator.releaseFocus(exoPlayer)
            exoPlayer.removeListener(listener)
            exoPlayer.stop()
            exoPlayer.release()
        }
    }

    Box(modifier = modifier.clipToBounds()) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.view_texture_player, null, false) as PlayerView).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    useController = false
                    resizeMode = if (cropFill) {
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    } else {
                        AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                    player = exoPlayer
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
                val desiredResize = if (cropFill) {
                    AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                } else {
                    AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                if (view.resizeMode != desiredResize) {
                    view.resizeMode = desiredResize
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .clipToBounds()
        )

        if (!firstFrameRendered && posterSource.isNotBlank()) {
            AsyncImage(
                model = ImageCompressor.toCoilModel(posterSource),
                contentDescription = null,
                contentScale = if (cropFill) ContentScale.Crop else ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isBuffering && !firstFrameRendered) {
            CircularProgressIndicator(
                color = Color.White.copy(alpha = 0.85f),
                strokeWidth = 2.dp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(28.dp)
            )
        }
    }
}
