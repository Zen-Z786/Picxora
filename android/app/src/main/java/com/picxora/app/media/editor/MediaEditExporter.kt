package com.picxora.app.media.editor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.picxora.app.data.local.ImageCompressor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class VideoFilmstripResult(
    val durationMs: Long,
    val frames: List<Bitmap>
)

object MediaEditExporter {

    suspend fun bakeEditedPhotoToCacheUri(
        context: Context,
        sourceUri: Uri,
        spec: MediaEditSpec,
        storyBlurBackdrop: Boolean = false
    ): Uri = withContext(Dispatchers.IO) {
        if (!spec.hasAnyVisualEdit &&
            !storyBlurBackdrop &&
            spec.transform.aspect == CropAspectRatio.ORIGINAL
        ) {
            return@withContext sourceUri
        }

        val src = ImageCompressor.decodeOrientedBitmap(context, sourceUri, maxDimension = 1440)
        try {
            val (outW, outH) = resolveOutputSize(src.width, src.height, spec.transform.aspect)
            val canvasBmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(canvasBmp)
                canvas.drawColor(Color.BLACK)

                val colorFilter = ColorMatrixColorFilter(
                    ColorGradingMath.buildColorMatrix(spec.filter, spec.adjustments)
                )

                if (storyBlurBackdrop || spec.transform.aspect == CropAspectRatio.ORIGINAL) {
                    drawBlurredBackdrop(canvas, src, outW, outH, colorFilter)
                }

                // Foreground transformed + color-graded photo
                val fgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    this.colorFilter = colorFilter
                }
                val imgAspect = src.width.toFloat() / src.height.coerceAtLeast(1)
                val boxAspect = outW.toFloat() / outH.coerceAtLeast(1)
                val drawW: Float
                val drawH: Float
                val useContain = storyBlurBackdrop || spec.transform.aspect == CropAspectRatio.ORIGINAL
                if (useContain) {
                    if (imgAspect > boxAspect) {
                        drawW = outW.toFloat()
                        drawH = drawW / imgAspect
                    } else {
                        drawH = outH.toFloat()
                        drawW = drawH * imgAspect
                    }
                } else {
                    if (imgAspect > boxAspect) {
                        drawH = outH.toFloat()
                        drawW = drawH * imgAspect
                    } else {
                        drawW = outW.toFloat()
                        drawH = drawW / imgAspect
                    }
                }

                canvas.save()
                canvas.translate(
                    outW / 2f + spec.transform.panX * outW,
                    outH / 2f + spec.transform.panY * outH
                )
                canvas.rotate(spec.transform.rotationDeg.toFloat())
                val sx = (if (spec.transform.flipHorizontal) -1f else 1f) * spec.transform.zoom
                val sy = spec.transform.zoom
                canvas.scale(sx, sy)
                val dstRect = RectF(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
                canvas.drawBitmap(src, null, dstRect, fgPaint)
                canvas.restore()

                drawVignette(canvas, outW, outH, spec.adjustments.vignette)
                drawTextOverlay(canvas, outW, outH, spec.textOverlay)

                ImageCompressor.writeBitmapToCacheWebpUri(
                    context = context,
                    bitmap = canvasBmp,
                    prefix = if (storyBlurBackdrop) "story_edit" else "photo_edit",
                    maxDimension = ImageCompressor.PHOTO_MAX_DIMENSION,
                    quality = ImageCompressor.PHOTO_QUALITY
                )
            } finally {
                canvasBmp.recycle()
            }
        } finally {
            src.recycle()
        }
    }

    fun renderOverlayBitmapForVideo(
        width: Int,
        height: Int,
        vignette: Float,
        textOverlay: TextOverlaySpec
    ): Bitmap? {
        if (vignette <= 1f && textOverlay.text.isBlank()) return null
        val bmp = Bitmap.createBitmap(width.coerceAtLeast(2), height.coerceAtLeast(2), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawVignette(canvas, bmp.width, bmp.height, vignette)
        drawTextOverlay(canvas, bmp.width, bmp.height, textOverlay)
        return bmp
    }

    suspend fun extractFilmstripFrames(
        context: Context,
        videoUri: Uri,
        frameCount: Int = 8
    ): VideoFilmstripResult = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val frames = mutableListOf<Bitmap>()
        var durationMs = 0L
        try {
            retriever.setDataSource(context, videoUri)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L) ?: 0L
            val safeDur = durationMs.coerceAtLeast(1000L)
            for (i in 0 until frameCount) {
                val timeUs = ((safeDur.toDouble() / frameCount) * (i + 0.35) * 1000.0).toLong()
                    .coerceIn(0L, safeDur * 1000L)
                val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                if (raw != null) {
                    val thumb = Bitmap.createScaledBitmap(raw, 96, 144, true)
                    if (thumb !== raw) raw.recycle()
                    val safeCopy = if (thumb.config == Bitmap.Config.ARGB_8888) {
                        thumb
                    } else {
                        thumb.copy(Bitmap.Config.ARGB_8888, false).also { thumb.recycle() }
                    }
                    frames.add(safeCopy)
                }
            }
            if (frames.isEmpty()) {
                val fallback = retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.frameAtTime
                if (fallback != null) {
                    val thumb = Bitmap.createScaledBitmap(fallback, 96, 144, true)
                    if (thumb !== fallback) fallback.recycle()
                    frames.add(thumb.copy(Bitmap.Config.ARGB_8888, false).also { thumb.recycle() })
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }
        VideoFilmstripResult(durationMs = durationMs, frames = frames)
    }

    fun pickRepresentativeFrame(frames: List<Bitmap>): Bitmap? {
        if (frames.isEmpty()) return null
        var best: Bitmap? = null
        var bestScore = -1.0
        for (bmp in frames) {
            if (bmp.isRecycled || bmp.width <= 0 || bmp.height <= 0) continue
            var sumLuma = 0.0
            var count = 0
            for (fx in listOf(0.25f, 0.5f, 0.75f)) {
                for (fy in listOf(0.25f, 0.5f, 0.75f)) {
                    val px = bmp.getPixel(
                        (bmp.width * fx).toInt().coerceIn(0, bmp.width - 1),
                        (bmp.height * fy).toInt().coerceIn(0, bmp.height - 1)
                    )
                    val luma = 0.299 * Color.red(px) + 0.587 * Color.green(px) + 0.114 * Color.blue(px)
                    sumLuma += luma
                    count++
                }
            }
            val avg = if (count > 0) sumLuma / count else 0.0
            if (avg > bestScore) {
                bestScore = avg
                best = bmp
            }
        }
        if (bestScore < 6.0) return null
        return (best ?: frames.getOrNull(frames.size / 2) ?: frames.firstOrNull())
            ?.takeUnless { it.isRecycled }
            ?.copy(Bitmap.Config.ARGB_8888, false)
    }

    suspend fun extractStyledFramePreview(
        context: Context,
        videoUri: Uri,
        timeMs: Long,
        filter: StudioFilterPreset,
        adjustments: ColorAdjustments
    ): Bitmap? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val raw = try {
            retriever.setDataSource(context, videoUri)
            retriever.getFrameAtTime(
                timeMs.coerceAtLeast(0L) * 1000L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
        val frame = raw ?: return@withContext null
        try {
            val maxDim = 480
            val scale = min(1f, maxDim.toFloat() / max(frame.width, frame.height).coerceAtLeast(1))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    frame,
                    (frame.width * scale).roundToInt().coerceAtLeast(2),
                    (frame.height * scale).roundToInt().coerceAtLeast(2),
                    true
                )
            } else {
                frame
            }
            try {
                ColorGradingMath.applyFilterToBitmap(scaled, filter, adjustments)
            } finally {
                if (scaled !== frame) scaled.recycle()
            }
        } finally {
            frame.recycle()
        }
    }

    suspend fun extractStyledCoverWebpBytes(
        context: Context,
        videoUri: Uri,
        editConfig: VideoEditConfig
    ): ByteArray = withContext(Dispatchers.IO) {
        val customUri = editConfig.customCoverUri
        if (customUri != null) {
            val decoded = ImageCompressor.decodeOrientedBitmap(
                context,
                customUri,
                ImageCompressor.THUMB_MAX_DIMENSION
            )
            return@withContext try {
                ImageCompressor.compressBitmapToWebpBytes(
                    bitmap = decoded,
                    maxDimension = ImageCompressor.THUMB_MAX_DIMENSION,
                    initialQuality = ImageCompressor.THUMB_QUALITY,
                    maxBytes = ImageCompressor.THUMB_MAX_BYTES
                )
            } finally {
                decoded.recycle()
            }
        }

        val styled = extractStyledFramePreview(
            context = context,
            videoUri = videoUri,
            timeMs = editConfig.coverTimeMs,
            filter = editConfig.filter,
            adjustments = editConfig.adjustments
        )
        if (styled != null) {
            return@withContext try {
                ImageCompressor.compressBitmapToWebpBytes(
                    bitmap = styled,
                    maxDimension = ImageCompressor.THUMB_MAX_DIMENSION,
                    initialQuality = ImageCompressor.THUMB_QUALITY,
                    maxBytes = ImageCompressor.THUMB_MAX_BYTES
                )
            } finally {
                styled.recycle()
            }
        }

        ImageCompressor.compressVideoThumbnailToWebpBytes(context, videoUri)
    }

    private fun resolveOutputSize(srcW: Int, srcH: Int, aspect: CropAspectRatio): Pair<Int, Int> {
        val maxDim = ImageCompressor.PHOTO_MAX_DIMENSION
        return when (aspect) {
            CropAspectRatio.PORTRAIT_9_16 -> ((maxDim * 9f / 16f).roundToInt() and 0xFFFE) to maxDim
            CropAspectRatio.PORTRAIT_4_5 -> ((maxDim * 4f / 5f).roundToInt() and 0xFFFE) to maxDim
            CropAspectRatio.SQUARE_1_1 -> maxDim to maxDim
            CropAspectRatio.LANDSCAPE_16_9 -> maxDim to ((maxDim * 9f / 16f).roundToInt() and 0xFFFE)
            CropAspectRatio.ORIGINAL -> {
                val ratio = srcW.toFloat() / srcH.coerceAtLeast(1)
                if (ratio >= 1f) {
                    maxDim to ((maxDim / ratio).roundToInt().coerceAtLeast(2) and 0xFFFE)
                } else {
                    ((maxDim * ratio).roundToInt().coerceAtLeast(2) and 0xFFFE) to maxDim
                }
            }
        }
    }

    private fun drawBlurredBackdrop(
        canvas: Canvas,
        src: Bitmap,
        outW: Int,
        outH: Int,
        colorFilter: ColorMatrixColorFilter
    ) {
        val tinyW = 24
        val tinyH = 38
        val tiny = Bitmap.createScaledBitmap(src, tinyW, tinyH, true)
        try {
            val bgScale = max(outW.toFloat() / tinyW, outH.toFloat() / tinyH)
            val bgW = tinyW * bgScale
            val bgH = tinyH * bgScale
            val bgPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
                this.colorFilter = colorFilter
            }
            val rect = RectF(
                (outW - bgW) / 2f,
                (outH - bgH) / 2f,
                (outW + bgW) / 2f,
                (outH + bgH) / 2f
            )
            canvas.drawBitmap(tiny, null, rect, bgPaint)
            canvas.drawColor(Color.argb(95, 0, 0, 0))
        } finally {
            tiny.recycle()
        }
    }

    private fun drawVignette(canvas: Canvas, width: Int, height: Int, vignetteStrength: Float) {
        if (vignetteStrength <= 1f) return
        val alpha = ((vignetteStrength / 80f) * 210f).roundToInt().coerceIn(0, 225)
        val cx = width / 2f
        val cy = height / 2f
        val radius = max(width, height) * 0.72f
        val shader = RadialGradient(
            cx,
            cy,
            radius,
            intArrayOf(Color.TRANSPARENT, Color.argb((alpha * 0.4f).roundToInt(), 0, 0, 0), Color.argb(alpha, 0, 0, 0)),
            floatArrayOf(0.45f, 0.78f, 1f),
            Shader.TileMode.CLAMP
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun drawTextOverlay(canvas: Canvas, width: Int, height: Int, overlay: TextOverlaySpec) {
        val cleanText = overlay.text.trim()
        if (cleanText.isEmpty()) return

        val fontSize = width * 0.052f
        val maxTextWidth = (width * 0.82f).roundToInt().coerceAtLeast(100)
        val colorInt = overlay.colorHex.toInt()

        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = fontSize
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            color = colorInt
        }

        val layout = StaticLayout.Builder
            .obtain(cleanText, 0, cleanText.length, textPaint, maxTextWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        var measuredMaxLineWidth = 0f
        for (line in 0 until layout.lineCount) {
            measuredMaxLineWidth = max(measuredMaxLineWidth, layout.getLineWidth(line))
        }

        val centerY = height * overlay.position.fraction
        val topY = (centerY - layout.height / 2f).coerceIn(24f, height - layout.height - 24f)
        val leftX = (width - maxTextWidth) / 2f

        when (overlay.style) {
            TextOverlayStyle.BOX -> {
                val padX = fontSize * 0.65f
                val padY = fontSize * 0.35f
                val boxHalfW = (measuredMaxLineWidth / 2f) + padX
                val boxRect = RectF(
                    width / 2f - boxHalfW,
                    topY - padY,
                    width / 2f + boxHalfW,
                    topY + layout.height + padY
                )
                val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb(190, 14, 14, 18)
                }
                canvas.drawRoundRect(boxRect, fontSize * 0.45f, fontSize * 0.45f, bgPaint)
            }
            TextOverlayStyle.NEON -> {
                textPaint.setShadowLayer(fontSize * 0.42f, 0f, 0f, colorInt)
            }
            TextOverlayStyle.OUTLINE -> {
                val strokePaint = TextPaint(textPaint).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = fontSize * 0.14f
                    color = Color.BLACK
                }
                val strokeLayout = StaticLayout.Builder
                    .obtain(cleanText, 0, cleanText.length, strokePaint, maxTextWidth)
                    .setAlignment(Layout.Alignment.ALIGN_CENTER)
                    .setIncludePad(false)
                    .build()
                canvas.save()
                canvas.translate(leftX, topY)
                strokeLayout.draw(canvas)
                canvas.restore()
            }
            TextOverlayStyle.CLEAN -> {
                textPaint.setShadowLayer(fontSize * 0.25f, 0f, 3f, Color.argb(210, 0, 0, 0))
            }
        }

        canvas.save()
        canvas.translate(leftX, topY)
        layout.draw(canvas)
        canvas.restore()
    }
}
