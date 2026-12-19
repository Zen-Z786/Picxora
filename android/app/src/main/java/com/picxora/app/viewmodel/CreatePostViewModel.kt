package com.picxora.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.picxora.app.PicxoraApp
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.AudioTrackDto
import com.picxora.app.data.remote.readableError
import com.picxora.app.media.editor.CropAspectRatio
import com.picxora.app.media.editor.MediaEditExporter
import com.picxora.app.media.editor.MediaEditSpec
import com.picxora.app.media.editor.StudioMode
import com.picxora.app.media.editor.TransformSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CreatePostUiState(
    val studioMode: StudioMode = StudioMode.POST,
    val selectedUri: Uri? = null,
    val selectedUris: List<Uri> = emptyList(),
    val isVideoSelected: Boolean = false,
    val editSpec: MediaEditSpec = MediaEditSpec(),
    val caption: String = "",
    val location: String = "",
    val taggedUsers: String = "",
    val audience: String = "everyone",
    val hideLikeCount: Boolean = false,
    val hideShareCount: Boolean = false,
    val allowRemix: Boolean = true,
    val musicTitle: String = "",
    val musicArtist: String = "",
    val musicUrl: String = "",
    val audioTracks: List<AudioTrackDto> = emptyList(),
    val isUploading: Boolean = false,
    val uploadProgressLabel: String = "",
    val error: String? = null,
    val success: Boolean = false
)

class CreatePostViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PicxoraApp
    private val _uiState = MutableStateFlow(CreatePostUiState())
    val uiState: StateFlow<CreatePostUiState> = _uiState.asStateFlow()

    init {
        loadAudioTracks()
    }

    fun loadAudioTracks() {
        viewModelScope.launch {
            runCatching { app.repository().getAudioTracks() }
                .onSuccess { tracks -> _uiState.update { it.copy(audioTracks = tracks) } }
        }
    }

    fun setStudioMode(mode: StudioMode) {
        _uiState.update { state ->
            if (mode == StudioMode.POST && state.isVideoSelected) return@update state
            val defaultAspect = if (mode == StudioMode.REEL) {
                CropAspectRatio.PORTRAIT_9_16
            } else {
                CropAspectRatio.PORTRAIT_4_5
            }
            val nextSpec = if (!state.editSpec.hasAnyVisualEdit) {
                state.editSpec.copy(transform = state.editSpec.transform.copy(aspect = defaultAspect))
            } else {
                state.editSpec
            }
            state.copy(studioMode = mode, editSpec = nextSpec)
        }
    }

    fun setImage(uri: Uri?, defaultMode: StudioMode = _uiState.value.studioMode) {
        val isVideo = uri != null && ImageCompressor.isVideoUri(app, uri)
        val effectiveMode = if (isVideo) StudioMode.REEL else defaultMode
        val defaultAspect = if (effectiveMode == StudioMode.REEL) {
            CropAspectRatio.PORTRAIT_9_16
        } else {
            CropAspectRatio.PORTRAIT_4_5
        }
        _uiState.update {
            it.copy(
                studioMode = effectiveMode,
                selectedUri = uri,
                selectedUris = if (uri != null) listOf(uri) else emptyList(),
                isVideoSelected = isVideo,
                editSpec = MediaEditSpec(transform = TransformSpec(aspect = defaultAspect)),
                error = null,
                success = false
            )
        }
    }

    fun setImages(uris: List<Uri>) {
        val list = uris.take(8)
        val first = list.firstOrNull()
        val isVideo = first != null && ImageCompressor.isVideoUri(app, first)
        val effectiveMode = if (isVideo) StudioMode.REEL else StudioMode.POST
        val defaultAspect = if (effectiveMode == StudioMode.REEL) {
            CropAspectRatio.PORTRAIT_9_16
        } else {
            CropAspectRatio.PORTRAIT_4_5
        }
        _uiState.update {
            it.copy(
                studioMode = effectiveMode,
                selectedUri = first,
                selectedUris = list,
                isVideoSelected = isVideo,
                editSpec = MediaEditSpec(transform = TransformSpec(aspect = defaultAspect)),
                error = null,
                success = false
            )
        }
    }

    fun updateEditSpec(transform: (MediaEditSpec) -> MediaEditSpec) {
        _uiState.update { it.copy(editSpec = transform(it.editSpec)) }
    }

    fun resetEdits() {
        _uiState.update { state ->
            val defaultAspect = if (state.studioMode == StudioMode.REEL) {
                CropAspectRatio.PORTRAIT_9_16
            } else {
                CropAspectRatio.PORTRAIT_4_5
            }
            state.copy(
                editSpec = MediaEditSpec(
                    transform = TransformSpec(aspect = defaultAspect),
                    video = state.editSpec.video.copy(
                        trimStartMs = 0L,
                        trimEndMs = state.editSpec.video.durationMs.coerceAtMost(30_000L),
                        speed = 1f,
                        muteOriginalAudio = false,
                        coverTimeMs = 500L,
                        customCoverUri = null
                    )
                )
            )
        }
    }

    fun setCaption(caption: String) {
        _uiState.update { it.copy(caption = caption) }
    }

    fun setLocation(location: String) {
        _uiState.update { it.copy(location = location) }
    }

    fun setTaggedUsers(tagged: String) {
        _uiState.update { it.copy(taggedUsers = tagged) }
    }

    fun setAudience(audience: String) {
        _uiState.update { it.copy(audience = audience) }
    }

    fun toggleHideLikeCount() {
        _uiState.update { it.copy(hideLikeCount = !it.hideLikeCount) }
    }

    fun toggleHideShareCount() {
        _uiState.update { it.copy(hideShareCount = !it.hideShareCount) }
    }

    fun toggleAllowRemix() {
        _uiState.update { it.copy(allowRemix = !it.allowRemix) }
    }

    fun setMusic(title: String, artist: String, url: String = "") {
        _uiState.update {
            it.copy(musicTitle = title, musicArtist = artist, musicUrl = url)
        }
    }

    fun clearDraftSession(defaultMode: StudioMode = StudioMode.POST) {
        _uiState.value = CreatePostUiState(
            studioMode = defaultMode,
            audioTracks = _uiState.value.audioTracks
        )
    }

    fun uploadPost(isReel: Boolean = (_uiState.value.studioMode == StudioMode.REEL), onDone: () -> Unit) {
        val current = _uiState.value
        val uris = current.selectedUris.ifEmpty {
            listOfNotNull(current.selectedUri)
        }
        if (uris.isEmpty()) return
        val effectiveIsReel = isReel || current.isVideoSelected

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isUploading = true,
                    uploadProgressLabel = if (current.isVideoSelected) "Encoding H.265 720p..." else "Optimizing WebP 1080px...",
                    error = null
                )
            }
            runCatching {
                val tempCacheFiles = mutableListOf<java.io.File>()
                try {
                    val processedUris = if (current.isVideoSelected) {
                        uris
                    } else {
                        uris.map { rawUri ->
                            val baked = MediaEditExporter.bakeEditedPhotoToCacheUri(
                                context = app,
                                sourceUri = rawUri,
                                spec = current.editSpec,
                                storyBlurBackdrop = false
                            )
                            if (baked != rawUri && baked.scheme == "file") {
                                baked.path?.let { tempCacheFiles.add(java.io.File(it)) }
                            }
                            baked
                        }
                    }

                    val taggedSuffix = current.taggedUsers.trim()
                    val fullCaption = listOf(current.caption.trim(), taggedSuffix)
                        .filter { it.isNotBlank() }
                        .joinToString(" ")

                    _uiState.update { it.copy(uploadProgressLabel = "Uploading to R2...") }
                    app.repository().createMultiPost(
                        imageUris = processedUris,
                        caption = fullCaption,
                        location = current.location.trim(),
                        isReel = effectiveIsReel,
                        audience = current.audience,
                        musicTitle = current.musicTitle.trim(),
                        musicArtist = current.musicArtist.trim(),
                        musicUrl = current.musicUrl.trim(),
                        videoEditConfig = current.editSpec.toVideoEditConfig(),
                        hideLikeCount = current.hideLikeCount,
                        hideShareCount = current.hideShareCount,
                        allowRemix = current.allowRemix
                    )
                } finally {
                    tempCacheFiles.forEach { runCatching { it.delete() } }
                }
            }.onSuccess {
                _uiState.value = CreatePostUiState(
                    success = true,
                    audioTracks = _uiState.value.audioTracks
                )
                onDone()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isUploading = false,
                        uploadProgressLabel = "",
                        error = err.readableError("Upload failed")
                    )
                }
            }
        }
    }

    fun resetSuccess() {
        _uiState.update { it.copy(success = false) }
    }
}
