package com.picxora.app.ui.components

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.AudioTrackDto
import com.picxora.app.data.model.StoryStickerDto
import com.picxora.app.media.editor.AdjustParam
import com.picxora.app.media.editor.ColorGradingMath
import com.picxora.app.media.editor.CropAspectRatio
import com.picxora.app.media.editor.MediaEditExporter
import com.picxora.app.media.editor.MediaEditSpec
import com.picxora.app.media.editor.TransformSpec
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StoryEditorPanel {
    NONE,
    TEXT,
    STICKER,
    MUSIC,
    FILTER,
    ADJUST,
    CROP,
    VIDEO
}

@Composable
fun StoryComposerDialog(
    imageUri: Uri,
    isUploading: Boolean,
    audioTracks: List<AudioTrackDto> = emptyList(),
    onDismiss: () -> Unit,
    onShare: (
        editedUri: Uri,
        caption: String,
        audience: String,
        musicTitle: String,
        mention: String,
        sticker: StoryStickerDto?,
        videoEditConfig: VideoEditConfig
    ) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isVideo = remember(imageUri) { ImageCompressor.isVideoUri(context, imageUri) }

    var editSpec by remember(imageUri) {
        mutableStateOf(
            MediaEditSpec(
                transform = TransformSpec(aspect = CropAspectRatio.PORTRAIT_9_16)
            )
        )
    }
    var activePanel by remember(imageUri) { mutableStateOf(StoryEditorPanel.NONE) }
    var selectedAdjustParam by remember { mutableStateOf(AdjustParam.EXPOSURE) }
    var isVideoPlaying by remember { mutableStateOf(true) }
    var previewMuted by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableStateOf(0L) }
    var seekSignalMs by remember { mutableStateOf<Long?>(null) }
    var isPreparingExport by remember { mutableStateOf(false) }

    var caption by remember(imageUri) { mutableStateOf("") }
    var musicTitle by remember(imageUri) { mutableStateOf("") }
    var mention by remember(imageUri) { mutableStateOf("") }
    var stickerType by remember(imageUri) { mutableStateOf("") }
    var stickerPrompt by remember(imageUri) { mutableStateOf("") }
    var pollOptA by remember(imageUri) { mutableStateOf("Yes") }
    var pollOptB by remember(imageUri) { mutableStateOf("No") }

    var filmstripFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var filterThumbBitmap by remember { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            filmstripFrames.forEach { if (!it.isRecycled) it.recycle() }
            filterThumbBitmap?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    LaunchedEffect(imageUri, isVideo) {
        filmstripFrames.forEach { if (!it.isRecycled) it.recycle() }
        filmstripFrames = emptyList()
        filterThumbBitmap?.let { if (!it.isRecycled) it.recycle() }
        filterThumbBitmap = null

        if (isVideo) {
            val res = MediaEditExporter.extractFilmstripFrames(context, imageUri, frameCount = 7)
            filmstripFrames = res.frames
            filterThumbBitmap = MediaEditExporter.pickRepresentativeFrame(res.frames)
            if (res.durationMs > 0L) {
                editSpec = editSpec.copy(
                    video = editSpec.video.copy(
                        durationMs = res.durationMs,
                        trimStartMs = 0L,
                        trimEndMs = res.durationMs.coerceAtMost(30_000L)
                    )
                )
            }
        } else {
            filterThumbBitmap = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.decodeOrientedBitmap(context, imageUri, maxDimension = 180) }.getOrNull()
            }
        }
    }

    val composeColorMatrix = remember(editSpec.filter, editSpec.adjustments) {
        ColorMatrix(ColorGradingMath.buildColorMatrix(editSpec.filter, editSpec.adjustments).array)
    }
    val colorFilter = remember(composeColorMatrix) { ColorFilter.colorMatrix(composeColorMatrix) }
    val busy = isUploading || isPreparingExport

    fun submitStory(audienceMode: String) {
        if (busy) return
        val builtSticker = if (stickerType.isNotBlank()) {
            StoryStickerDto(
                type = stickerType,
                question = stickerPrompt.trim().ifBlank { "What do you think?" },
                options = listOf(pollOptA.ifBlank { "Yes" }, pollOptB.ifBlank { "No" }),
                correctIdx = 0,
                emoji = "🔥"
            )
        } else {
            null
        }
        val cleanMention = mention.trim().removePrefix("@")

        if (isVideo) {
            isVideoPlaying = false
            onShare(
                imageUri,
                caption,
                audienceMode,
                musicTitle,
                cleanMention,
                builtSticker,
                editSpec.toVideoEditConfig()
            )
        } else {
            scope.launch {
                isPreparingExport = true
                val bakedUri = runCatching {
                    MediaEditExporter.bakeEditedPhotoToCacheUri(
                        context = context,
                        sourceUri = imageUri,
                        spec = editSpec,
                        storyBlurBackdrop = true
                    )
                }.getOrDefault(imageUri)
                isPreparingExport = false
                onShare(
                    bakedUri,
                    caption,
                    audienceMode,
                    musicTitle,
                    cleanMention,
                    builtSticker,
                    VideoEditConfig()
                )
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(StudioSurfaceDark)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Main 9:16 Canvas Stage
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black)
                    .clipToBounds()
                    .pointerInput(isVideo, editSpec.transform.zoom) {
                        if (!isVideo) {
                            detectTransformGestures { _, pan, zoomDelta, _ ->
                                val newZoom = (editSpec.transform.zoom * zoomDelta).coerceIn(0.75f, 3f)
                                val nx = (editSpec.transform.panX + pan.x / size.width.coerceAtLeast(1)).coerceIn(-0.45f, 0.45f)
                                val ny = (editSpec.transform.panY + pan.y / size.height.coerceAtLeast(1)).coerceIn(-0.45f, 0.45f)
                                editSpec = editSpec.copy(
                                    transform = editSpec.transform.copy(zoom = newZoom, panX = nx, panY = ny)
                                )
                            }
                        }
                    }
                    .clickable {
                        if (activePanel != StoryEditorPanel.NONE) {
                            activePanel = StoryEditorPanel.NONE
                        } else if (isVideo) {
                            isVideoPlaying = !isVideoPlaying
                        }
                    }
            ) {
                if (isVideo) {
                    StudioVideoStagePlayer(
                        videoUri = imageUri.toString(),
                        filter = editSpec.filter,
                        adjustments = editSpec.adjustments,
                        speed = editSpec.video.speed,
                        muted = previewMuted || editSpec.video.muteOriginalAudio,
                        isPlaying = isVideoPlaying,
                        trimStartMs = editSpec.video.trimStartMs,
                        trimEndMs = editSpec.video.trimEndMs,
                        seekSignalMs = seekSignalMs,
                        onSeekConsumed = { seekSignalMs = null },
                        onPositionUpdate = { videoPositionMs = it },
                        onDurationReady = { dur ->
                            if (editSpec.video.durationMs <= 0L && dur > 0L) {
                                editSpec = editSpec.copy(
                                    video = editSpec.video.copy(durationMs = dur, trimEndMs = dur.coerceAtMost(30_000L))
                                )
                            }
                        },
                        cropFill = false,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val sx = (if (editSpec.transform.flipHorizontal) -1f else 1f) * editSpec.transform.zoom
                                scaleX = sx
                                scaleY = editSpec.transform.zoom
                                rotationZ = editSpec.transform.rotationDeg.toFloat()
                            }
                    )
                } else {
                    // Blurred ambient backdrop + WYSIWYG foreground
                    AsyncImage(
                        model = imageUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        colorFilter = colorFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(26.dp)
                            .alpha(0.55f)
                    )
                    AsyncImage(
                        model = imageUri,
                        contentDescription = "Story photo preview",
                        contentScale = ContentScale.Fit,
                        colorFilter = colorFilter,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val sx = (if (editSpec.transform.flipHorizontal) -1f else 1f) * editSpec.transform.zoom
                                scaleX = sx
                                scaleY = editSpec.transform.zoom
                                rotationZ = editSpec.transform.rotationDeg.toFloat()
                                translationX = editSpec.transform.panX * size.width
                                translationY = editSpec.transform.panY * size.height
                            }
                    )
                }

                StudioVignetteOverlay(
                    strength = editSpec.adjustments.vignette,
                    modifier = Modifier.fillMaxSize()
                )
                StudioTextOverlayPreview(
                    overlay = editSpec.textOverlay,
                    modifier = Modifier.fillMaxSize()
                )

                // Floating Sticker Previews (Music, Mention, Interactive)
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 66.dp, start = 20.dp, end = 64.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (musicTitle.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.94f),
                            modifier = Modifier.clickable { activePanel = StoryEditorPanel.MUSIC }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color(0xFF111111), modifier = Modifier.size(16.dp))
                                Text(
                                    text = musicTitle,
                                    color = Color(0xFF111111),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    if (mention.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xCCFF6B35),
                            modifier = Modifier.clickable { activePanel = StoryEditorPanel.STICKER }
                        ) {
                            Text(
                                text = "@${mention.trim().removePrefix("@")}",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                            )
                        }
                    }

                    if (stickerType.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xE61A1A24),
                            modifier = Modifier.clickable { activePanel = StoryEditorPanel.STICKER }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = stickerPrompt.ifBlank { "Ask me / Vote" },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                if (stickerType == "poll" || stickerType == "quiz") {
                                    Text(
                                        text = "${pollOptA.ifBlank { "Yes" }}  ·  ${pollOptB.ifBlank { "No" }}",
                                        color = StudioAccentBlue,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                } else {
                                    Text(
                                        text = stickerType.uppercase(),
                                        color = StudioAccentBlue,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Top Bar (Close, Audio toggle, Reset)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                            )
                        )
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StoryRoundToolButton(
                        icon = Icons.Default.Close,
                        contentDescription = "Close",
                        onClick = { if (!busy) onDismiss() }
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isVideo) {
                            val soundOff = previewMuted || editSpec.video.muteOriginalAudio
                            StoryRoundToolButton(
                                icon = if (soundOff) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                                contentDescription = "Toggle audio",
                                onClick = { previewMuted = !previewMuted }
                            )
                        }
                        StoryRoundToolButton(
                            icon = Icons.Default.Refresh,
                            contentDescription = "Reset edits",
                            onClick = {
                                editSpec = MediaEditSpec(
                                    transform = TransformSpec(aspect = CropAspectRatio.PORTRAIT_9_16),
                                    video = editSpec.video.copy(
                                        trimStartMs = 0L,
                                        trimEndMs = editSpec.video.durationMs.coerceAtMost(30_000L),
                                        speed = 1f,
                                        muteOriginalAudio = false
                                    )
                                )
                            }
                        )
                    }
                }

                // Right-Side Floating Vertical Tool Rail
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    StoryRailButton(Icons.Default.TextFields, "Text", activePanel == StoryEditorPanel.TEXT) {
                        activePanel = if (activePanel == StoryEditorPanel.TEXT) StoryEditorPanel.NONE else StoryEditorPanel.TEXT
                    }
                    StoryRailButton(Icons.Default.EmojiEmotions, "Stickers", activePanel == StoryEditorPanel.STICKER) {
                        activePanel = if (activePanel == StoryEditorPanel.STICKER) StoryEditorPanel.NONE else StoryEditorPanel.STICKER
                    }
                    StoryRailButton(Icons.Default.MusicNote, "Music", activePanel == StoryEditorPanel.MUSIC) {
                        activePanel = if (activePanel == StoryEditorPanel.MUSIC) StoryEditorPanel.NONE else StoryEditorPanel.MUSIC
                    }
                    StoryRailButton(Icons.Default.AutoFixHigh, "Filters", activePanel == StoryEditorPanel.FILTER) {
                        activePanel = if (activePanel == StoryEditorPanel.FILTER) StoryEditorPanel.NONE else StoryEditorPanel.FILTER
                    }
                    StoryRailButton(Icons.Default.Tune, "Adjust", activePanel == StoryEditorPanel.ADJUST) {
                        activePanel = if (activePanel == StoryEditorPanel.ADJUST) StoryEditorPanel.NONE else StoryEditorPanel.ADJUST
                    }
                    StoryRailButton(Icons.Default.Crop, "Transform", activePanel == StoryEditorPanel.CROP) {
                        activePanel = if (activePanel == StoryEditorPanel.CROP) StoryEditorPanel.NONE else StoryEditorPanel.CROP
                    }
                    if (isVideo) {
                        StoryRailButton(Icons.Default.ContentCut, "Trim", activePanel == StoryEditorPanel.VIDEO) {
                            activePanel = if (activePanel == StoryEditorPanel.VIDEO) StoryEditorPanel.NONE else StoryEditorPanel.VIDEO
                        }
                    }
                }

                // Active Tool Drawer Overlay
                if (activePanel != StoryEditorPanel.NONE) {
                    Surface(
                        color = Color(0xEC121218),
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .clickable(enabled = false) {}
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = when (activePanel) {
                                        StoryEditorPanel.TEXT -> "Text Overlay"
                                        StoryEditorPanel.STICKER -> "Stickers & Mention"
                                        StoryEditorPanel.MUSIC -> "Music Sticker"
                                        StoryEditorPanel.FILTER -> "Story Filters"
                                        StoryEditorPanel.ADJUST -> "Color Adjustments"
                                        StoryEditorPanel.CROP -> "Rotate, Flip & Zoom"
                                        StoryEditorPanel.VIDEO -> "Video Trim & Speed"
                                        StoryEditorPanel.NONE -> ""
                                    },
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp
                                )
                                TextButton(onClick = { activePanel = StoryEditorPanel.NONE }) {
                                    Text("Done", color = StudioAccentBlue, fontWeight = FontWeight.Bold)
                                }
                            }

                            when (activePanel) {
                                StoryEditorPanel.TEXT -> {
                                    StudioTextOverlayPanel(
                                        overlay = editSpec.textOverlay,
                                        onChange = { editSpec = editSpec.copy(textOverlay = it) }
                                    )
                                }
                                StoryEditorPanel.FILTER -> {
                                    StudioFilterStrip(
                                        selectedFilter = editSpec.filter,
                                        previewBitmap = filterThumbBitmap,
                                        mediaUri = imageUri,
                                        isVideo = isVideo,
                                        onSelectFilter = { editSpec = editSpec.copy(filter = it) }
                                    )
                                }
                                StoryEditorPanel.ADJUST -> {
                                    StudioAdjustPanel(
                                        adjustments = editSpec.adjustments,
                                        selectedParam = selectedAdjustParam,
                                        onSelectParam = { selectedAdjustParam = it },
                                        onValueChange = { p, v ->
                                            editSpec = editSpec.copy(adjustments = editSpec.adjustments.withParam(p, v))
                                        }
                                    )
                                }
                                StoryEditorPanel.CROP -> {
                                    StudioCropTransformPanel(
                                        transform = editSpec.transform,
                                        showAspectOptions = false,
                                        onAspectChange = {},
                                        onRotateClick = {
                                            editSpec = editSpec.copy(
                                                transform = editSpec.transform.copy(
                                                    rotationDeg = (editSpec.transform.rotationDeg + 90) % 360
                                                )
                                            )
                                        },
                                        onFlipClick = {
                                            editSpec = editSpec.copy(
                                                transform = editSpec.transform.copy(
                                                    flipHorizontal = !editSpec.transform.flipHorizontal
                                                )
                                            )
                                        },
                                        onZoomChange = { z ->
                                            editSpec = editSpec.copy(transform = editSpec.transform.copy(zoom = z))
                                        }
                                    )
                                }
                                StoryEditorPanel.VIDEO -> {
                                    StudioVideoTrimTimelinePanel(
                                        frames = filmstripFrames,
                                        durationMs = editSpec.video.durationMs.coerceAtLeast(1000L),
                                        currentPosMs = videoPositionMs,
                                        trimStartMs = editSpec.video.trimStartMs,
                                        trimEndMs = editSpec.video.trimEndMs,
                                        onSeekMs = { seekSignalMs = it },
                                        onTrimChange = { s, e ->
                                            editSpec = editSpec.copy(
                                                video = editSpec.video.copy(trimStartMs = s, trimEndMs = e)
                                            )
                                        }
                                    )
                                    StudioVideoSpeedPanel(
                                        speed = editSpec.video.speed,
                                        onSelectSpeed = { spd ->
                                            editSpec = editSpec.copy(video = editSpec.video.copy(speed = spd))
                                        }
                                    )
                                }
                                StoryEditorPanel.MUSIC -> {
                                    StudioAudioPanel(
                                        musicTitle = musicTitle,
                                        musicArtist = "",
                                        isVideo = isVideo,
                                        muteOriginalAudio = editSpec.video.muteOriginalAudio,
                                        audioTracks = audioTracks,
                                        onPickMusic = { t, _, _ -> musicTitle = t },
                                        onToggleMuteOriginal = {
                                            editSpec = editSpec.copy(
                                                video = editSpec.video.copy(muteOriginalAudio = !editSpec.video.muteOriginalAudio)
                                            )
                                        },
                                        onResetAudio = {
                                            musicTitle = ""
                                            editSpec = editSpec.copy(video = editSpec.video.copy(muteOriginalAudio = false))
                                        }
                                    )
                                }
                                StoryEditorPanel.STICKER -> {
                                    Row(
                                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            "" to "None",
                                            "poll" to "Poll",
                                            "quiz" to "Quiz",
                                            "question" to "Question",
                                            "slider" to "Slider"
                                        ).forEach { (key, lbl) ->
                                            StudioPillChip(
                                                label = lbl,
                                                selected = stickerType == key,
                                                onClick = { stickerType = key }
                                            )
                                        }
                                    }
                                    OutlinedTextField(
                                        value = mention,
                                        onValueChange = { mention = it },
                                        label = { Text("@mention username") },
                                        singleLine = true,
                                        colors = OutlinedTextFieldDefaults.colors(
                                            focusedTextColor = Color.White,
                                            unfocusedTextColor = Color.White
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (stickerType.isNotBlank()) {
                                        OutlinedTextField(
                                            value = stickerPrompt,
                                            onValueChange = { stickerPrompt = it },
                                            label = { Text("Question / Prompt") },
                                            singleLine = true,
                                            colors = OutlinedTextFieldDefaults.colors(
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        if (stickerType == "poll" || stickerType == "quiz") {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                OutlinedTextField(
                                                    value = pollOptA,
                                                    onValueChange = { pollOptA = it },
                                                    label = { Text(if (stickerType == "quiz") "Correct Ans" else "Option 1") },
                                                    singleLine = true,
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedTextColor = Color.White,
                                                        unfocusedTextColor = Color.White
                                                    ),
                                                    modifier = Modifier.weight(1f)
                                                )
                                                OutlinedTextField(
                                                    value = pollOptB,
                                                    onValueChange = { pollOptB = it },
                                                    label = { Text("Option 2") },
                                                    singleLine = true,
                                                    colors = OutlinedTextFieldDefaults.colors(
                                                        focusedTextColor = Color.White,
                                                        unfocusedTextColor = Color.White
                                                    ),
                                                    modifier = Modifier.weight(1f)
                                                )
                                            }
                                        }
                                    }
                                }
                                StoryEditorPanel.NONE -> Unit
                            }
                        }
                    }
                }
            }

            // Bottom Caption + Audience Publish Bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioSurfaceDark)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = { Text("Add a caption...", color = Color(0xFF9A9AA8), fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(999.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF3A3A48),
                        unfocusedBorderColor = Color(0xFF282834),
                        focusedContainerColor = Color(0xFF17171F),
                        unfocusedContainerColor = Color(0xFF17171F)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { submitStory("followers") },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF262632)),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = if (busy) "Uploading..." else "Your story →",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                    Button(
                        onClick = { submitStory("close_friends") },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B5E20)),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Close Friends ★",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryRoundToolButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = contentDescription, tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun StoryRailButton(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (selected) StudioAccentBlue else Color.Black.copy(alpha = 0.58f))
                .border(
                    width = 1.dp,
                    color = if (selected) Color.White else Color.White.copy(alpha = 0.18f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.85f),
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
