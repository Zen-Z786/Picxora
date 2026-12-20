package com.picxora.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material.icons.outlined.FolderSpecial
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.PostDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.i18n.formatRelativeTime
import com.picxora.app.ui.theme.InstaPink
import kotlinx.coroutines.delay

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PostCard(
    post: PostDto,
    resolveUrl: (String) -> String,
    currentUserId: String?,
    onAuthorClick: (String) -> Unit,
    onLikeToggle: (PostDto) -> Unit,
    onBookmarkToggle: (PostDto) -> Unit,
    onCommentClick: (PostDto) -> Unit,
    onDeleteClick: ((PostDto) -> Unit)? = null,
    onShareClick: ((PostDto) -> Unit)? = null,
    onHashtagClick: ((String) -> Unit)? = null,
    onEditPostClick: ((PostDto, String, String) -> Unit)? = null,
    onPinPostClick: ((PostDto) -> Unit)? = null,
    onArchivePostClick: ((PostDto) -> Unit)? = null,
    onToggleHideCountsClick: ((PostDto) -> Unit)? = null,
    onSaveToCollectionClick: ((PostDto, String) -> Unit)? = null,
    onReportPostClick: ((PostDto, String) -> Unit)? = null,
    isVideoPlaying: Boolean = true,
    isVideoMuted: Boolean? = null,
    onToggleVideoMute: (() -> Unit)? = null,
    onReelClick: ((PostDto) -> Unit)? = null
) {
    val strings = LocalStrings.current
    val isOwner = currentUserId == post.author.id
    var showHeartOverlay by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showEditDialog by remember { mutableStateOf(false) }
    var showCollectionDialog by remember { mutableStateOf(false) }
    var showReportDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var zoomImageUrl by remember { mutableStateOf<String?>(null) }

    zoomImageUrl?.let { zUrl ->
        ZoomableImageViewerDialog(
            imageUrl = zUrl,
            showDownload = false,
            onDismiss = { zoomImageUrl = null }
        )
    }

    LaunchedEffect(showHeartOverlay) {
        if (showHeartOverlay) {
            delay(650)
            showHeartOverlay = false
        }
    }

    if (showOptionsSheet) {
        ModalBottomSheet(
            onDismissRequest = { showOptionsSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Post Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                if (onSaveToCollectionClick != null) {
                    PostOptionItem(Icons.Outlined.FolderSpecial, "Save to Collection") {
                        showOptionsSheet = false
                        showCollectionDialog = true
                    }
                }
                if (onShareClick != null) {
                    PostOptionItem(Icons.AutoMirrored.Outlined.Send, "Share to Chat") {
                        showOptionsSheet = false
                        onShareClick(post)
                    }
                }
                PostOptionItem(Icons.Outlined.QrCode2, "Post QR / Link Card") {
                    showOptionsSheet = false
                    showQrDialog = true
                }

                if (isOwner) {
                    if (onEditPostClick != null) {
                        PostOptionItem(Icons.Outlined.Edit, "Edit Caption & Location") {
                            showOptionsSheet = false
                            showEditDialog = true
                        }
                    }
                    if (onPinPostClick != null) {
                        PostOptionItem(
                            Icons.Default.PushPin,
                            if (post.isPinned) "Unpin from Profile" else "Pin to Profile"
                        ) {
                            showOptionsSheet = false
                            onPinPostClick(post)
                        }
                    }
                    if (onArchivePostClick != null) {
                        PostOptionItem(Icons.Outlined.Archive, "Move to Archive") {
                            showOptionsSheet = false
                            onArchivePostClick(post)
                        }
                    }
                    if (onToggleHideCountsClick != null) {
                        PostOptionItem(
                            Icons.Outlined.VisibilityOff,
                            if (post.hideLikeCount) "Show Like & Share Counts" else "Hide Like & Share Counts"
                        ) {
                            showOptionsSheet = false
                            onToggleHideCountsClick(post)
                        }
                    }
                    if (onDeleteClick != null) {
                        PostOptionItem(
                            Icons.Default.DeleteOutline,
                            strings.deletePost,
                            tint = MaterialTheme.colorScheme.error
                        ) {
                            showOptionsSheet = false
                            onDeleteClick(post)
                        }
                    }
                } else if (onReportPostClick != null) {
                    PostOptionItem(
                        Icons.Outlined.Flag,
                        "Report Post",
                        tint = MaterialTheme.colorScheme.error
                    ) {
                        showOptionsSheet = false
                        showReportDialog = true
                    }
                }
            }
        }
    }

    if (showEditDialog && onEditPostClick != null) {
        var newCaption by remember(post.id) { mutableStateOf(post.caption) }
        var newLocation by remember(post.id) { mutableStateOf(post.location) }
        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = { Text("Edit Post", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newCaption,
                        onValueChange = { newCaption = it },
                        label = { Text(strings.captionHint) },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newLocation,
                        onValueChange = { newLocation = it },
                        label = { Text(strings.locationHint) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onEditPostClick(post, newCaption, newLocation)
                    showEditDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showCollectionDialog && onSaveToCollectionClick != null) {
        var customCol by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCollectionDialog = false },
            title = { Text("Save to Collection", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Favorites", "Travel", "Ideas").forEach { preset ->
                            FilterChip(
                                selected = customCol == preset,
                                onClick = { customCol = preset },
                                label = { Text(preset) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = customCol,
                        onValueChange = { customCol = it },
                        label = { Text("Collection Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    onSaveToCollectionClick(post, customCol.ifBlank { "All" })
                    showCollectionDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showCollectionDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showReportDialog && onReportPostClick != null) {
        var reason by remember { mutableStateOf("Spam or misleading") }
        AlertDialog(
            onDismissRequest = { showReportDialog = false },
            title = { Text("Report Post", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = reason,
                    onValueChange = { reason = it },
                    label = { Text("Reason") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        onReportPostClick(post, reason)
                        showReportDialog = false
                    }
                ) { Text("Report") }
            },
            dismissButton = {
                TextButton(onClick = { showReportDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    if (showQrDialog) {
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Picxora Post Card", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(140.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.QrCode2,
                                contentDescription = null,
                                modifier = Modifier.size(92.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Text("@${post.author.username} · picxora://post/${post.id.take(8)}", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    val isReelCard = post.isReel || post.isVideo

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
    ) {
        if (!isReelCard) {
            PostAuthorHeaderRow(
                post = post,
                resolveUrl = resolveUrl,
                onDarkOverlay = false,
                onAuthorClick = onAuthorClick,
                onOpenOptions = { showOptionsSheet = true }
            )
        }

        // Photo, Reel Video, or Multi-Image Carousel with Double-Tap Heart Animation
        val slides = remember(post.id, post.mediaList, post.imageUrl) {
            if (post.mediaList.isNotEmpty()) post.mediaList else listOf(post.imageUrl)
        }
        val pagerState = rememberPagerState(pageCount = { slides.size })
        var localMuted by remember(post.id) { mutableStateOf(false) }
        val isMuted = isVideoMuted ?: localMuted
        val toggleMute: () -> Unit = {
            if (onToggleVideoMute != null) onToggleVideoMute() else localMuted = !localMuted
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(if (isReelCard) 0.72f else 1f)
                .clipToBounds()
                .pointerInput(post.id, post.isLiked, post.isVideo, slides, onReelClick) {
                    detectTapGestures(
                        onTap = {
                            if (post.isVideo) {
                                if (onReelClick != null) {
                                    onReelClick(post)
                                } else {
                                    toggleMute()
                                }
                            } else if (slides.isNotEmpty()) {
                                val target = slides[pagerState.currentPage.coerceIn(0, slides.lastIndex)]
                                zoomImageUrl = resolveUrl(target)
                            }
                        },
                        onDoubleTap = {
                            showHeartOverlay = true
                            if (!post.isLiked) {
                                onLikeToggle(post)
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            if (post.isVideo) {
                PicxoraVideoPlayer(
                    videoSource = resolveUrl(post.videoUrl),
                    posterSource = resolveUrl(post.gridThumbUrl),
                    isPlaying = isVideoPlaying && !showOptionsSheet,
                    muted = isMuted,
                    cropFill = true,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(78.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.48f), Color.Transparent)
                            )
                        )
                )
                PostAuthorHeaderRow(
                    post = post,
                    resolveUrl = resolveUrl,
                    onDarkOverlay = true,
                    onAuthorClick = onAuthorClick,
                    onOpenOptions = { showOptionsSheet = true },
                    modifier = Modifier.align(Alignment.TopCenter)
                )
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.55f),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(12.dp)
                        .clickable { toggleMute() }
                ) {
                    Icon(
                        imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Mute",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(7.dp)
                            .size(16.dp)
                    )
                }
            } else if (slides.size == 1) {
                AsyncImage(
                    model = ImageCompressor.toCoilModel(resolveUrl(slides.first())),
                    contentDescription = post.caption,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    AsyncImage(
                        model = ImageCompressor.toCoilModel(resolveUrl(slides[page])),
                        contentDescription = post.caption,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.Black.copy(alpha = 0.6f),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1}/${slides.size}",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = showHeartOverlay,
                enter = scaleIn(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) + fadeIn(),
                exit = scaleOut() + fadeOut()
            ) {
                Icon(
                    imageVector = Icons.Filled.Favorite,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.92f),
                    modifier = Modifier.size(92.dp)
                )
            }
        }

        if (slides.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.Center
            ) {
                repeat(slides.size) { i ->
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 2.5.dp)
                            .size(if (i == pagerState.currentPage) 7.dp else 5.dp)
                            .clip(CircleShape)
                            .background(
                                if (i == pagerState.currentPage) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                }
                            )
                    )
                }
            }
        }

        // Action Buttons Row with inline counts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onLikeToggle(post) }
                ) {
                    Icon(
                        imageVector = if (post.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                        contentDescription = "Like",
                        tint = if (post.isLiked) InstaPink else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(24.dp)
                    )
                    if (!post.hideLikeCount && post.likesCount > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = post.likesCount.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { onCommentClick(post) }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ChatBubbleOutline,
                        contentDescription = strings.commentsTitle,
                        modifier = Modifier.size(22.dp)
                    )
                    if (post.commentsCount > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = post.commentsCount.toString(),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                if (onShareClick != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onShareClick(post) }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.Send,
                            contentDescription = "Share",
                            modifier = Modifier.size(22.dp)
                        )
                        if (!post.hideShareCount && post.shareCount > 0) {
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = post.shareCount.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = if (post.isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                contentDescription = strings.savedTab,
                modifier = Modifier
                    .size(24.dp)
                    .clickable { onBookmarkToggle(post) }
            )
        }

        // Likes, Linkified Caption (#hashtag & @mention), Comments link & Timestamp
        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            if (!post.hideLikeCount) {
                Text(
                    text = strings.likesCount(post.likesCount),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            } else if (post.likesCount > 0) {
                Text(
                    text = "Liked by others",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (post.caption.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                val linkColor = MaterialTheme.colorScheme.primary
                val tagRegex = Regex("(#\\w+|@[a-zA-Z0-9_.]+)")
                val annotated = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(post.author.username)
                        append(" ")
                    }
                    var lastIndex = 0
                    for (match in tagRegex.findAll(post.caption)) {
                        if (match.range.first > lastIndex) {
                            append(post.caption.substring(lastIndex, match.range.first))
                        }
                        val token = match.value
                        withLink(
                            LinkAnnotation.Clickable(tag = token) {
                                if (token.startsWith("@")) {
                                    onAuthorClick(token.removePrefix("@"))
                                } else {
                                    onHashtagClick?.invoke(token)
                                }
                            }
                        ) {
                            withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium)) {
                                append(token)
                            }
                        }
                        lastIndex = match.range.last + 1
                    }
                    if (lastIndex < post.caption.length) {
                        append(post.caption.substring(lastIndex))
                    }
                }
                Text(text = annotated, style = MaterialTheme.typography.bodyMedium)
            }

            if (post.commentsCount > 0) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = strings.viewAllComments(post.commentsCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.clickable { onCommentClick(post) }
                )
            }

            val relTime = formatRelativeTime(post.createdAt, strings)
            if (relTime.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = relTime,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
    }
}

@Composable
private fun PostAuthorHeaderRow(
    post: PostDto,
    resolveUrl: (String) -> String,
    onDarkOverlay: Boolean,
    onAuthorClick: (String) -> Unit,
    onOpenOptions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val primaryColor = if (onDarkOverlay) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryColor = if (onDarkOverlay) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable { onAuthorClick(post.author.username) },
            verticalAlignment = Alignment.CenterVertically
        ) {
            UserAvatar(
                imageUrl = resolveUrl(post.author.avatarUrl),
                fallbackName = post.author.fullName,
                size = 38.dp,
                showRing = true
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = post.author.username,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = primaryColor
                    )
                    VerifiedBadge(
                        isVerified = post.author.isVerified,
                        verifiedTier = post.author.verifiedTier,
                        size = 14.dp
                    )
                    if (post.isPinned) {
                        Icon(
                            imageVector = Icons.Default.PushPin,
                            contentDescription = "Pinned",
                            tint = if (onDarkOverlay) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                }
                if (post.musicTitle.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (onDarkOverlay) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "${post.musicTitle} · ${post.musicArtist}".trim(' ', '·'),
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryColor,
                            maxLines = 1
                        )
                    }
                } else if (post.location.isNotBlank()) {
                    Text(
                        text = post.location,
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryColor
                    )
                }
            }
        }

        IconButton(onClick = onOpenOptions) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "Options",
                tint = secondaryColor
            )
        }
    }
}

@Composable
private fun PostOptionItem(
    icon: ImageVector,
    label: String,
    tint: Color = MaterialTheme.colorScheme.onSurface,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        Spacer(Modifier.width(12.dp))
        Text(text = label, color = tint, fontWeight = FontWeight.Medium)
    }
}
