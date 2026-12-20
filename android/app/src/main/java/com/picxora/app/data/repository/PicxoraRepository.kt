package com.picxora.app.data.repository

import android.net.Uri
import com.picxora.app.data.model.*
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

interface PicxoraRepository {
    suspend fun login(identifier: String, password: String): AuthResponse
    suspend fun register(
        username: String,
        fullName: String,
        email: String,
        password: String,
        preferredLang: String
    ): AuthResponse

    suspend fun getFeed(scope: String): FeedResponse
    suspend fun getExplore(query: String): FeedResponse
    suspend fun getSavedPosts(): FeedResponse
    suspend fun createPost(imageUri: Uri, caption: String, location: String): PostSingleResponse
    suspend fun deletePost(postId: String): DeleteResponse
    suspend fun toggleLike(postId: String): LikeResponse
    suspend fun toggleBookmark(postId: String): BookmarkResponse

    suspend fun getComments(postId: String): CommentsResponse
    suspend fun addComment(postId: String, body: String): CommentSingleResponse
    suspend fun deleteComment(commentId: String, postId: String = ""): DeleteResponse

    suspend fun getStories(): StoriesResponse
    suspend fun createStory(imageUri: Uri, caption: String): StorySingleResponse
    suspend fun markStoryViewed(storyId: String): StoryViewResponse
    suspend fun deleteStory(storyId: String): DeleteResponse

    suspend fun searchUsers(query: String): UsersListResponse
    suspend fun getUserProfile(username: String): ProfileResponse
    suspend fun updateProfile(
        fullName: String,
        bio: String,
        preferredLang: String,
        avatarUri: Uri?
    ): MeResponse

    suspend fun toggleFollow(userId: String): FollowResponse
    suspend fun getFollowers(userId: String): UsersListResponse
    suspend fun getFollowing(userId: String): UsersListResponse

    suspend fun getConversations(): ConversationsResponse
    suspend fun getMessagesThread(partnerId: String): MessagesThreadResponse
    suspend fun sendMessage(partnerId: String, body: String): MessageSingleResponse

    // --- Quickgram 2.0 Extended Features (default no-op fallbacks for non-Firebase mode) ---
    suspend fun createMultiPost(
        imageUris: List<Uri>,
        caption: String,
        location: String,
        isReel: Boolean = false,
        audience: String = "everyone",
        musicTitle: String = "",
        musicArtist: String = "",
        musicUrl: String = "",
        videoEditConfig: VideoEditConfig = VideoEditConfig(),
        hideLikeCount: Boolean = false,
        hideShareCount: Boolean = false,
        allowRemix: Boolean = true
    ): PostSingleResponse = createPost(imageUris.first(), caption, location)

    suspend fun getReels(scope: String = "discover"): FeedResponse = getFeed("discover")
    suspend fun updatePost(postId: String, caption: String, location: String): PostSingleResponse? = null
    suspend fun togglePinPost(postId: String): Boolean = false
    suspend fun toggleArchivePost(postId: String): Boolean = false
    suspend fun getArchivedPosts(): FeedResponse = FeedResponse(emptyList())
    suspend fun toggleHidePostCounts(postId: String): Boolean = false
    suspend fun toggleBookmarkWithCollection(postId: String, collectionName: String): BookmarkResponse =
        toggleBookmark(postId)
    suspend fun getSavedCollections(): List<String> = listOf("All")
    suspend fun reportPost(postId: String, reason: String) {}
    suspend fun sharePostCount(postId: String) {}

    suspend fun addCommentReply(
        postId: String,
        body: String,
        parentId: String = "",
        replyToName: String = ""
    ): CommentSingleResponse = addComment(postId, body)
    suspend fun togglePinComment(postId: String, commentId: String) {}

    suspend fun createRichStory(
        imageUri: Uri,
        caption: String,
        audience: String = "followers",
        musicTitle: String = "",
        musicArtist: String = "",
        mention: String = "",
        sticker: StoryStickerDto? = null,
        videoEditConfig: VideoEditConfig = VideoEditConfig()
    ): StorySingleResponse = createStory(imageUri, caption)
    suspend fun interactWithStory(
        storyId: String,
        reaction: String = "",
        voteIdx: Int? = null,
        questionReply: String = "",
        sliderValue: Int? = null
    ) {}
    suspend fun getStoryViewers(storyId: String): List<StoryViewerDto> = emptyList()

    suspend fun getHighlights(userId: String): List<HighlightDto> = emptyList()
    suspend fun createHighlight(title: String, item: HighlightItemDto): HighlightDto? = null
    suspend fun createHighlightFromUri(title: String, imageUri: Uri, caption: String = ""): HighlightDto? = null
    suspend fun deleteHighlight(highlightId: String) {}
    suspend fun getMyStoryArchive(): List<StoryDto> = emptyList()

    suspend fun updateProfileExtended(
        fullName: String,
        bio: String,
        website: String,
        pronouns: String,
        gender: String,
        isPrivate: Boolean,
        preferredLang: String,
        avatarUri: Uri?,
        username: String = ""
    ): MeResponse = updateProfile(fullName, bio, preferredLang, avatarUri)
    suspend fun requestVerification(tier: String, note: String) {}
    suspend fun deactivateAccount(reason: String) {}
    suspend fun getInsights(): InsightsSummaryDto = InsightsSummaryDto()

    suspend fun getFollowRequests(): List<FollowRequestDto> = emptyList()
    suspend fun acceptFollowRequest(req: FollowRequestDto) {}
    suspend fun declineFollowRequest(reqId: String) {}

    suspend fun toggleCloseFriend(userId: String): Boolean = false
    suspend fun toggleFavoriteUser(userId: String): Boolean = false
    suspend fun toggleBlockUser(userId: String, displayName: String): Boolean = false
    suspend fun getBlockedUsers(): List<UserSummaryDto> = emptyList()

    suspend fun getNotifications(): List<NotificationDto> = emptyList()
    suspend fun markAllNotificationsRead() {}

    suspend fun getNotes(): List<NoteDto> = emptyList()
    suspend fun setMyNote(text: String) {}
    suspend fun deleteMyNote() {}

    suspend fun sendRichMessage(
        partnerId: String,
        body: String,
        imageUri: Uri? = null,
        audioBase64: String = "",
        audioDurationSec: Int = 0,
        replyTo: DirectMessageDto? = null,
        sharedPost: PostDto? = null
    ): MessageSingleResponse = sendMessage(partnerId, body)
    suspend fun reactToMessage(partnerId: String, messageId: String, emoji: String) {}
    suspend fun deleteMessageForMe(partnerId: String, messageId: String) {}
    suspend fun unsendMessage(partnerId: String, messageId: String) {}
    suspend fun toggleChatVanishMode(partnerId: String): Boolean = false
    suspend fun cleanupVanishSeenMessages(partnerId: String) {}
    suspend fun setChatFolder(partnerId: String, folder: String) {}
    suspend fun setChatPrefs(partnerId: String, themeKey: String, nickname: String) {}

    suspend fun getGroupChats(): List<GroupChatDto> = emptyList()
    suspend fun createGroupChat(name: String, memberIds: List<String>): GroupChatDto? = null
    suspend fun getGroupMessages(groupId: String): List<DirectMessageDto> = emptyList()
    suspend fun sendGroupMessage(groupId: String, body: String): DirectMessageDto? = null

    suspend fun getBroadcastChannels(): List<BroadcastChannelDto> = emptyList()
    suspend fun createBroadcastChannel(name: String): BroadcastChannelDto? = null
    suspend fun sendChannelMessage(channelId: String, text: String) {}

    suspend fun getAudioTracks(): List<AudioTrackDto> = emptyList()

    suspend fun getActiveLiveStreams(): List<LiveStreamDto> = emptyList()
    suspend fun startLiveStream(title: String, audience: String): LiveStreamDto? = null
    suspend fun endLiveStream(streamId: String) {}
    suspend fun getLiveComments(streamId: String): List<LiveCommentDto> = emptyList()
    suspend fun sendLiveComment(streamId: String, text: String) {}
    suspend fun sendLiveHeart(streamId: String) {}

    suspend fun startCall(
        calleeId: String,
        calleeName: String,
        calleeAvatar: String,
        callType: String
    ): CallSessionDto? = null
    suspend fun updateCallStatus(callId: String, status: String) {}
    fun observeActiveCall(): Flow<CallSessionDto?> = emptyFlow()
}
