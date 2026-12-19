package com.picxora.app.data.remote

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.local.VideoCompressionPreset
import com.picxora.app.data.local.VideoCompressor
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class UploadedVideoResult(
    val videoUrl: String,
    val thumbnailUrl: String
)

object CloudflareR2Uploader {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    /**
     * Compresses an image Uri on-device to WebP (1080px, quality 80) and uploads only the
     * compressed binary to Cloudflare R2, returning the HTTPS URL.
     */
    suspend fun uploadImageUri(
        context: Context,
        workerUrl: String,
        uri: Uri,
        fileName: String,
        maxDimension: Int = ImageCompressor.PHOTO_MAX_DIMENSION,
        quality: Int = ImageCompressor.PHOTO_QUALITY
    ): String = withContext(Dispatchers.IO) {
        val bytes = ImageCompressor.compressPhotoToWebpBytes(
            context = context,
            uri = uri,
            maxDimension = maxDimension,
            quality = quality
        )
        val webpName = normalizeExt(fileName, "webp")
        uploadBytes(
            workerUrl = workerUrl,
            bytes = bytes,
            fileName = webpName,
            mimeType = "image/webp"
        )
    }

    /**
     * Compresses an image Uri to a 360px WebP thumbnail (quality 70, 20KB-40KB cap) and uploads it to R2.
     */
    suspend fun uploadThumbnailUri(
        context: Context,
        workerUrl: String,
        uri: Uri,
        fileName: String
    ): String = withContext(Dispatchers.IO) {
        val bytes = ImageCompressor.compressThumbnailToWebpBytes(context, uri)
        uploadBytes(
            workerUrl = workerUrl,
            bytes = bytes,
            fileName = normalizeExt(fileName, "webp"),
            mimeType = "image/webp"
        )
    }

    suspend fun uploadThumbnailBytes(
        workerUrl: String,
        bytes: ByteArray,
        fileName: String
    ): String = withContext(Dispatchers.IO) {
        uploadBytes(
            workerUrl = workerUrl,
            bytes = bytes,
            fileName = normalizeExt(fileName, "webp"),
            mimeType = "image/webp"
        )
    }

    /**
     * Strictly compresses a video Uri on-device first (MP4, H.265, 720x1280/720p, 30fps)
     * plus a 360px WebP thumbnail (20KB-40KB), then uploads ONLY the compressed files to R2.
     */
    suspend fun uploadCompressedVideoUri(
        context: Context,
        workerUrl: String,
        uri: Uri,
        preset: VideoCompressionPreset,
        prefix: String,
        editConfig: VideoEditConfig = VideoEditConfig()
    ): UploadedVideoResult = withContext(Dispatchers.IO) {
        val compressed = VideoCompressor.compressVideo(
            context = context,
            sourceUri = uri,
            preset = preset,
            editConfig = editConfig
        )
        try {
            val ts = System.currentTimeMillis()
            val thumbUrl = uploadBytes(
                workerUrl = workerUrl,
                bytes = compressed.thumbnailBytes,
                fileName = "$prefix-thumb-$ts.webp",
                mimeType = "image/webp"
            )
            val videoUrl = uploadFile(
                workerUrl = workerUrl,
                file = compressed.file,
                fileName = "$prefix-$ts.mp4",
                mimeType = "video/mp4"
            )
            UploadedVideoResult(videoUrl = videoUrl, thumbnailUrl = thumbUrl)
        } finally {
            runCatching { compressed.file.delete() }
        }
    }

    suspend fun uploadAudioBase64OrBytes(
        workerUrl: String,
        audioDataUriOrBytes: ByteArray,
        fileName: String,
        mimeType: String = "audio/ogg"
    ): String = withContext(Dispatchers.IO) {
        uploadBytes(
            workerUrl = workerUrl,
            bytes = audioDataUriOrBytes,
            fileName = fileName,
            mimeType = mimeType
        )
    }

    fun decodeDataUriBytes(dataUri: String): ByteArray {
        val raw = dataUri.substringAfter("base64,", dataUri)
        return Base64.decode(raw, Base64.DEFAULT)
    }

    fun uploadBytes(
        workerUrl: String,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): String = executeMultipartUpload(
        workerUrl = workerUrl,
        fileBody = bytes.toRequestBody(mimeType.toMediaType()),
        fileName = fileName
    )

    fun uploadFile(
        workerUrl: String,
        file: File,
        fileName: String,
        mimeType: String
    ): String = executeMultipartUpload(
        workerUrl = workerUrl,
        fileBody = file.asRequestBody(mimeType.toMediaType()),
        fileName = fileName
    )

    private fun executeMultipartUpload(
        workerUrl: String,
        fileBody: RequestBody,
        fileName: String
    ): String {
        val cleanEndpoint = workerUrl.trim()
        require(cleanEndpoint.startsWith("http://") || cleanEndpoint.startsWith("https://")) {
            "Cloudflare R2 Worker URL is not configured"
        }

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", fileName, fileBody)
            .addFormDataPart("name", fileName)
            .build()

        val request = Request.Builder()
            .url(cleanEndpoint)
            .post(multipart)
            .build()

        httpClient.newCall(request).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Cloudflare upload failed (${resp.code}): $rawBody")
            }
            val json = JSONObject(rawBody)
            val url = json.optString("url")
            if (url.isBlank()) {
                throw IllegalStateException("Cloudflare Worker returned empty URL")
            }
            return url
        }
    }

    private fun normalizeExt(name: String, targetExt: String): String {
        val base = name.substringBeforeLast('.', name)
        return "$base.$targetExt"
    }
}
