package com.picxora.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.picxora.app.R
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.model.FollowRequestDto
import com.picxora.app.data.model.LiveStreamDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.data.model.StoryDto
import com.picxora.app.data.model.StoryGroupDto
import com.picxora.app.data.model.StoryStickerDto
import com.picxora.app.data.model.UserDto
import com.picxora.app.data.model.UserSummaryDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.media.editor.VideoEditConfig
import com.picxora.app.ui.components.CommentsBottomSheet
import com.picxora.app.ui.components.NotificationsBottomSheet
import com.picxora.app.ui.components.PicxoraGradientButton
import com.picxora.app.ui.components.PostCard
import com.picxora.app.ui.components.StoryBar
import com.picxora.app.ui.components.StoryComposerDialog
import com.picxora.app.ui.components.StoryViewerDialog
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.theme.PicxoraBrandGradient
import com.picxora.app.viewmodel.FeedUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedScreen(
    uiState: FeedUiState,
    currentUser: UserDto,
    currentLanguage: AppLanguage,
    resolveUrl: (String) -> String,
    onLanguageChange: (AppLanguage) -> Unit,
    onScopeChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenChat: () -> Unit,
    onCreatePostClick: () -> Unit,
    onUploadStory: (Uri, String, () -> Unit) -> Unit,
    onMarkStoryViewed: (String) -> Unit,
    onDeleteStory: (String) -> Unit,
    onAuthorClick: (String) -> Unit,
    onLikeToggle: (PostDto) -> Unit,
    onBookmarkToggle: (PostDto) -> Unit,
    onDeletePost: (PostDto) -> Unit,
    onOpenComments: (PostDto) -> Unit,
    onCloseComments: () -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onReplyComment: (String, String, String) -> Unit = { _, _, _ -> },
    onPinComment: (String) -> Unit = {},
    onHashtagClick: (String) -> Unit = {},
    onEditPost: (PostDto, String, String) -> Unit = { _, _, _ -> },
    onPinPost: (PostDto) -> Unit = {},
    onArchivePost: (PostDto) -> Unit = {},
    onToggleHideCounts: (PostDto) -> Unit = {},
    onSaveToCollection: (PostDto, String) -> Unit = { _, _ -> },
    onReportPost: (PostDto, String) -> Unit = { _, _ -> },
    shareTargets: List<UserSummaryDto> = emptyList(),
    onSharePostToUser: (String, PostDto) -> Unit = { _, _ -> },
    onLoadNotifications: (Boolean) -> Unit = {},
    onAcceptFollowRequest: (FollowRequestDto) -> Unit = {},
    onDeclineFollowRequest: (String) -> Unit = {},
    onInteractStory: (String, String, Int?, String, Int?) -> Unit = { _, _, _, _, _ -> },
    onOpenStoryViewers: (String) -> Unit = {},
    onReplyStoryDm: (String, String) -> Unit = { _, _ -> },
    onAddToHighlight: (String, StoryDto) -> Unit = { _, _ -> },
    onUploadRichStory: (Uri, String, String, String, String, StoryStickerDto?, VideoEditConfig, () -> Unit) -> Unit = { u, c, _, _, _, _, _, d ->
        onUploadStory(u, c, d)
    },
    onWatchLiveStream: (LiveStreamDto) -> Unit = {},
    onClearStatusBanner: () -> Unit = {},
    isFeedActive: Boolean = true,
    onOpenReelFromFeed: (PostDto) -> Unit = {}
) {
    val strings = LocalStrings.current
    val currentUserId = currentUser.id
    var activeStoryGroup by remember { mutableStateOf<StoryGroupDto?>(null) }
    var pendingStoryUri by remember { mutableStateOf<Uri?>(null) }
    var showNotificationsSheet by remember { mutableStateOf(false) }
    var shareTargetPost by remember { mutableStateOf<PostDto?>(null) }
    var isFeedVideoMuted by remember { mutableStateOf(false) }

    val storyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingStoryUri = uri
        }
    }

    // Match visual StoryBar order: own group first, then unseen others, then seen others
    val orderedStoryGroups = remember(uiState.storyGroups) {
        val own = uiState.storyGroups.filter { it.isOwn }
        val others = uiState.storyGroups.filterNot { it.isOwn }
        own + others.filter { it.hasUnseen } + others.filterNot { it.hasUnseen }
    }

    // Snapshot queue order when opening the viewer so marking current story seen doesn't reorder groups mid-session
    var sessionQueueIds by remember { mutableStateOf<List<String>>(emptyList()) }
    LaunchedEffect(activeStoryGroup != null) {
        sessionQueueIds = if (activeStoryGroup != null) {
            orderedStoryGroups.map { it.author.id }
        } else {
            emptyList()
        }
    }

    // Keep open story group synced when stories list refreshes (e.g. after delete)
    val syncedActiveGroup = activeStoryGroup?.let { open ->
        orderedStoryGroups.firstOrNull { it.author.id == open.author.id }
    }
    if (syncedActiveGroup != null) {
        val queue = sessionQueueIds.ifEmpty { orderedStoryGroups.map { it.author.id } }
        val queueIdx = queue.indexOf(syncedActiveGroup.author.id)
        StoryViewerDialog(
            group = syncedActiveGroup,
            currentUserId = currentUserId,
            resolveUrl = resolveUrl,
            onViewed = onMarkStoryViewed,
            onDelete = onDeleteStory,
            onDismiss = { activeStoryGroup = null },
            storyViewers = uiState.activeStoryViewers,
            isLoadingViewers = uiState.isLoadingStoryViewers,
            onLoadViewers = onOpenStoryViewers,
            onInteract = onInteractStory,
            onReplyDm = onReplyStoryDm,
            onAddToHighlight = onAddToHighlight,
            onNextGroup = {
                // Only auto-switch to subsequent users who still have unseen stories; otherwise return to Home
                val nextUnseenGroup = queue
                    .drop((queueIdx + 1).coerceAtLeast(0))
                    .mapNotNull { uid -> uiState.storyGroups.firstOrNull { it.author.id == uid } }
                    .firstOrNull { it.hasUnseen && it.stories.isNotEmpty() }
                activeStoryGroup = nextUnseenGroup
            },
            onPreviousGroup = {
                if (queueIdx > 0) {
                    val prevUid = queue[queueIdx - 1]
                    activeStoryGroup = uiState.storyGroups.firstOrNull { it.author.id == prevUid }
                }
            }
        )
    }

    pendingStoryUri?.let { uri ->
        StoryComposerDialog(
            imageUri = uri,
            isUploading = uiState.isUploadingStory,
            onDismiss = { pendingStoryUri = null },
            onShare = { editedUri, cap, aud, music, mention, sticker, videoEditCfg ->
                onUploadRichStory(editedUri, cap, aud, music, mention, sticker, videoEditCfg) {
                    pendingStoryUri = null
                }
            }
        )
    }

    if (uiState.commentsState.post != null) {
        CommentsBottomSheet(
            comments = uiState.commentsState.comments,
            isLoading = uiState.commentsState.isLoading,
            currentUserId = currentUserId,
            postAuthorId = uiState.commentsState.post.author.id,
            resolveUrl = resolveUrl,
            onDismiss = onCloseComments,
            onAddComment = onAddComment,
            onDeleteComment = onDeleteComment,
            onAuthorClick = { username ->
                onCloseComments()
                onAuthorClick(username)
            },
            onReplyComment = onReplyComment,
            onPinComment = onPinComment
        )
    }

    shareTargetPost?.let { targetPost ->
        AlertDialog(
            onDismissRequest = { shareTargetPost = null },
            title = { Text("Share to Chat", fontWeight = FontWeight.Bold) },
            text = {
                if (shareTargets.isEmpty()) {
                    Text("No users available yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shareTargets.filter { it.id != currentUserId }.take(8).forEach { person ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        onSharePostToUser(person.id, targetPost)
                                        shareTargetPost = null
                                    }
                                    .padding(vertical = 6.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(person.avatarUrl),
                                    fallbackName = person.fullName,
                                    size = 36.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Text("@${person.username}", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { shareTargetPost = null }) { Text(strings.cancel) }
            }
        )
    }

    if (showNotificationsSheet) {
        NotificationsBottomSheet(
            notifications = uiState.notifications,
            followRequests = uiState.followRequests,
            isLoading = uiState.isLoadingNotifications,
            resolveUrl = resolveUrl,
            onDismiss = { showNotificationsSheet = false },
            onRefresh = { onLoadNotifications(true) },
            onAcceptRequest = onAcceptFollowRequest,
            onDeclineRequest = onDeclineFollowRequest,
            onAuthorClick = onAuthorClick
        )
    }

    val listState = rememberLazyListState()
    val videoPostIds = remember(uiState.posts) {
        uiState.posts.filter { it.isVideo }.map { it.id }.toSet()
    }
    val activeVideoPostId by remember(videoPostIds) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val viewportCenter = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
            layout.visibleItemsInfo
                .filter { info -> (info.key as? String)?.let { videoPostIds.contains(it) } == true }
                .minByOrNull { info -> kotlin.math.abs((info.offset + info.size / 2) - viewportCenter) }
                ?.key as? String
        }
    }

    PullToRefreshBox(
        isRefreshing = uiState.isLoading,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize()
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize()
        ) {
            item(key = "feed_header") {
                TopAppBar(
                    windowInsets = WindowInsets(0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.drawable.ic_picxora_logo),
                                contentDescription = strings.appName,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Text(
                                text = strings.appName,
                                maxLines = 1,
                                softWrap = false,
                                style = TextStyle(
                                    brush = PicxoraBrandGradient,
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = onCreatePostClick) {
                            Icon(
                                imageVector = Icons.Outlined.AddBox,
                                contentDescription = strings.createPostTitle,
                                modifier = Modifier.size(25.dp)
                            )
                        }
                        IconButton(onClick = {
                            onLoadNotifications(true)
                            showNotificationsSheet = true
                        }) {
                            BadgedBox(
                                badge = {
                                    if (uiState.unreadNotificationsCount > 0) {
                                        Badge {
                                            Text(uiState.unreadNotificationsCount.coerceAtMost(99).toString())
                                        }
                                    }
                                }
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_notifications_bell),
                                    contentDescription = strings.notificationsTitle,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                )
            }

            item(key = "story_bar") {
                StoryBar(
                    currentUser = currentUser,
                    storyGroups = uiState.storyGroups,
                    resolveUrl = resolveUrl,
                    onAddStoryClick = {
                        storyPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    onStoryGroupClick = { group -> activeStoryGroup = group },
                        liveStreams = uiState.activeLiveStreams,
                        onLiveStreamClick = onWatchLiveStream
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                }

                when {
                    uiState.isLoading && uiState.posts.isEmpty() -> {
                        item(key = "feed_loading") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 72.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                CircularProgressIndicator()
                            }
                        }
                    }
                    uiState.error != null && uiState.posts.isEmpty() -> {
                        item(key = "feed_error") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 24.dp, vertical = 56.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(uiState.error, textAlign = TextAlign.Center)
                                Spacer(modifier = Modifier.height(12.dp))
                                PicxoraGradientButton(
                                    text = strings.retry,
                                    onClick = onRefresh,
                                    modifier = Modifier.width(160.dp)
                                )
                            }
                        }
                    }
                    uiState.posts.isEmpty() -> {
                        item(key = "feed_empty") {
                            ElevatedCard(
                                shape = RoundedCornerShape(22.dp),
                                colors = CardDefaults.elevatedCardColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier
                                    .padding(horizontal = 24.dp, vertical = 32.dp)
                                    .fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(64.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.PhotoCamera,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(16.dp))
                                    Text(
                                        text = strings.emptyFeedTitle,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = strings.emptyFeedSubtitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(20.dp))
                                    PicxoraGradientButton(
                                        text = strings.createPostTitle,
                                        onClick = onCreatePostClick,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                    else -> {
                        items(uiState.posts, key = { it.id }) { post ->
                            PostCard(
                                post = post,
                                resolveUrl = resolveUrl,
                                currentUserId = currentUserId,
                                onAuthorClick = onAuthorClick,
                                onLikeToggle = onLikeToggle,
                                onBookmarkToggle = onBookmarkToggle,
                                onCommentClick = onOpenComments,
                                onDeleteClick = onDeletePost,
                                onShareClick = { shareTargetPost = it },
                                onHashtagClick = onHashtagClick,
                                onEditPostClick = onEditPost,
                                onPinPostClick = onPinPost,
                                onArchivePostClick = onArchivePost,
                                onToggleHideCountsClick = onToggleHideCounts,
                                onSaveToCollectionClick = onSaveToCollection,
                                onReportPostClick = onReportPost,
                                isVideoPlaying = isFeedActive &&
                                    syncedActiveGroup == null &&
                                    pendingStoryUri == null &&
                                    !showNotificationsSheet &&
                                    uiState.commentsState.post == null &&
                                    shareTargetPost == null &&
                                    (activeVideoPostId == null || activeVideoPostId == post.id),
                                isVideoMuted = isFeedVideoMuted,
                                onToggleVideoMute = { isFeedVideoMuted = !isFeedVideoMuted },
                                onReelClick = onOpenReelFromFeed
                            )
                        }
                    }
                }
            }
        }
}
