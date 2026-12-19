package com.picxora.app.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.DirectMessageDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.i18n.formatRelativeTime
import com.picxora.app.media.MediaSaver
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.components.VerifiedBadge
import com.picxora.app.ui.theme.PicxoraBrandGradient
import com.picxora.app.viewmodel.ChatThreadUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatThreadScreen(
    partnerId: String,
    currentUserId: String,
    uiState: ChatThreadUiState,
    resolveUrl: (String) -> String,
    onBackClick: () -> Unit,
    onPartnerClick: (String) -> Unit,
    onRefreshThread: () -> Unit,
    onSendMessage: (String) -> Unit,
    onSendRichMessage: (body: String, imageUri: Uri?, audioBase64: String, audioDurationSec: Int, replyTo: DirectMessageDto?) -> Unit = { b, _, _, _, _ -> onSendMessage(b) },
    onReactMessage: (messageId: String, emoji: String) -> Unit = { _, _ -> },
    onUnsendMessage: (messageId: String) -> Unit = {},
    onDeleteMessageForMe: (messageId: String) -> Unit = {},
    onToggleVanishMode: () -> Unit = {},
    onCleanupVanish: () -> Unit = {},
    onUpdatePrefs: (themeKey: String, nickname: String) -> Unit = { _, _ -> }
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    var replyingTo by remember { mutableStateOf<DirectMessageDto?>(null) }
    var actionTargetMsg by remember { mutableStateOf<DirectMessageDto?>(null) }
    var viewingImageUrl by remember { mutableStateOf<String?>(null) }
    var showPrefsDialog by remember { mutableStateOf(false) }

    var isRecording by remember { mutableStateOf(false) }
    var recordStartMs by remember { mutableLongStateOf(0L) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var recordFile by remember { mutableStateOf<File?>(null) }
    var recordMimePrefix by remember { mutableStateOf("data:audio/ogg;base64,") }
    var playingMsgId by remember { mutableStateOf<String?>(null) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    val listState = rememberLazyListState()

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSendRichMessage("", uri, "", 0, replyingTo)
            replyingTo = null
        }
    }

    fun startVoiceRecording() {
        runCatching {
            val useOpus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
            val ext = if (useOpus) "ogg" else "m4a"
            recordMimePrefix = if (useOpus) "data:audio/ogg;base64," else "data:audio/mp4;base64,"
            val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.$ext")
            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            if (useOpus) {
                rec.setOutputFormat(MediaRecorder.OutputFormat.OGG)
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.OPUS)
                rec.setAudioEncodingBitRate(64_000)
                rec.setAudioSamplingRate(48_000)
            } else {
                rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                rec.setAudioEncodingBitRate(64_000)
                rec.setAudioSamplingRate(44_100)
            }
            rec.setOutputFile(outFile.absolutePath)
            rec.prepare()
            rec.start()
            activeRecorder = rec
            recordFile = outFile
            recordStartMs = System.currentTimeMillis()
            isRecording = true
        }
    }

    fun stopAndSendVoiceRecording() {
        runCatching {
            activeRecorder?.stop()
            activeRecorder?.release()
        }
        activeRecorder = null
        isRecording = false
        val file = recordFile
        recordFile = null
        if (file != null && file.exists()) {
            val bytes = file.readBytes()
            if (bytes.size in 256..1_500_000) {
                val b64 = recordMimePrefix + Base64.encodeToString(bytes, Base64.NO_WRAP)
                val durSec = ((System.currentTimeMillis() - recordStartMs) / 1000L).toInt().coerceAtLeast(1)
                onSendRichMessage("", null, b64, durSec, replyingTo)
                replyingTo = null
            }
            runCatching { file.delete() }
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startVoiceRecording()
    }

    fun playVoiceMessage(msg: DirectMessageDto) {
        runCatching {
            mediaPlayer?.release()
            mediaPlayer = null
            if (playingMsgId == msg.id) {
                playingMsgId = null
                return
            }
            if (msg.audioData.startsWith("http://") || msg.audioData.startsWith("https://")) {
                val player = MediaPlayer().apply {
                    setDataSource(msg.audioData)
                    setOnPreparedListener { it.start() }
                    setOnCompletionListener {
                        playingMsgId = null
                        it.release()
                    }
                    prepareAsync()
                }
                mediaPlayer = player
                playingMsgId = msg.id
            } else {
                val ext = if (msg.audioData.contains("audio/ogg", ignoreCase = true) ||
                    msg.audioData.contains("opus", ignoreCase = true)
                ) "ogg" else "m4a"
                val raw = msg.audioData.substringAfter("base64,")
                val bytes = Base64.decode(raw, Base64.DEFAULT)
                val tmp = File(context.cacheDir, "play_${msg.id}.$ext")
                tmp.writeBytes(bytes)
                val player = MediaPlayer().apply {
                    setDataSource(tmp.absolutePath)
                    prepare()
                    start()
                    setOnCompletionListener {
                        playingMsgId = null
                        it.release()
                    }
                }
                mediaPlayer = player
                playingMsgId = msg.id
            }
        }
    }

    DisposableEffect(partnerId) {
        onDispose {
            onCleanupVanish()
            runCatching { activeRecorder?.release() }
            runCatching { mediaPlayer?.release() }
        }
    }

    LaunchedEffect(partnerId) {
        while (true) {
            delay(4000)
            onRefreshThread()
        }
    }

    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty()) {
            listState.animateScrollToItem(uiState.messages.lastIndex)
        }
    }

    viewingImageUrl?.let { imgUrl ->
        ChatImageViewerDialog(
            imageUrl = imgUrl,
            onDismiss = { viewingImageUrl = null }
        )
    }

    if (showPrefsDialog && !uiState.isGroup) {
        var selTheme by remember(uiState.themeKey) { mutableStateOf(uiState.themeKey) }
        var nick by remember(uiState.nickname) { mutableStateOf(uiState.nickname) }
        AlertDialog(
            onDismissRequest = { showPrefsDialog = false },
            title = { Text("Chat Preferences", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = nick,
                        onValueChange = { nick = it },
                        label = { Text("Nickname (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Wallpaper Theme", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val themes = listOf(
                            Triple("default", "Dark", listOf(Color(0xFF141418), Color(0xFF22222A))),
                            Triple("aurora", "Aurora", listOf(Color(0xFF0D1B2A), Color(0xFF4C1D95))),
                            Triple("sunset", "Sunset", listOf(Color(0xFF7C2D12), Color(0xFF831843))),
                            Triple("emerald", "Forest", listOf(Color(0xFF064E3B), Color(0xFF0F766E)))
                        )
                        themes.forEach { (k, lbl, cols) ->
                            val selected = selTheme == k
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selTheme = k }
                                    .padding(2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(Brush.verticalGradient(cols))
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = lbl,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onUpdatePrefs(selTheme, nick)
                    showPrefsDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showPrefsDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    actionTargetMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { actionTargetMsg = null },
            title = { Text("Message Options", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("❤️", "😂", "😮", "😢", "😡", "👍").forEach { emoji ->
                            Text(
                                text = emoji,
                                fontSize = 24.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onReactMessage(msg.id, emoji)
                                        actionTargetMsg = null
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                    HorizontalDivider()
                    TextButton(
                        onClick = {
                            replyingTo = msg
                            actionTargetMsg = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Reply") }
                    if (msg.senderId == currentUserId && !uiState.isGroup) {
                        TextButton(
                            onClick = {
                                onUnsendMessage(msg.id)
                                actionTargetMsg = null
                            },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Unsend for Everyone") }
                    }
                    if (!uiState.isGroup) {
                        TextButton(
                            onClick = {
                                onDeleteMessageForMe(msg.id)
                                actionTargetMsg = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Delete for Me") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actionTargetMsg = null }) { Text(strings.closeBtn) }
            }
        )
    }

    val threadBgBrush: Brush = when {
        uiState.vanishMode -> Brush.verticalGradient(listOf(Color(0xFF140D1E), Color(0xFF07060C)))
        uiState.themeKey == "aurora" -> Brush.verticalGradient(listOf(Color(0xFF0D1B2A), Color(0xFF1B102E)))
        uiState.themeKey == "sunset" -> Brush.verticalGradient(listOf(Color(0xFF23111B), Color(0xFF120C18)))
        uiState.themeKey == "emerald" -> Brush.verticalGradient(listOf(Color(0xFF0B1F19), Color(0xFF0A1114)))
        else -> SolidColor(MaterialTheme.colorScheme.background)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(threadBgBrush)
            .imePadding()
    ) {
        TopAppBar(
            title = {
                val partner = uiState.partner
                if (partner != null) {
                    Row(
                        modifier = Modifier.clickable {
                            if (!uiState.isGroup) onPartnerClick(partner.username)
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            imageUrl = resolveUrl(partner.avatarUrl),
                            fallbackName = partner.fullName,
                            size = 34.dp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = uiState.nickname.ifBlank { partner.username },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                VerifiedBadge(partner.isVerified, partner.verifiedTier, size = 13.dp)
                            }
                            Text(
                                text = if (uiState.vanishMode) "Vanish Mode ON" else partner.fullName,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.vanishMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Text(strings.messagesTitle, fontWeight = FontWeight.Bold)
                }
            },
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
            navigationIcon = {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
            },
            actions = {
                if (!uiState.isGroup) {
                    IconButton(onClick = onToggleVanishMode) {
                        Icon(
                            imageVector = Icons.Outlined.VisibilityOff,
                            contentDescription = "Vanish Mode",
                            tint = if (uiState.vanishMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = { showPrefsDialog = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Preferences")
                    }
                }
            }
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (uiState.isLoading && uiState.messages.isEmpty()) {
                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(uiState.messages, key = { it.id }) { msg ->
                        val isMine = msg.senderId == currentUserId
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = if (isMine) Alignment.End else Alignment.Start
                        ) {
                            if (uiState.isGroup && !isMine && msg.replyToSender.isNotBlank()) {
                                Text(
                                    text = msg.replyToSender,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(bottom = 2.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .widthIn(max = 280.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 16.dp,
                                            topEnd = 16.dp,
                                            bottomStart = if (isMine) 16.dp else 4.dp,
                                            bottomEnd = if (isMine) 4.dp else 16.dp
                                        )
                                    )
                                    .background(
                                        if (isMine) PicxoraBrandGradient else SolidColor(MaterialTheme.colorScheme.surfaceVariant)
                                    )
                                    .combinedClickable(
                                        onClick = {},
                                        onLongClick = { actionTargetMsg = msg }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (msg.replyToText.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = Color.Black.copy(alpha = 0.22f)
                                        ) {
                                            Text(
                                                text = msg.replyToText,
                                                color = Color.White.copy(alpha = 0.85f),
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }

                                    if (msg.imageUrl.isNotBlank()) {
                                        val resolvedImg = resolveUrl(msg.imageUrl)
                                        AsyncImage(
                                            model = ImageCompressor.toCoilModel(resolvedImg),
                                            contentDescription = "Chat image",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(max = 220.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { viewingImageUrl = resolvedImg }
                                        )
                                    }

                                    if (msg.sharedPostId.isNotBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = Color.Black.copy(alpha = 0.24f)
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp)) {
                                                if (msg.sharedPostThumb.isNotBlank()) {
                                                    AsyncImage(
                                                        model = ImageCompressor.toCoilModel(resolveUrl(msg.sharedPostThumb)),
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(120.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                }
                                                Text(
                                                    text = "@${msg.sharedPostAuthor}",
                                                    color = Color.White,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp
                                                )
                                                if (msg.sharedPostCaption.isNotBlank()) {
                                                    Text(
                                                        text = msg.sharedPostCaption,
                                                        color = Color.White.copy(alpha = 0.85f),
                                                        fontSize = 11.sp,
                                                        maxLines = 2
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (msg.audioData.isNotBlank()) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.clickable { playVoiceMessage(msg) }
                                        ) {
                                            Icon(
                                                imageVector = if (playingMsgId == msg.id) Icons.Default.Stop else Icons.Default.PlayArrow,
                                                contentDescription = "Play voice",
                                                tint = if (isMine) Color.White else MaterialTheme.colorScheme.primary
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "Voice note · ${msg.audioDurationSec}s",
                                                color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }

                                    if (msg.body.isNotBlank()) {
                                        Text(
                                            text = msg.body,
                                            color = if (isMine) Color.White else MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }

                            if (msg.reactions.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surface,
                                    tonalElevation = 1.dp
                                ) {
                                    Text(
                                        text = msg.reactions.values.joinToString(" "),
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            val ts = formatRelativeTime(msg.createdAt, strings)
                            if (ts.isNotBlank() || (isMine && msg.seen)) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = listOfNotNull(
                                        ts.takeIf { it.isNotBlank() },
                                        if (isMine && msg.seen && msg == uiState.messages.lastOrNull()) "Seen" else null
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        replyingTo?.let { target ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Replying: ${target.body.ifBlank { "Attachment" }}",
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { replyingTo = null }, modifier = Modifier.size(22.dp)) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (!uiState.isGroup) {
                IconButton(onClick = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) {
                    Icon(Icons.Outlined.Image, contentDescription = "Photo", tint = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = {
                    if (isRecording) {
                        stopAndSendVoiceRecording()
                    } else {
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) startVoiceRecording()
                        else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = "Voice",
                        tint = if (isRecording) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                    )
                }
            }

            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                placeholder = { Text(if (isRecording) "Recording voice..." else strings.typeMessageHint) },
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
                ),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            IconButton(
                onClick = {
                    val trimmed = draft.trim()
                    if (trimmed.isNotEmpty()) {
                        onSendRichMessage(trimmed, null, "", 0, replyingTo)
                        replyingTo = null
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank() && !uiState.isSending
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = strings.postBtn,
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun ChatImageViewerDialog(
    imageUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offset by remember(imageUrl) { mutableStateOf(Offset.Zero) }
    var isDownloading by remember(imageUrl) { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .pointerInput(imageUrl) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.15f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 2.5f
                                }
                            }
                        )
                    }
                    .pointerInput(imageUrl) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            offset = if (nextScale <= 1.02f) {
                                Offset.Zero
                            } else {
                                val maxX = (size.width * (nextScale - 1f)) / 2f
                                val maxY = (size.height * (nextScale - 1f)) / 2f
                                Offset(
                                    x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                    y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                )
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = ImageCompressor.toCoilModel(imageUrl),
                    contentDescription = "Zoomable chat image",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                )
            }

            // Top bar: Close (left), Zoom pill (center), Download (top-right corner)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                }

                if (scale > 1.05f) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.65f)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.1f×", scale),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    Spacer(Modifier.width(1.dp))
                }

                IconButton(
                    onClick = {
                        if (!isDownloading) {
                            isDownloading = true
                            scope.launch {
                                val saved = MediaSaver.saveMediaToDevice(
                                    context = context,
                                    mediaUrl = imageUrl,
                                    isVideo = false,
                                    prefix = "picxora_chat"
                                )
                                isDownloading = false
                                Toast.makeText(
                                    context,
                                    if (saved) "Image saved to gallery" else "Could not save image",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                ) {
                    if (isDownloading) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.Download,
                            contentDescription = "Download image",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}
