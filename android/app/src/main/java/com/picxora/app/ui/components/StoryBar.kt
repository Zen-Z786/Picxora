package com.picxora.app.ui.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Visibility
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import com.picxora.app.R
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.model.LiveStreamDto
import com.picxora.app.data.model.StoryDto
import com.picxora.app.data.model.StoryGroupDto
import com.picxora.app.data.model.StoryViewerDto
import com.picxora.app.data.model.UserDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.i18n.formatRelativeTime
import com.picxora.app.media.MediaCacheManager
import com.picxora.app.ui.theme.InstaPink
import com.picxora.app.ui.theme.PicxoraBrandGradient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

private val CloseFriendsBrush = Brush.linearGradient(
    colors = listOf(Color(0xFF10B981), Color(0xFF22C55E))
)

private val LiveRingBrush = Brush.linearGradient(
    colors = listOf(Color(0xFFEF4444), InstaPink)
)

@Composable
fun StoryBar(
    currentUser: UserDto,
    storyGroups: List<StoryGroupDto>,
    resolveUrl: (String) -> String,
    onAddStoryClick: () -> Unit,
    onStoryGroupClick: (StoryGroupDto) -> Unit,
    liveStreams: List<LiveStreamDto> = emptyList(),
    onLiveStreamClick: (LiveStreamDto) -> Unit = {}
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val ownGroup = storyGroups.firstOrNull { it.isOwn }
    val otherGroups = remember(storyGroups) {
        val others = storyGroups.filterNot { it.isOwn }
        others.filter { it.hasUnseen } + others.filterNot { it.hasUnseen }
    }

    LaunchedEffect(storyGroups) {
        storyGroups.take(6).mapNotNull { it.stories.firstOrNull() }.forEach { story ->
            if (story.isVideo && story.videoUrl.isNotBlank()) {
                launch {
                    MediaCacheManager.prefetchVideo(context, resolveUrl(story.videoUrl))
                }
            } else if (story.imageUrl.isNotBlank()) {
                val model = ImageCompressor.toCoilModel(resolveUrl(story.imageUrl))
                if (model != null) {
                    context.imageLoader.enqueue(
                        ImageRequest.Builder(context)
                            .data(model)
                            .build()
                    )
                }
            }
        }
    }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "your_story") {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.width(72.dp)
            ) {
                Box(
                    modifier = Modifier.size(66.dp),
                    contentAlignment = Alignment.BottomEnd
                ) {
                    val hasOwnStories = ownGroup != null && ownGroup.stories.isNotEmpty()
                    val hasCloseFriends = ownGroup?.stories?.any { it.audience == "close_friends" } == true
                    val ringModifier = if (hasOwnStories) {
                        Modifier
                            .fillMaxSize()
                            .border(
                                width = 2.5.dp,
                                brush = when {
                                    hasCloseFriends -> CloseFriendsBrush
                                    ownGroup!!.hasUnseen -> PicxoraBrandGradient
                                    else -> Brush.linearGradient(
                                        listOf(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outline)
                                    )
                                },
                                shape = CircleShape
                            )
                            .padding(4.dp)
                            .clip(CircleShape)
                            .clickable { onStoryGroupClick(ownGroup!!) }
                    } else {
                        Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                            .clip(CircleShape)
                            .clickable { onAddStoryClick() }
                    }

                    Box(modifier = ringModifier) {
                        UserAvatar(
                            imageUrl = resolveUrl(currentUser.avatarUrl),
                            fallbackName = currentUser.fullName,
                            size = 58.dp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                            .border(2.dp, MaterialTheme.colorScheme.background, CircleShape)
                            .clickable { onAddStoryClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = strings.addStoryTitle,
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = strings.yourStory,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        items(liveStreams, key = { "live_${it.id}" }) { stream ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(72.dp)
                    .clickable { onLiveStreamClick(stream) }
            ) {
                Box(
                    modifier = Modifier.size(66.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .border(width = 2.5.dp, brush = LiveRingBrush, shape = CircleShape)
                            .padding(4.dp)
                            .clip(CircleShape)
                    ) {
                        UserAvatar(
                            imageUrl = resolveUrl(stream.hostPhoto),
                            fallbackName = stream.hostName.ifBlank { stream.hostUsername },
                            size = 58.dp
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = Color(0xFFEF4444)
                    ) {
                        Text(
                            text = "LIVE",
                            color = Color.White,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = stream.hostUsername.ifBlank { stream.hostName },
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        items(otherGroups, key = { it.author.id }) { group ->
            val hasCfStory = group.stories.any { it.audience == "close_friends" }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .width(72.dp)
                    .clickable { onStoryGroupClick(group) }
            ) {
                Box(
                    modifier = Modifier
                        .size(66.dp)
                        .border(
                            width = 2.5.dp,
                            brush = when {
                                group.hasUnseen && hasCfStory -> CloseFriendsBrush
                                group.hasUnseen -> PicxoraBrandGradient
                                else -> Brush.linearGradient(
                                    listOf(MaterialTheme.colorScheme.outline, MaterialTheme.colorScheme.outline)
                                )
                            },
                            shape = CircleShape
                        )
                        .padding(4.dp)
                        .clip(CircleShape)
                ) {
                    UserAvatar(
                        imageUrl = resolveUrl(group.author.avatarUrl),
                        fallbackName = group.author.fullName,
                        size = 58.dp
                    )
                }
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = group.author.username,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryViewerDialog(
    group: StoryGroupDto,
    currentUserId: String?,
    resolveUrl: (String) -> String,
    onViewed: (String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    storyViewers: List<StoryViewerDto> = emptyList(),
    isLoadingViewers: Boolean = false,
    onLoadViewers: (String) -> Unit = {},
    onInteract: (storyId: String, reaction: String, voteIdx: Int?, questionReply: String, sliderValue: Int?) -> Unit = { _, _, _, _, _ -> },
    onReplyDm: (partnerId: String, replyText: String) -> Unit = { _, _ -> },
    onAddToHighlight: (title: String, story: StoryDto) -> Unit = { _, _ -> },
    onNextGroup: (() -> Unit)? = null,
    onPreviousGroup: (() -> Unit)? = null
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val stories = group.stories
    if (stories.isEmpty()) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }
    var index by remember(group.author.id) {
        mutableIntStateOf(stories.indexOfFirst { !it.isViewed }.takeIf { it >= 0 } ?: 0)
    }
    val safeIndex = index.coerceIn(0, stories.lastIndex)
    val currentStory = stories[safeIndex]
    val isOwner = currentUserId == group.author.id

    var showViewersDialog by remember { mutableStateOf(false) }
    var showHighlightDialog by remember { mutableStateOf(false) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var isHolding by remember { mutableStateOf(false) }
    var replyDraft by remember(currentStory.id) { mutableStateOf("") }
    var votedIdx by remember(currentStory.id) { mutableStateOf<Int?>(null) }
    var questionAnswer by remember(currentStory.id) { mutableStateOf("") }
    var sliderVal by remember(currentStory.id) { mutableFloatStateOf(0.5f) }
    var activeProgress by remember(currentStory.id) { mutableFloatStateOf(0f) }
    var photoReady by remember(currentStory.id) { mutableStateOf(false) }

    val isPaused = isHolding || showViewersDialog || showHighlightDialog || showMoreSheet ||
        replyDraft.isNotBlank() || questionAnswer.isNotBlank()

    fun advanceStoryOrGroup() {
        if (safeIndex < stories.lastIndex) {
            index = safeIndex + 1
        } else if (onNextGroup != null) {
            onNextGroup()
        } else {
            onDismiss()
        }
    }

    fun previousStoryOrGroup() {
        if (safeIndex > 0) {
            index = safeIndex - 1
        } else if (onPreviousGroup != null) {
            onPreviousGroup()
        } else {
            activeProgress = 0f
        }
    }

    val currentIsPaused by rememberUpdatedState(isPaused)
    val currentAdvance by rememberUpdatedState(::advanceStoryOrGroup)

    // For photo stories: advance progress bar over 6 seconds once image loads (with 1.2s fallback if slow)
    LaunchedEffect(currentStory.id, currentStory.isVideo) {
        if (currentStory.isVideo) return@LaunchedEffect
        activeProgress = 0f
        var waitMs = 0L
        while (!photoReady && waitMs < 1200L) {
            delay(40L)
            waitMs += 40L
        }
        val photoDurationMs = 6_000L
        var elapsedMs = 0L
        while (elapsedMs < photoDurationMs) {
            delay(40L)
            if (!currentIsPaused) {
                elapsedMs += 40L
                activeProgress = (elapsedMs.toFloat() / photoDurationMs).coerceIn(0f, 1f)
            }
        }
        currentAdvance()
    }

    LaunchedEffect(currentStory.id) {
        onViewed(currentStory.id)
    }

    // Pre-cache next story video & image so tapping to next slide is instant
    LaunchedEffect(safeIndex, stories.size) {
        val next = stories.getOrNull(safeIndex + 1)
        if (next != null && next.isVideo && next.videoUrl.isNotBlank()) {
            MediaCacheManager.prefetchVideo(context, resolveUrl(next.videoUrl))
        }
    }

    fun shareStory(toWhatsApp: Boolean) {
        val mediaUrl = resolveUrl(currentStory.videoUrl.ifBlank { currentStory.imageUrl })
        val text = buildString {
            if (currentStory.caption.isNotBlank()) append(currentStory.caption).append("\n")
            append("Check @${group.author.username}'s story on Picxora: $mediaUrl")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            if (toWhatsApp) setPackage("com.whatsapp")
        }
        runCatching {
            context.startActivity(
                if (toWhatsApp) intent else Intent.createChooser(intent, "Share Story")
            )
        }.onFailure {
            if (toWhatsApp) {
                val fallback = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                }
                runCatching { context.startActivity(Intent.createChooser(fallback, "Share Story")) }
            }
        }
    }

    fun saveStory() {
        val url = resolveUrl(currentStory.videoUrl.ifBlank { currentStory.imageUrl })
        val isVid = currentStory.isVideo
        scope.launch {
            val saved = saveStoryMediaToDevice(context, url, isVid)
            Toast.makeText(
                context,
                if (saved) "Story saved to device" else "Could not save story",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    if (showViewersDialog) {
        AlertDialog(
            onDismissRequest = { showViewersDialog = false },
            title = { Text("Viewers & Responses", fontWeight = FontWeight.Bold) },
            text = {
                if (isLoadingViewers) {
                    CircularProgressIndicator()
                } else if (storyViewers.isEmpty()) {
                    Text("No viewers yet.")
                } else {
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 320.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(storyViewers, key = { it.uid }) { viewer ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                UserAvatar(
                                    imageUrl = resolveUrl(viewer.avatarUrl),
                                    fallbackName = viewer.displayName.ifBlank { viewer.username },
                                    size = 36.dp
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(viewer.username.ifBlank { viewer.displayName }, fontWeight = FontWeight.SemiBold)
                                    val meta = buildString {
                                        if (viewer.reaction.isNotBlank()) append("Reacted ${viewer.reaction}  ")
                                        if (viewer.voteIdx != null) append("Voted option #${viewer.voteIdx + 1}  ")
                                        if (viewer.sliderValue != null) append("Slider ${viewer.sliderValue}%  ")
                                        if (viewer.questionReply.isNotBlank()) append("“${viewer.questionReply}”")
                                    }.trim()
                                    if (meta.isNotBlank()) {
                                        Text(meta, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showViewersDialog = false }) { Text(strings.closeBtn) }
            }
        )
    }

    if (showHighlightDialog) {
        var hlTitle by remember { mutableStateOf("Highlights") }
        AlertDialog(
            onDismissRequest = { showHighlightDialog = false },
            title = { Text("Add to Highlight", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = hlTitle,
                    onValueChange = { hlTitle = it },
                    label = { Text("Highlight Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    onAddToHighlight(hlTitle, currentStory)
                    showHighlightDialog = false
                }) { Text(strings.save) }
            },
            dismissButton = {
                TextButton(onClick = { showHighlightDialog = false }) { Text(strings.cancel) }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(safeIndex, stories.size, group.author.id) {
                    detectTapGestures(
                        onPress = {
                            isHolding = true
                            try {
                                awaitRelease()
                            } finally {
                                isHolding = false
                            }
                        },
                        onTap = { offset ->
                            if (offset.x < size.width * 0.35f) {
                                previousStoryOrGroup()
                            } else {
                                advanceStoryOrGroup()
                            }
                        }
                    )
                }
        ) {
            key(currentStory.id) {
                if (currentStory.isVideo) {
                    PicxoraVideoPlayer(
                        videoSource = resolveUrl(currentStory.videoUrl),
                        posterSource = resolveUrl(currentStory.thumbnailUrl.ifBlank { currentStory.imageUrl }),
                        isPlaying = !isPaused,
                        muted = false,
                        cropFill = false,
                        repeat = false,
                        onProgress = { posMs, durMs, _ ->
                            if (durMs > 0L) {
                                activeProgress = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
                            }
                        },
                        onCompleted = { advanceStoryOrGroup() },
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    AsyncImage(
                        model = ImageCompressor.toCoilModel(resolveUrl(currentStory.imageUrl)),
                        contentDescription = currentStory.caption,
                        contentScale = ContentScale.Fit,
                        onSuccess = { photoReady = true },
                        onError = { photoReady = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    stories.forEachIndexed { idx, _ ->
                        val segmentFill = when {
                            idx < safeIndex -> 1f
                            idx == safeIndex -> activeProgress.coerceIn(0f, 1f)
                            else -> 0f
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color.White.copy(alpha = 0.35f))
                        ) {
                            if (segmentFill > 0f) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(segmentFill)
                                        .background(Color.White)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UserAvatar(
                        imageUrl = resolveUrl(group.author.avatarUrl),
                        fallbackName = group.author.fullName,
                        size = 34.dp,
                        showRing = true
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = group.author.username,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            VerifiedBadge(
                                isVerified = group.author.isVerified,
                                verifiedTier = group.author.verifiedTier,
                                size = 14.dp
                            )
                            Text(
                                text = formatRelativeTime(currentStory.createdAt, strings),
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelSmall
                            )
                            if (currentStory.audience == "close_friends") {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = Color(0xFF10B981)
                                ) {
                                    Text(
                                        text = "Close Friends",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = strings.cancel,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (currentStory.musicTitle.isNotBlank() || currentStory.mention.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (currentStory.musicTitle.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color.Black.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(Icons.Default.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                    Text(currentStory.musicTitle, color = Color.White, fontSize = 11.sp)
                                }
                            }
                        }
                        if (currentStory.mention.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = InstaPink.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = "@${currentStory.mention.removePrefix("@")}",
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Interactive Sticker Card (Poll / Quiz / Question / Slider)
            currentStory.sticker?.let { sticker ->
                if (sticker.type.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color(0xEE181625),
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(horizontal = 28.dp)
                            .fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = sticker.question.ifBlank { "What do you think?" },
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleSmall
                            )
                            when (sticker.type) {
                                "poll", "quiz" -> {
                                    val opts = sticker.options.ifEmpty { listOf("Yes", "No") }
                                    opts.forEachIndexed { optIdx, label ->
                                        val selected = votedIdx == optIdx
                                        val isQuizCorrect = sticker.type == "quiz" && votedIdx != null && optIdx == sticker.correctIdx
                                        Button(
                                            onClick = {
                                                votedIdx = optIdx
                                                onInteract(currentStory.id, "", optIdx, "", null)
                                            },
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = when {
                                                    isQuizCorrect -> Color(0xFF10B981)
                                                    selected -> InstaPink
                                                    else -> Color.White.copy(alpha = 0.14f)
                                                }
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text(label, color = Color.White)
                                        }
                                    }
                                }
                                "question" -> {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        OutlinedTextField(
                                            value = questionAnswer,
                                            onValueChange = { questionAnswer = it },
                                            placeholder = { Text("Type your answer...") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                        IconButton(onClick = {
                                            if (questionAnswer.isNotBlank()) {
                                                onInteract(currentStory.id, "", null, questionAnswer.trim(), null)
                                                questionAnswer = ""
                                            }
                                        }) {
                                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = InstaPink)
                                        }
                                    }
                                }
                                "slider" -> {
                                    Column {
                                        Text("${sticker.emoji}  ${(sliderVal * 100).toInt()}%", color = Color.White, fontWeight = FontWeight.Bold)
                                        Slider(
                                            value = sliderVal,
                                            onValueChange = { sliderVal = it },
                                            onValueChangeFinished = {
                                                onInteract(currentStory.id, sticker.emoji, null, "", (sliderVal * 100).toInt())
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Transparent bottom overlay: caption + owner actions OR viewer reply bar (no black footer bar)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (currentStory.caption.isNotBlank()) {
                    Text(
                        text = currentStory.caption,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (isOwner) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StoryBottomAction(
                            label = if (currentStory.viewersCount > 0) "Activity (${currentStory.viewersCount})" else "Activity",
                            onClick = {
                                onLoadViewers(currentStory.id)
                                showViewersDialog = true
                            }
                        ) {
                            Icon(Icons.Outlined.Visibility, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        StoryBottomAction(
                            label = "Share to",
                            onClick = { shareStory(toWhatsApp = false) }
                        ) {
                            Icon(Icons.Outlined.Share, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        StoryBottomAction(
                            label = "WhatsApp",
                            onClick = { shareStory(toWhatsApp = true) }
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_whatsapp),
                                contentDescription = null,
                                tint = Color.Unspecified,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        StoryBottomAction(
                            label = "Highlight",
                            onClick = { showHighlightDialog = true }
                        ) {
                            Icon(Icons.Outlined.FavoriteBorder, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        StoryBottomAction(
                            label = "More",
                            onClick = { showMoreSheet = true }
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_more_vert_dots),
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        listOf("❤️", "😂", "🔥", "😍", "👏", "😢").forEach { emoji ->
                            Text(
                                text = emoji,
                                fontSize = 22.sp,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onInteract(currentStory.id, emoji, null, "", null)
                                        onReplyDm(group.author.id, "Reacted $emoji to your story")
                                    }
                                    .padding(4.dp)
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = replyDraft,
                            onValueChange = { replyDraft = it },
                            placeholder = { Text("Reply to story...") },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = InstaPink,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        IconButton(
                            onClick = {
                                val t = replyDraft.trim()
                                if (t.isNotEmpty()) {
                                    onInteract(currentStory.id, "", null, t, null)
                                    onReplyDm(group.author.id, "Story reply: $t")
                                    replyDraft = ""
                                }
                            },
                            enabled = replyDraft.isNotBlank()
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = Color.White)
                        }
                    }
                }
            }

            if (showMoreSheet) {
                ModalBottomSheet(
                    onDismissRequest = { showMoreSheet = false },
                    containerColor = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .padding(bottom = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StorySheetTile(
                                label = "Save",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showMoreSheet = false
                                    saveStory()
                                }
                            ) {
                                Icon(Icons.Outlined.Download, contentDescription = "Save", modifier = Modifier.size(22.dp))
                            }
                            StorySheetTile(
                                label = "Share",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    showMoreSheet = false
                                    shareStory(toWhatsApp = false)
                                }
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Share", modifier = Modifier.size(22.dp))
                            }
                            if (isOwner) {
                                StorySheetTile(
                                    label = "Highlight",
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        showMoreSheet = false
                                        showHighlightDialog = true
                                    }
                                ) {
                                    Icon(Icons.Outlined.StarBorder, contentDescription = "Highlight", modifier = Modifier.size(22.dp))
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            showMoreSheet = false
                                            shareStory(toWhatsApp = true)
                                        }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.ic_whatsapp),
                                        contentDescription = null,
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text("Share to WhatsApp", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val link = resolveUrl(currentStory.videoUrl.ifBlank { currentStory.imageUrl })
                                            clipboard.setText(AnnotatedString(link))
                                            Toast.makeText(context, "Story link copied", Toast.LENGTH_SHORT).show()
                                            showMoreSheet = false
                                        }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Icon(Icons.Outlined.Link, contentDescription = null, modifier = Modifier.size(20.dp))
                                    Text("Copy Story Link", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                }
                                if (isOwner) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                showMoreSheet = false
                                                onDelete(currentStory.id)
                                                if (stories.size <= 1) onDismiss()
                                                else if (safeIndex >= stories.lastIndex) index = (safeIndex - 1).coerceAtLeast(0)
                                            }
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = strings.deletePost,
                                            color = MaterialTheme.colorScheme.error,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold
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
}

@Composable
private fun StoryBottomAction(
    label: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        icon()
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun StorySheetTile(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    icon: @Composable () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = modifier.clickable { onClick() }
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            icon()
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

private suspend fun saveStoryMediaToDevice(
    context: Context,
    mediaUrl: String,
    isVideo: Boolean
): Boolean = withContext(Dispatchers.IO) {
    runCatching {
        val bytes: ByteArray = if (mediaUrl.startsWith("data:") && mediaUrl.contains("base64,")) {
            Base64.decode(mediaUrl.substringAfter("base64,"), Base64.DEFAULT)
        } else {
            URL(mediaUrl).openStream().use { it.readBytes() }
        }
        val ext = if (isVideo) "mp4" else "webp"
        val mime = if (isVideo) "video/mp4" else "image/webp"
        val fileName = "picxora_story_${System.currentTimeMillis()}.$ext"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = if (isVideo) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val relPath = if (isVideo) {
                Environment.DIRECTORY_MOVIES + "/Picxora"
            } else {
                Environment.DIRECTORY_PICTURES + "/Picxora"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: error("MediaStore insert failed")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Output stream failed")
        } else {
            val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
            File(dir, fileName).writeBytes(bytes)
        }
        true
    }.getOrDefault(false)
}
