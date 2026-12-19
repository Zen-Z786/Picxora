package com.picxora.app.ui.components

import android.graphics.Bitmap
import android.net.Uri
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.picxora.app.R
import com.picxora.app.data.model.AudioTrackDto
import com.picxora.app.media.editor.AdjustParam
import com.picxora.app.media.editor.ColorAdjustments
import com.picxora.app.media.editor.ColorGradingMath
import com.picxora.app.media.editor.CropAspectRatio
import com.picxora.app.media.editor.StudioFilterPreset
import com.picxora.app.media.editor.TextOverlaySpec
import com.picxora.app.media.editor.TextOverlayStyle
import com.picxora.app.media.editor.TransformSpec
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

val StudioAccentBlue = Color(0xFF0095F6)
val StudioSurfaceDark = Color(0xFF0C0C10)
val StudioPanelDark = Color(0xFF15151C)
val StudioChipDark = Color(0xFF22222C)

val StudioTextColorPalette = listOf(
    0xFFFFFFFFL,
    0xFFFFD60AL,
    0xFFFF3B30L,
    0xFF0095F6L,
    0xFF34C759L,
    0xFFAF52DEL,
    0xFF000000L
)

fun formatStudioTime(ms: Long): String {
    val totalTenths = (ms.coerceAtLeast(0L) / 100L)
    val secs = (totalTenths / 10L) % 60L
    val mins = totalTenths / 600L
    val tenths = totalTenths % 10L
    return String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
}

@Composable
fun StudioVignetteOverlay(strength: Float, modifier: Modifier = Modifier) {
    if (strength <= 1f) return
    val alpha = (strength / 80f * 0.82f).coerceIn(0f, 0.88f)
    Box(
        modifier = modifier.background(
            Brush.radialGradient(
                0.45f to Color.Transparent,
                0.78f to Color.Black.copy(alpha = alpha * 0.4f),
                1.0f to Color.Black.copy(alpha = alpha)
            )
        )
    )
}

@Composable
fun StudioTextOverlayPreview(
    overlay: TextOverlaySpec,
    modifier: Modifier = Modifier
) {
    val text = overlay.text.trim()
    if (text.isEmpty()) return

    val alignmentBias = when (overlay.position.fraction) {
        in 0f..0.3f -> Alignment.TopCenter
        in 0.7f..1f -> Alignment.BottomCenter
        else -> Alignment.Center
    }
    val verticalPadding = when (overlay.position.fraction) {
        in 0f..0.3f -> PaddingValues(top = 48.dp, start = 20.dp, end = 20.dp)
        in 0.7f..1f -> PaddingValues(bottom = 52.dp, start = 20.dp, end = 20.dp)
        else -> PaddingValues(horizontal = 20.dp)
    }

    val fgColor = Color(overlay.colorHex)
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(verticalPadding),
        contentAlignment = alignmentBias
    ) {
        when (overlay.style) {
            TextOverlayStyle.BOX -> {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xBE0E0E12)
                ) {
                    Text(
                        text = text,
                        color = fgColor,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
            }
            TextOverlayStyle.NEON -> {
                Text(
                    text = text,
                    color = fgColor,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        shadow = Shadow(
                            color = fgColor,
                            offset = Offset.Zero,
                            blurRadius = 22f
                        )
                    )
                )
            }
            TextOverlayStyle.OUTLINE -> {
                Box(contentAlignment = Alignment.Center) {
                    listOf(
                        Offset(-2f, -2f),
                        Offset(2f, -2f),
                        Offset(-2f, 2f),
                        Offset(2f, 2f)
                    ).forEach { off ->
                        Text(
                            text = text,
                            color = Color.Black,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.offset(x = off.x.dp / 2f, y = off.y.dp / 2f)
                        )
                    }
                    Text(
                        text = text,
                        color = fgColor,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center
                    )
                }
            }
            TextOverlayStyle.CLEAN -> {
                Text(
                    text = text,
                    color = fgColor,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    style = TextStyle(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.85f),
                            offset = Offset(0f, 3f),
                            blurRadius = 8f
                        )
                    )
                )
            }
        }
    }
}

@Composable
fun StudioAdjustPanel(
    adjustments: ColorAdjustments,
    selectedParam: AdjustParam,
    onSelectParam: (AdjustParam) -> Unit,
    onValueChange: (AdjustParam, Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AdjustParam.entries.forEach { param ->
                val active = param == selectedParam
                val valNum = adjustments.valueOf(param).roundToInt()
                val modified = valNum != 0
                StudioPillChip(
                    label = if (modified) "${param.label} ($valNum)" else param.label,
                    selected = active,
                    highlightBorder = modified && !active,
                    onClick = { onSelectParam(param) }
                )
            }
        }

        val currentVal = adjustments.valueOf(selectedParam)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = selectedParam.label,
                color = Color(0xFFA0A0B0),
                fontSize = 11.5.sp,
                modifier = Modifier.width(68.dp)
            )
            Slider(
                value = currentVal,
                onValueChange = { onValueChange(selectedParam, it) },
                valueRange = selectedParam.min..selectedParam.max,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = StudioAccentBlue,
                    inactiveTrackColor = Color(0xFF2D2D38)
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = currentVal.roundToInt().toString(),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier
                    .width(32.dp)
                    .clickable { onValueChange(selectedParam, 0f) },
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
fun StudioFilterStrip(
    selectedFilter: StudioFilterPreset,
    previewBitmap: Bitmap?,
    mediaUri: Uri? = null,
    isVideo: Boolean = false,
    onSelectFilter: (StudioFilterPreset) -> Unit
) {
    val context = LocalContext.current
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(horizontal = 2.dp)
    ) {
        items(StudioFilterPreset.entries, key = { it.id }) { preset ->
            val selected = preset == selectedFilter
            val matrix = remember(preset) {
                ColorMatrix(ColorGradingMath.buildColorMatrix(preset, ColorAdjustments()).array)
            }
            val colorFilter = remember(matrix) { ColorFilter.colorMatrix(matrix) }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onSelectFilter(preset) }
                    .padding(2.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(60.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF4F46E5), Color(0xFFEC4899), Color(0xFFF59E0B))
                            )
                        )
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) StudioAccentBlue else Color(0xFF2C2C38),
                            shape = RoundedCornerShape(10.dp)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        !isVideo && mediaUri != null -> {
                            AsyncImage(
                                model = remember(mediaUri) {
                                    ImageRequest.Builder(context)
                                        .data(mediaUri)
                                        .size(180)
                                        .allowHardware(false)
                                        .build()
                                },
                                contentDescription = preset.label,
                                contentScale = ContentScale.Crop,
                                colorFilter = colorFilter,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        previewBitmap != null && !previewBitmap.isRecycled -> {
                            Image(
                                bitmap = previewBitmap.asImageBitmap(),
                                contentDescription = preset.label,
                                contentScale = ContentScale.Crop,
                                colorFilter = colorFilter,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        else -> {
                            // Color-graded mood swatch fallback until frame decodes
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                Color(0xFF2563EB),
                                                Color(0xFFDB2777),
                                                Color(0xFFF59E0B)
                                            )
                                        )
                                    )
                            ) {
                                Text(
                                    text = preset.label.take(3).uppercase(),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    modifier = Modifier.align(Alignment.Center)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = preset.label,
                    color = if (selected) StudioAccentBlue else Color(0xFFB4B4C2),
                    fontSize = 10.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
fun StudioCropTransformPanel(
    transform: TransformSpec,
    showAspectOptions: Boolean = true,
    onAspectChange: (CropAspectRatio) -> Unit,
    onRotateClick: () -> Unit,
    onFlipClick: () -> Unit,
    onZoomChange: (Float) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showAspectOptions) {
                CropAspectRatio.entries.forEach { aspect ->
                    StudioPillChip(
                        label = aspect.label,
                        selected = transform.aspect == aspect,
                        onClick = { onAspectChange(aspect) }
                    )
                }
            }
            StudioPillChip(
                label = "Rotate ${transform.rotationDeg}°",
                selected = transform.rotationDeg % 360 != 0,
                icon = {
                    Icon(
                        Icons.Default.RotateRight,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = Color.White
                    )
                },
                onClick = onRotateClick
            )
            StudioPillChip(
                label = "Flip",
                selected = transform.flipHorizontal,
                icon = {
                    Icon(
                        Icons.Default.Flip,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = Color.White
                    )
                },
                onClick = onFlipClick
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Zoom", color = Color(0xFFA0A0B0), fontSize = 11.5.sp, modifier = Modifier.width(42.dp))
            Slider(
                value = transform.zoom,
                onValueChange = onZoomChange,
                valueRange = 1f..2.5f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = StudioAccentBlue,
                    inactiveTrackColor = Color(0xFF2D2D38)
                ),
                modifier = Modifier.weight(1f)
            )
            Text(
                text = String.format(Locale.US, "%.1f×", transform.zoom),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                modifier = Modifier.width(38.dp),
                textAlign = TextAlign.End
            )
        }
    }
}

@Composable
fun StudioTextOverlayPanel(
    overlay: TextOverlaySpec,
    onChange: (TextOverlaySpec) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = overlay.text,
                onValueChange = { if (it.length <= 80) onChange(overlay.copy(text = it)) },
                placeholder = { Text("Add headline or caption overlay...", fontSize = 12.5.sp) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = StudioAccentBlue,
                    unfocusedBorderColor = Color(0xFF323240),
                    focusedContainerColor = Color(0xFF1C1C24),
                    unfocusedContainerColor = Color(0xFF1C1C24)
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            )
            StudioPillChip(
                label = overlay.position.label,
                selected = false,
                onClick = { onChange(overlay.copy(position = overlay.position.next())) }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            TextOverlayStyle.entries.forEach { st ->
                StudioPillChip(
                    label = st.label,
                    selected = overlay.style == st,
                    onClick = { onChange(overlay.copy(style = st)) }
                )
            }
            Spacer(Modifier.width(4.dp))
            StudioTextColorPalette.forEach { hex ->
                val selected = overlay.colorHex == hex
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) StudioAccentBlue else Color.White.copy(alpha = 0.5f),
                            shape = CircleShape
                        )
                        .clickable { onChange(overlay.copy(colorHex = hex)) }
                )
            }
        }
    }
}

@Composable
fun StudioVideoSpeedPanel(
    speed: Float,
    onSelectSpeed: (Float) -> Unit
) {
    val speeds = listOf(0.5f to "0.5×", 0.75f to "0.75×", 1f to "1.0× Normal", 1.5f to "1.5×", 2f to "2.0×")
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Playback Speed", color = Color(0xFFA0A0B0), fontSize = 12.sp)
            Text(
                text = String.format(Locale.US, "%.2g×", speed),
                color = StudioAccentBlue,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            speeds.forEach { (spd, label) ->
                StudioPillChip(
                    label = label,
                    selected = kotlin.math.abs(speed - spd) < 0.05f,
                    onClick = { onSelectSpeed(spd) }
                )
            }
        }
    }
}

@Composable
fun StudioVideoTrimTimelinePanel(
    frames: List<Bitmap>,
    durationMs: Long,
    currentPosMs: Long,
    trimStartMs: Long,
    trimEndMs: Long,
    onSeekMs: (Long) -> Unit,
    onTrimChange: (Long, Long) -> Unit
) {
    val safeDur = durationMs.coerceAtLeast(1000L)
    val clampedEnd = trimEndMs.coerceIn((trimStartMs + 500L).coerceAtMost(safeDur), safeDur)
    var boxWidthPx by remember { mutableStateOf(1) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Trim: ${formatStudioTime(trimStartMs)} – ${formatStudioTime(clampedEnd)}",
                color = StudioAccentBlue,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StudioPillChip(
                    label = "Set In",
                    selected = false,
                    onClick = {
                        val nextIn = currentPosMs.coerceIn(0L, (clampedEnd - 500L).coerceAtLeast(0L))
                        onTrimChange(nextIn, clampedEnd)
                    }
                )
                StudioPillChip(
                    label = "Set Out",
                    selected = false,
                    onClick = {
                        val nextOut = currentPosMs.coerceIn((trimStartMs + 500L).coerceAtMost(safeDur), safeDur)
                        onTrimChange(trimStartMs, nextOut)
                    }
                )
            }
        }

        // Visual NLE Filmstrip with active trim bracket + playhead
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF1A1A22))
                .onSizeChanged { boxWidthPx = it.width.coerceAtLeast(1) }
                .pointerInput(safeDur, trimStartMs, clampedEnd) {
                    detectTapGestures { offset ->
                        val ratio = (offset.x / boxWidthPx.toFloat()).coerceIn(0f, 1f)
                        val target = (ratio * safeDur).toLong().coerceIn(trimStartMs, clampedEnd)
                        onSeekMs(target)
                    }
                }
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                if (frames.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF22222C)))
                } else {
                    frames.forEach { bmp ->
                        if (!bmp.isRecycled) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }

            // Shaded trim window + white playhead
            Canvas(modifier = Modifier.fillMaxSize()) {
                val startX = (trimStartMs.toFloat() / safeDur) * size.width
                val endX = (clampedEnd.toFloat() / safeDur) * size.width
                val playX = (currentPosMs.coerceIn(0L, safeDur).toFloat() / safeDur) * size.width

                if (startX > 0f) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.62f),
                        topLeft = Offset.Zero,
                        size = androidx.compose.ui.geometry.Size(startX, size.height)
                    )
                }
                if (endX < size.width) {
                    drawRect(
                        color = Color.Black.copy(alpha = 0.62f),
                        topLeft = Offset(endX, 0f),
                        size = androidx.compose.ui.geometry.Size(size.width - endX, size.height)
                    )
                }
                drawRect(
                    color = StudioAccentBlue,
                    topLeft = Offset(startX, 0f),
                    size = androidx.compose.ui.geometry.Size((endX - startX).coerceAtLeast(4f), size.height),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3.dp.toPx())
                )
                drawLine(
                    color = Color.White,
                    start = Offset(playX, 0f),
                    end = Offset(playX, size.height),
                    strokeWidth = 2.5.dp.toPx()
                )
            }
        }

        RangeSlider(
            value = trimStartMs.toFloat()..clampedEnd.toFloat(),
            onValueChange = { range ->
                val newStart = range.start.toLong().coerceAtLeast(0L)
                val newEnd = range.endInclusive.toLong().coerceAtLeast((newStart + 500L).coerceAtMost(safeDur))
                onTrimChange(newStart, newEnd)
            },
            valueRange = 0f..safeDur.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = StudioAccentBlue,
                inactiveTrackColor = Color(0xFF2D2D38)
            )
        )
    }
}

@Composable
fun StudioAudioPanel(
    musicTitle: String,
    musicArtist: String,
    isVideo: Boolean,
    muteOriginalAudio: Boolean,
    audioTracks: List<AudioTrackDto>,
    onPickMusic: (title: String, artist: String, url: String) -> Unit,
    onToggleMuteOriginal: () -> Unit,
    onResetAudio: () -> Unit
) {
    var showSheet by remember { mutableStateOf(false) }

    if (showSheet) {
        StudioMusicPickerDialog(
            initialTitle = musicTitle,
            initialArtist = musicArtist,
            audioTracks = audioTracks,
            onDismiss = { showSheet = false },
            onSelect = { t, a, u ->
                onPickMusic(t, a, u)
                showSheet = false
            }
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (musicTitle.isNotBlank()) "🎵 $musicTitle" else "Track: Original Audio",
                color = StudioAccentBlue,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (musicTitle.isNotBlank() || muteOriginalAudio) {
                StudioPillChip(label = "Reset", selected = false, onClick = onResetAudio)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = { showSheet = true },
                colors = ButtonDefaults.buttonColors(containerColor = StudioChipDark),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.MusicNote, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Music Library", fontSize = 12.sp)
            }
            if (isVideo) {
                Button(
                    onClick = onToggleMuteOriginal,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (muteOriginalAudio) Color(0xFF7F1D1D) else StudioChipDark
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        if (muteOriginalAudio) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (muteOriginalAudio) "Orig: MUTED" else "Orig: ON",
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}

@Composable
fun StudioMusicPickerDialog(
    initialTitle: String,
    initialArtist: String,
    audioTracks: List<AudioTrackDto>,
    onDismiss: () -> Unit,
    onSelect: (title: String, artist: String, url: String) -> Unit
) {
    var customTitle by remember { mutableStateOf(initialTitle) }
    var customArtist by remember { mutableStateOf(initialArtist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Music Track", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (audioTracks.isNotEmpty()) {
                    Text("Trending Audio", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    audioTracks.take(5).forEach { track ->
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(track.title, track.artist, track.audioUrl) }
                        ) {
                            Text(
                                text = "🎵 ${track.title} · ${track.artist}",
                                modifier = Modifier.padding(10.dp),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = customTitle,
                    onValueChange = { customTitle = it },
                    label = { Text("Song Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customArtist,
                    onValueChange = { customArtist = it },
                    label = { Text("Artist Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSelect(customTitle.trim(), customArtist.trim(), "") }) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = { onSelect("", "", "") }) { Text("Clear") }
        }
    )
}

@Composable
fun StudioPillChip(
    label: String,
    selected: Boolean,
    highlightBorder: Boolean = false,
    icon: (@Composable () -> Unit)? = null,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (selected) StudioAccentBlue else StudioChipDark,
        border = if (highlightBorder) androidx.compose.foundation.BorderStroke(1.dp, StudioAccentBlue) else null,
        modifier = Modifier.clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            icon?.invoke()
            Text(
                text = label,
                color = Color.White,
                fontSize = 11.5.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun StudioVideoStagePlayer(
    videoUri: String,
    filter: StudioFilterPreset,
    adjustments: ColorAdjustments,
    speed: Float,
    muted: Boolean,
    isPlaying: Boolean,
    trimStartMs: Long,
    trimEndMs: Long,
    seekSignalMs: Long?,
    onSeekConsumed: () -> Unit,
    onPositionUpdate: (Long) -> Unit,
    onDurationReady: (Long) -> Unit,
    cropFill: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glMatrixRef = remember {
        object {
            @Volatile
            var matrix: FloatArray = ColorGradingMath.toOpenGlMatrix4x4(
                ColorGradingMath.buildColorMatrix(StudioFilterPreset.ORIGINAL, ColorAdjustments())
            )
        }
    }

    LaunchedEffect(filter, adjustments) {
        glMatrixRef.matrix = ColorGradingMath.toOpenGlMatrix4x4(
            ColorGradingMath.buildColorMatrix(filter, adjustments)
        )
    }

    val exoPlayer = remember(videoUri) {
        ExoPlayer.Builder(context).build().apply {
            runCatching {
                setVideoEffects(listOf(RgbMatrix { _, _ -> glMatrixRef.matrix }))
            }
            setMediaItem(MediaItem.fromUri(videoUri))
            repeatMode = Player.REPEAT_MODE_ONE
            prepare()
        }
    }

    LaunchedEffect(exoPlayer, isPlaying, muted, speed) {
        exoPlayer.playWhenReady = isPlaying
        exoPlayer.volume = if (muted) 0f else 1f
        exoPlayer.setPlaybackSpeed(speed.coerceIn(0.5f, 2f))
    }

    LaunchedEffect(seekSignalMs) {
        if (seekSignalMs != null) {
            exoPlayer.seekTo(seekSignalMs.coerceAtLeast(0L))
            onSeekConsumed()
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && exoPlayer.duration > 0L) {
                    onDurationReady(exoPlayer.duration)
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    LaunchedEffect(exoPlayer, trimStartMs, trimEndMs) {
        while (true) {
            val pos = exoPlayer.currentPosition
            onPositionUpdate(pos)
            if (trimEndMs > trimStartMs + 200L && (pos >= trimEndMs || pos < trimStartMs)) {
                exoPlayer.seekTo(trimStartMs)
            }
            delay(65L)
        }
    }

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
            view.resizeMode = if (cropFill) {
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            } else {
                AspectRatioFrameLayout.RESIZE_MODE_FIT
            }
        },
        modifier = modifier.clipToBounds()
    )
}

@Composable
fun StudioTransportBar(
    isPlaying: Boolean,
    muted: Boolean,
    currentMs: Long,
    durationMs: Long,
    speed: Float,
    onTogglePlay: () -> Unit,
    onToggleMute: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0A0A0F))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = onTogglePlay, modifier = Modifier.size(30.dp)) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }
            Text(
                text = "${formatStudioTime(currentMs)} / ${formatStudioTime(durationMs)}",
                color = Color(0xFFD0D0DC),
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StudioPillChip(
                label = if (muted) "Muted" else "Sound",
                selected = !muted,
                icon = {
                    Icon(
                        if (muted) Icons.Default.VolumeOff else Icons.Default.VolumeUp,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(13.dp)
                    )
                },
                onClick = onToggleMute
            )
            Surface(shape = RoundedCornerShape(6.dp), color = StudioChipDark) {
                Text(
                    text = String.format(Locale.US, "%.2g×", speed),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}
