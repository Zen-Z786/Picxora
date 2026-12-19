package com.picxora.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.PostDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.i18n.formatRelativeTime
import com.picxora.app.ui.components.CommentsBottomSheet
import com.picxora.app.ui.components.PicxoraGradientButton
import com.picxora.app.ui.components.PicxoraVideoPlayer
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.components.VerifiedBadge
import com.picxora.app.ui.theme.InstaPink
import com.picxora.app.viewmodel.FeedUiState
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ReelsScreen(
    uiState: FeedUiState,
    currentUserId: String,
    resolveUrl: (String) -> String,
    onRefresh: () -> Unit,
    onCreatePostClick: () -> Unit,
    onAuthorClick: (String) -> Unit,
    onLikeToggle: (PostDto) -> Unit,
    onBookmarkToggle: (PostDto) -> Unit,
    onOpenComments: (PostDto) -> Unit,
    onCloseComments: () -> Unit,
    onAddComment: (String) -> Unit,
    onDeleteComment: (String) -> Unit,
    onRefreshWithScope: (String) -> Unit = { onRefresh() },
    onShareClick: ((PostDto) -> Unit)? = null
) {
    val strings = LocalStrings.current
    val reels = uiState.reelsPosts
    var reelsScope by remember { mutableStateOf("discover") }

    LaunchedEffect(reelsScope) {
        onRefreshWithScope(reelsScope)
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
            }
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF06050B))
    ) {
        when {
            uiState.isLoadingReels && reels.isEmpty() -> {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                    color = Color.White
                )
            }

            reels.isEmpty() -> {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
                    tonalElevation = 2.dp,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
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
                                imageVector = Icons.Outlined.SmartDisplay,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = strings.noReelsYet,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.noReelsSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        PicxoraGradientButton(
                            text = strings.createPostTitle,
                            onClick = onCreatePostClick,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            else -> {
                val pagerState = rememberPagerState(pageCount = { reels.size })
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { index -> reels[index].id }
                ) { index ->
                    val post = reels[index]
                    var showHeartPulse by remember { mutableStateOf(false) }
                    var isMuted by remember { mutableStateOf(false) }
                    val isActivePage = pagerState.currentPage == index

                    LaunchedEffect(showHeartPulse) {
                        if (showHeartPulse) {
                            delay(650)
                            showHeartPulse = false
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(post.id, post.isLiked) {
                                detectTapGestures(
                                    onTap = {
                                        if (post.isVideo) isMuted = !isMuted
                                    },
                                    onDoubleTap = {
                                        showHeartPulse = true
                                        if (!post.isLiked) {
                                            onLikeToggle(post)
                                        }
                                    }
                                )
                            }
                    ) {
                        if (post.isVideo) {
                            PicxoraVideoPlayer(
                                videoSource = resolveUrl(post.videoUrl),
                                posterSource = resolveUrl(post.gridThumbUrl),
                                isPlaying = isActivePage,
                                muted = isMuted,
                                cropFill = true,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            AsyncImage(
                                model = ImageCompressor.toCoilModel(resolveUrl(post.imageUrl)),
                                contentDescription = post.caption,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        // Top & bottom scrim gradients so overlay text/icons stay crisp
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.55f), Color.Transparent)
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.84f))
                                    )
                                )
                        )

                        AnimatedVisibility(
                            visible = showHeartPulse,
                            enter = scaleIn() + fadeIn(),
                            exit = scaleOut() + fadeOut(),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Favorite,
                                contentDescription = null,
                                tint = InstaPink,
                                modifier = Modifier.size(92.dp)
                            )
                        }

                        if (post.isVideo) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.45f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 64.dp, end = 16.dp)
                                    .clickable { isMuted = !isMuted }
                            ) {
                                Icon(
                                    imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                    contentDescription = "Audio",
                                    tint = Color.White,
                                    modifier = Modifier
                                        .padding(8.dp)
                                        .size(18.dp)
                                )
                            }
                        }

                        // Right-side Reels actions column
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 26.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (onShareClick != null) {
                                IconButton(
                                    onClick = { onShareClick(post) },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.35f))
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = "Share",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            IconButton(
                                    onClick = { onLikeToggle(post) },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.35f))
                                ) {
                                    Icon(
                                        imageVector = if (post.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (post.isLiked) Color(0xFFFF4D8D) else Color.White,
                                        modifier = Modifier.size(26.dp)
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                if (!post.hideLikeCount) {
                                    Text(
                                        text = post.likesCount.toString(),
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                if (onShareClick != null) {
                                IconButton(
                                    onClick = { onShareClick(post) },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.35f))
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = "Share",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            IconButton(
                                    onClick = { onOpenComments(post) },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.35f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ChatBubbleOutline,
                                        contentDescription = strings.commentsTitle,
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = post.commentsCount.toString(),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (onShareClick != null) {
                                IconButton(
                                    onClick = { onShareClick(post) },
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.35f))
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Outlined.Send,
                                        contentDescription = "Share",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onBookmarkToggle(post) },
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.35f))
                            ) {
                                Icon(
                                    imageVector = if (post.isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                                    contentDescription = null,
                                    tint = if (post.isBookmarked) MaterialTheme.colorScheme.secondary else Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        // Bottom-left creator & caption info
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, end = 80.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.clickable { onAuthorClick(post.author.username) }
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(post.author.avatarUrl),
                                    fallbackName = post.author.fullName,
                                    size = 38.dp,
                                    showRing = true
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(
                                            text = "@${post.author.username}",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        VerifiedBadge(
                                            isVerified = post.author.isVerified,
                                            verifiedTier = post.author.verifiedTier,
                                            size = 13.dp
                                        )
                                    }
                                    if (post.location.isNotBlank()) {
                                        Text(
                                            text = post.location,
                                            color = Color.White.copy(alpha = 0.8f),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }

                            if (post.caption.isNotBlank()) {
                                Text(
                                    text = post.caption,
                                    color = Color.White,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (post.musicTitle.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.MusicNote,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "${post.musicTitle} · ${post.musicArtist}".trim(' ', '·'),
                                        color = Color.White.copy(alpha = 0.9f),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1
                                    )
                                }
                            }

                            val relTime = formatRelativeTime(post.createdAt, strings)
                            if (relTime.isNotBlank()) {
                                Text(
                                    text = relTime,
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // Top Reels overlay bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = strings.reelsTab,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("discover" to "For You", "following" to "Friends").forEach { (key, label) ->
                        val active = reelsScope == key
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (active) Color.White.copy(alpha = 0.25f) else Color.Black.copy(alpha = 0.35f),
                            modifier = Modifier.clickable { reelsScope = key }
                        ) {
                            Text(
                                text = label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
            IconButton(onClick = onCreatePostClick) {
                Icon(
                    imageVector = Icons.Outlined.AddBox,
                    contentDescription = strings.createPostTitle,
                    tint = Color.White
                )
            }
        }
    }
}
