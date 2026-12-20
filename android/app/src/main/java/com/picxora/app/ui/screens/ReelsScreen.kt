package com.picxora.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.AddBox
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Share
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.picxora.app.R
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
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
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
    onShareClick: ((PostDto) -> Unit)? = null,
    isScreenActive: Boolean = true,
    onRecordShare: (PostDto) -> Unit = {},
    onHashtagClick: (String) -> Unit = {},
    onUseAudio: (title: String, artist: String, url: String) -> Unit = { _, _, _ -> },
    initialReel: PostDto? = null
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    val reels = remember(uiState.reelsPosts, initialReel) {
        if (initialReel == null) {
            uiState.reelsPosts
        } else if (uiState.reelsPosts.any { it.id == initialReel.id }) {
            uiState.reelsPosts
        } else {
            listOf(initialReel) + uiState.reelsPosts
        }
    }
    val pagerState = rememberPagerState(pageCount = { reels.size })
    var reelsScope by remember { mutableStateOf("discover") }
    var optionsTargetPost by remember { mutableStateOf<PostDto?>(null) }
    var captionTargetPost by remember { mutableStateOf<PostDto?>(null) }
    var audioTargetPost by remember { mutableStateOf<PostDto?>(null) }
    var pendingScrollReelId by remember(initialReel?.id) { mutableStateOf(initialReel?.id) }

    LaunchedEffect(reelsScope) {
        onRefreshWithScope(reelsScope)
    }

    LaunchedEffect(pendingScrollReelId, reels) {
        val targetId = pendingScrollReelId ?: return@LaunchedEffect
        val idx = reels.indexOfFirst { it.id == targetId }
        if (idx >= 0) {
            pagerState.scrollToPage(idx)
            pendingScrollReelId = null
        }
    }

    optionsTargetPost?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { optionsTargetPost = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Reel Options",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onBookmarkToggle(target)
                            optionsTargetPost = null
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (target.isBookmarked) Icons.Filled.Bookmark else Icons.Outlined.BookmarkBorder,
                            contentDescription = null,
                            tint = if (target.isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (target.isBookmarked) "Remove from Saved" else "Save Reel",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val link = resolveUrl(target.videoUrl.ifBlank { target.imageUrl })
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Watch @${target.author.username}'s Reel on Picxora: $link")
                            }
                            onRecordShare(target)
                            context.startActivity(Intent.createChooser(sendIntent, "Share Reel"))
                            optionsTargetPost = null
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = null)
                        Text("Share via Apps", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val link = resolveUrl(target.videoUrl.ifBlank { target.imageUrl })
                            clipboard.setText(AnnotatedString(link))
                            Toast.makeText(context, "Reel link copied", Toast.LENGTH_SHORT).show()
                            optionsTargetPost = null
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.Link, contentDescription = null)
                        Text("Copy Link", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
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

    captionTargetPost?.let { target ->
        ModalBottomSheet(
            onDismissRequest = { captionTargetPost = null },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            val songTitle = target.musicTitle.ifBlank { "Original audio" }
            val songArtist = target.musicArtist.ifBlank { "@${target.author.username}" }
            val relTime = formatRelativeTime(target.createdAt, strings)
            val linkColor = MaterialTheme.colorScheme.primary
            val tagRegex = Regex("(#\\w+|@[a-zA-Z0-9_.]+)")
            val annotatedCaption = remember(target.id, target.caption, linkColor) {
                buildAnnotatedString {
                    var lastIndex = 0
                    for (match in tagRegex.findAll(target.caption)) {
                        if (match.range.first > lastIndex) {
                            append(target.caption.substring(lastIndex, match.range.first))
                        }
                        val token = match.value
                        withLink(
                            LinkAnnotation.Clickable(tag = token) {
                                captionTargetPost = null
                                if (token.startsWith("@")) {
                                    onAuthorClick(token.removePrefix("@"))
                                } else {
                                    onHashtagClick(token)
                                }
                            }
                        ) {
                            withStyle(SpanStyle(color = linkColor, fontWeight = FontWeight.SemiBold)) {
                                append(token)
                            }
                        }
                        lastIndex = match.range.last + 1
                    }
                    if (lastIndex < target.caption.length) {
                        append(target.caption.substring(lastIndex))
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                captionTargetPost = null
                                onAuthorClick(target.author.username)
                            },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        UserAvatar(
                            imageUrl = resolveUrl(target.author.avatarUrl),
                            fallbackName = target.author.fullName,
                            size = 40.dp,
                            showRing = true
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = "@${target.author.username}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                VerifiedBadge(
                                    isVerified = target.author.isVerified,
                                    verifiedTier = target.author.verifiedTier,
                                    size = 14.dp
                                )
                            }
                            val metaLine = listOfNotNull(
                                target.location.takeIf { it.isNotBlank() },
                                relTime.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            if (metaLine.isNotBlank()) {
                                Text(
                                    text = metaLine,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(target.caption))
                            Toast.makeText(context, "Caption copied", Toast.LENGTH_SHORT).show()
                        }
                    ) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy Caption")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = annotatedCaption,
                        style = MaterialTheme.typography.bodyMedium,
                        lineHeight = 20.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            captionTargetPost = null
                            audioTargetPost = target
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FourColorAudioSquare(size = 24.dp)
                        Text(
                            text = "$songTitle · $songArtist",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    audioTargetPost?.let { audioPost ->
        val hasNamedMusic = audioPost.musicTitle.isNotBlank()
        val displayTitle = if (hasNamedMusic) audioPost.musicTitle else "Original audio"
        val displayArtist = audioPost.musicArtist.ifBlank { "@${audioPost.author.username}" }
        val matchingReels = remember(audioPost.id, reels, uiState.posts) {
            val combined = (reels + uiState.posts).distinctBy { it.id }
            combined.filter { item ->
                if (hasNamedMusic) {
                    item.musicTitle.equals(audioPost.musicTitle, ignoreCase = true) ||
                        (audioPost.musicUrl.isNotBlank() && item.musicUrl == audioPost.musicUrl)
                } else {
                    item.id == audioPost.id ||
                        (item.musicTitle.isBlank() && item.author.id == audioPost.author.id && (item.isReel || item.isVideo))
                }
            }.ifEmpty { listOf(audioPost) }
        }

        Dialog(
            onDismissRequest = { audioTargetPost = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false
            )
        ) {
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = { Text("Audio", fontWeight = FontWeight.Bold) },
                        navigationIcon = {
                            IconButton(onClick = { audioTargetPost = null }) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        FourColorAudioSquare(size = 74.dp, cornerRadius = 14.dp)
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = displayTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = displayArtist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.clickable {
                                    audioTargetPost = null
                                    onAuthorClick(audioPost.author.username)
                                }
                            )
                            Text(
                                text = "${matchingReels.size} ${if (matchingReels.size == 1) "Reel" else "Reels"}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        PicxoraGradientButton(
                            text = "Use Audio",
                            onClick = {
                                val chosenTitle = audioPost.musicTitle.ifBlank { "Original audio · @${audioPost.author.username}" }
                                val chosenArtist = audioPost.musicArtist.ifBlank { audioPost.author.username }
                                audioTargetPost = null
                                onUseAudio(chosenTitle, chosenArtist, audioPost.musicUrl)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(top = 12.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
                    )

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        items(matchingReels, key = { it.id }) { reelItem ->
                            val thumb = reelItem.gridThumbUrl.ifBlank { reelItem.imageUrl }
                            Box(
                                modifier = Modifier
                                    .aspectRatio(0.66f)
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable {
                                        val idx = reels.indexOfFirst { it.id == reelItem.id }
                                        audioTargetPost = null
                                        if (idx >= 0) {
                                            coroutineScope.launch {
                                                pagerState.scrollToPage(idx)
                                            }
                                        }
                                    }
                            ) {
                                AsyncImage(
                                    model = ImageCompressor.toCoilModel(resolveUrl(thumb)),
                                    contentDescription = reelItem.caption,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .align(Alignment.BottomStart)
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.65f))
                                            )
                                        )
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PlayArrow,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = "@${reelItem.author.username}",
                                            color = Color.White,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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
                VerticalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    key = { index -> reels[index].id }
                ) { index ->
                    val post = reels[index]
                    var showHeartPulse by remember { mutableStateOf(false) }
                    var showMuteFeedback by remember { mutableStateOf(false) }
                    var isMuted by remember { mutableStateOf(false) }
                    val isActivePage = pagerState.currentPage == index

                    LaunchedEffect(showHeartPulse) {
                        if (showHeartPulse) {
                            delay(650)
                            showHeartPulse = false
                        }
                    }

                    LaunchedEffect(showMuteFeedback) {
                        if (showMuteFeedback) {
                            delay(650)
                            showMuteFeedback = false
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(post.id, post.isLiked) {
                                detectTapGestures(
                                    onTap = {
                                        if (post.isVideo) {
                                            isMuted = !isMuted
                                            showMuteFeedback = true
                                        }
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
                                isPlaying = isActivePage && isScreenActive,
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

                        // Subtle top & bottom gradient scrims for crisp text readability without darkening action icons
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .align(Alignment.TopCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Black.copy(alpha = 0.35f), Color.Transparent)
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f))
                                    )
                                )
                        )

                        AnimatedVisibility(
                            visible = showMuteFeedback,
                            enter = fadeIn(),
                            exit = fadeOut(),
                            modifier = Modifier.align(Alignment.Center)
                        ) {
                            Icon(
                                imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = if (isMuted) "Muted" else "Unmuted",
                                tint = Color.White.copy(alpha = 0.9f),
                                modifier = Modifier.size(44.dp)
                            )
                        }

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
                                modifier = Modifier.size(86.dp)
                            )
                        }

                        // Right-side Reels actions column: crystal clear icons (no dark circles) with compact counts
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onLikeToggle(post) }
                            ) {
                                Icon(
                                    imageVector = if (post.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (post.isLiked) Color(0xFFFF4D8D) else Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = post.likesCount.toString(),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) { onOpenComments(post) }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ChatBubbleOutline,
                                    contentDescription = strings.commentsTitle,
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = post.commentsCount.toString(),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    onRecordShare(post)
                                    val link = resolveUrl(post.videoUrl.ifBlank { post.imageUrl })
                                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, "Watch @${post.author.username}'s Reel on Picxora: $link")
                                    }
                                    context.startActivity(Intent.createChooser(sendIntent, "Share Reel"))
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Send,
                                    contentDescription = "Share",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = post.shareCount.toString(),
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { optionsTargetPost = post }
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_more_vert_dots),
                                    contentDescription = "More",
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            FourColorAudioSquare(
                                size = 28.dp,
                                cornerRadius = 7.dp,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { audioTargetPost = post }
                            )
                        }

                        // Bottom-left creator, song ticker, and collapsed 1-line expandable caption
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(start = 16.dp, end = 80.dp, bottom = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(post.author.avatarUrl),
                                    fallbackName = post.author.fullName,
                                    size = 38.dp,
                                    showRing = true,
                                    modifier = Modifier.clickable { onAuthorClick(post.author.username) }
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        modifier = Modifier.clickable { onAuthorClick(post.author.username) }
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
                                    val songLine = if (post.musicTitle.isNotBlank()) {
                                        "${post.musicTitle} · ${post.musicArtist}".trim(' ', '·')
                                    } else {
                                        "Original audio · @${post.author.username}"
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        modifier = Modifier.clickable { audioTargetPost = post }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.MusicNote,
                                            contentDescription = null,
                                            tint = Color.White.copy(alpha = 0.92f),
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = songLine,
                                            color = Color.White.copy(alpha = 0.92f),
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            if (post.caption.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable { captionTargetPost = post }
                                ) {
                                    Text(
                                        text = post.caption.replace('\n', ' '),
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Text(
                                        text = " ...more",
                                        color = Color.White.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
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

@Composable
private fun FourColorAudioSquare(
    size: Dp,
    cornerRadius: Dp = 7.dp,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(cornerRadius),
        border = BorderStroke(1.5.dp, Color.White.copy(alpha = 0.92f)),
        color = Color.Transparent,
        modifier = modifier.size(size)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(cornerRadius))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF833AB4)))
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFFE1306C)))
                }
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFFF59E0B)))
                    Box(modifier = Modifier.weight(1f).fillMaxHeight().background(Color(0xFF0095F6)))
                }
            }
            Icon(
                imageVector = Icons.Default.MusicNote,
                contentDescription = "Audio",
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(size * 0.56f)
            )
        }
    }
}
