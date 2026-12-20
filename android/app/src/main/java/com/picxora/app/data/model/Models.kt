package com.picxora.app.data.model

data class UserDto(
    val id: String,
    val username: String,
    val fullName: String,
    val email: String = "",
    val bio: String = "",
    val avatarUrl: String = "",
    val preferredLang: String = "en",
    val createdAt: String = "",
    val postsCount: Int = 0,
    val followersCount: Int = 0,
    val followingCount: Int = 0,
    val isFollowing: Boolean = false,
    val isOwnProfile: Boolean = false,
    val website: String = "",
    val pronouns: String = "",
    val gender: String = "",
    val isPrivate: Boolean = false,
    val isVerified: Boolean = false,
    val verifiedTier: String = "",
    val isOnline: Boolean = false,
    val lastActiveMs: Long = 0L,
    val closeFriendsUids: List<String> = emptyList(),
    val favoriteUids: List<String> = emptyList(),
    val followRequestPending: Boolean = false,
    val isBlockedByMe: Boolean = false,
    val lastUsernameChangeAtMillis: Long = 0L
)

data class AuthorDto(
    val id: String,
    val username: String,
    val fullName: String,
    val avatarUrl: String = "",
    val isVerified: Boolean = false,
    val verifiedTier: String = ""
)

data class PostDto(
    val id: String,
    val imageUrl: String,
    val caption: String,
    val location: String,
    val createdAt: String,
    val likesCount: Int,
    val commentsCount: Int,
    val isLiked: Boolean,
    val isBookmarked: Boolean,
    val author: AuthorDto,
    val mediaList: List<String> = emptyList(),
    val isPinned: Boolean = false,
    val isArchived: Boolean = false,
    val hideLikeCount: Boolean = false,
    val hideShareCount: Boolean = false,
    val shareCount: Int = 0,
    val pinnedCommentId: String = "",
    val collectionName: String = "",
    val musicTitle: String = "",
    val musicArtist: String = "",
    val musicUrl: String = "",
    val isReel: Boolean = false,
    val audience: String = "everyone",
    val videoUrl: String = "",
    val thumbnailUrl: String = "",
    val mediaType: String = "image"
) {
    val isVideo: Boolean
        get() = mediaType == "video" || videoUrl.isNotBlank()

    val gridThumbUrl: String
        get() = thumbnailUrl.ifBlank { imageUrl }
}

data class CommentDto(
    val id: String,
    val postId: String,
    val body: String,
    val createdAt: String,
    val author: AuthorDto,
    val parentId: String = "",
    val replyToName: String = "",
    val isPinned: Boolean = false
)

data class UserSummaryDto(
    val id: String,
    val username: String,
    val fullName: String,
    val bio: String = "",
    val avatarUrl: String = "",
    val isFollowing: Boolean = false
)

data class AuthResponse(
    val token: String,
    val user: UserDto
)

data class MeResponse(
    val user: UserDto
)

data class FeedResponse(
    val posts: List<PostDto>,
    val hasMore: Boolean = false
)

data class PostSingleResponse(
    val post: PostDto
)

data class LikeResponse(
    val liked: Boolean,
    val likesCount: Int
)

data class BookmarkResponse(
    val bookmarked: Boolean
)

data class CommentsResponse(
    val comments: List<CommentDto>
)

data class CommentSingleResponse(
    val comment: CommentDto
)

data class ProfileResponse(
    val user: UserDto,
    val posts: List<PostDto>
)

data class UsersListResponse(
    val users: List<UserSummaryDto>
)

data class FollowResponse(
    val following: Boolean,
    val followersCount: Int
)

data class DeleteResponse(
    val deleted: Boolean
)

data class RegisterRequest(
    val username: String,
    val fullName: String,
    val email: String,
    val password: String,
    val preferredLang: String
)

data class LoginRequest(
    val identifier: String,
    val password: String
)

data class CreateCommentRequest(
    val body: String
)

data class UpdatePostRequest(
    val caption: String,
    val location: String
)

data class UpdateProfileRequest(
    val fullName: String,
    val bio: String,
    val preferredLang: String
)

data class StoryStickerDto(
    val type: String = "", // "poll" | "quiz" | "question" | "slider"
    val question: String = "",
    val options: List<String> = emptyList(),
    val correctIdx: Int = 0,
    val emoji: String = "🔥"
)

data class StoryViewerDto(
    val uid: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String = "",
    val reaction: String = "",
    val voteIdx: Int? = null,
    val questionReply: String = "",
    val sliderValue: Int? = null,
    val viewedAt: String = ""
)

data class StoryDto(
    val id: String,
    val imageUrl: String,
    val caption: String,
    val createdAt: String,
    val expiresAt: String,
    val isViewed: Boolean,
    val audience: String = "followers", // "followers" | "close_friends"
    val musicTitle: String = "",
    val musicArtist: String = "",
    val mention: String = "",
    val sticker: StoryStickerDto? = null,
    val viewersCount: Int = 0,
    val videoUrl: String = "",
    val thumbnailUrl: String = "",
    val mediaType: String = "image"
) {
    val isVideo: Boolean
        get() = mediaType == "video" || videoUrl.isNotBlank()
}

data class StoryGroupDto(
    val author: AuthorDto,
    val isOwn: Boolean,
    val hasUnseen: Boolean,
    val stories: List<StoryDto>
)

data class StoriesResponse(
    val groups: List<StoryGroupDto>
)

data class StorySingleResponse(
    val story: StoryDto
)

data class StoryViewResponse(
    val viewed: Boolean
)

data class DirectMessageDto(
    val id: String,
    val senderId: String,
    val receiverId: String,
    val body: String,
    val readAt: String = "",
    val createdAt: String,
    val imageUrl: String = "",
    val audioData: String = "",
    val audioDurationSec: Int = 0,
    val replyToId: String = "",
    val replyToSender: String = "",
    val replyToText: String = "",
    val reactions: Map<String, String> = emptyMap(),
    val sharedPostId: String = "",
    val sharedPostAuthor: String = "",
    val sharedPostCaption: String = "",
    val sharedPostThumb: String = "",
    val seen: Boolean = false
)

data class ConversationDto(
    val partner: AuthorDto,
    val lastMessage: String,
    val lastMessageAt: String,
    val unreadCount: Int,
    val folder: String = "primary", // "primary" | "general" | "requests"
    val isPartnerOnline: Boolean = false,
    val nickname: String = "",
    val themeKey: String = "default"
)

data class ConversationsResponse(
    val conversations: List<ConversationDto>
)

data class MessagesThreadResponse(
    val partner: AuthorDto,
    val messages: List<DirectMessageDto>,
    val vanishMode: Boolean = false,
    val themeKey: String = "default",
    val nickname: String = "",
    val isPartnerTyping: Boolean = false
)

data class MessageSingleResponse(
    val message: DirectMessageDto
)

data class SendMessageRequest(
    val body: String
)

data class FollowRequestDto(
    val id: String,
    val fromUid: String,
    val fromName: String,
    val fromUsername: String,
    val fromPhoto: String = "",
    val toUid: String,
    val createdAt: String = ""
)

data class NotificationDto(
    val id: String,
    val fromUid: String,
    val fromName: String,
    val fromUsername: String,
    val fromPhoto: String = "",
    val text: String,
    val kind: String = "activity", // "post" | "reel" | "story" | "follow" | "activity"
    val targetId: String = "",
    val read: Boolean = false,
    val createdAt: String = "",
    val createdAtMillis: Long = 0L
)

data class NoteDto(
    val uid: String,
    val username: String,
    val fullName: String,
    val avatarUrl: String = "",
    val text: String,
    val createdAt: String = ""
)

data class GroupChatDto(
    val id: String,
    val name: String,
    val members: List<String> = emptyList(),
    val lastMessage: String = "",
    val lastMessageAt: String = ""
)

data class ChannelMessageDto(
    val id: String,
    val text: String,
    val authorId: String,
    val createdAt: String = ""
)

data class BroadcastChannelDto(
    val id: String,
    val name: String,
    val ownerId: String,
    val ownerName: String,
    val messages: List<ChannelMessageDto> = emptyList()
)

data class HighlightItemDto(
    val id: String,
    val imageUrl: String,
    val caption: String = "",
    val savedAt: String = "",
    val videoUrl: String = "",
    val thumbnailUrl: String = "",
    val mediaType: String = "image",
    val musicTitle: String = ""
)

data class HighlightDto(
    val id: String,
    val title: String,
    val pinned: Boolean = false,
    val items: List<HighlightItemDto> = emptyList()
)

data class AudioTrackDto(
    val id: String,
    val title: String,
    val artist: String,
    val creatorName: String = "",
    val usesCount: Int = 0,
    val audioUrl: String = ""
)

data class LiveCommentDto(
    val id: String,
    val senderId: String,
    val senderName: String,
    val text: String,
    val createdAt: String = ""
)

data class LiveStreamDto(
    val id: String,
    val hostId: String,
    val hostName: String,
    val hostUsername: String,
    val hostPhoto: String = "",
    val title: String,
    val audience: String = "everyone",
    val status: String = "live",
    val viewersCount: Int = 1,
    val heartCount: Int = 0,
    val startedAtMillis: Long = 0L
)

data class CallSessionDto(
    val id: String = "",
    val callerId: String = "",
    val callerName: String = "",
    val callerAvatar: String = "",
    val calleeId: String = "",
    val calleeName: String = "",
    val calleeAvatar: String = "",
    val callType: String = "voice",
    val status: String = "ringing",
    val createdAtMillis: Long = 0L,
    val answeredAtMillis: Long = 0L
)

data class ContentInsightItemDto(
    val id: String = "",
    val type: String = "post",
    val thumbUrl: String = "",
    val caption: String = "",
    val createdAt: String = "",
    val createdAtMillis: Long = 0L,
    val viewsCount: Int = 0,
    val likesCount: Int = 0,
    val commentsCount: Int = 0,
    val sharesCount: Int = 0,
    val followsCount: Int = 0
) {
    val interactionsCount: Int get() = likesCount + commentsCount + sharesCount
}

data class InsightsSummaryDto(
    val postsCount: Int = 0,
    val reelsCount: Int = 0,
    val storiesCount: Int = 0,
    val followersCount: Int = 0,
    val newFollowers1d: Int = 0,
    val newFollowers30d: Int = 0,
    val totalLikes: Int = 0,
    val totalComments: Int = 0,
    val totalShares: Int = 0,
    val totalViews: Int = 0,
    val reelViews: Int = 0,
    val postViews: Int = 0,
    val storyViews: Int = 0,
    val estimatedReach: Int = 0,
    val closeFriendsCount: Int = 0,
    val contentItems: List<ContentInsightItemDto> = emptyList()
)
