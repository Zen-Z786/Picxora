package com.picxora.app.data.local

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbMatrix
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.picxora.app.media.editor.ColorGradingMath
import com.picxora.app.media.editor.MediaEditExporter
import com.picxora.app.media.editor.StudioFilterPreset
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

enum class VideoCompressionPreset(
    val width: Int,
    val height: Int,
    val targetFps: Float,
    val targetBitrate: Int,
    val cropToFill: Boolean
) {
    /** Reel: MP4, H.265, 720x1280, 30fps */
    REEL(
        width = 720,
        height = 1280,
        targetFps = 30f,
        targetBitrate = 1_600_000,
        cropToFill = true
    ),

    /** Story: MP4, H.265, 720p, 30fps */
    STORY_720P(
        width = 720,
        height = 1280,
        targetFps = 30f,
        targetBitrate = 1_500_000,
        cropToFill = false
    )
}

data class CompressedVideoOutput(
    val file: File,
    val thumbnailBytes: ByteArray
)

object VideoCompressor {

    private data class VideoProbe(
        val width: Int,
        val height: Int,
        val fps: Float
    )

    private fun probeVideo(context: Context, uri: Uri): VideoProbe {
        var width = 720
        var height = 1280
        var fps = 0f

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 720
            val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 1280
            val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rot == 90 || rot == 270) {
                width = rawH
                height = rawW
            } else {
                width = rawW
                height = rawH
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
                val frameCount = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toFloatOrNull()
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull()
                if (frameCount != null && durMs != null && durMs > 0f) {
                    fps = frameCount / (durMs / 1000f)
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    fps = format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            runCatching { extractor.release() }
        }

        return VideoProbe(width = width, height = height, fps = fps)
    }

    /**
     * Compresses any gallery/camera video on-device before upload.
     * Uses H.265 (HEVC) + 720x1280 / 720p + 30fps in MP4, with H.264 fallback only if
     * hardware H.265 encoding is unavailable on the device. Never returns the raw original file.
     */
    @OptIn(UnstableApi::class)
    suspend fun compressVideo(
        context: Context,
        sourceUri: Uri,
        preset: VideoCompressionPreset,
        editConfig: VideoEditConfig = VideoEditConfig()
    ): CompressedVideoOutput {
        val probe = withContext(Dispatchers.IO) { probeVideo(context, sourceUri) }
        val thumbBytes = withContext(Dispatchers.IO) {
            MediaEditExporter.extractStyledCoverWebpBytes(context, sourceUri, editConfig)
        }

        val outFile = File(context.cacheDir, "compressed_${preset.name.lowercase()}_${System.currentTimeMillis()}.mp4")
        val rotSwap = (editConfig.rotationDeg % 180) != 0
        val effW = if (rotSwap) probe.height else probe.width
        val effH = if (rotSwap) probe.width else probe.height
        val targetOutW = when {
            preset == VideoCompressionPreset.REEL -> preset.width
            effW > effH -> ((720f * effW / effH.coerceAtLeast(1)).toInt().coerceAtLeast(2) and 0xFFFE)
            else -> preset.width
        }
        val targetOutH = when {
            preset == VideoCompressionPreset.REEL -> preset.height
            effW > effH -> 720
            else -> preset.height
        }

        val overlayBmp = withContext(Dispatchers.IO) {
            MediaEditExporter.renderOverlayBitmapForVideo(
                width = targetOutW,
                height = targetOutH,
                vignette = editConfig.adjustments.vignette,
                textOverlay = editConfig.textOverlay
            )
        }

        try {
            val audioProcessors = mutableListOf<AudioProcessor>()
            val videoEffects = buildList<Effect> {
                val safeSpeed = editConfig.speed.coerceIn(0.5f, 2.0f)
                if (kotlin.math.abs(safeSpeed - 1f) > 0.02f) {
                    val speedProvider = object : SpeedProvider {
                        override fun getSpeed(timeUs: Long): Float = safeSpeed
                        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                    }
                    if (!editConfig.muteOriginalAudio) {
                        audioProcessors.add(SpeedChangingAudioProcessor(speedProvider))
                    }
                    add(SpeedChangeEffect(speedProvider))
                }

                val hasGeo = editConfig.rotationDeg % 360 != 0 ||
                    editConfig.flipHorizontal ||
                    kotlin.math.abs(editConfig.zoom - 1f) > 0.02f
                if (hasGeo) {
                    val ccwDeg = ((360 - (editConfig.rotationDeg % 360)) % 360).toFloat()
                    val sx = (if (editConfig.flipHorizontal) -1f else 1f) * editConfig.zoom.coerceIn(1f, 2.5f)
                    val sy = editConfig.zoom.coerceIn(1f, 2.5f)
                    add(
                        ScaleAndRotateTransformation.Builder()
                            .setRotationDegrees(ccwDeg)
                            .setScale(sx, sy)
                            .build()
                    )
                }

                if (editConfig.filter != StudioFilterPreset.ORIGINAL || !editConfig.adjustments.isDefault) {
                    val glMat = ColorGradingMath.toOpenGlMatrix4x4(
                        ColorGradingMath.buildColorMatrix(editConfig.filter, editConfig.adjustments)
                    )
                    add(RgbMatrix { _, _ -> glMat })
                }

                if (probe.fps > preset.targetFps + 1f) {
                    add(FrameDropEffect.createDefaultFrameDropEffect(preset.targetFps))
                }

                when {
                    preset == VideoCompressionPreset.REEL -> {
                        add(
                            Presentation.createForWidthAndHeight(
                                preset.width,
                                preset.height,
                                Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                            )
                        )
                    }
                    probe.width > probe.height -> {
                        add(Presentation.createForHeight(720))
                    }
                    else -> {
                        add(
                            Presentation.createForWidthAndHeight(
                                preset.width,
                                preset.height,
                                Presentation.LAYOUT_SCALE_TO_FIT
                            )
                        )
                    }
                }

                if (overlayBmp != null) {
                    add(OverlayEffect(listOf(BitmapOverlay.createStaticBitmapOverlay(overlayBmp))))
                }
            }

            val mediaItemBuilder = MediaItem.Builder().setUri(sourceUri)
            if (editConfig.hasTrim) {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(editConfig.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(editConfig.trimEndMs.coerceAtLeast(editConfig.trimStartMs + 500L))
                        .build()
                )
            }
            val mediaItem = mediaItemBuilder.build()

            val h265Attempt = runCatching {
                runTransform(
                    context = context,
                    mediaItem = mediaItem,
                    outputFile = outFile,
                    videoMimeType = MimeTypes.VIDEO_H265,
                    targetBitrate = preset.targetBitrate,
                    removeAudio = editConfig.muteOriginalAudio,
                    audioProcessors = audioProcessors,
                    videoEffects = videoEffects
                )
            }

            if (h265Attempt.isFailure) {
                outFile.delete()
                // Retry with H.264 MP4 still scaled/capped to 720p 30fps if device lacks H.265 HW encoder
                runTransform(
                    context = context,
                    mediaItem = mediaItem,
                    outputFile = outFile,
                    videoMimeType = MimeTypes.VIDEO_H264,
                    targetBitrate = preset.targetBitrate,
                    removeAudio = editConfig.muteOriginalAudio,
                    audioProcessors = audioProcessors,
                    videoEffects = videoEffects
                )
            }

            if (!outFile.exists() || outFile.length() <= 0L) {
                outFile.delete()
                throw IllegalStateException("Compressed video file was empty")
            }

            return CompressedVideoOutput(
                file = outFile,
                thumbnailBytes = thumbBytes
            )
        } finally {
            overlayBmp?.recycle()
        }
    }

    @OptIn(UnstableApi::class)
    private suspend fun runTransform(
        context: Context,
        mediaItem: MediaItem,
        outputFile: File,
        videoMimeType: String,
        targetBitrate: Int,
        removeAudio: Boolean,
        audioProcessors: List<AudioProcessor>,
        videoEffects: List<Effect>
    ) = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<Unit> { cont ->
            val encoderFactory = DefaultEncoderFactory.Builder(context)
                .setRequestedVideoEncoderSettings(
                    VideoEncoderSettings.Builder()
                        .setBitrate(targetBitrate)
                        .build()
                )
                .setEnableFallback(true)
                .build()

            val editedMediaItem = EditedMediaItem.Builder(mediaItem)
                .setRemoveAudio(removeAudio)
                .setEffects(Effects(audioProcessors, videoEffects))
                .build()

            val transformer = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .setVideoMimeType(videoMimeType)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoderFactory)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (cont.isActive) cont.resume(Unit)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (cont.isActive) cont.resumeWithException(exportException)
                    }
                })
                .build()

            cont.invokeOnCancellation {
                runCatching { transformer.cancel() }
                runCatching { outputFile.delete() }
            }

            outputFile.parentFile?.mkdirs()
            if (outputFile.exists()) outputFile.delete()
            transformer.start(editedMediaItem, outputFile.absolutePath)
        }
    }
}
