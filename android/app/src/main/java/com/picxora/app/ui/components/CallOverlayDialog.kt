package com.picxora.app.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import com.picxora.app.data.model.CallSessionDto
import com.picxora.app.media.WebRtcCallManager
import kotlinx.coroutines.delay
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

@Composable
fun CallOverlayDialog(
    call: CallSessionDto,
    currentUserId: String,
    resolveUrl: (String) -> String,
    onAccept: (CallSessionDto) -> Unit,
    onDecline: (CallSessionDto) -> Unit,
    onEnd: (CallSessionDto) -> Unit
) {
    val context = LocalContext.current
    val isCaller = call.callerId == currentUserId
    val isIncoming = !isCaller && call.status == "ringing"
    val isVideoCall = call.callType == "video"
    val partnerName = if (isCaller) call.calleeName else call.callerName
    val partnerAvatar = if (isCaller) call.calleeAvatar else call.callerAvatar

    var isMuted by remember(call.id) { mutableStateOf(false) }
    var isSpeaker by remember(call.id) { mutableStateOf(isVideoCall) }
    var isCameraOff by remember(call.id) { mutableStateOf(false) }
    var useFrontCamera by remember(call.id) { mutableStateOf(true) }
    var elapsedSeconds by remember(call.id, call.status) { mutableIntStateOf(0) }

    BackHandler(enabled = true) {
        onEnd(call)
    }

    val acceptPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micOk = grants[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (micOk) {
            onAccept(call)
        }
    }

    val shouldRunWebRtc = isCaller || call.status == "connected"
    val webRtcManager = remember(call.id, shouldRunWebRtc) {
        if (shouldRunWebRtc) {
            WebRtcCallManager(
                context = context,
                callId = call.id,
                myUid = currentUserId,
                isCaller = isCaller,
                isVideoCall = isVideoCall,
                onRemoteEnded = { onEnd(call) }
            )
        } else {
            null
        }
    }

    DisposableEffect(webRtcManager) {
        webRtcManager?.start()
        onDispose {
            webRtcManager?.release()
        }
    }

    val localTrack by (webRtcManager?.localVideoTrack?.collectAsState() ?: remember { mutableStateOf(null) })
    val remoteTrack by (webRtcManager?.remoteVideoTrack?.collectAsState() ?: remember { mutableStateOf(null) })
    val iceState by (webRtcManager?.iceState?.collectAsState() ?: remember { mutableStateOf("CONNECTING") })

    val isMediaConnected = iceState == "CONNECTED" || iceState == "COMPLETED"

    LaunchedEffect(webRtcManager, isMuted) {
        webRtcManager?.setMicMuted(isMuted)
    }

    LaunchedEffect(webRtcManager, isCameraOff) {
        webRtcManager?.setCameraEnabled(!isCameraOff)
    }

    LaunchedEffect(call.id, call.status, call.answeredAtMillis) {
        if (call.status == "connected") {
            val base = if (call.answeredAtMillis > 0L) call.answeredAtMillis else System.currentTimeMillis()
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - base) / 1000L).toInt().coerceAtLeast(0)
                delay(1000L)
            }
        }
    }

    // Audio focus & speaker/earpiece routing (API 31+ setCommunicationDevice + legacy fallback)
    DisposableEffect(call.id, isMuted, isSpeaker) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager?.isMicrophoneMute = isMuted
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (isSpeaker) AudioDeviceInfo.TYPE_BUILTIN_SPEAKER else AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                val targetDev = audioManager?.availableCommunicationDevices?.firstOrNull { it.type == targetType }
                if (targetDev != null) {
                    audioManager.setCommunicationDevice(targetDev)
                }
            }
            @Suppress("DEPRECATION")
            audioManager?.isSpeakerphoneOn = isSpeaker
        }
        onDispose {}
    }

    DisposableEffect(call.id) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        var focusReq: AudioFocusRequest? = null
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusReq = req
                audioManager?.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager?.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
        onDispose {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    audioManager?.clearCommunicationDevice()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    focusReq?.let { audioManager?.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    audioManager?.abandonAudioFocus(null)
                }
                audioManager?.isMicrophoneMute = false
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = false
                audioManager?.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    // Incoming ringtone or outgoing ringback while status == "ringing"
    LaunchedEffect(call.id, call.status, isIncoming) {
        if (call.status != "ringing") return@LaunchedEffect
        if (isIncoming) {
            var ringtone: Ringtone? = null
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ringtone = RingtoneManager.getRingtone(context, uri)
                ringtone?.play()
            }
            try {
                while (true) {
                    delay(1000L)
                }
            } finally {
                runCatching { ringtone?.stop() }
            }
        } else {
            val toneGen = runCatching { ToneGenerator(AudioManager.STREAM_VOICE_CALL, 45) }.getOrNull()
            try {
                while (true) {
                    runCatching { toneGen?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1000) }
                    delay(2800L)
                }
            } finally {
                runCatching {
                    toneGen?.stopTone()
                    toneGen?.release()
                }
            }
        }
    }

    val activeRemoteVideo = isVideoCall && remoteTrack != null && webRtcManager != null && isMediaConnected

    // Rendered inside MainActivity's single window (avoiding Dialog sub-window SurfaceView occlusion)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .then(
                if (!activeRemoteVideo) {
                    Modifier.background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF0E1320), Color(0xFF17132A), Color(0xFF07080D))
                        )
                    )
                } else {
                    Modifier
                }
            )
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Always mount remote SurfaceViewRenderer as soon as remoteTrack arrives so frames render immediately on ICE connect
        if (isVideoCall && remoteTrack != null && webRtcManager != null) {
            WebRtcVideoSurface(
                track = remoteTrack!!,
                eglContext = webRtcManager.eglContext,
                isMirror = false,
                isOverlayOnTop = false,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (!activeRemoteVideo) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                UserAvatar(
                    imageUrl = resolveUrl(partnerAvatar),
                    fallbackName = partnerName,
                    size = 112.dp,
                    showRing = true
                )
                Text(
                    text = partnerName.ifBlank { "Picxora User" },
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
                val waitingLabel = when {
                    isIncoming -> if (isVideoCall) "Incoming video call..." else "Incoming voice call..."
                    call.status == "ringing" -> "Ringing..."
                    call.status == "connected" && isMediaConnected -> "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60)
                    call.status == "connected" -> "Connecting (${iceState.lowercase()})..."
                    else -> call.status.replaceFirstChar { it.uppercase() }
                }
                Text(
                    text = waitingLabel,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }

        // Top-left header info (positioned cleanly clear of top-right self-view PiP)
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = 16.dp, end = 140.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Black.copy(alpha = 0.45f)
            ) {
                Text(
                    text = if (isVideoCall) "Picxora Video" else "Picxora Voice",
                    color = Color.White,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }

            if (activeRemoteVideo) {
                Text(
                    text = partnerName.ifBlank { "Picxora User" },
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60),
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.labelMedium
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF065F46).copy(alpha = 0.78f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = Color(0xFF6EE7B7),
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Noise Cancel ON",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // Top-right local camera PiP rendered in front of remote video via setZOrderMediaOverlay(true)
        if (isVideoCall && !isCameraOff && localTrack != null && webRtcManager != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 14.dp)
                    .size(width = 108.dp, height = 156.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .border(1.5.dp, Color.White.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            ) {
                WebRtcVideoSurface(
                    track = localTrack!!,
                    eglContext = webRtcManager.eglContext,
                    isMirror = useFrontCamera,
                    isOverlayOnTop = true,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Bottom call controls bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 28.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isIncoming) {
                CallCircleAction(
                    icon = Icons.Default.CallEnd,
                    label = "Decline",
                    containerColor = Color(0xFFEF4444),
                    onClick = { onDecline(call) }
                )
                CallCircleAction(
                    icon = Icons.Default.Call,
                    label = "Accept",
                    containerColor = Color(0xFF22C55E),
                    onClick = {
                        val needed = if (isVideoCall) {
                            arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
                        } else {
                            arrayOf(Manifest.permission.RECORD_AUDIO)
                        }
                        val allGranted = needed.all { perm ->
                            ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
                        }
                        if (allGranted) onAccept(call)
                        else acceptPermLauncher.launch(needed)
                    }
                )
            } else {
                CallCircleAction(
                    icon = if (isMuted) Icons.Default.MicOff else Icons.Default.Mic,
                    label = if (isMuted) "Unmute" else "Mute",
                    containerColor = if (isMuted) Color.White else Color.White.copy(alpha = 0.16f),
                    iconTint = if (isMuted) Color.Black else Color.White,
                    onClick = { isMuted = !isMuted }
                )
                CallCircleAction(
                    icon = Icons.Default.VolumeUp,
                    label = "Speaker",
                    containerColor = if (isSpeaker) Color.White else Color.White.copy(alpha = 0.16f),
                    iconTint = if (isSpeaker) Color.Black else Color.White,
                    onClick = { isSpeaker = !isSpeaker }
                )
                if (isVideoCall) {
                    CallCircleAction(
                        icon = if (isCameraOff) Icons.Default.VideocamOff else Icons.Default.Videocam,
                        label = if (isCameraOff) "Cam Off" else "Camera",
                        containerColor = if (isCameraOff) Color.White else Color.White.copy(alpha = 0.16f),
                        iconTint = if (isCameraOff) Color.Black else Color.White,
                        onClick = { isCameraOff = !isCameraOff }
                    )
                    CallCircleAction(
                        icon = Icons.Default.Cameraswitch,
                        label = "Flip",
                        containerColor = Color.White.copy(alpha = 0.16f),
                        onClick = {
                            useFrontCamera = !useFrontCamera
                            webRtcManager?.flipCamera()
                        }
                    )
                }
                CallCircleAction(
                    icon = Icons.Default.CallEnd,
                    label = "End",
                    containerColor = Color(0xFFEF4444),
                    onClick = { onEnd(call) }
                )
            }
        }
    }
}

@Composable
private fun CallCircleAction(
    icon: ImageVector,
    label: String,
    containerColor: Color,
    iconTint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledIconButton(
            onClick = onClick,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = containerColor,
                contentColor = iconTint
            ),
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(24.dp))
        }
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun WebRtcVideoSurface(
    track: VideoTrack,
    eglContext: EglBase.Context,
    isMirror: Boolean,
    isOverlayOnTop: Boolean,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
    val currentTrack by rememberUpdatedState(track)

    DisposableEffect(track, rendererRef) {
        val renderer = rendererRef
        if (renderer != null) {
            runCatching { track.addSink(renderer) }
        }
        onDispose {
            if (renderer != null) {
                runCatching { track.removeSink(renderer) }
            }
        }
    }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                init(eglContext, null)
                setEnableHardwareScaler(true)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                setZOrderMediaOverlay(isOverlayOnTop)
                setMirror(isMirror)
                runCatching { track.addSink(this) }
                rendererRef = this
            }
        },
        update = { view ->
            view.setMirror(isMirror)
            view.setZOrderMediaOverlay(isOverlayOnTop)
        },
        onRelease = { view ->
            runCatching { currentTrack.removeSink(view) }
            runCatching { view.release() }
        },
        modifier = modifier
    )
}
