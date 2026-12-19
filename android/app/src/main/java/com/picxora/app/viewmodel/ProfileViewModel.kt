package com.picxora.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.picxora.app.PicxoraApp
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.model.HighlightDto
import com.picxora.app.data.model.HighlightItemDto
import com.picxora.app.data.model.InsightsSummaryDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.data.model.StoryDto
import com.picxora.app.data.model.UserDto
import com.picxora.app.data.model.UserSummaryDto
import com.picxora.app.data.remote.readableError
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ConnectionsModalState(
    val title: String = "",
    val isFollowersTab: Boolean = true,
    val users: List<UserSummaryDto> = emptyList(),
    val isLoading: Boolean = false,
    val togglingUserIds: Set<String> = emptySet()
)

data class ProfileUiState(
    val user: UserDto? = null,
    val posts: List<PostDto> = emptyList(),
    val savedPosts: List<PostDto> = emptyList(),
    val archivedPosts: List<PostDto> = emptyList(),
    val highlights: List<HighlightDto> = emptyList(),
    val ownStories: List<StoryDto> = emptyList(),
    val savedCollections: List<String> = listOf("All", "Favorites"),
    val blockedUsers: List<UserSummaryDto> = emptyList(),
    val insights: InsightsSummaryDto? = null,
    val statusMessage: String? = null,
    val isLoading: Boolean = false,
    val isSavingProfile: Boolean = false,
    val isCreatingHighlight: Boolean = false,
    val error: String? = null,
    val connectionsModal: ConnectionsModalState? = null
)

class ProfileViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PicxoraApp
    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    fun loadProfile(username: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                app.repository().getUserProfile(username)
            }.onSuccess { res ->
                _uiState.update {
                    it.copy(user = res.user, posts = res.posts, isLoading = false)
                }
                if (res.user.isOwnProfile) {
                    app.sessionManager.updateUser(res.user)
                    loadSavedPosts()
                    loadArchivedPosts()
                    loadOwnStories()
                }
                loadHighlights(res.user.id)
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, error = err.readableError("Failed to load profile"))
                }
            }
        }
    }

    fun loadSavedPosts() {
        viewModelScope.launch {
            runCatching {
                val repo = app.repository()
                val saved = repo.getSavedPosts()
                val cols = runCatching { repo.getSavedCollections() }.getOrDefault(listOf("All", "Favorites"))
                saved to cols
            }.onSuccess { (res, cols) ->
                _uiState.update { it.copy(savedPosts = res.posts, savedCollections = cols) }
            }
        }
    }

    fun loadArchivedPosts() {
        viewModelScope.launch {
            runCatching { app.repository().getArchivedPosts() }
                .onSuccess { res -> _uiState.update { it.copy(archivedPosts = res.posts) } }
        }
    }

    fun loadHighlights(userId: String) {
        viewModelScope.launch {
            runCatching { app.repository().getHighlights(userId) }
                .onSuccess { list -> _uiState.update { it.copy(highlights = list) } }
        }
    }

    fun loadOwnStories() {
        viewModelScope.launch {
            runCatching {
                val repo = app.repository()
                val archive = repo.getMyStoryArchive()
                if (archive.isNotEmpty()) {
                    archive
                } else {
                    repo.getStories().groups.firstOrNull { it.isOwn }?.stories.orEmpty()
                }
            }.onSuccess { stories ->
                _uiState.update { it.copy(ownStories = stories) }
            }
        }
    }

    fun createHighlight(
        title: String,
        imageUrl: String = "",
        caption: String = "",
        photoUri: Uri? = null,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingHighlight = true) }
            runCatching {
                val repo = app.repository()
                if (photoUri != null) {
                    repo.createHighlightFromUri(title, photoUri, caption)
                } else {
                    repo.createHighlight(
                        title = title,
                        item = HighlightItemDto(
                            id = System.currentTimeMillis().toString(),
                            imageUrl = imageUrl,
                            caption = caption
                        )
                    )
                }
            }.onSuccess { created ->
                val uid = _uiState.value.user?.id
                _uiState.update { s ->
                    s.copy(
                        isCreatingHighlight = false,
                        highlights = if (created != null) {
                            listOf(created) + s.highlights.filterNot { it.id == created.id }
                        } else s.highlights,
                        statusMessage = "Story Highlight added"
                    )
                }
                if (!uid.isNullOrBlank()) loadHighlights(uid)
                onDone()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreatingHighlight = false,
                        statusMessage = err.readableError("Failed to create highlight")
                    )
                }
            }
        }
    }

    fun createHighlightFromOwnStory(
        title: String,
        story: StoryDto,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isCreatingHighlight = true) }
            runCatching {
                app.repository().createHighlight(
                    title = title,
                    item = HighlightItemDto(
                        id = story.id,
                        imageUrl = story.thumbnailUrl.ifBlank { story.imageUrl },
                        caption = story.caption,
                        videoUrl = story.videoUrl,
                        thumbnailUrl = story.thumbnailUrl.ifBlank { story.imageUrl },
                        mediaType = story.mediaType,
                        musicTitle = story.musicTitle
                    )
                )
            }.onSuccess { created ->
                val uid = _uiState.value.user?.id
                _uiState.update { s ->
                    s.copy(
                        isCreatingHighlight = false,
                        highlights = if (created != null) {
                            listOf(created) + s.highlights.filterNot { it.id == created.id }
                        } else s.highlights,
                        statusMessage = "Story Highlight added"
                    )
                }
                if (!uid.isNullOrBlank()) loadHighlights(uid)
                onDone()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isCreatingHighlight = false,
                        statusMessage = err.readableError("Failed to create highlight")
                    )
                }
            }
        }
    }

    fun toggleHighlightDelete(highlightId: String) {
        viewModelScope.launch {
            runCatching { app.repository().deleteHighlight(highlightId) }
                .onSuccess {
                    _uiState.update { s ->
                        s.copy(highlights = s.highlights.filterNot { it.id == highlightId })
                    }
                }
        }
    }

    fun unarchivePost(post: PostDto) {
        viewModelScope.launch {
            runCatching { app.repository().toggleArchivePost(post.id) }
                .onSuccess { archived ->
                    if (!archived) {
                        _uiState.update { state ->
                            state.copy(
                                archivedPosts = state.archivedPosts.filterNot { it.id == post.id },
                                posts = listOf(post.copy(isArchived = false)) + state.posts,
                                statusMessage = "Post restored to profile"
                            )
                        }
                    }
                }
        }
    }

    fun toggleCloseFriend(targetUserId: String) {
        viewModelScope.launch {
            runCatching { app.repository().toggleCloseFriend(targetUserId) }
                .onSuccess { added ->
                    val me = app.sessionManager.currentUser.value ?: return@onSuccess
                    val nextList = if (added) (me.closeFriendsUids + targetUserId).distinct()
                    else me.closeFriendsUids.filterNot { it == targetUserId }
                    app.sessionManager.updateUser(me.copy(closeFriendsUids = nextList))
                    _uiState.update {
                        it.copy(statusMessage = if (added) "Added to Close Friends" else "Removed from Close Friends")
                    }
                }
        }
    }

    fun toggleFavoriteUser(targetUserId: String) {
        viewModelScope.launch {
            runCatching { app.repository().toggleFavoriteUser(targetUserId) }
                .onSuccess { added ->
                    val me = app.sessionManager.currentUser.value ?: return@onSuccess
                    val nextList = if (added) (me.favoriteUids + targetUserId).distinct()
                    else me.favoriteUids.filterNot { it == targetUserId }
                    app.sessionManager.updateUser(me.copy(favoriteUids = nextList))
                    _uiState.update {
                        it.copy(statusMessage = if (added) "Added to Favorites" else "Removed from Favorites")
                    }
                }
        }
    }

    fun toggleBlockTarget() {
        val target = _uiState.value.user ?: return
        viewModelScope.launch {
            runCatching { app.repository().toggleBlockUser(target.id, target.fullName) }
                .onSuccess { blocked ->
                    _uiState.update { state ->
                        state.copy(
                            user = state.user?.copy(
                                isBlockedByMe = blocked,
                                isFollowing = if (blocked) false else state.user.isFollowing
                            ),
                            statusMessage = if (blocked) "User blocked" else "User unblocked"
                        )
                    }
                }
        }
    }

    fun loadBlockedUsers() {
        viewModelScope.launch {
            runCatching { app.repository().getBlockedUsers() }
                .onSuccess { list -> _uiState.update { it.copy(blockedUsers = list) } }
        }
    }

    fun unblockUser(userId: String, displayName: String) {
        viewModelScope.launch {
            runCatching { app.repository().toggleBlockUser(userId, displayName) }
                .onSuccess {
                    _uiState.update { s ->
                        s.copy(blockedUsers = s.blockedUsers.filterNot { it.id == userId })
                    }
                }
        }
    }

    fun loadInsights() {
        viewModelScope.launch {
            runCatching { app.repository().getInsights() }
                .onSuccess { ins -> _uiState.update { it.copy(insights = ins) } }
        }
    }

    fun submitVerification(tier: String, note: String) {
        viewModelScope.launch {
            runCatching { app.repository().requestVerification(tier, note) }
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Verification review request submitted") }
                }
        }
    }

    fun deactivateAccount(reason: String, onDone: () -> Unit) {
        viewModelScope.launch {
            runCatching { app.repository().deactivateAccount(reason) }
                .onSuccess { onDone() }
        }
    }

    fun clearStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun toggleFollow() {
        val target = _uiState.value.user ?: return
        viewModelScope.launch {
            runCatching {
                app.repository().toggleFollow(target.id)
            }.onSuccess { res ->
                _uiState.update { state ->
                    val currentTarget = state.user
                    val nowPending = if (currentTarget?.isPrivate == true && !res.following && !currentTarget.isFollowing) {
                        !currentTarget.followRequestPending
                    } else {
                        false
                    }
                    state.copy(
                        user = currentTarget?.copy(
                            isFollowing = res.following,
                            followersCount = res.followersCount,
                            followRequestPending = nowPending
                        )
                    )
                }
            }
        }
    }

    fun openConnections(title: String, followers: Boolean) {
        val target = _uiState.value.user ?: return
        _uiState.update {
            it.copy(
                connectionsModal = ConnectionsModalState(
                    title = title,
                    isFollowersTab = followers,
                    isLoading = true
                )
            )
        }
        viewModelScope.launch {
            runCatching {
                val repo = app.repository()
                if (followers) repo.getFollowers(target.id) else repo.getFollowing(target.id)
            }.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        connectionsModal = ConnectionsModalState(
                            title = title,
                            isFollowersTab = followers,
                            users = res.users,
                            isLoading = false
                        )
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(connectionsModal = null) }
            }
        }
    }

    fun toggleConnectionFollow(targetUserId: String) {
        val modal = _uiState.value.connectionsModal ?: return
        if (modal.togglingUserIds.contains(targetUserId)) return
        _uiState.update {
            it.copy(connectionsModal = it.connectionsModal?.copy(togglingUserIds = modal.togglingUserIds + targetUserId))
        }
        viewModelScope.launch {
            runCatching {
                app.repository().toggleFollow(targetUserId)
            }.onSuccess { res ->
                _uiState.update { state ->
                    val curModal = state.connectionsModal ?: return@update state
                    val updatedUsers = curModal.users.map { person ->
                        if (person.id == targetUserId) person.copy(isFollowing = res.following) else person
                    }
                    state.copy(
                        connectionsModal = curModal.copy(
                            users = updatedUsers,
                            togglingUserIds = curModal.togglingUserIds - targetUserId
                        )
                    )
                }
            }.onFailure {
                _uiState.update { state ->
                    val curModal = state.connectionsModal ?: return@update state
                    state.copy(
                        connectionsModal = curModal.copy(
                            togglingUserIds = curModal.togglingUserIds - targetUserId
                        )
                    )
                }
            }
        }
    }

    fun closeConnections() {
        val currentUsername = _uiState.value.user?.username.orEmpty()
        _uiState.update { it.copy(connectionsModal = null) }
        if (currentUsername.isNotBlank()) {
            loadProfile(currentUsername)
        }
    }

    fun deletePost(post: PostDto) {
        viewModelScope.launch {
            runCatching {
                app.repository().deletePost(post.id)
            }.onSuccess {
                _uiState.update { state ->
                    state.copy(
                        posts = state.posts.filterNot { it.id == post.id },
                        user = state.user?.copy(
                            postsCount = (state.user.postsCount - 1).coerceAtLeast(0)
                        )
                    )
                }
            }
        }
    }

    fun saveProfile(
        fullName: String,
        bio: String,
        language: AppLanguage,
        avatarUri: Uri?,
        onSuccess: () -> Unit
    ) {
        val cur = app.sessionManager.currentUser.value
        saveProfileExtended(
            fullName = fullName,
            bio = bio,
            website = cur?.website.orEmpty(),
            pronouns = cur?.pronouns.orEmpty(),
            gender = cur?.gender.orEmpty(),
            isPrivate = cur?.isPrivate ?: false,
            language = language,
            avatarUri = avatarUri,
            onSuccess = onSuccess
        )
    }

    fun saveProfileExtended(
        fullName: String,
        bio: String,
        website: String,
        pronouns: String,
        gender: String,
        isPrivate: Boolean,
        language: AppLanguage,
        avatarUri: Uri?,
        username: String = "",
        onSuccess: () -> Unit
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingProfile = true, error = null) }
            runCatching {
                app.repository().updateProfileExtended(
                    fullName = fullName.trim(),
                    bio = bio.trim(),
                    website = website.trim(),
                    pronouns = pronouns.trim(),
                    gender = gender.trim(),
                    isPrivate = isPrivate,
                    preferredLang = language.code,
                    avatarUri = avatarUri,
                    username = username.trim()
                )
            }.onSuccess { res ->
                app.sessionManager.setLanguage(language)
                app.sessionManager.updateUser(res.user)
                _uiState.update { state ->
                    state.copy(
                        user = res.user.copy(postsCount = state.user?.postsCount ?: res.user.postsCount),
                        isSavingProfile = false
                    )
                }
                onSuccess()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingProfile = false,
                        error = err.readableError("Failed to update profile")
                    )
                }
            }
        }
    }
}
