package com.picxora.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.media.editor.AdjustParam
import com.picxora.app.media.editor.ColorGradingMath
import com.picxora.app.media.editor.CropAspectRatio
import com.picxora.app.media.editor.MediaEditExporter
import com.picxora.app.media.editor.MediaEditSpec
import com.picxora.app.media.editor.StudioMode
import com.picxora.app.ui.components.PicxoraGradientButton
import com.picxora.app.ui.components.StudioAccentBlue
import com.picxora.app.ui.components.StudioAdjustPanel
import com.picxora.app.ui.components.StudioAudioPanel
import com.picxora.app.ui.components.StudioChipDark
import com.picxora.app.ui.components.StudioCropTransformPanel
import com.picxora.app.ui.components.StudioFilterStrip
import com.picxora.app.ui.components.StudioMusicPickerDialog
import com.picxora.app.ui.components.StudioPanelDark
import com.picxora.app.ui.components.StudioPillChip
import com.picxora.app.ui.components.StudioSurfaceDark
import com.picxora.app.ui.components.StudioTextOverlayPanel
import com.picxora.app.ui.components.StudioTextOverlayPreview
import com.picxora.app.ui.components.StudioTransportBar
import com.picxora.app.ui.components.StudioVideoSpeedPanel
import com.picxora.app.ui.components.StudioVideoStagePlayer
import com.picxora.app.ui.components.StudioVideoTrimTimelinePanel
import com.picxora.app.ui.components.StudioVignetteOverlay
import com.picxora.app.ui.components.formatStudioTime
import com.picxora.app.viewmodel.CreatePostUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class StudioStep {
    PICK,
    EDIT,
    SHARE
}

private enum class StudioDockTab(val label: String, val icon: ImageVector, val videoOnly: Boolean = false) {
    ADJUST("Adjust", Icons.Default.Tune),
    FILTER("Filters", Icons.Default.AutoFixHigh),
    CROP("Crop", Icons.Default.Crop),
    TRIM("Trim", Icons.Default.ContentCut, videoOnly = true),
    SPEED("Speed", Icons.Default.Speed, videoOnly = true),
    AUDIO("Audio", Icons.Default.MusicNote),
    TEXT("Text", Icons.Default.TextFields)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun CreatePostScreen(
    uiState: CreatePostUiState,
    onImageSelected: (Uri?) -> Unit,
    onCaptionChange: (String) -> Unit,
    onLocationChange: (String) -> Unit,
    onShareClick: () -> Unit,
    onBackClick: () -> Unit = {},
    isReelMode: Boolean = false,
    onImagesSelected: (List<Uri>) -> Unit = { list -> onImageSelected(list.firstOrNull()) },
    onAudienceChange: (String) -> Unit = {},
    onMusicChange: (String, String, String) -> Unit = { _, _, _ -> },
    onModeChange: (StudioMode) -> Unit = {},
    onEditSpecChange: ((MediaEditSpec) -> MediaEditSpec) -> Unit = {},
    onResetEdits: () -> Unit = {},
    onTaggedUsersChange: (String) -> Unit = {},
    onToggleHideLikes: () -> Unit = {},
    onToggleHideShares: () -> Unit = {},
    onToggleAllowRemix: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val context = LocalContext.current

    LaunchedEffect(isReelMode) {
        if (uiState.selectedUri == null) {
            onModeChange(if (isReelMode) StudioMode.REEL else StudioMode.POST)
        }
    }

    var studioStep by remember(uiState.selectedUri) {
        mutableStateOf(if (uiState.selectedUri != null) StudioStep.EDIT else StudioStep.PICK)
    }
    var activeTab by remember(uiState.isVideoSelected) {
        mutableStateOf(if (uiState.isVideoSelected) StudioDockTab.TRIM else StudioDockTab.ADJUST)
    }
    var selectedAdjustParam by remember { mutableStateOf(AdjustParam.EXPOSURE) }
    var isVideoPlaying by remember { mutableStateOf(true) }
    var previewMuted by remember { mutableStateOf(false) }
    var videoPositionMs by remember { mutableStateOf(0L) }
    var seekSignalMs by remember { mutableStateOf<Long?>(null) }
    var showCoverEditor by remember { mutableStateOf(false) }
    var showShareMusicDialog by remember { mutableStateOf(false) }

    // Filmstrip & Filter Thumbnails
    var filmstripFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    var filterThumbBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var videoCoverPreview by remember { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            filmstripFrames.forEach { if (!it.isRecycled) it.recycle() }
            filterThumbBitmap?.let { if (!it.isRecycled) it.recycle() }
            videoCoverPreview?.let { if (!it.isRecycled) it.recycle() }
        }
    }

    // Load thumbnails & filmstrip when selected URI changes
    LaunchedEffect(uiState.selectedUri, uiState.isVideoSelected) {
        val uri = uiState.selectedUri
        filmstripFrames.forEach { if (!it.isRecycled) it.recycle() }
        filmstripFrames = emptyList()
        filterThumbBitmap?.let { if (!it.isRecycled) it.recycle() }
        filterThumbBitmap = null

        if (uri == null) return@LaunchedEffect
        if (uiState.isVideoSelected) {
            val res = MediaEditExporter.extractFilmstripFrames(context, uri, frameCount = 8)
            filmstripFrames = res.frames
            filterThumbBitmap = MediaEditExporter.pickRepresentativeFrame(res.frames)
            if (res.durationMs > 0L) {
                onEditSpecChange { spec ->
                    val maxTrim = res.durationMs.coerceAtMost(30_000L)
                    spec.copy(
                        video = spec.video.copy(
                            durationMs = res.durationMs,
                            trimStartMs = 0L,
                            trimEndMs = maxTrim,
                            coverTimeMs = (res.durationMs / 4L).coerceAtMost(maxTrim)
                        )
                    )
                }
            }
        } else {
            filterThumbBitmap = withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.decodeOrientedBitmap(context, uri, maxDimension = 180) }.getOrNull()
            }
        }
    }

    // Refresh cover frame preview when in Share step for video
    LaunchedEffect(
        studioStep,
        uiState.selectedUri,
        uiState.isVideoSelected,
        uiState.editSpec.video.coverTimeMs,
        uiState.editSpec.video.customCoverUri,
        uiState.editSpec.filter,
        uiState.editSpec.adjustments
    ) {
        if (studioStep != StudioStep.SHARE || !uiState.isVideoSelected) return@LaunchedEffect
        val uri = uiState.selectedUri ?: return@LaunchedEffect
        val customUri = uiState.editSpec.video.customCoverUri
        val fresh = if (customUri != null) {
            withContext(Dispatchers.IO) {
                runCatching { ImageCompressor.decodeOrientedBitmap(context, customUri, maxDimension = 360) }.getOrNull()
            }
        } else {
            MediaEditExporter.extractStyledFramePreview(
                context = context,
                videoUri = uri,
                timeMs = uiState.editSpec.video.coverTimeMs,
                filter = uiState.editSpec.filter,
                adjustments = uiState.editSpec.adjustments
            )
        }
        val old = videoCoverPreview
        videoCoverPreview = fresh
        if (old != null && old !== fresh && !old.isRecycled) old.recycle()
    }

    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImageSelected(uri)
            studioStep = StudioStep.EDIT
        }
    }

    val multiPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(8)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImagesSelected(uris)
            studioStep = StudioStep.EDIT
        }
    }

    val customCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onEditSpecChange { it.copy(video = it.video.copy(customCoverUri = uri)) }
        }
    }

    BackHandler(enabled = studioStep != StudioStep.PICK && !uiState.isUploading) {
        when (studioStep) {
            StudioStep.SHARE -> studioStep = StudioStep.EDIT
            StudioStep.EDIT -> {
                onImageSelected(null)
                studioStep = StudioStep.PICK
            }
            StudioStep.PICK -> onBackClick()
        }
    }

    if (showShareMusicDialog) {
        StudioMusicPickerDialog(
            initialTitle = uiState.musicTitle,
            initialArtist = uiState.musicArtist,
            audioTracks = uiState.audioTracks,
            onDismiss = { showShareMusicDialog = false },
            onSelect = { t, a, u ->
                onMusicChange(t, a, u)
                showShareMusicDialog = false
            }
        )
    }

    when (studioStep) {
        StudioStep.PICK -> {
            StudioPickerStep(
                mode = uiState.studioMode,
                onModeSwitch = onModeChange,
                onClose = onBackClick,
                onPickMedia = {
                    singlePicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                },
                onPickCarousel = {
                    multiPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            )
        }

        StudioStep.EDIT -> {
            val previewUris = uiState.selectedUris.ifEmpty { listOfNotNull(uiState.selectedUri) }
            val spec = uiState.editSpec
            val composeColorMatrix = remember(spec.filter, spec.adjustments) {
                ColorMatrix(ColorGradingMath.buildColorMatrix(spec.filter, spec.adjustments).array)
            }
            val colorFilter = remember(composeColorMatrix) { ColorFilter.colorMatrix(composeColorMatrix) }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(StudioSurfaceDark)
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    IconButton(onClick = {
                        onImageSelected(null)
                        studioStep = StudioStep.PICK
                    }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Change Media",
                            tint = Color.White
                        )
                    }

                    StudioModePillSwitcher(
                        mode = uiState.studioMode,
                        lockToReel = uiState.isVideoSelected,
                        onSelect = onModeChange
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TextButton(onClick = onResetEdits) {
                            Text("Reset", color = Color(0xFFB4B4C4), fontSize = 12.5.sp)
                        }
                        Button(
                            onClick = {
                                isVideoPlaying = false
                                studioStep = StudioStep.SHARE
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = StudioAccentBlue),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text("Next →", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Cinema Stage
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color(0xFF060608))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val targetAspect = spec.transform.aspect.aspectFloat ?: if (uiState.isVideoSelected) 9f / 16f else 4f / 5f
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(targetAspect, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.Black)
                            .clipToBounds()
                            .pointerInput(uiState.isVideoSelected, spec.transform.zoom) {
                                if (!uiState.isVideoSelected) {
                                    detectTransformGestures { _, pan, zoomDelta, _ ->
                                        onEditSpecChange { cur ->
                                            val newZoom = (cur.transform.zoom * zoomDelta).coerceIn(1f, 2.5f)
                                            val maxOffset = ((newZoom - 1f) * 0.45f).coerceAtLeast(0.08f)
                                            val nx = (cur.transform.panX + pan.x / size.width.coerceAtLeast(1))
                                                .coerceIn(-maxOffset, maxOffset)
                                            val ny = (cur.transform.panY + pan.y / size.height.coerceAtLeast(1))
                                                .coerceIn(-maxOffset, maxOffset)
                                            cur.copy(
                                                transform = cur.transform.copy(
                                                    zoom = newZoom,
                                                    panX = nx,
                                                    panY = ny
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                            .clickable(enabled = uiState.isVideoSelected) {
                                isVideoPlaying = !isVideoPlaying
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        val mediaModifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val sx = (if (spec.transform.flipHorizontal) -1f else 1f) * spec.transform.zoom
                                scaleX = sx
                                scaleY = spec.transform.zoom
                                rotationZ = spec.transform.rotationDeg.toFloat()
                                translationX = spec.transform.panX * size.width
                                translationY = spec.transform.panY * size.height
                            }

                        if (uiState.isVideoSelected && uiState.selectedUri != null) {
                            StudioVideoStagePlayer(
                                videoUri = uiState.selectedUri.toString(),
                                filter = spec.filter,
                                adjustments = spec.adjustments,
                                speed = spec.video.speed,
                                muted = previewMuted || spec.video.muteOriginalAudio,
                                isPlaying = isVideoPlaying,
                                trimStartMs = spec.video.trimStartMs,
                                trimEndMs = spec.video.trimEndMs,
                                seekSignalMs = seekSignalMs,
                                onSeekConsumed = { seekSignalMs = null },
                                onPositionUpdate = { videoPositionMs = it },
                                onDurationReady = { dur ->
                                    if (spec.video.durationMs <= 0L && dur > 0L) {
                                        onEditSpecChange { cur ->
                                            cur.copy(
                                                video = cur.video.copy(
                                                    durationMs = dur,
                                                    trimEndMs = dur.coerceAtMost(30_000L)
                                                )
                                            )
                                        }
                                    }
                                },
                                cropFill = spec.transform.aspect != CropAspectRatio.ORIGINAL,
                                modifier = mediaModifier
                            )
                        } else if (previewUris.size == 1) {
                            AsyncImage(
                                model = previewUris.first(),
                                contentDescription = "Photo preview",
                                contentScale = if (spec.transform.aspect == CropAspectRatio.ORIGINAL) ContentScale.Fit else ContentScale.Crop,
                                colorFilter = colorFilter,
                                modifier = mediaModifier
                            )
                        } else if (previewUris.size > 1) {
                            val pagerState = rememberPagerState(pageCount = { previewUris.size })
                            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                                AsyncImage(
                                    model = previewUris[page],
                                    contentDescription = null,
                                    contentScale = if (spec.transform.aspect == CropAspectRatio.ORIGINAL) ContentScale.Fit else ContentScale.Crop,
                                    colorFilter = colorFilter,
                                    modifier = mediaModifier
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.Black.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = "${pagerState.currentPage + 1}/${previewUris.size}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                )
                            }
                        }

                        StudioVignetteOverlay(
                            strength = spec.adjustments.vignette,
                            modifier = Modifier.fillMaxSize()
                        )
                        StudioTextOverlayPreview(
                            overlay = spec.textOverlay,
                            modifier = Modifier.fillMaxSize()
                        )

                        // Format status badge
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xB80A0A0E),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Text(
                                text = if (uiState.isVideoSelected) {
                                    "REEL • ${formatStudioTime(spec.video.durationMs)}"
                                } else {
                                    val prefix = if (previewUris.size > 1) "CAROUSEL ${previewUris.size}" else "PHOTO"
                                    "$prefix • ${spec.transform.aspect.label}"
                                },
                                color = Color(0xFFE4E4EC),
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (uiState.isVideoSelected) {
                    StudioTransportBar(
                        isPlaying = isVideoPlaying,
                        muted = previewMuted || spec.video.muteOriginalAudio,
                        currentMs = videoPositionMs,
                        durationMs = spec.video.durationMs.coerceAtLeast(1000L),
                        speed = spec.video.speed,
                        onTogglePlay = { isVideoPlaying = !isVideoPlaying },
                        onToggleMute = { previewMuted = !previewMuted }
                    )
                }

                // Active Tool Inspector + Bottom Dock
                Surface(color = StudioPanelDark, modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp, bottom = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp)
                        ) {
                            when (activeTab) {
                                StudioDockTab.ADJUST -> StudioAdjustPanel(
                                    adjustments = spec.adjustments,
                                    selectedParam = selectedAdjustParam,
                                    onSelectParam = { selectedAdjustParam = it },
                                    onValueChange = { param, value ->
                                        onEditSpecChange { it.copy(adjustments = it.adjustments.withParam(param, value)) }
                                    }
                                )
                                StudioDockTab.FILTER -> StudioFilterStrip(
                                    selectedFilter = spec.filter,
                                    previewBitmap = filterThumbBitmap,
                                    mediaUri = uiState.selectedUri,
                                    isVideo = uiState.isVideoSelected,
                                    onSelectFilter = { preset ->
                                        onEditSpecChange { it.copy(filter = preset) }
                                    }
                                )
                                StudioDockTab.CROP -> StudioCropTransformPanel(
                                    transform = spec.transform,
                                    showAspectOptions = !uiState.isVideoSelected,
                                    onAspectChange = { ar ->
                                        onEditSpecChange { it.copy(transform = it.transform.copy(aspect = ar)) }
                                    },
                                    onRotateClick = {
                                        onEditSpecChange {
                                            it.copy(transform = it.transform.copy(rotationDeg = (it.transform.rotationDeg + 90) % 360))
                                        }
                                    },
                                    onFlipClick = {
                                        onEditSpecChange {
                                            it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal))
                                        }
                                    },
                                    onZoomChange = { z ->
                                        onEditSpecChange { it.copy(transform = it.transform.copy(zoom = z)) }
                                    }
                                )
                                StudioDockTab.TRIM -> StudioVideoTrimTimelinePanel(
                                    frames = filmstripFrames,
                                    durationMs = spec.video.durationMs.coerceAtLeast(1000L),
                                    currentPosMs = videoPositionMs,
                                    trimStartMs = spec.video.trimStartMs,
                                    trimEndMs = spec.video.trimEndMs,
                                    onSeekMs = { seekSignalMs = it },
                                    onTrimChange = { s, e ->
                                        onEditSpecChange {
                                            val clampedCover = it.video.coverTimeMs.coerceIn(s, e)
                                            it.copy(video = it.video.copy(trimStartMs = s, trimEndMs = e, coverTimeMs = clampedCover))
                                        }
                                    }
                                )
                                StudioDockTab.SPEED -> StudioVideoSpeedPanel(
                                    speed = spec.video.speed,
                                    onSelectSpeed = { spd ->
                                        onEditSpecChange { it.copy(video = it.video.copy(speed = spd)) }
                                    }
                                )
                                StudioDockTab.AUDIO -> StudioAudioPanel(
                                    musicTitle = uiState.musicTitle,
                                    musicArtist = uiState.musicArtist,
                                    isVideo = uiState.isVideoSelected,
                                    muteOriginalAudio = spec.video.muteOriginalAudio,
                                    audioTracks = uiState.audioTracks,
                                    onPickMusic = onMusicChange,
                                    onToggleMuteOriginal = {
                                        onEditSpecChange {
                                            it.copy(video = it.video.copy(muteOriginalAudio = !it.video.muteOriginalAudio))
                                        }
                                    },
                                    onResetAudio = {
                                        onMusicChange("", "", "")
                                        onEditSpecChange { it.copy(video = it.video.copy(muteOriginalAudio = false)) }
                                    }
                                )
                                StudioDockTab.TEXT -> StudioTextOverlayPanel(
                                    overlay = spec.textOverlay,
                                    onChange = { nextOverlay ->
                                        onEditSpecChange { it.copy(textOverlay = nextOverlay) }
                                    }
                                )
                            }
                        }

                        HorizontalDivider(
                            color = Color(0xFF23232E),
                            modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                        )

                        // Bottom Monochrome Icon Dock
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            StudioDockTab.entries
                                .filter { !it.videoOnly || uiState.isVideoSelected }
                                .forEach { tab ->
                                    val selected = activeTab == tab
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { activeTab = tab }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                    ) {
                                        Icon(
                                            imageVector = tab.icon,
                                            contentDescription = tab.label,
                                            tint = if (selected) StudioAccentBlue else Color(0xFFA0A0B0),
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.height(3.dp))
                                        Text(
                                            text = tab.label,
                                            color = if (selected) StudioAccentBlue else Color(0xFFA0A0B0),
                                            fontSize = 10.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                        }
                    }
                }
            }
        }

        StudioStep.SHARE -> {
            val isReelShare = uiState.studioMode == StudioMode.REEL || uiState.isVideoSelected
            val spec = uiState.editSpec
            val composeColorMatrix = remember(spec.filter, spec.adjustments) {
                ColorMatrix(ColorGradingMath.buildColorMatrix(spec.filter, spec.adjustments).array)
            }

            Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                TopAppBar(
                    title = {
                        Text(
                            text = if (isReelShare) strings.createReelTitle else strings.createPostTitle,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    windowInsets = WindowInsets(0),
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    navigationIcon = {
                        IconButton(onClick = { if (!uiState.isUploading) studioStep = StudioStep.EDIT }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Editor")
                        }
                    }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Cover + Caption Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Box(
                            modifier = Modifier
                                .width(98.dp)
                                .height(132.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Color.Black)
                                .clickable(enabled = uiState.isVideoSelected) {
                                    showCoverEditor = !showCoverEditor
                                }
                        ) {
                            if (uiState.isVideoSelected) {
                                val bmp = videoCoverPreview
                                if (bmp != null && !bmp.isRecycled) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Reel cover",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            } else {
                                AsyncImage(
                                    model = uiState.selectedUri,
                                    contentDescription = "Post preview",
                                    contentScale = ContentScale.Crop,
                                    colorFilter = ColorFilter.colorMatrix(composeColorMatrix),
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            if (uiState.isVideoSelected) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = Color.Black.copy(alpha = 0.72f),
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(6.dp)
                                ) {
                                    Text(
                                        text = "Edit cover",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = uiState.caption,
                                onValueChange = onCaptionChange,
                                label = { Text(strings.captionHint) },
                                minLines = 3,
                                maxLines = 5,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("#picxora", "#trending", "#viral", "#explore", "#reels").forEach { tag ->
                                    AssistChip(
                                        onClick = {
                                            if (!uiState.caption.contains(tag)) {
                                                val next = if (uiState.caption.isBlank()) "$tag " else "${uiState.caption.trim()} $tag"
                                                onCaptionChange(next)
                                            }
                                        },
                                        label = { Text(tag, fontSize = 11.sp) }
                                    )
                                }
                            }
                        }
                    }

                    // Cover Frame Scrubber Card for Video
                    if (showCoverEditor && uiState.isVideoSelected) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Select Reel Cover", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (spec.video.customCoverUri != null) {
                                            TextButton(onClick = {
                                                onEditSpecChange { it.copy(video = it.video.copy(customCoverUri = null)) }
                                            }) { Text("Use Frame") }
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                customCoverPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                            },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                        ) { Text("Gallery", fontSize = 12.sp) }
                                    }
                                }
                                val trimStart = spec.video.trimStartMs.toFloat()
                                val trimEnd = spec.video.trimEndMs.coerceAtLeast(spec.video.trimStartMs + 500L).toFloat()
                                Text(
                                    text = "Frame at ${formatStudioTime(spec.video.coverTimeMs)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Slider(
                                    value = spec.video.coverTimeMs.toFloat().coerceIn(trimStart, trimEnd),
                                    onValueChange = { ms ->
                                        onEditSpecChange {
                                            it.copy(video = it.video.copy(coverTimeMs = ms.toLong(), customCoverUri = null))
                                        }
                                    },
                                    valueRange = trimStart..trimEnd
                                )
                            }
                        }
                    }

                    // Location Card
                    OutlinedTextField(
                        value = uiState.location,
                        onValueChange = onLocationChange,
                        label = { Text(strings.locationHint) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("Jaipur, India", "Mumbai, India", "Delhi, India", "Bengaluru, India").forEach { city ->
                            FilterChip(
                                selected = uiState.location == city,
                                onClick = { onLocationChange(city) },
                                label = { Text(city.substringBefore(","), fontSize = 11.5.sp) }
                            )
                        }
                    }

                    // Music & Tag People Card
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (uiState.musicTitle.isNotBlank()) {
                                        "🎵 ${uiState.musicTitle}${if (uiState.musicArtist.isNotBlank()) " · ${uiState.musicArtist}" else ""}"
                                    } else {
                                        "🎵 Original Audio"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(onClick = { showShareMusicDialog = true }) {
                                    Text(if (uiState.musicTitle.isBlank()) "Add Music" else "Change", fontSize = 12.sp)
                                }
                            }
                            OutlinedTextField(
                                value = uiState.taggedUsers,
                                onValueChange = onTaggedUsersChange,
                                label = { Text("Tag people (@username)") },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    // Publishing Options
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("Publishing Options", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = uiState.audience == "everyone",
                                    onClick = { onAudienceChange("everyone") },
                                    label = { Text("Everyone") }
                                )
                                FilterChip(
                                    selected = uiState.audience == "followers",
                                    onClick = { onAudienceChange("followers") },
                                    label = { Text("Followers Only") }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Hide like count", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = uiState.hideLikeCount, onCheckedChange = { onToggleHideLikes() })
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Hide share count", style = MaterialTheme.typography.bodyMedium)
                                Switch(checked = uiState.hideShareCount, onCheckedChange = { onToggleHideShares() })
                            }
                            if (isReelShare) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Allow Remix", style = MaterialTheme.typography.bodyMedium)
                                    Switch(checked = uiState.allowRemix, onCheckedChange = { onToggleAllowRemix() })
                                }
                            }
                        }
                    }

                    Text(
                        text = if (uiState.isVideoSelected) {
                            "Export: MP4 H.265 · 720×1280 · 30fps + WebP 360px Cover"
                        } else {
                            "Export: WebP 1080px Q80 + WebP 360px Thumb (20–40KB)"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (uiState.error != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = uiState.error,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                            )
                        }
                    }

                    PicxoraGradientButton(
                        text = when {
                            uiState.isUploading -> uiState.uploadProgressLabel.ifBlank { strings.uploading }
                            isReelShare -> strings.shareReel
                            else -> strings.sharePost
                        },
                        onClick = onShareClick,
                        enabled = uiState.selectedUri != null && !uiState.isUploading,
                        isLoading = uiState.isUploading,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioPickerStep(
    mode: StudioMode,
    onModeSwitch: (StudioMode) -> Unit,
    onClose: () -> Unit,
    onPickMedia: () -> Unit,
    onPickCarousel: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioSurfaceDark)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
            }
            StudioModePillSwitcher(mode = mode, lockToReel = false, onSelect = onModeSwitch)
            Spacer(Modifier.width(40.dp))
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF1D2671), StudioAccentBlue, Color(0xFF833AB4))
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (mode == StudioMode.REEL) Icons.Outlined.VideoLibrary else Icons.Outlined.Collections,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(38.dp)
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = if (mode == StudioMode.REEL) "Picxora Reels Studio" else "Picxora Photo Studio",
                color = Color.White,
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (mode == StudioMode.REEL) {
                    "Color-grade, crop, rotate, trim timeline, adjust speed, overlay text & export in 720p H.265."
                } else {
                    "Apply filters, exposure & warmth, crop/rotate, add text overlays & export crisp WebP 1080px."
                },
                color = Color(0xFFA0A0B2),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp
            )
            Spacer(Modifier.height(24.dp))
            Button(
                onClick = onPickMedia,
                colors = ButtonDefaults.buttonColors(containerColor = StudioAccentBlue),
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 28.dp, vertical = 13.dp)
            ) {
                Text(
                    text = if (mode == StudioMode.REEL) "Select Video or Photo" else "Open Gallery Editor",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
            if (mode == StudioMode.POST) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onPickCarousel,
                    shape = RoundedCornerShape(999.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF343444))
                ) {
                    Text("Pick Carousel (1–8 Photos)", color = Color(0xFFD6D6E4), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun StudioModePillSwitcher(
    mode: StudioMode,
    lockToReel: Boolean,
    onSelect: (StudioMode) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color(0xFF1A1A22)
    ) {
        Row(modifier = Modifier.padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            if (!lockToReel) {
                val postActive = mode == StudioMode.POST
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (postActive) StudioAccentBlue else Color.Transparent,
                    modifier = Modifier.clickable { onSelect(StudioMode.POST) }
                ) {
                    Text(
                        text = "POST",
                        color = if (postActive) Color.White else Color(0xFF9A9AA8),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
            val reelActive = mode == StudioMode.REEL || lockToReel
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (reelActive) StudioAccentBlue else Color.Transparent,
                modifier = Modifier.clickable { onSelect(StudioMode.REEL) }
            ) {
                Text(
                    text = "REEL",
                    color = if (reelActive) Color.White else Color(0xFF9A9AA8),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}
