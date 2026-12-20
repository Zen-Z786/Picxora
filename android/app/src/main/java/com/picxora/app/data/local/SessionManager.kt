package com.picxora.app.data.local

import android.content.Context
import com.picxora.app.data.model.UserDto
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English");

    companion object {
        fun fromCode(code: String?): AppLanguage = ENGLISH
    }
}

enum class BackendMode(val code: String) {
    FIREBASE("firebase"),
    CUSTOM_SERVER("custom");

    companion object {
        fun fromCode(code: String?): BackendMode =
            entries.firstOrNull { it.code == code } ?: FIREBASE
    }
}

data class FirebaseConfig(
    val apiKey: String = "",
    val appId: String = "",
    val projectId: String = "",
    val storageBucket: String = ""
) {
    fun isComplete(): Boolean =
        apiKey.isNotBlank() && appId.isNotBlank() && projectId.isNotBlank()
}

class SessionManager(context: Context) {
    private val prefs = context.getSharedPreferences("picxora_prefs", Context.MODE_PRIVATE)

    private val _token = MutableStateFlow(prefs.getString(KEY_TOKEN, null))
    val token: StateFlow<String?> = _token.asStateFlow()

    private val _currentUser = MutableStateFlow(loadStoredUser())
    val currentUser: StateFlow<UserDto?> = _currentUser.asStateFlow()

    private val _language = MutableStateFlow(
        AppLanguage.fromCode(prefs.getString(KEY_LANGUAGE, "en"))
    )
    val language: StateFlow<AppLanguage> = _language.asStateFlow()

    private val _baseUrl = MutableStateFlow(
        normalizeUrl(prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL) ?: DEFAULT_BASE_URL)
    )
    val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private val _backendMode = MutableStateFlow(BackendMode.FIREBASE)
    val backendMode: StateFlow<BackendMode> = _backendMode.asStateFlow()

    private val _firebaseConfig = MutableStateFlow(loadFirebaseConfig())
    val firebaseConfig: StateFlow<FirebaseConfig> = _firebaseConfig.asStateFlow()

    private val _cloudflareWorkerUrl = MutableStateFlow(loadCloudflareWorkerUrl())
    val cloudflareWorkerUrl: StateFlow<String> = _cloudflareWorkerUrl.asStateFlow()

    private fun loadCloudflareWorkerUrl(): String {
        val saved = prefs.getString(KEY_CF_WORKER_URL, null)?.trim().orEmpty()
        return if (saved.isBlank() || saved == LEGACY_INDIAGRAM_WORKER_URL) {
            if (saved == LEGACY_INDIAGRAM_WORKER_URL) {
                prefs.edit().putString(KEY_CF_WORKER_URL, DEFAULT_CLOUDFLARE_WORKER_URL).apply()
            }
            DEFAULT_CLOUDFLARE_WORKER_URL
        } else {
            saved
        }
    }

    fun saveSession(token: String, user: UserDto) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER_ID_STR, user.id)
            .putString(KEY_USERNAME, user.username)
            .putString(KEY_FULL_NAME, user.fullName)
            .putString(KEY_AVATAR_URL, user.avatarUrl)
            .putString(KEY_BIO, user.bio)
            .apply()
        _token.value = token
        _currentUser.value = user
    }

    fun updateUser(user: UserDto) {
        prefs.edit()
            .putString(KEY_USER_ID_STR, user.id)
            .putString(KEY_USERNAME, user.username)
            .putString(KEY_FULL_NAME, user.fullName)
            .putString(KEY_AVATAR_URL, user.avatarUrl)
            .putString(KEY_BIO, user.bio)
            .apply()
        _currentUser.value = user
    }

    fun setLanguage(lang: AppLanguage) {
        prefs.edit().putString(KEY_LANGUAGE, AppLanguage.ENGLISH.code).apply()
        _language.value = AppLanguage.ENGLISH
    }

    fun setBaseUrl(rawUrl: String) {
        val clean = normalizeUrl(rawUrl)
        prefs.edit().putString(KEY_BASE_URL, clean).apply()
        _baseUrl.value = clean
    }

    fun setBackendMode(mode: BackendMode) {
        prefs.edit().putString(KEY_BACKEND_MODE, mode.code).apply()
        _backendMode.value = mode
    }

    fun setCloudflareWorkerUrl(rawUrl: String) {
        val clean = rawUrl.trim().ifBlank { DEFAULT_CLOUDFLARE_WORKER_URL }
        prefs.edit().putString(KEY_CF_WORKER_URL, clean).apply()
        _cloudflareWorkerUrl.value = clean
    }

    fun saveFirebaseConfig(config: FirebaseConfig) {
        val cleaned = FirebaseConfig(
            apiKey = config.apiKey.trim(),
            appId = config.appId.trim(),
            projectId = config.projectId.trim(),
            storageBucket = config.storageBucket.trim().ifBlank {
                if (config.projectId.isNotBlank()) "${config.projectId.trim()}.appspot.com" else ""
            }
        )
        prefs.edit()
            .putString(KEY_FB_API_KEY, cleaned.apiKey)
            .putString(KEY_FB_APP_ID, cleaned.appId)
            .putString(KEY_FB_PROJECT_ID, cleaned.projectId)
            .putString(KEY_FB_STORAGE_BUCKET, cleaned.storageBucket)
            .apply()
        _firebaseConfig.value = cleaned
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_ID_STR)
            .remove(KEY_USERNAME)
            .remove(KEY_FULL_NAME)
            .remove(KEY_AVATAR_URL)
            .remove(KEY_BIO)
            .apply()
        _token.value = null
        _currentUser.value = null
    }

    fun resolveMediaUrl(path: String?): String {
        if (path.isNullOrBlank()) return ""
        if (path.startsWith("http://") ||
            path.startsWith("https://") ||
            path.startsWith("data:") ||
            path.startsWith("content:") ||
            path.startsWith("file:")
        ) {
            return path
        }
        val base = _baseUrl.value.trimEnd('/')
        val rel = if (path.startsWith("/")) path else "/$path"
        return "$base$rel"
    }

    fun getCustomChatWallpaper(partnerId: String): String =
        prefs.getString("chat_wallpaper_$partnerId", "") ?: ""

    fun setCustomChatWallpaper(partnerId: String, filePath: String) {
        prefs.edit().apply {
            if (filePath.isBlank()) remove("chat_wallpaper_$partnerId")
            else putString("chat_wallpaper_$partnerId", filePath)
        }.apply()
    }

    private fun loadStoredUser(): UserDto? {
        val tok = prefs.getString(KEY_TOKEN, null) ?: return null
        if (tok.isBlank()) return null
        val id = prefs.getString(KEY_USER_ID_STR, null) ?: return null
        val username = prefs.getString(KEY_USERNAME, null) ?: return null
        val fullName = prefs.getString(KEY_FULL_NAME, username) ?: username
        if (id.isBlank()) return null
        return UserDto(
            id = id,
            username = username,
            fullName = fullName,
            bio = prefs.getString(KEY_BIO, "") ?: "",
            avatarUrl = prefs.getString(KEY_AVATAR_URL, "") ?: "",
            preferredLang = prefs.getString(KEY_LANGUAGE, "en") ?: "en"
        )
    }

    private fun loadFirebaseConfig(): FirebaseConfig = FirebaseConfig(
        apiKey = prefs.getString(KEY_FB_API_KEY, "") ?: "",
        appId = prefs.getString(KEY_FB_APP_ID, "") ?: "",
        projectId = prefs.getString(KEY_FB_PROJECT_ID, "") ?: "",
        storageBucket = prefs.getString(KEY_FB_STORAGE_BUCKET, "") ?: ""
    )

    private fun normalizeUrl(url: String): String {
        val trimmed = url.trim().ifBlank { DEFAULT_BASE_URL }
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "http://$trimmed"
        }
        return if (withScheme.endsWith("/")) withScheme else "$withScheme/"
    }

    companion object {
        const val DEFAULT_BASE_URL = "http://127.0.0.1:4000/"
        const val DEFAULT_CLOUDFLARE_WORKER_URL = "https://picxora-upload.dangerking0d.workers.dev"
        private const val LEGACY_INDIAGRAM_WORKER_URL = "https://quickgram-upload.dangerking0d.workers.dev"
        private const val KEY_TOKEN = "auth_token"
        private const val KEY_USER_ID_STR = "user_id_str"
        private const val KEY_USERNAME = "username"
        private const val KEY_FULL_NAME = "full_name"
        private const val KEY_AVATAR_URL = "avatar_url"
        private const val KEY_BIO = "bio"
        private const val KEY_LANGUAGE = "app_language"
        private const val KEY_BASE_URL = "server_base_url"
        private const val KEY_BACKEND_MODE = "backend_mode"
        private const val KEY_CF_WORKER_URL = "cloudflare_worker_url"
        private const val KEY_FB_API_KEY = "fb_api_key"
        private const val KEY_FB_APP_ID = "fb_app_id"
        private const val KEY_FB_PROJECT_ID = "fb_project_id"
        private const val KEY_FB_STORAGE_BUCKET = "fb_storage_bucket"
    }
}
