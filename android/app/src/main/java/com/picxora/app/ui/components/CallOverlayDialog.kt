package com.picxora.app.ui.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.picxora.app.data.model.CallSessionDto
import kotlinx.coroutines.delay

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
    val isIncoming = call.calleeId == currentUserId && call.status == "ringing"
    val isVideoCall = call.callType == "video"
    val partnerName = if (call.callerId == currentUserId) call.calleeName else call.callerName
    val partnerAvatar = if (call.callerId == currentUserId) call.calleeAvatar else call.callerAvatar

    var isMuted by remember(call.id) { mutableStateOf(false) }
    var isSpeaker by remember(call.id) { mutableStateOf(isVideoCall) }
    var isCameraOff by remember(call.id) { mutableStateOf(false) }
    var useFrontCamera by remember(call.id) { mutableStateOf(true) }
    var elapsedSeconds by remember(call.id, call.status) { mutableIntStateOf(0) }

    LaunchedEffect(call.id, call.status, call.answeredAtMillis) {
        if (call.status == "connected") {
            val base = if (call.answeredAtMillis > 0L) call.answeredAtMillis else System.currentTimeMillis()
            while (true) {
                elapsedSeconds = ((System.currentTimeMillis() - base) / 1000L).toInt().coerceAtLeast(0)
                delay(1000L)
            }
        }
    }

    // Audio routing for call
    DisposableEffect(call.id, isMuted, isSpeaker) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        runCatching {
            audioManager?.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager?.isMicrophoneMute = isMuted
            @Suppress("DEPRECATION")
            audioManager?.isSpeakerphoneOn = isSpeaker
        }
        onDispose {}
    }

    DisposableEffect(call.id) {
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        onDispose {
            runCatching {
                audioManager?.isMicrophoneMute = false
                @Suppress("DEPRECATION")
                audioManager?.isSpeakerphoneOn = false
                audioManager?.mode = AudioManager.MODE_NORMAL
            }
        }
    }

    // Incoming ringtone or outgoing ringback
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

    val hasCameraPermission = remember(context) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xFF0E1320), Color(0xFF17132A), Color(0xFF07080D))
                    )
                )
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (isVideoCall && !isCameraOff && hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 24.dp, end = 16.dp)
                        .size(width = 114.dp, height = 164.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                        .background(Color.Black)
                ) {
                    SelfCameraPreview(useFrontCamera = useFrontCamera)
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (isVideoCall) 84.dp else 110.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = Color.White.copy(alpha = 0.12f)
                ) {
                    Text(
                        text = if (isVideoCall) "Picxora Video Call" else "Picxora Voice Call",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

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

                val statusText = when {
                    isIncoming -> if (isVideoCall) "Incoming video call..." else "Incoming voice call..."
                    call.status == "ringing" -> "Ringing..."
                    call.status == "connected" -> "%02d:%02d".format(elapsedSeconds / 60, elapsedSeconds % 60)
                    else -> call.status.replaceFirstChar { it.uppercase() }
                }
                Text(
                    text = statusText,
                    color = Color.White.copy(alpha = 0.78f),
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 34.dp),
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
                        onClick = { onAccept(call) }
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
                            onClick = { useFrontCamera = !useFrontCamera }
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
                .size(56.dp)
                .clip(CircleShape)
        ) {
            Icon(icon, contentDescription = label, modifier = Modifier.size(26.dp))
        }
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            style = MaterialTheme.typography.labelSmall
        )
    }
}

@Composable
private fun SelfCameraPreview(useFrontCamera: Boolean) {
    val context = LocalContext.current
    var cameraDevice by remember { mutableStateOf<CameraDevice?>(null) }
    var captureSession by remember { mutableStateOf<CameraCaptureSession?>(null) }

    DisposableEffect(useFrontCamera) {
        onDispose {
            runCatching { captureSession?.close() }
            runCatching { cameraDevice?.close() }
            captureSession = null
            cameraDevice = null
        }
    }

    key(useFrontCamera) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).apply {
                    surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                            openPreviewCamera(ctx, st, useFrontCamera, { dev -> cameraDevice = dev }, { sess -> captureSession = sess })
                        }
                        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                            runCatching { captureSession?.close() }
                            runCatching { cameraDevice?.close() }
                            return true
                        }
                        override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Suppress("MissingPermission")
private fun openPreviewCamera(
    context: Context,
    surfaceTexture: SurfaceTexture,
    front: Boolean,
    onDevice: (CameraDevice) -> Unit,
    onSession: (CameraCaptureSession) -> Unit
) {
    runCatching {
        val mgr = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val desiredLens = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val camId = mgr.cameraIdList.firstOrNull { id ->
            mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredLens
        } ?: mgr.cameraIdList.firstOrNull() ?: return
        mgr.openCamera(camId, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                onDevice(camera)
                runCatching {
                    surfaceTexture.setDefaultBufferSize(720, 1280)
                    val previewSurface = Surface(surfaceTexture)
                    val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                        addTarget(previewSurface)
                    }
                    @Suppress("DEPRECATION")
                    camera.createCaptureSession(
                        listOf(previewSurface),
                        object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(session: CameraCaptureSession) {
                                onSession(session)
                                runCatching { session.setRepeatingRequest(req.build(), null, null) }
                            }
                            override fun onConfigureFailed(session: CameraCaptureSession) = Unit
                        },
                        null
                    )
                }
            }
            override fun onDisconnected(camera: CameraDevice) {
                runCatching { camera.close() }
            }
            override fun onError(camera: CameraDevice, error: Int) {
                runCatching { camera.close() }
            }
        }, null)
    }
}
