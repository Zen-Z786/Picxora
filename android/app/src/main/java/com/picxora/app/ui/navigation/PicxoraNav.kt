package com.picxora.app.ui.navigation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartDisplay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.picxora.app.CallActivity
import com.picxora.app.PicxoraApp
import com.picxora.app.data.local.AppLanguage
import com.picxora.app.data.local.BackendMode
import com.picxora.app.data.local.FirebaseConfig
import com.picxora.app.data.model.LiveStreamDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.data.model.UserDto
import com.picxora.app.i18n.LocalStrings
import com.picxora.app.media.editor.StudioMode
import com.picxora.app.ui.components.CallOverlayDialog
import com.picxora.app.ui.components.CreateMenuBottomSheet
import com.picxora.app.ui.components.StoryComposerDialog
import com.picxora.app.ui.components.UserAvatar
import com.picxora.app.ui.screens.*
import com.picxora.app.viewmodel.*

object Routes {
    const val FEED = "feed"
    const val REELS = "reels"
    const val EXPLORE = "explore"
    const val CREATE = "create"
    const val CREATE_WITH_TYPE = "create/{type}"
    const val LIVE = "live"
    const val MY_PROFILE = "my_profile"
    const val USER_PROFILE = "user_profile/{username}"
    const val EDIT_PROFILE = "edit_profile"
    const val SETTINGS = "settings"
    const val CHAT_LIST = "chat_list"
    const val CHAT_THREAD = "chat_thread/{partnerId}"

    fun create(isReel: Boolean = false) = "create/${if (isReel) "reel" else "post"}"
    fun userProfile(username: String) = "user_profile/$username"
    fun chatThread(partnerId: String) = "chat_thread/$partnerId"
}

@Composable
fun PicxoraMainShell(
    currentUser: UserDto,
    currentLanguage: AppLanguage,
    backendMode: BackendMode,
    currentBaseUrl: String,
    firebaseConfig: FirebaseConfig,
    isFirebaseBundled: Boolean,
    resolveUrl: (String) -> String,
    onLanguageChange: (AppLanguage) -> Unit,
    onBackendSave: (BackendMode, String, FirebaseConfig) -> Unit,
    onLogout: () -> Unit
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    val appRepo = remember(context) { (context.applicationContext as PicxoraApp).repository() }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    val feedViewModel: FeedViewModel = viewModel()
    val exploreViewModel: ExploreViewModel = viewModel()
    val createPostViewModel: CreatePostViewModel = viewModel()
    val chatViewModel: ChatViewModel = viewModel()
    val profileViewModel: ProfileViewModel = viewModel()

    val feedState by feedViewModel.uiState.collectAsState()
    val exploreState by exploreViewModel.uiState.collectAsState()
    val createPostState by createPostViewModel.uiState.collectAsState()
    val activeCall by chatViewModel.activeCall.collectAsState()
    var launchedCallId by remember { mutableStateOf<String?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreateMenu by remember { mutableStateOf(false) }
    var pendingStoryUri by remember { mutableStateOf<Uri?>(null) }
    var watchingLiveStream by remember { mutableStateOf<LiveStreamDto?>(null) }
    var selectedFeedReel by remember { mutableStateOf<PostDto?>(null) }

    LaunchedEffect(currentUser.id) {
        chatViewModel.startCallObserver()
    }

    LaunchedEffect(activeCall, currentUser.id) {
        val call = activeCall
        if (call == null) {
            launchedCallId = null
        } else {
            val isCaller = call.callerId == currentUser.id
            val shouldOpenCallActivity = isCaller || call.status == "connected"
            if (shouldOpenCallActivity && launchedCallId != call.id) {
                launchedCallId = call.id
                val partnerName = if (isCaller) call.calleeName else call.callerName
                val partnerAvatar = resolveUrl(if (isCaller) call.calleeAvatar else call.callerAvatar)
                context.startActivity(
                    CallActivity.createIntent(
                        context = context,
                        callId = call.id,
                        isCaller = isCaller,
                        isVideo = call.callType == "video",
                        partnerName = partnerName,
                        partnerAvatar = partnerAvatar
                    )
                )
            }
        }
    }

    LaunchedEffect(feedState.statusBanner) {
        val msg = feedState.statusBanner
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            feedViewModel.clearStatusBanner()
        }
    }

    val storyPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            pendingStoryUri = uri
        }
    }

    if (showCreateMenu) {
        CreateMenuBottomSheet(
            onDismiss = { showCreateMenu = false },
            onSelectPost = {
                createPostViewModel.clearDraftSession(StudioMode.POST)
                navController.navigate(Routes.create(isReel = false))
            },
            onSelectReels = {
                createPostViewModel.clearDraftSession(StudioMode.REEL)
                navController.navigate(Routes.create(isReel = true))
            },
            onSelectStory = {
                storyPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            },
            onSelectLive = {
                watchingLiveStream = null
                navController.navigate(Routes.LIVE)
            }
        )
    }

    pendingStoryUri?.let { uri ->
        StoryComposerDialog(
            imageUri = uri,
            isUploading = feedState.isUploadingStory,
            audioTracks = createPostState.audioTracks,
            onDismiss = { pendingStoryUri = null },
            onShare = { editedUri, cap, aud, music, mention, sticker, videoEditCfg ->
                feedViewModel.uploadRichStory(
                    uri = editedUri,
                    caption = cap,
                    audience = aud,
                    musicTitle = music,
                    mention = mention,
                    sticker = sticker,
                    videoEditConfig = videoEditCfg
                ) {
                    pendingStoryUri = null
                }
            }
        )
    }

    val showBottomBar = currentRoute in listOf(
        Routes.FEED,
        Routes.REELS,
        Routes.CHAT_LIST,
        Routes.EXPLORE,
        Routes.MY_PROFILE
    )

    fun navigateBottomTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            if (showBottomBar) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .height(60.dp)
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val tabItems = listOf(
                                Triple(Routes.FEED, strings.feedTab, Icons.Filled.Home to Icons.Outlined.Home),
                                Triple(Routes.REELS, strings.reelsTab, Icons.Filled.SmartDisplay to Icons.Outlined.SmartDisplay),
                                Triple(Routes.CHAT_LIST, strings.messagesTitle, Icons.Filled.ChatBubble to Icons.Outlined.ChatBubbleOutline),
                                Triple(Routes.EXPLORE, strings.exploreTab, Icons.Filled.Search to Icons.Outlined.Search)
                            )

                            tabItems.forEach { (route, label, icons) ->
                                val selected = currentRoute == route
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            if (route == Routes.REELS) selectedFeedReel = null
                                            navigateBottomTab(route)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 56.dp, height = 42.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(
                                                if (selected) {
                                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                                } else {
                                                    MaterialTheme.colorScheme.surface
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (selected) icons.first else icons.second,
                                            contentDescription = label,
                                            tint = if (selected) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.size(25.dp)
                                        )
                                    }
                                }
                            }

                            val profileSelected = currentRoute == Routes.MY_PROFILE
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { navigateBottomTab(Routes.MY_PROFILE) },
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 56.dp, height = 42.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            if (profileSelected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            } else {
                                                MaterialTheme.colorScheme.surface
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    UserAvatar(
                                        imageUrl = resolveUrl(currentUser.avatarUrl),
                                        fallbackName = currentUser.fullName,
                                        size = 28.dp,
                                        showRing = profileSelected
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.FEED,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(Routes.FEED) {
                val state by feedViewModel.uiState.collectAsState()
                FeedScreen(
                    uiState = state,
                    currentUser = currentUser,
                    currentLanguage = currentLanguage,
                    resolveUrl = resolveUrl,
                    onLanguageChange = onLanguageChange,
                    onCreatePostClick = { showCreateMenu = true },
                    onScopeChange = feedViewModel::setScope,
                    onRefresh = feedViewModel::loadFeed,
                    onOpenChat = { navigateBottomTab(Routes.CHAT_LIST) },
                    onUploadStory = feedViewModel::uploadStory,
                    onMarkStoryViewed = feedViewModel::markStoryViewed,
                    onDeleteStory = feedViewModel::deleteStory,
                    onAuthorClick = { username ->
                        if (username == currentUser.username) {
                            navigateBottomTab(Routes.MY_PROFILE)
                        } else {
                            navController.navigate(Routes.userProfile(username))
                        }
                    },
                    onLikeToggle = feedViewModel::toggleLike,
                    onBookmarkToggle = feedViewModel::toggleBookmark,
                    onDeletePost = feedViewModel::deletePost,
                    onOpenComments = feedViewModel::openComments,
                    onCloseComments = feedViewModel::closeComments,
                    onAddComment = { body -> feedViewModel.addComment(body) },
                    onDeleteComment = feedViewModel::deleteComment,
                    onReplyComment = { body, parentId, replyTo ->
                        feedViewModel.addComment(body, parentId, replyTo)
                    },
                    onPinComment = feedViewModel::pinComment,
                    onHashtagClick = { tag ->
                        exploreViewModel.updateQuery(tag)
                        navigateBottomTab(Routes.EXPLORE)
                    },
                    onEditPost = feedViewModel::updatePost,
                    onPinPost = feedViewModel::togglePinPost,
                    onArchivePost = feedViewModel::toggleArchivePost,
                    onToggleHideCounts = feedViewModel::toggleHidePostCounts,
                    onSaveToCollection = feedViewModel::toggleBookmarkInCollection,
                    onReportPost = feedViewModel::reportPost,
                    shareTargets = exploreState.users,
                    onSharePostToUser = feedViewModel::sharePostToUser,
                    onLoadNotifications = feedViewModel::loadNotifications,
                    onAcceptFollowRequest = feedViewModel::acceptFollowRequest,
                    onDeclineFollowRequest = feedViewModel::declineFollowRequest,
                    onInteractStory = feedViewModel::interactWithStory,
                    onOpenStoryViewers = feedViewModel::loadStoryViewers,
                    onReplyStoryDm = { partnerId, msg -> chatViewModel.sendMessage(partnerId, msg) },
                    onAddToHighlight = feedViewModel::createHighlightFromStory,
                    onUploadRichStory = { u, c, a, m, me, s, veg, d ->
                        feedViewModel.uploadRichStory(
                            uri = u,
                            caption = c,
                            audience = a,
                            musicTitle = m,
                            mention = me,
                            sticker = s,
                            videoEditConfig = veg,
                            onDone = d
                        )
                    },
                    onWatchLiveStream = { stream ->
                        watchingLiveStream = stream
                        navController.navigate(Routes.LIVE)
                    },
                    onClearStatusBanner = feedViewModel::clearStatusBanner,
                    isFeedActive = currentRoute == Routes.FEED && watchingLiveStream == null && !showCreateMenu && pendingStoryUri == null,
                    onOpenReelFromFeed = { tappedReel ->
                        selectedFeedReel = tappedReel
                        navigateBottomTab(Routes.REELS)
                    }
                )
            }

            composable(Routes.REELS) {
                val state by feedViewModel.uiState.collectAsState()
                ReelsScreen(
                    uiState = state,
                    currentUserId = currentUser.id,
                    resolveUrl = resolveUrl,
                    onRefresh = { feedViewModel.loadReels("discover") },
                    onCreatePostClick = { showCreateMenu = true },
                    onAuthorClick = { username ->
                        if (username == currentUser.username) {
                            navigateBottomTab(Routes.MY_PROFILE)
                        } else {
                            navController.navigate(Routes.userProfile(username))
                        }
                    },
                    onLikeToggle = feedViewModel::toggleLike,
                    onBookmarkToggle = feedViewModel::toggleBookmark,
                    onOpenComments = feedViewModel::openComments,
                    onCloseComments = feedViewModel::closeComments,
                    onAddComment = { body -> feedViewModel.addComment(body) },
                    onDeleteComment = feedViewModel::deleteComment,
                    onRefreshWithScope = { sc -> feedViewModel.loadReels(sc) },
                    isScreenActive = currentRoute == Routes.REELS && watchingLiveStream == null && !showCreateMenu && pendingStoryUri == null,
                    onRecordShare = feedViewModel::recordShare,
                    initialReel = selectedFeedReel,
                    onHashtagClick = { tag ->
                        exploreViewModel.updateQuery(tag)
                        navigateBottomTab(Routes.EXPLORE)
                    },
                    onUseAudio = { title, artist, url ->
                        createPostViewModel.clearDraftSession(StudioMode.REEL)
                        createPostViewModel.setMusic(title, artist, url)
                        navController.navigate(Routes.create(isReel = true))
                    },
                    onShareClick = { post ->
                        val target = exploreState.users.firstOrNull { it.id != currentUser.id }
                        if (target != null) {
                            feedViewModel.sharePostToUser(target.id, post)
                        } else {
                            feedViewModel.recordShare(post)
                        }
                    }
                )
            }

            composable(Routes.EXPLORE) {
                val state by exploreViewModel.uiState.collectAsState()
                ExploreScreen(
                    uiState = state,
                    currentUserId = currentUser.id,
                    resolveUrl = resolveUrl,
                    onQueryChange = exploreViewModel::updateQuery,
                    onUserClick = { username ->
                        if (username == currentUser.username) {
                            navController.navigate(Routes.MY_PROFILE)
                        } else {
                            navController.navigate(Routes.userProfile(username))
                        }
                    },
                    onToggleFollow = exploreViewModel::toggleFollow
                )
            }

            composable(
                route = Routes.CREATE_WITH_TYPE,
                arguments = listOf(navArgument("type") { type = NavType.StringType })
            ) { entry ->
                val isReel = entry.arguments?.getString("type") == "reel"
                val state by createPostViewModel.uiState.collectAsState()
                CreatePostScreen(
                    uiState = state,
                    onImageSelected = { uri ->
                        createPostViewModel.setImage(uri, if (isReel) StudioMode.REEL else StudioMode.POST)
                    },
                    onCaptionChange = createPostViewModel::setCaption,
                    onLocationChange = createPostViewModel::setLocation,
                    onShareClick = {
                        val effectiveReel = isReel || state.studioMode == StudioMode.REEL || state.isVideoSelected
                        createPostViewModel.uploadPost(isReel = effectiveReel) {
                            feedViewModel.loadFeed()
                            feedViewModel.loadReels()
                            exploreViewModel.search()
                            if (effectiveReel) {
                                navigateBottomTab(Routes.REELS)
                            } else {
                                navController.navigate(Routes.FEED) {
                                    popUpTo(Routes.FEED) { inclusive = true }
                                }
                            }
                        }
                    },
                    onBackClick = { navController.popBackStack() },
                    isReelMode = isReel,
                    onImagesSelected = createPostViewModel::setImages,
                    onAudienceChange = createPostViewModel::setAudience,
                    onMusicChange = createPostViewModel::setMusic,
                    onModeChange = createPostViewModel::setStudioMode,
                    onEditSpecChange = createPostViewModel::updateEditSpec,
                    onResetEdits = createPostViewModel::resetEdits,
                    onTaggedUsersChange = createPostViewModel::setTaggedUsers,
                    onToggleHideLikes = createPostViewModel::toggleHideLikeCount,
                    onToggleHideShares = createPostViewModel::toggleHideShareCount,
                    onToggleAllowRemix = createPostViewModel::toggleAllowRemix
                )
            }

            composable(Routes.CREATE) {
                val state by createPostViewModel.uiState.collectAsState()
                CreatePostScreen(
                    uiState = state,
                    onImageSelected = { uri -> createPostViewModel.setImage(uri, StudioMode.POST) },
                    onCaptionChange = createPostViewModel::setCaption,
                    onLocationChange = createPostViewModel::setLocation,
                    onShareClick = {
                        val effectiveReel = state.studioMode == StudioMode.REEL || state.isVideoSelected
                        createPostViewModel.uploadPost(isReel = effectiveReel) {
                            feedViewModel.loadFeed()
                            feedViewModel.loadReels()
                            exploreViewModel.search()
                            if (effectiveReel) {
                                navigateBottomTab(Routes.REELS)
                            } else {
                                navController.navigate(Routes.FEED) {
                                    popUpTo(Routes.FEED) { inclusive = true }
                                }
                            }
                        }
                    },
                    onBackClick = { navController.popBackStack() },
                    onImagesSelected = createPostViewModel::setImages,
                    onAudienceChange = createPostViewModel::setAudience,
                    onMusicChange = createPostViewModel::setMusic,
                    onModeChange = createPostViewModel::setStudioMode,
                    onEditSpecChange = createPostViewModel::updateEditSpec,
                    onResetEdits = createPostViewModel::resetEdits,
                    onTaggedUsersChange = createPostViewModel::setTaggedUsers,
                    onToggleHideLikes = createPostViewModel::toggleHideLikeCount,
                    onToggleHideShares = createPostViewModel::toggleHideShareCount,
                    onToggleAllowRemix = createPostViewModel::toggleAllowRemix
                )
            }

            composable(Routes.LIVE) {
                LiveScreen(
                    currentUser = currentUser,
                    resolveUrl = resolveUrl,
                    watchingStream = watchingLiveStream,
                    onStartFirestoreLive = { title, aud -> appRepo.startLiveStream(title, aud) },
                    onEndFirestoreLive = { id -> appRepo.endLiveStream(id) },
                    onFetchComments = { id -> appRepo.getLiveComments(id) },
                    onSendComment = { id, txt -> appRepo.sendLiveComment(id, txt) },
                    onSendHeart = { id -> appRepo.sendLiveHeart(id) },
                    onCloseClick = {
                        watchingLiveStream = null
                        feedViewModel.loadFeed()
                        navController.popBackStack()
                    }
                )
            }

            composable(Routes.MY_PROFILE) {
                val state by profileViewModel.uiState.collectAsState()
                LaunchedEffect(currentUser.username) {
                    profileViewModel.loadProfile(currentUser.username)
                }
                ProfileScreen(
                    uiState = state,
                    currentLanguage = currentLanguage,
                    showBackButton = false,
                    resolveUrl = resolveUrl,
                    onBackClick = {},
                    onLanguageChange = onLanguageChange,
                    onEditProfileClick = { navController.navigate(Routes.EDIT_PROFILE) },
                    onSettingsClick = { navController.navigate(Routes.SETTINGS) },
                    onOpenChat = { navigateBottomTab(Routes.CHAT_LIST) },
                    onMessageUserClick = { partnerId -> navController.navigate(Routes.chatThread(partnerId)) },
                    onToggleFollow = profileViewModel::toggleFollow,
                    onOpenFollowers = { profileViewModel.openConnections(strings.followers, followers = true) },
                    onOpenFollowing = { profileViewModel.openConnections(strings.following, followers = false) },
                    onCloseConnections = profileViewModel::closeConnections,
                    onUserClick = { username ->
                        if (username != currentUser.username) {
                            navController.navigate(Routes.userProfile(username))
                        }
                    },
                    onDeletePost = { post ->
                        profileViewModel.deletePost(post)
                        feedViewModel.loadFeed()
                    },
                    onLogoutClick = onLogout,
                    onRetry = { profileViewModel.loadProfile(currentUser.username) },
                    onCreatePostClick = { showCreateMenu = true },
                    myCloseFriendsUids = currentUser.closeFriendsUids,
                    myFavoriteUids = currentUser.favoriteUids,
                    onToggleCloseFriend = profileViewModel::toggleCloseFriend,
                    onToggleFavoriteUser = profileViewModel::toggleFavoriteUser,
                    onToggleBlockUser = profileViewModel::toggleBlockTarget,
                    onUnarchivePost = { post ->
                        profileViewModel.unarchivePost(post)
                        feedViewModel.loadFeed()
                    },
                    onLoadInsights = profileViewModel::loadInsights,
                    onDeleteHighlight = profileViewModel::toggleHighlightDelete,
                    onCreateHighlight = profileViewModel::createHighlight,
                    currentUserId = currentUser.id,
                    onToggleConnectionFollow = profileViewModel::toggleConnectionFollow,
                    onCreateHighlightFromStory = profileViewModel::createHighlightFromOwnStory
                )
            }

            composable(
                route = Routes.USER_PROFILE,
                arguments = listOf(navArgument("username") { type = NavType.StringType })
            ) { entry ->
                val username = entry.arguments?.getString("username") ?: return@composable
                val profileVm: ProfileViewModel = viewModel()
                val state by profileVm.uiState.collectAsState()
                LaunchedEffect(username) {
                    profileVm.loadProfile(username)
                }
                ProfileScreen(
                    uiState = state,
                    currentLanguage = currentLanguage,
                    showBackButton = true,
                    resolveUrl = resolveUrl,
                    onBackClick = { navController.popBackStack() },
                    onLanguageChange = onLanguageChange,
                    onEditProfileClick = { navController.navigate(Routes.EDIT_PROFILE) },
                    onSettingsClick = { navController.navigate(Routes.SETTINGS) },
                    onOpenChat = { navController.navigate(Routes.CHAT_LIST) },
                    onMessageUserClick = { partnerId -> navController.navigate(Routes.chatThread(partnerId)) },
                    onToggleFollow = {
                        profileVm.toggleFollow()
                        feedViewModel.loadFeed()
                    },
                    onOpenFollowers = { profileVm.openConnections(strings.followers, followers = true) },
                    onOpenFollowing = { profileVm.openConnections(strings.following, followers = false) },
                    onCloseConnections = profileVm::closeConnections,
                    onUserClick = { nextUser ->
                        if (nextUser == currentUser.username) {
                            navController.navigate(Routes.MY_PROFILE)
                        } else if (nextUser != username) {
                            navController.navigate(Routes.userProfile(nextUser))
                        }
                    },
                    onDeletePost = profileVm::deletePost,
                    onLogoutClick = onLogout,
                    onRetry = { profileVm.loadProfile(username) },
                    myCloseFriendsUids = currentUser.closeFriendsUids,
                    myFavoriteUids = currentUser.favoriteUids,
                    onToggleCloseFriend = profileVm::toggleCloseFriend,
                    onToggleFavoriteUser = profileVm::toggleFavoriteUser,
                    onToggleBlockUser = {
                        profileVm.toggleBlockTarget()
                        feedViewModel.loadFeed()
                    },
                    currentUserId = currentUser.id,
                    onToggleConnectionFollow = profileVm::toggleConnectionFollow
                )
            }

            composable(Routes.EDIT_PROFILE) {
                val state by profileViewModel.uiState.collectAsState()
                EditProfileScreen(
                    user = currentUser,
                    currentLanguage = currentLanguage,
                    isSaving = state.isSavingProfile,
                    error = state.error,
                    resolveUrl = resolveUrl,
                    onBackClick = { navController.popBackStack() },
                    onSaveClick = { fullName, bio, lang, avatarUri ->
                        profileViewModel.saveProfile(fullName, bio, lang, avatarUri) {
                            navController.popBackStack()
                        }
                    },
                    onSaveExtendedClick = { fullName, bio, website, pronouns, gender, isPrivate, lang, avatarUri, username ->
                        profileViewModel.saveProfileExtended(
                            fullName, bio, website, pronouns, gender, isPrivate, lang, avatarUri, username
                        ) {
                            navController.popBackStack()
                        }
                    }
                )
            }

            composable(Routes.SETTINGS) {
                val profileState by profileViewModel.uiState.collectAsState()
                SettingsScreen(
                    user = currentUser,
                    currentLanguage = currentLanguage,
                    backendMode = backendMode,
                    currentBaseUrl = currentBaseUrl,
                    firebaseConfig = firebaseConfig,
                    isFirebaseBundled = isFirebaseBundled,
                    onBackClick = { navController.popBackStack() },
                    onLanguageChange = onLanguageChange,
                    onBackendSave = onBackendSave,
                    onEditProfileClick = { navController.navigate(Routes.EDIT_PROFILE) },
                    onLogoutClick = onLogout,
                    blockedUsers = profileState.blockedUsers,
                    insights = profileState.insights,
                    onLoadBlockedUsers = profileViewModel::loadBlockedUsers,
                    onUnblockUser = profileViewModel::unblockUser,
                    onLoadInsights = profileViewModel::loadInsights,
                    onRequestVerification = profileViewModel::submitVerification,
                    onDeactivateAccount = { reason ->
                        profileViewModel.deactivateAccount(reason) { onLogout() }
                    },
                    resolveUrl = resolveUrl
                )
            }

            composable(Routes.CHAT_LIST) {
                val state by chatViewModel.listState.collectAsState()
                LaunchedEffect(Unit) {
                    chatViewModel.loadInbox()
                }
                ChatListScreen(
                    uiState = state,
                    currentUserId = currentUser.id,
                    resolveUrl = resolveUrl,
                    onBackClick = { navController.popBackStack() },
                    onSearchChange = chatViewModel::updateSearch,
                    onConversationClick = { partnerId ->
                        navController.navigate(Routes.chatThread(partnerId))
                    },
                    showBackButton = false,
                    onSetNote = chatViewModel::setMyNote,
                    onCreateGroup = { name, members -> chatViewModel.createGroupChat(name, members) },
                    onCreateChannel = chatViewModel::createChannel,
                    onSendChannelMessage = chatViewModel::sendChannelMessage,
                    onSetChatFolder = chatViewModel::setChatFolder
                )
            }

            composable(
                route = Routes.CHAT_THREAD,
                arguments = listOf(navArgument("partnerId") { type = NavType.StringType })
            ) { entry ->
                val partnerId = entry.arguments?.getString("partnerId") ?: return@composable
                val state by chatViewModel.threadState.collectAsState()
                LaunchedEffect(partnerId) {
                    chatViewModel.loadThread(partnerId, showSpinner = true)
                }
                ChatThreadScreen(
                    partnerId = partnerId,
                    currentUserId = currentUser.id,
                    uiState = state,
                    resolveUrl = resolveUrl,
                    onBackClick = { navController.popBackStack() },
                    onPartnerClick = { username ->
                        navController.navigate(Routes.userProfile(username))
                    },
                    onRefreshThread = { chatViewModel.loadThread(partnerId, showSpinner = false) },
                    onSendMessage = { body -> chatViewModel.sendMessage(partnerId, body) },
                    onSendRichMessage = { body, imageUri, audioB64, durSec, replyTo ->
                        chatViewModel.sendMessage(
                            partnerId = partnerId,
                            body = body,
                            imageUri = imageUri,
                            audioBase64 = audioB64,
                            audioDurationSec = durSec,
                            replyTo = replyTo
                        )
                    },
                    onReactMessage = { msgId, emoji -> chatViewModel.reactToMessage(partnerId, msgId, emoji) },
                    onUnsendMessage = { msgId -> chatViewModel.unsendMessage(partnerId, msgId) },
                    onDeleteMessageForMe = { msgId -> chatViewModel.deleteMessageForMe(partnerId, msgId) },
                    onToggleVanishMode = { chatViewModel.toggleVanishMode(partnerId) },
                    onCleanupVanish = { chatViewModel.cleanupVanishOnExit(partnerId) },
                    onUpdatePrefs = { themeKey, nick -> chatViewModel.updateChatPrefs(partnerId, themeKey, nick) },
                    onStartVoiceCall = {
                        val p = state.partner
                        chatViewModel.startCall(
                            partnerId = partnerId,
                            partnerName = p?.username.orEmpty().ifBlank { p?.fullName.orEmpty() },
                            partnerAvatar = p?.avatarUrl.orEmpty(),
                            callType = "voice"
                        )
                    },
                    onStartVideoCall = {
                        val p = state.partner
                        chatViewModel.startCall(
                            partnerId = partnerId,
                            partnerName = p?.username.orEmpty().ifBlank { p?.fullName.orEmpty() },
                            partnerAvatar = p?.avatarUrl.orEmpty(),
                            callType = "video"
                        )
                    }
                )
            }
        }
    }

    activeCall?.let { call ->
        if (call.callerId != currentUser.id && call.status == "ringing") {
            CallOverlayDialog(
                call = call,
                currentUserId = currentUser.id,
                resolveUrl = { resolveUrl(it.orEmpty()) },
                onAccept = chatViewModel::answerCall,
                onDecline = chatViewModel::declineCall,
                onEnd = chatViewModel::endCall
            )
        }
    }
    }
}
