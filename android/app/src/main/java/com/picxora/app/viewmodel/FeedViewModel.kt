package com.picxora.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.picxora.app.PicxoraApp
import com.picxora.app.data.model.FollowRequestDto
import com.picxora.app.data.model.HighlightItemDto
import com.picxora.app.data.model.LiveStreamDto
import com.picxora.app.data.model.NotificationDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.data.model.StoryDto
import com.picxora.app.data.model.StoryGroupDto
import com.picxora.app.data.model.StoryStickerDto
import com.picxora.app.data.model.StoryViewerDto
import com.picxora.app.data.remote.readableError
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FeedUiState(
    val posts: List<PostDto> = emptyList(),
    val reelsPosts: List<PostDto> = emptyList(),
    val storyGroups: List<StoryGroupDto> = emptyList(),
    val activeLiveStreams: List<LiveStreamDto> = emptyList(),
    val notifications: List<NotificationDto> = emptyList(),
    val followRequests: List<FollowRequestDto> = emptyList(),
    val unreadNotificationsCount: Int = 0,
    val isLoadingNotifications: Boolean = false,
    val activeStoryViewers: List<StoryViewerDto> = emptyList(),
    val isLoadingStoryViewers: Boolean = false,
    val savedCollections: List<String> = listOf("All", "Favorites"),
    val statusBanner: String? = null,
    val scope: String = "discover",
    val isLoading: Boolean = false,
    val isLoadingReels: Boolean = false,
    val isUploadingStory: Boolean = false,
    val error: String? = null,
    val commentsState: CommentsModalState = CommentsModalState()
)

class FeedViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PicxoraApp
    private val _uiState = MutableStateFlow(FeedUiState())
    val uiState: StateFlow<FeedUiState> = _uiState.asStateFlow()

    init {
        loadFeed()
    }

    fun setScope(newScope: String) {
        if (_uiState.value.scope == newScope && _uiState.value.posts.isNotEmpty()) return
        _uiState.update { it.copy(scope = newScope) }
        loadFeed()
    }

    fun loadFeed() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val repo = app.repository()
                val feedDeferred = async { repo.getFeed(scope = _uiState.value.scope) }
                val storiesDeferred = async { runCatching { repo.getStories() }.getOrNull() }
                val liveDeferred = async { runCatching { repo.getActiveLiveStreams() }.getOrDefault(emptyList()) }
                val notifDeferred = async { runCatching { repo.getNotifications() }.getOrDefault(emptyList()) }
                val reqDeferred = async { runCatching { repo.getFollowRequests() }.getOrDefault(emptyList()) }
                Triple(feedDeferred.await(), storiesDeferred.await(), liveDeferred.await()) to
                    (notifDeferred.await() to reqDeferred.await())
            }.onSuccess { (mainRes, alertRes) ->
                val (feedRes, storiesRes, liveStreams) = mainRes
                val (notifs, reqs) = alertRes
                val unread = notifs.count { !it.read } + reqs.size
                _uiState.update {
                    it.copy(
                        posts = feedRes.posts,
                        reelsPosts = if (it.scope == "discover" || it.reelsPosts.isEmpty()) {
                            feedRes.posts.ifEmpty { it.reelsPosts }
                        } else {
                            it.reelsPosts
                        },
                        storyGroups = storiesRes?.groups ?: it.storyGroups,
                        activeLiveStreams = liveStreams,
                        notifications = notifs,
                        followRequests = reqs,
                        unreadNotificationsCount = unread,
                        isLoading = false
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(isLoading = false, error = err.readableError("Failed to load feed"))
                }
            }
        }
    }

    fun loadReels(scope: String = "discover") {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingReels = true) }
            runCatching {
                app.repository().getReels(scope = scope)
            }.onSuccess { res ->
                _uiState.update { it.copy(reelsPosts = res.posts, isLoadingReels = false) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingReels = false) }
            }
        }
    }

    fun uploadStory(uri: Uri, caption: String, onDone: () -> Unit = {}) {
        uploadRichStory(uri, caption, onDone = onDone)
    }

    fun uploadRichStory(
        uri: Uri,
        caption: String,
        audience: String = "followers",
        musicTitle: String = "",
        musicArtist: String = "",
        mention: String = "",
        sticker: StoryStickerDto? = null,
        videoEditConfig: VideoEditConfig = VideoEditConfig(),
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isUploadingStory = true) }
            runCatching {
                app.repository().createRichStory(
                    imageUri = uri,
                    caption = caption.trim(),
                    audience = audience,
                    musicTitle = musicTitle,
                    musicArtist = musicArtist,
                    mention = mention,
                    sticker = sticker,
                    videoEditConfig = videoEditConfig
                )
            }.onSuccess {
                _uiState.update { it.copy(isUploadingStory = false) }
                loadStoriesOnly()
                onDone()
            }.onFailure {
                _uiState.update { it.copy(isUploadingStory = false) }
            }
        }
    }

    fun loadNotifications(markRead: Boolean = false) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingNotifications = true) }
            runCatching {
                val repo = app.repository()
                val notifs = repo.getNotifications()
                val reqs = repo.getFollowRequests()
                if (markRead) repo.markAllNotificationsRead()
                notifs to reqs
            }.onSuccess { (notifs, reqs) ->
                _uiState.update {
                    it.copy(
                        notifications = if (markRead) notifs.map { n -> n.copy(read = true) } else notifs,
                        followRequests = reqs,
                        unreadNotificationsCount = if (markRead) reqs.size else (notifs.count { n -> !n.read } + reqs.size),
                        isLoadingNotifications = false
                    )
                }
            }.onFailure {
                _uiState.update { it.copy(isLoadingNotifications = false) }
            }
        }
    }

    fun acceptFollowRequest(req: FollowRequestDto) {
        viewModelScope.launch {
            runCatching { app.repository().acceptFollowRequest(req) }
                .onSuccess {
                    _uiState.update {
                        val remaining = it.followRequests.filterNot { r -> r.id == req.id }
                        it.copy(
                            followRequests = remaining,
                            unreadNotificationsCount = it.notifications.count { n -> !n.read } + remaining.size
                        )
                    }
                }
        }
    }

    fun declineFollowRequest(reqId: String) {
        viewModelScope.launch {
            runCatching { app.repository().declineFollowRequest(reqId) }
                .onSuccess {
                    _uiState.update {
                        val remaining = it.followRequests.filterNot { r -> r.id == reqId }
                        it.copy(
                            followRequests = remaining,
                            unreadNotificationsCount = it.notifications.count { n -> !n.read } + remaining.size
                        )
                    }
                }
        }
    }

    fun interactWithStory(
        storyId: String,
        reaction: String = "",
        voteIdx: Int? = null,
        questionReply: String = "",
        sliderValue: Int? = null
    ) {
        viewModelScope.launch {
            runCatching {
                app.repository().interactWithStory(storyId, reaction, voteIdx, questionReply, sliderValue)
            }.onSuccess {
                _uiState.update { it.copy(statusBanner = "Response recorded") }
            }
        }
    }

    fun loadStoryViewers(storyId: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingStoryViewers = true) }
            runCatching {
                app.repository().getStoryViewers(storyId)
            }.onSuccess { list ->
                _uiState.update { it.copy(activeStoryViewers = list, isLoadingStoryViewers = false) }
            }.onFailure {
                _uiState.update { it.copy(isLoadingStoryViewers = false) }
            }
        }
    }

    fun createHighlightFromStory(title: String, story: StoryDto) {
        viewModelScope.launch {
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
            }.onSuccess {
                _uiState.update { it.copy(statusBanner = "Added to Highlights") }
            }
        }
    }

    fun clearStatusBanner() {
        _uiState.update { it.copy(statusBanner = null) }
    }

    fun updatePost(post: PostDto, caption: String, location: String) {
        viewModelScope.launch {
            runCatching {
                app.repository().updatePost(post.id, caption, location)
            }.onSuccess { res ->
                res?.post?.let { replacePost(it) }
                _uiState.update { it.copy(statusBanner = "Post updated") }
            }
        }
    }

    fun togglePinPost(post: PostDto) {
        viewModelScope.launch {
            runCatching {
                app.repository().togglePinPost(post.id)
            }.onSuccess { pinned ->
                replacePost(post.copy(isPinned = pinned))
                _uiState.update {
                    it.copy(statusBanner = if (pinned) "Pinned to profile" else "Unpinned from profile")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(statusBanner = err.readableError("Pin limit reached")) }
            }
        }
    }

    fun toggleArchivePost(post: PostDto) {
        viewModelScope.launch {
            runCatching {
                app.repository().toggleArchivePost(post.id)
            }.onSuccess { archived ->
                if (archived) {
                    _uiState.update { state ->
                        state.copy(
                            posts = state.posts.filterNot { it.id == post.id },
                            reelsPosts = state.reelsPosts.filterNot { it.id == post.id },
                            statusBanner = "Moved to Archive"
                        )
                    }
                }
            }
        }
    }

    fun toggleHidePostCounts(post: PostDto) {
        viewModelScope.launch {
            runCatching {
                app.repository().toggleHidePostCounts(post.id)
            }.onSuccess { hidden ->
                replacePost(post.copy(hideLikeCount = hidden, hideShareCount = hidden))
            }
        }
    }

    fun toggleBookmarkInCollection(post: PostDto, collectionName: String) {
        viewModelScope.launch {
            runCatching {
                app.repository().toggleBookmarkWithCollection(post.id, collectionName)
            }.onSuccess { res ->
                replacePost(post.copy(isBookmarked = res.bookmarked, collectionName = collectionName))
                _uiState.update { it.copy(statusBanner = "Saved to $collectionName") }
            }
        }
    }

    fun loadSavedCollections() {
        viewModelScope.launch {
            runCatching { app.repository().getSavedCollections() }
                .onSuccess { cols -> _uiState.update { it.copy(savedCollections = cols) } }
        }
    }

    fun reportPost(post: PostDto, reason: String) {
        viewModelScope.launch {
            runCatching { app.repository().reportPost(post.id, reason) }
                .onSuccess { _uiState.update { it.copy(statusBanner = "Report submitted") } }
        }
    }

    fun recordShare(post: PostDto) {
        replacePost(post.copy(shareCount = post.shareCount + 1))
        viewModelScope.launch {
            runCatching {
                app.repository().sharePostCount(post.id)
            }
        }
    }

    fun sharePostToUser(partnerId: String, post: PostDto) {
        viewModelScope.launch {
            runCatching {
                app.repository().sendRichMessage(partnerId = partnerId, body = "", sharedPost = post)
                app.repository().sharePostCount(post.id)
            }.onSuccess {
                replacePost(post.copy(shareCount = post.shareCount + 1))
                _uiState.update { it.copy(statusBanner = "Shared to chat") }
            }
        }
    }

    fun markStoryViewed(storyId: String) {
        viewModelScope.launch {
            runCatching {
                app.repository().markStoryViewed(storyId)
            }.onSuccess {
                _uiState.update { state ->
                    val updatedGroups = state.storyGroups.map { group ->
                        val updatedStories = group.stories.map { s ->
                            if (s.id == storyId) s.copy(isViewed = true) else s
                        }
                        group.copy(
                            stories = updatedStories,
                            hasUnseen = updatedStories.any { !it.isViewed }
                        )
                    }
                    state.copy(storyGroups = updatedGroups)
                }
            }
        }
    }

    fun deleteStory(storyId: String) {
        viewModelScope.launch {
            runCatching {
                app.repository().deleteStory(storyId)
            }.onSuccess {
                loadStoriesOnly()
            }
        }
    }

    private fun loadStoriesOnly() {
        viewModelScope.launch {
            runCatching { app.repository().getStories() }.onSuccess { res ->
                _uiState.update { it.copy(storyGroups = res.groups) }
            }
        }
    }

    fun toggleLike(post: PostDto) {
        val optimisticLiked = !post.isLiked
        val optimisticCount = (post.likesCount + if (optimisticLiked) 1 else -1).coerceAtLeast(0)
        replacePost(post.copy(isLiked = optimisticLiked, likesCount = optimisticCount))
        viewModelScope.launch {
            runCatching {
                PostActionHelper.toggleLike(app.repository(), post)
            }.onSuccess { updated ->
                replacePost(updated)
            }.onFailure {
                replacePost(post)
            }
        }
    }

    fun toggleBookmark(post: PostDto) {
        viewModelScope.launch {
            runCatching {
                PostActionHelper.toggleBookmark(app.repository(), post)
            }.onSuccess { updated ->
                replacePost(updated)
            }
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
                        reelsPosts = state.reelsPosts.filterNot { it.id == post.id }
                    )
                }
            }
        }
    }

    fun openComments(post: PostDto) {
        _uiState.update {
            it.copy(commentsState = CommentsModalState(post = post, isLoading = true))
        }
        viewModelScope.launch {
            runCatching {
                app.repository().getComments(post.id)
            }.onSuccess { res ->
                _uiState.update {
                    it.copy(
                        commentsState = it.commentsState.copy(
                            comments = res.comments,
                            isLoading = false
                        )
                    )
                }
            }.onFailure {
                _uiState.update {
                    it.copy(commentsState = it.commentsState.copy(isLoading = false))
                }
            }
        }
    }

    fun closeComments() {
        _uiState.update { it.copy(commentsState = CommentsModalState()) }
    }

    fun addComment(body: String, parentId: String = "", replyToName: String = "") {
        val target = _uiState.value.commentsState.post ?: return
        viewModelScope.launch {
            runCatching {
                app.repository().addCommentReply(target.id, body, parentId, replyToName)
            }.onSuccess { res ->
                _uiState.update { state ->
                    val updatedComments = state.commentsState.comments + res.comment
                    val updatedPost = target.copy(commentsCount = target.commentsCount + 1)
                    state.copy(
                        posts = state.posts.map { if (it.id == target.id) updatedPost else it },
                        reelsPosts = state.reelsPosts.map { if (it.id == target.id) updatedPost else it },
                        commentsState = state.commentsState.copy(
                            post = updatedPost,
                            comments = updatedComments
                        )
                    )
                }
            }
        }
    }

    fun pinComment(commentId: String) {
        val target = _uiState.value.commentsState.post ?: return
        viewModelScope.launch {
            runCatching { app.repository().togglePinComment(target.id, commentId) }
                .onSuccess { openComments(target) }
        }
    }

    fun deleteComment(commentId: String) {
        val target = _uiState.value.commentsState.post ?: return
        viewModelScope.launch {
            runCatching {
                app.repository().deleteComment(commentId, target.id)
            }.onSuccess {
                _uiState.update { state ->
                    val updatedComments = state.commentsState.comments.filterNot { it.id == commentId }
                    val updatedPost = target.copy(
                        commentsCount = (target.commentsCount - 1).coerceAtLeast(0)
                    )
                    state.copy(
                        posts = state.posts.map { if (it.id == target.id) updatedPost else it },
                        reelsPosts = state.reelsPosts.map { if (it.id == target.id) updatedPost else it },
                        commentsState = state.commentsState.copy(
                            post = updatedPost,
                            comments = updatedComments
                        )
                    )
                }
            }
        }
    }

    private fun replacePost(updated: PostDto) {
        _uiState.update { state ->
            state.copy(
                posts = state.posts.map { if (it.id == updated.id) updated else it },
                reelsPosts = state.reelsPosts.map { if (it.id == updated.id) updated else it }
            )
        }
    }
}
