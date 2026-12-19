package com.picxora.app.media.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.net.Uri
import kotlin.math.roundToInt

enum class StudioMode {
    POST,
    REEL
}

enum class CropAspectRatio(
    val id: String,
    val label: String,
    val widthRatio: Float?,
    val heightRatio: Float?
) {
    PORTRAIT_9_16("9-16", "9:16", 9f, 16f),
    PORTRAIT_4_5("4-5", "4:5", 4f, 5f),
    SQUARE_1_1("1-1", "1:1", 1f, 1f),
    LANDSCAPE_16_9("16-9", "16:9", 16f, 9f),
    ORIGINAL("orig", "Orig", null, null);

    val aspectFloat: Float?
        get() = if (widthRatio != null && heightRatio != null) widthRatio / heightRatio else null
}

enum class StudioFilterPreset(
    val id: String,
    val label: String,
    val contrast: Float = 1f,
    val saturation: Float = 1f,
    val brightnessOffset: Float = 0f,
    val warmthOffset: Float = 0f,
    val sepiaAmount: Float = 0f,
    val grayscale: Boolean = false
) {
    ORIGINAL("normal", "Original"),
    CLARENDON("clarendon", "Clarendon", contrast = 1.16f, saturation = 1.24f, brightnessOffset = 4f),
    JUNO("juno", "Juno", contrast = 1.10f, saturation = 1.32f, warmthOffset = 10f),
    LARK("lark", "Lark", contrast = 0.95f, saturation = 1.14f, brightnessOffset = 14f, warmthOffset = -6f),
    WARM("warm", "Warm", contrast = 1.04f, saturation = 1.18f, sepiaAmount = 0.22f, warmthOffset = 14f),
    TEAL("teal", "Cinema", contrast = 1.14f, saturation = 1.18f, warmthOffset = -18f),
    MOODY("moody", "Moody", contrast = 1.24f, saturation = 0.80f, brightnessOffset = -14f),
    NOIR("noir", "B&W", contrast = 1.24f, saturation = 0f, grayscale = true),
    VIVID("vivid", "Vivid", contrast = 1.12f, saturation = 1.44f, brightnessOffset = 4f)
}

enum class AdjustParam(val label: String, val min: Float, val max: Float) {
    EXPOSURE("Exposure", -50f, 50f),
    CONTRAST("Contrast", -50f, 50f),
    SATURATION("Saturation", -50f, 50f),
    WARMTH("Warmth", -50f, 50f),
    VIGNETTE("Vignette", 0f, 80f)
}

data class ColorAdjustments(
    val exposure: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val vignette: Float = 0f
) {
    fun valueOf(param: AdjustParam): Float = when (param) {
        AdjustParam.EXPOSURE -> exposure
        AdjustParam.CONTRAST -> contrast
        AdjustParam.SATURATION -> saturation
        AdjustParam.WARMTH -> warmth
        AdjustParam.VIGNETTE -> vignette
    }

    fun withParam(param: AdjustParam, value: Float): ColorAdjustments = when (param) {
        AdjustParam.EXPOSURE -> copy(exposure = value.coerceIn(param.min, param.max))
        AdjustParam.CONTRAST -> copy(contrast = value.coerceIn(param.min, param.max))
        AdjustParam.SATURATION -> copy(saturation = value.coerceIn(param.min, param.max))
        AdjustParam.WARMTH -> copy(warmth = value.coerceIn(param.min, param.max))
        AdjustParam.VIGNETTE -> copy(vignette = value.coerceIn(param.min, param.max))
    }

    val isDefault: Boolean
        get() = exposure == 0f && contrast == 0f && saturation == 0f && warmth == 0f && vignette == 0f
}

data class TransformSpec(
    val aspect: CropAspectRatio = CropAspectRatio.PORTRAIT_4_5,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
    val rotationDeg: Int = 0,
    val flipHorizontal: Boolean = false
) {
    val isIdentityGeometry: Boolean
        get() = zoom == 1f && panX == 0f && panY == 0f && rotationDeg % 360 == 0 && !flipHorizontal
}

enum class TextOverlayStyle(val label: String) {
    BOX("Box"),
    CLEAN("Clean"),
    NEON("Neon"),
    OUTLINE("Stroke")
}

enum class TextVerticalPosition(val label: String, val fraction: Float) {
    TOP("Top", 0.22f),
    CENTER("Mid", 0.50f),
    BOTTOM("Bot", 0.78f);

    fun next(): TextVerticalPosition = when (this) {
        TOP -> CENTER
        CENTER -> BOTTOM
        BOTTOM -> TOP
    }
}

data class TextOverlaySpec(
    val text: String = "",
    val style: TextOverlayStyle = TextOverlayStyle.BOX,
    val colorHex: Long = 0xFFFFFFFF,
    val position: TextVerticalPosition = TextVerticalPosition.CENTER
)

data class VideoEditConfig(
    val durationMs: Long = 0L,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val speed: Float = 1f,
    val muteOriginalAudio: Boolean = false,
    val coverTimeMs: Long = 500L,
    val customCoverUri: Uri? = null,
    val filter: StudioFilterPreset = StudioFilterPreset.ORIGINAL,
    val adjustments: ColorAdjustments = ColorAdjustments(),
    val rotationDeg: Int = 0,
    val flipHorizontal: Boolean = false,
    val zoom: Float = 1f,
    val textOverlay: TextOverlaySpec = TextOverlaySpec()
) {
    val hasTrim: Boolean
        get() = trimEndMs > trimStartMs && (trimStartMs > 100L || (durationMs > 0L && trimEndMs < durationMs - 150L))
}

data class MediaEditSpec(
    val filter: StudioFilterPreset = StudioFilterPreset.ORIGINAL,
    val adjustments: ColorAdjustments = ColorAdjustments(),
    val transform: TransformSpec = TransformSpec(),
    val textOverlay: TextOverlaySpec = TextOverlaySpec(),
    val video: VideoEditConfig = VideoEditConfig()
) {
    fun toVideoEditConfig(): VideoEditConfig = video.copy(
        filter = filter,
        adjustments = adjustments,
        rotationDeg = transform.rotationDeg,
        flipHorizontal = transform.flipHorizontal,
        zoom = transform.zoom,
        textOverlay = textOverlay
    )

    val hasAnyVisualEdit: Boolean
        get() = filter != StudioFilterPreset.ORIGINAL ||
            !adjustments.isDefault ||
            !transform.isIdentityGeometry ||
            textOverlay.text.isNotBlank()
}

object ColorGradingMath {
    /**
     * Produces a single unified Android ColorMatrix (4x5 row-major) shared across
     * Compose live preview, Bitmap baking, and Media3 OpenGL video filtering.
     */
    fun buildColorMatrix(
        filter: StudioFilterPreset,
        adj: ColorAdjustments
    ): ColorMatrix {
        val result = ColorMatrix()

        // 1. Grayscale or Sepia base from preset
        if (filter.grayscale) {
            result.setSaturation(0f)
        } else if (filter.sepiaAmount > 0.01f) {
            val s = filter.sepiaAmount.coerceIn(0f, 1f)
            val inv = 1f - s
            val sepia = ColorMatrix(
                floatArrayOf(
                    inv + s * 0.393f, s * 0.769f, s * 0.189f, 0f, 0f,
                    s * 0.349f, inv + s * 0.686f, s * 0.168f, 0f, 0f,
                    s * 0.272f, s * 0.534f, inv + s * 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            result.postConcat(sepia)
        }

        // 2. Combined saturation
        if (!filter.grayscale) {
            val satFactor = (filter.saturation * (1f + adj.saturation / 60f)).coerceIn(0f, 2.2f)
            if (satFactor != 1f) {
                val satMatrix = ColorMatrix().apply { setSaturation(satFactor) }
                result.postConcat(satMatrix)
            }
        }

        // 3. Warmth / Cool tint
        val totalWarmth = filter.warmthOffset + adj.warmth
        if (totalWarmth != 0f) {
            val rScale = (1f + totalWarmth / 260f).coerceIn(0.75f, 1.3f)
            val bScale = (1f - totalWarmth / 260f).coerceIn(0.75f, 1.3f)
            val gScale = (1f + totalWarmth / 700f).coerceIn(0.9f, 1.1f)
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        rScale, 0f, 0f, 0f, 0f,
                        0f, gScale, 0f, 0f, 0f,
                        0f, 0f, bScale, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        // 4. Combined contrast
        val contrastScale = (filter.contrast * (1f + adj.contrast / 100f)).coerceIn(0.4f, 1.8f)
        if (contrastScale != 1f) {
            val translate = (1f - contrastScale) * 128f
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        contrastScale, 0f, 0f, 0f, translate,
                        0f, contrastScale, 0f, 0f, translate,
                        0f, 0f, contrastScale, 0f, translate,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        // 5. Combined exposure / brightness offset
        val bright = (filter.brightnessOffset + adj.exposure * 1.15f).coerceIn(-90f, 90f)
        if (bright != 0f) {
            result.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        1f, 0f, 0f, 0f, bright,
                        0f, 1f, 0f, 0f, bright,
                        0f, 0f, 1f, 0f, bright,
                        0f, 0f, 0f, 1f, 0f
                    )
                )
            )
        }

        return result
    }

    /**
     * Converts Android's 4x5 row-major ColorMatrix to OpenGL 4x4 column-major matrix
     * required by Media3 RgbMatrix.
     */
    fun toOpenGlMatrix4x4(cm: ColorMatrix): FloatArray {
        val m = cm.array
        return floatArrayOf(
            m[0], m[5], m[10], 0f,
            m[1], m[6], m[11], 0f,
            m[2], m[7], m[12], 0f,
            m[4] / 255f, m[9] / 255f, m[14] / 255f, 1f
        )
    }

    fun applyFilterToBitmap(
        source: Bitmap,
        filter: StudioFilterPreset,
        adj: ColorAdjustments
    ): Bitmap {
        if (filter == StudioFilterPreset.ORIGINAL && adj.isDefault) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val out = Bitmap.createBitmap(
            source.width.coerceAtLeast(1),
            source.height.coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(buildColorMatrix(filter, adj))
        }
        canvas.drawBitmap(source, 0f, 0f, paint)
        return out
    }

    fun roundAspectDimension(value: Float): Int = value.roundToInt().coerceAtLeast(2)
}
