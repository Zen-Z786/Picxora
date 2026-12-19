package com.picxora.app.media

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

object MediaSaver {
    suspend fun saveMediaToDevice(
        context: Context,
        mediaUrl: String,
        isVideo: Boolean,
        prefix: String = "picxora"
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val bytes: ByteArray = if (mediaUrl.startsWith("data:") && mediaUrl.contains("base64,")) {
                Base64.decode(mediaUrl.substringAfter("base64,"), Base64.DEFAULT)
            } else {
                URL(mediaUrl).openStream().use { it.readBytes() }
            }
            val (ext, mime) = detectExtensionAndMime(bytes, mediaUrl, isVideo)
            val fileName = "${prefix}_${System.currentTimeMillis()}.$ext"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val collection = if (isVideo) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                }
                val relPath = if (isVideo) {
                    Environment.DIRECTORY_MOVIES + "/Picxora"
                } else {
                    Environment.DIRECTORY_PICTURES + "/Picxora"
                }
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                }
                val uri = context.contentResolver.insert(collection, values)
                    ?: error("MediaStore insert failed")
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: error("Output stream failed")
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
                File(dir, fileName).writeBytes(bytes)
            }
            true
        }.getOrDefault(false)
    }

    private fun detectExtensionAndMime(bytes: ByteArray, url: String, isVideo: Boolean): Pair<String, String> {
        if (isVideo) return "mp4" to "video/mp4"
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            return "jpg" to "image/jpeg"
        }
        if (bytes.size >= 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()) {
            return "png" to "image/png"
        }
        val lower = url.lowercase()
        return when {
            lower.contains(".jpg") || lower.contains(".jpeg") -> "jpg" to "image/jpeg"
            lower.contains(".png") -> "png" to "image/png"
            else -> "webp" to "image/webp"
        }
    }
}
