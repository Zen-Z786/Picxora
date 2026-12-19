package com.picxora.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Collections
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.picxora.app.R
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.HighlightDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.ui.components.PicxoraGradientButton
import com.picxora.app.ui.components.PicxoraVideoPlayer
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.components.VerifiedBadge
import com.picxora.app.viewmodel.ProfileUiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    uiState: ProfileUiState,
    currentLanguage: AppLanguage,
    showBackButton: Boolean,
    resolveUrl: (String) -> String,
    onBackClick: () -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onEditProfileClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onOpenChat: () -> Unit,
    onMessageUserClick: (String) -> Unit,
    onToggleFollow: () -> Unit,
    onOpenFollowers: () -> Unit,
    onOpenFollowing: () -> Unit,
    onCloseConnections: () -> Unit,
    onUserClick: (String) -> Unit,
    onDeletePost: (PostDto) -> Unit,
    onLogoutClick: () -> Unit,
    onRetry: () -> Unit,
    onCreatePostClick: () -> Unit = {},
    myCloseFriendsUids: List<String> = emptyList(),
    myFavoriteUids: List<String> = emptyList(),
    onToggleCloseFriend: (String) -> Unit = {},
    onToggleFavoriteUser: (String) -> Unit = {},
    onToggleBlockUser: () -> Unit = {},
    onUnarchivePost: (PostDto) -> Unit = {},
    onLoadInsights: () -> Unit = {},
    onDeleteHighlight: (String) -> Unit = {},
    onCreateHighlight: (title: String, imageUrl: String, caption: String, photoUri: Uri?, onDone: () -> Unit) -> Unit = { _, _, _, _, onDone -> onDone() }
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var selectedTab by remember { mutableIntStateOf(0) }
    var selectedSavedCollection by remember { mutableStateOf("All") }
    var previewPost by remember { mutableStateOf<PostDto?>(null) }
    var activeHighlight by remember { mutableStateOf<HighlightDto?>(null) }
    var showMenuSheet by remember { mutableStateOf(false) }
    var showOtherMenuSheet by remember { mutableStateOf(false) }
    var showArchiveDialog by remember { mutableStateOf(false) }
    var showInsightsDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }
    var showNewHighlightDialog by remember { mutableStateOf(false) }

    val user = uiState.user

    if (showNewHighlightDialog && user != null) {
        var hlTitle by remember { mutableStateOf("") }
        var selectedMediaUrl by remember {
            mutableStateOf(
                uiState.ownStories.firstOrNull()?.let { it.thumbnailUrl.ifBlank { it.imageUrl } }
                    ?: uiState.posts.firstOrNull()?.gridThumbUrl.orEmpty()
            )
        }
        var selectedCaption by remember { mutableStateOf("") }
        var pickedGalleryUri by remember { mutableStateOf<Uri?>(null) }

        val hlPicker = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.PickVisualMedia()
        ) { uri ->
            if (uri != null) {
                pickedGalleryUri = uri
                selectedMediaUrl = ""
            }
        }

        val storyAndPostChoices = remember(uiState.ownStories, uiState.posts) {
            val fromStories = uiState.ownStories.mapNotNull { st ->
                val src = st.thumbnailUrl.ifBlank { st.imageUrl }
                if (src.isBlank()) null else Triple(src, st.caption, "Story")
            }
            val fromPosts = uiState.posts.take(12).mapNotNull { p ->
                val src = p.gridThumbUrl
                if (src.isBlank()) null else Triple(src, p.caption, "Post")
            }
            fromStories + fromPosts
        }

        AlertDialog(
            onDismissRequest = { if (!uiState.isCreatingHighlight) showNewHighlightDialog = false },
            title = { Text("New Story Highlight", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = hlTitle,
                        onValueChange = { hlTitle = it },
                        label = { Text("Highlight Name") },
                        placeholder = { Text("e.g. Travel, Memories, Best") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (storyAndPostChoices.isNotEmpty()) {
                        Text(
                            text = if (uiState.ownStories.isNotEmpty()) "Pick from Stories or Posts" else "Pick from Posts",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(storyAndPostChoices) { (src, cap, tag) ->
                                val isSel = pickedGalleryUri == null && selectedMediaUrl == src
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .border(
                                            width = if (isSel) 2.5.dp else 1.dp,
                                            color = if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                        .clickable {
                                            pickedGalleryUri = null
                                            selectedMediaUrl = src
                                            selectedCaption = cap
                                        }
                                ) {
                                    AsyncImage(
                                        model = ImageCompressor.toCoilModel(resolveUrl(src)),
                                        contentDescription = tag,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (isSel) {
                                        Icon(
                                            imageVector = Icons.Default.CheckCircle,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(3.dp)
                                                .size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            hlPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (pickedGalleryUri != null) "Photo Selected from Gallery ✓" else "Choose Photo from Gallery")
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !uiState.isCreatingHighlight && (pickedGalleryUri != null || selectedMediaUrl.isNotBlank()),
                    onClick = {
                        onCreateHighlight(
                            hlTitle.trim().ifBlank { "Highlight" },
                            selectedMediaUrl,
                            selectedCaption,
                            pickedGalleryUri
                        ) {
                            showNewHighlightDialog = false
                        }
                    }
                ) {
                    Text(if (uiState.isCreatingHighlight) strings.uploading else "Add Highlight")
                }
            },
            dismissButton = {
                TextButton(
                    enabled = !uiState.isCreatingHighlight,
                    onClick = { showNewHighlightDialog = false }
                ) { Text(strings.cancel) }
            }
        )
    }

    activeHighlight?.let { hl ->
        AlertDialog(
            onDismissRequest = { activeHighlight = null },
            title = { Text(hl.title, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val first = hl.items.firstOrNull()
                    if (first != null) {
                        AsyncImage(
                            model = ImageCompressor.toCoilModel(resolveUrl(first.imageUrl)),
                            contentDescription = hl.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(0.85f)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        if (first.caption.isNotBlank()) {
                            Text(first.caption, style = MaterialTheme.typography.bodyMedium)
                        }
                    } else {
                        Text("No stories in this highlight yet.")
                    }
                }
            },
            dismissButton = if (user?.isOwnProfile == true) {
                {
                    TextButton(
                        onClick = {
                            onDeleteHighlight(hl.id)
                            activeHighlight = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text(strings.deletePost) }
                }
            } else null,
            confirmButton = {
                TextButton(onClick = { activeHighlight = null }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showArchiveDialog) {
        AlertDialog(
            onDismissRequest = { showArchiveDialog = false },
            title = { Text("Archived Posts", fontWeight = FontWeight.Bold) },
            text = {
                if (uiState.archivedPosts.isEmpty()) {
                    Text("No archived posts yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(uiState.archivedPosts, key = { it.id }) { arch ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = ImageCompressor.toCoilModel(resolveUrl(arch.imageUrl)),
                                    contentDescription = arch.caption,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = arch.caption.ifBlank { "Archived post" },
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1
                                )
                                TextButton(onClick = { onUnarchivePost(arch) }) {
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showArchiveDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showInsightsDialog) {
        val ins = uiState.insights
        AlertDialog(
            onDismissRequest = { showInsightsDialog = false },
            title = { Text("Profile Insights", fontWeight = FontWeight.Bold) },
            text = {
                if (ins == null) {
                    CircularProgressIndicator()
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Estimated Reach: ${ins.estimatedReach}", fontWeight = FontWeight.Bold)
                        Text("Posts: ${ins.postsCount}  ·  Reels: ${ins.reelsCount}")
                        Text("Total Likes: ${ins.totalLikes}  ·  Comments: ${ins.totalComments}")
                        Text("Followers: ${ins.followersCount}  ·  Close Friends: ${ins.closeFriendsCount}")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInsightsDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showMenuSheet && user != null) {
        ModalBottomSheet(
            onDismissRequest = { showMenuSheet = false },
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
                    text = "@${user.username}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMenuSheet = false
                            showArchiveDialog = true
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Outlined.Archive, contentDescription = null)
                        Text(
                            text = "Archive (${uiState.archivedPosts.size})",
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
                            showMenuSheet = false
                            onLoadInsights()
                            showInsightsDialog = true
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.BarChart, contentDescription = null)
                        Text(
                            text = "Insights",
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
                            showMenuSheet = false
                            onSettingsClick()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.Settings, contentDescription = null)
                        Text(
                            text = strings.settingsTitle,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }

    if (showOtherMenuSheet && user != null && !user.isOwnProfile) {
        val isCf = myCloseFriendsUids.contains(user.id)
        val isFav = myFavoriteUids.contains(user.id)
        ModalBottomSheet(
            onDismissRequest = { showOtherMenuSheet = false },
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "@${user.username}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showOtherMenuSheet = false
                            onToggleCloseFriend(user.id)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isCf) Icons.Default.CheckCircle else Icons.Default.Add,
                            contentDescription = null,
                            tint = if (isCf) Color(0xFF10B981) else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isCf) "Close Friend ✓ (Tap to remove)" else "Add to Close Friends",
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
                            showOtherMenuSheet = false
                            onToggleFavoriteUser(user.id)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = if (isFav) Icons.Default.Star else Icons.Outlined.StarBorder,
                            contentDescription = null,
                            tint = if (isFav) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (isFav) "Favorite ★ (Tap to remove)" else "Add to Favorites",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showOtherMenuSheet = false
                            onToggleBlockUser()
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Block,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            text = if (user.isBlockedByMe) "Unblock @${user.username}" else "Block @${user.username}",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }

    if (showQrDialog && user != null) {
        var linkCopied by remember { mutableStateOf(false) }
        val profileUrl = "https://picxora-app.web.app/@${user.username}"
        AlertDialog(
            onDismissRequest = { showQrDialog = false },
            title = { Text("Share Profile", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.size(160.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Outlined.QrCode2,
                                contentDescription = "Profile QR Code",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(108.dp)
                            )
                        }
                    }
                    Text("@${user.username}", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = profileUrl,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (linkCopied) "Profile link copied ✓" else "Scan QR code or share profile link",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (linkCopied) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(profileUrl))
                                linkCopied = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Copy Link")
                        }
                        Button(
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "Follow @${user.username} on Picxora: $profileUrl")
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share Profile"))
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Share")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQrDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    previewPost?.let { post ->
        AlertDialog(
            onDismissRequest = { previewPost = null },
            confirmButton = {
                TextButton(onClick = { previewPost = null }) { Text(strings.cancel) }
            },
            dismissButton = if (user?.isOwnProfile == true) {
                {
                    TextButton(
                        onClick = {
                            onDeletePost(post)
                            previewPost = null
                        },
                        colors = ButtonDefaults.textButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(strings.deletePost)
                    }
                }
            } else null,
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (post.isVideo) {
                        PicxoraVideoPlayer(
                            videoSource = resolveUrl(post.videoUrl),
                            posterSource = resolveUrl(post.gridThumbUrl),
                            isPlaying = true,
                            muted = false,
                            cropFill = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                    } else {
                        AsyncImage(
                            model = ImageCompressor.toCoilModel(resolveUrl(post.imageUrl)),
                            contentDescription = post.caption,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                        )
                    }
                    if (post.caption.isNotBlank()) {
                        Text(post.caption, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(
                        text = "${strings.likesCount(post.likesCount)} • ${post.commentsCount} ${strings.commentsTitle}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        )
    }

    uiState.connectionsModal?.let { modal ->
        AlertDialog(
            onDismissRequest = onCloseConnections,
            title = { Text(modal.title, fontWeight = FontWeight.Bold) },
            confirmButton = {
                TextButton(onClick = onCloseConnections) { Text(strings.cancel) }
            },
            text = {
                if (modal.isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                } else if (modal.users.isEmpty()) {
                    Text(strings.noResults)
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(modal.users, key = { it.id }) { person ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onCloseConnections()
                                        onUserClick(person.username)
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(person.avatarUrl),
                                    fallbackName = person.fullName,
                                    size = 38.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(person.username, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        person.fullName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            windowInsets = WindowInsets(0),
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = user?.username ?: strings.profileTab,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (user != null) {
                        VerifiedBadge(
                            isVerified = user.isVerified,
                            verifiedTier = user.verifiedTier,
                            size = 16.dp
                        )
                    }
                }
            },
            navigationIcon = {
                if (showBackButton) {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                    }
                }
            },
            actions = {
                if (!showBackButton || user?.isOwnProfile == true) {
                    IconButton(onClick = { showMenuSheet = true }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_menu_hamburger),
                            contentDescription = "Menu",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                } else if (user != null) {
                    IconButton(onClick = { showOtherMenuSheet = true }) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_more_vert_dots),
                            contentDescription = "User Options",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        )

        when {
            uiState.isLoading && user == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            uiState.error != null && user == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(uiState.error)
                        Spacer(Modifier.height(10.dp))
                        Button(onClick = onRetry) { Text(strings.retry) }
                    }
                }
            }
            user != null -> {
                val displayedPosts = when {
                    selectedTab == 2 && user.isOwnProfile -> {
                        if (selectedSavedCollection == "All") uiState.savedPosts
                        else uiState.savedPosts.filter { it.collectionName.equals(selectedSavedCollection, ignoreCase = true) }
                    }
                    selectedTab == 1 -> uiState.posts.filter { it.isReel }
                    else -> uiState.posts
                }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    item(span = { GridItemSpan(3) }) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(user.avatarUrl),
                                    fallbackName = user.fullName,
                                    size = 78.dp,
                                    showRing = true
                                )
                                Spacer(Modifier.width(20.dp))
                                Row(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    StatBlock(count = user.postsCount, label = strings.posts)
                                    StatBlock(
                                        count = user.followersCount,
                                        label = strings.followers,
                                        onClick = onOpenFollowers
                                    )
                                    StatBlock(
                                        count = user.followingCount,
                                        label = strings.following,
                                        onClick = onOpenFollowing
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = user.fullName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (user.pronouns.isNotBlank()) {
                                    Text(
                                        text = user.pronouns,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (user.isPrivate) {
                                    Icon(
                                        imageVector = Icons.Default.Lock,
                                        contentDescription = "Private",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                            if (user.bio.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = user.bio,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                            if (user.website.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = user.website,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Medium
                                )
                            }

                            Spacer(Modifier.height(14.dp))
                            if (user.isOwnProfile) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = onEditProfileClick,
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(strings.editProfile)
                                    }
                                    OutlinedButton(
                                        onClick = { showQrDialog = true },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Share,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("Share Profile")
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    if (user.isFollowing) {
                                        OutlinedButton(
                                            onClick = onToggleFollow,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(strings.following)
                                        }
                                    } else if (user.followRequestPending) {
                                        OutlinedButton(
                                            onClick = onToggleFollow,
                                            shape = RoundedCornerShape(12.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Requested")
                                        }
                                    } else {
                                        PicxoraGradientButton(
                                            text = strings.follow,
                                            onClick = onToggleFollow,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { onMessageUserClick(user.id) },
                                        shape = RoundedCornerShape(12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text(strings.messageBtn)
                                    }
                                }
                            }

                            if (user.isOwnProfile || (uiState.highlights.isNotEmpty() && (!user.isPrivate || user.isFollowing))) {
                                Spacer(Modifier.height(12.dp))
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    items(uiState.highlights, key = { it.id }) { hl ->
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            modifier = Modifier
                                                .width(66.dp)
                                                .clickable { activeHighlight = hl }
                                        ) {
                                            val thumb = hl.items.firstOrNull()?.imageUrl.orEmpty()
                                            Box(
                                                modifier = Modifier
                                                    .size(56.dp)
                                                    .clip(CircleShape)
                                                    .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                                    .padding(3.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                if (thumb.isNotBlank()) {
                                                    AsyncImage(
                                                        model = ImageCompressor.toCoilModel(resolveUrl(thumb)),
                                                        contentDescription = hl.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Icon(Icons.Outlined.Collections, contentDescription = null)
                                                }
                                            }
                                            Spacer(Modifier.height(4.dp))
                                            Text(hl.title, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (user.isOwnProfile) {
                                        item(key = "add_highlight") {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                modifier = Modifier
                                                    .width(66.dp)
                                                    .clickable { showNewHighlightDialog = true }
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(56.dp)
                                                        .clip(CircleShape)
                                                        .border(1.5.dp, MaterialTheme.colorScheme.outline, CircleShape)
                                                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Add,
                                                        contentDescription = "New Highlight",
                                                        modifier = Modifier.size(24.dp)
                                                    )
                                                }
                                                Spacer(Modifier.height(4.dp))
                                                Text("New", style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(12.dp))
                            if (user.isOwnProfile) {
                                TabRow(
                                    selectedTabIndex = selectedTab,
                                    containerColor = MaterialTheme.colorScheme.background
                                ) {
                                    Tab(
                                        selected = selectedTab == 0,
                                        onClick = { selectedTab = 0 },
                                        icon = { Icon(Icons.Outlined.GridOn, contentDescription = strings.posts) },
                                        text = { Text(strings.posts) }
                                    )
                                    Tab(
                                        selected = selectedTab == 1,
                                        onClick = { selectedTab = 1 },
                                        icon = { Icon(Icons.Outlined.SmartDisplay, contentDescription = strings.reelsTab) },
                                        text = { Text(strings.reelsTab) }
                                    )
                                    Tab(
                                        selected = selectedTab == 2,
                                        onClick = { selectedTab = 2 },
                                        icon = { Icon(Icons.Outlined.BookmarkBorder, contentDescription = strings.savedTab) },
                                        text = { Text(strings.savedTab) }
                                    )
                                }
                                if (selectedTab == 2 && uiState.savedCollections.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(uiState.savedCollections) { col ->
                                            FilterChip(
                                                selected = selectedSavedCollection == col,
                                                onClick = { selectedSavedCollection = col },
                                                label = { Text(col) }
                                            )
                                        }
                                    }
                                }
                            } else {
                                HorizontalDivider()
                            }
                        }
                    }

                    if (!user.isOwnProfile && user.isPrivate && !user.isFollowing) {
                        item(span = { GridItemSpan(3) }) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(34.dp))
                                Text("This account is private", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Follow @${user.username} to see their photos and reels.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else if (displayedPosts.isEmpty()) {
                        item(span = { GridItemSpan(3) }) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (selectedTab == 2) strings.noSavedYet else strings.noPostsYet,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        items(displayedPosts, key = { "${selectedTab}_${it.id}" }) { post ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clickable { previewPost = post }
                            ) {
                                AsyncImage(
                                    model = ImageCompressor.toCoilModel(resolveUrl(post.gridThumbUrl)),
                                    contentDescription = post.caption,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (post.isPinned) {
                                    Icon(
                                        imageVector = Icons.Default.PushPin,
                                        contentDescription = "Pinned",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(16.dp)
                                    )
                                } else if (post.isVideo || post.isReel) {
                                    Icon(
                                        imageVector = Icons.Default.PlayArrow,
                                        contentDescription = "Reel",
                                        tint = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(18.dp)
                                    )
                                } else if (post.mediaList.size > 1) {
                                    Icon(
                                        imageVector = Icons.Outlined.Collections,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(16.dp)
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

@Composable
private fun StatBlock(
    count: Int,
    label: String,
    onClick: (() -> Unit)? = null
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = if (onClick != null) Modifier.clickable { onClick() } else Modifier
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
