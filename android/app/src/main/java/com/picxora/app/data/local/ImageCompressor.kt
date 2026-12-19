package com.picxora.app.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object ImageCompressor {
    const val PHOTO_MAX_DIMENSION = 1080
    const val PHOTO_QUALITY = 80
    const val THUMB_MAX_DIMENSION = 360
    const val THUMB_QUALITY = 70
    const val THUMB_MAX_BYTES = 40 * 1024 // 40 KB cap (target ~20KB - 40KB)

    private fun webpLossyFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }

    fun isVideoUri(context: Context, uri: Uri): Boolean {
        val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull().orEmpty().lowercase()
        if (mime.startsWith("video/")) return true
        if (mime.startsWith("image/")) return false
        val path = uri.toString().lowercase()
        return path.endsWith(".mp4") || path.endsWith(".mov") || path.endsWith(".mkv") ||
            path.endsWith(".webm") || path.endsWith(".3gp")
    }

    /**
     * Converts a remote URL or a base64 data URI into a Coil-compatible model
     * (ByteArray for data URIs, String URL otherwise).
     */
    fun toCoilModel(source: String?): Any? {
        if (source.isNullOrBlank()) return null
        if (source.startsWith("data:image/") && source.contains(";base64,")) {
            val b64 = source.substringAfter(";base64,")
            return runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
        }
        return source
    }

    /**
     * Decodes, rotates via EXIF, downscales to maxDimension (1080px), and encodes as WebP at quality 80.
     * Never returns uncompressed original file bytes.
     */
    fun compressPhotoToWebpBytes(
        context: Context,
        uri: Uri,
        maxDimension: Int = PHOTO_MAX_DIMENSION,
        quality: Int = PHOTO_QUALITY,
        maxBytes: Int = Int.MAX_VALUE
    ): ByteArray {
        val decoded = decodeOrientedBitmap(context, uri, maxDimension)
        return try {
            compressBitmapToWebpBytes(
                bitmap = decoded,
                maxDimension = maxDimension,
                initialQuality = quality,
                maxBytes = maxBytes
            )
        } finally {
            decoded.recycle()
        }
    }

    /**
     * Compresses an image Uri into a 360px WebP thumbnail at quality 70 (kept within ~20KB - 40KB).
     */
    fun compressThumbnailToWebpBytes(
        context: Context,
        uri: Uri,
        maxDimension: Int = THUMB_MAX_DIMENSION,
        initialQuality: Int = THUMB_QUALITY,
        maxBytes: Int = THUMB_MAX_BYTES
    ): ByteArray {
        val decoded = decodeOrientedBitmap(context, uri, maxDimension)
        return try {
            compressBitmapToWebpBytes(
                bitmap = decoded,
                maxDimension = maxDimension,
                initialQuality = initialQuality,
                maxBytes = maxBytes
            )
        } finally {
            decoded.recycle()
        }
    }

    /**
     * Extracts a representative frame from a video Uri and compresses it as a 360px WebP thumbnail (20KB - 40KB).
     */
    fun compressVideoThumbnailToWebpBytes(
        context: Context,
        videoUri: Uri,
        maxDimension: Int = THUMB_MAX_DIMENSION,
        initialQuality: Int = THUMB_QUALITY,
        maxBytes: Int = THUMB_MAX_BYTES
    ): ByteArray {
        val retriever = MediaMetadataRetriever()
        val frame: Bitmap? = try {
            retriever.setDataSource(context, videoUri)
            retriever.getFrameAtTime(500_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.frameAtTime
        } finally {
            runCatching { retriever.release() }
        }
        val bmp = frame ?: Bitmap.createBitmap(maxDimension, maxDimension, Bitmap.Config.ARGB_8888)
        return try {
            compressBitmapToWebpBytes(
                bitmap = bmp,
                maxDimension = maxDimension,
                initialQuality = initialQuality,
                maxBytes = maxBytes
            )
        } finally {
            bmp.recycle()
        }
    }

    fun compressBitmapToWebpBytes(
        bitmap: Bitmap,
        maxDimension: Int,
        initialQuality: Int,
        maxBytes: Int = Int.MAX_VALUE
    ): ByteArray {
        val largest = max(bitmap.width, bitmap.height)
        val scaled = if (largest > maxDimension) {
            val ratio = maxDimension.toFloat() / largest.toFloat()
            val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
            val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, w, h, true)
        } else {
            bitmap
        }

        val format = webpLossyFormat()
        var quality = initialQuality.coerceIn(25, 100)
        var bytes: ByteArray
        try {
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(format, quality, out)
                bytes = out.toByteArray()
                quality -= 8
            } while (bytes.size > maxBytes && quality >= 28)
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
        return bytes
    }

    /**
     * Offline fallback when Cloudflare R2 is unreachable: WebP compressed data URI for Firestore.
     */
    fun compressToDataUri(
        context: Context,
        uri: Uri,
        maxDimension: Int = PHOTO_MAX_DIMENSION,
        maxBytes: Int = 220_000,
        quality: Int = PHOTO_QUALITY
    ): String {
        val bytes = compressPhotoToWebpBytes(
            context = context,
            uri = uri,
            maxDimension = maxDimension,
            quality = quality,
            maxBytes = maxBytes
        )
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        return "data:image/webp;base64,$encoded"
    }

    fun writeBitmapToCacheWebpUri(
        context: Context,
        bitmap: Bitmap,
        prefix: String = "edited",
        maxDimension: Int = PHOTO_MAX_DIMENSION,
        quality: Int = PHOTO_QUALITY
    ): Uri {
        val bytes = compressBitmapToWebpBytes(
            bitmap = bitmap,
            maxDimension = maxDimension,
            initialQuality = quality
        )
        val outFile = java.io.File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}.webp")
        outFile.writeBytes(bytes)
        return Uri.fromFile(outFile)
    }

    fun decodeOrientedBitmap(
        context: Context,
        uri: Uri,
        maxDimension: Int
    ): Bitmap {
        val resolver = context.contentResolver

        val orientation = runCatching {
            resolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: ExifInterface.ORIENTATION_NORMAL

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }

        var sampleSize = 1
        while (bounds.outWidth / sampleSize > maxDimension * 2 ||
            bounds.outHeight / sampleSize > maxDimension * 2
        ) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: throw IllegalStateException("Cannot decode selected image")

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return decoded
        }

        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) decoded.recycle()
        return rotated
    }
}
