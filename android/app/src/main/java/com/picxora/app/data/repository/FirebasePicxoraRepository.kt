package com.picxora.app.data.repository

import android.content.Context
import android.net.Uri
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.local.SessionManager
import com.picxora.app.data.local.VideoCompressionPreset
import com.picxora.app.data.model.*
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class FirebasePicxoraRepository(
    private val context: Context,
    private val sessionManager: SessionManager
) : PicxoraRepository {

    private val helper by lazy {
        FirebaseQuickgramHelper(context, sessionManager, ::db, ::requireUid)
    }

    private fun ensureInitialized() {
        if (FirebaseApp.getApps(context).isNotEmpty()) return
        val cfg = sessionManager.firebaseConfig.value
        if (!cfg.isComplete()) {
            throw IllegalStateException(
                "Firebase is not configured yet. Tap the Settings (⚙️) icon to enter your Firebase config or switch to Custom Server."
            )
        }
        val options = FirebaseOptions.Builder()
            .setApiKey(cfg.apiKey)
            .setApplicationId(cfg.appId)
            .setProjectId(cfg.projectId)
            .apply {
                if (cfg.storageBucket.isNotBlank()) setStorageBucket(cfg.storageBucket)
            }
            .build()
        FirebaseApp.initializeApp(context, options)
    }

    private fun auth(): FirebaseAuth {
        ensureInitialized()
        return FirebaseAuth.getInstance()
    }

    private fun db(): FirebaseFirestore {
        ensureInitialized()
        return FirebaseFirestore.getInstance()
    }

    private suspend fun <T> withFirebaseTimeout(action: String, block: suspend () -> T): T =
        withTimeoutOrNull(15_000L) { block() }
            ?: throw IllegalStateException(
                "$action timed out. Check internet and verify Cloud Firestore Database + Auth are enabled in Firebase Console."
            )

    private fun requireUid(): String =
        auth().currentUser?.uid
            ?: sessionManager.currentUser.value?.id?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Not logged in")

    private fun nowIso(millis: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(millis))
    }

    private suspend fun uploadImage(folder: String, uri: Uri): String {
        val isAvatar = folder == "avatars"
        return helper.uploadScaledImage(
            uri = uri,
            maxDim = if (isAvatar) 512 else 1080,
            maxBytes = if (isAvatar) 120_000 else 240_000,
            prefix = folder
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun stringList(doc: DocumentSnapshot, field: String): List<String> =
        (doc.get(field) as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()

    private suspend fun ensureOwnUserDoc(
        uid: String,
        username: String,
        fullName: String,
        email: String,
        preferredLang: String = "en"
    ): DocumentSnapshot {
        val docRef = db().collection("users").document(uid)
        val existing = docRef.get().await()
        if (existing.exists()) return existing

        val cleanUsername = username.trim().lowercase()
            .replace(Regex("[^a-z0-9_.]"), "")
            .ifBlank { "user_${uid.take(6).lowercase()}" }
        val cleanName = fullName.trim().ifBlank { cleanUsername }
        val data = hashMapOf(
            "username" to cleanUsername,
            "fullName" to cleanName,
            "email" to email.trim().lowercase(),
            "bio" to "",
            "avatarUrl" to "",
            "preferredLang" to preferredLang,
            "createdAt" to nowIso(),
            "followers" to emptyList<String>(),
            "following" to emptyList<String>()
        )
        docRef.set(data).await()
        return docRef.get().await()
    }

    @Suppress("UNCHECKED_CAST")
    private fun docToUser(
        doc: DocumentSnapshot,
        myUid: String,
        postsCount: Int = 0,
        followRequestPending: Boolean = false,
        isBlockedByMe: Boolean = false,
        followersCountOverride: Int? = null,
        followingCountOverride: Int? = null,
        isFollowingOverride: Boolean? = null
    ): UserDto {
        val followers = stringList(doc, "followers")
        val following = stringList(doc, "following")
        val lastActive = doc.getLong("lastActiveMs") ?: 0L
        val onlineWindow = System.currentTimeMillis() - 120_000L
        return UserDto(
            id = doc.id,
            username = doc.getString("username").orEmpty(),
            fullName = doc.getString("fullName") ?: doc.getString("displayName").orEmpty(),
            email = doc.getString("email").orEmpty(),
            bio = doc.getString("bio").orEmpty(),
            avatarUrl = doc.getString("avatarUrl") ?: doc.getString("photoURL").orEmpty(),
            preferredLang = doc.getString("preferredLang") ?: "en",
            createdAt = doc.getString("createdAt").orEmpty(),
            postsCount = postsCount,
            followersCount = followersCountOverride ?: followers.size,
            followingCount = followingCountOverride ?: following.size,
            isFollowing = isFollowingOverride ?: followers.contains(myUid),
            isOwnProfile = doc.id == myUid,
            website = doc.getString("website").orEmpty(),
            pronouns = doc.getString("pronouns").orEmpty(),
            gender = doc.getString("gender").orEmpty(),
            isPrivate = doc.getBoolean("isPrivate") ?: false,
            isVerified = doc.getBoolean("isVerified") ?: false,
            verifiedTier = doc.getString("verifiedTier").orEmpty(),
            isOnline = (doc.getBoolean("isOnline") ?: false) && lastActive >= onlineWindow,
            lastActiveMs = lastActive,
            closeFriendsUids = stringList(doc, "closeFriendsUids"),
            favoriteUids = stringList(doc, "favoriteUids"),
            followRequestPending = followRequestPending,
            isBlockedByMe = isBlockedByMe,
            lastUsernameChangeAtMillis = doc.getLong("lastUsernameChangeAtMillis") ?: 0L
        )
    }

    @Suppress("UNCHECKED_CAST")
    private fun docToPost(
        doc: DocumentSnapshot,
        myUid: String,
        likedOverride: Boolean? = null,
        likesCountOverride: Int? = null,
        commentsCountOverride: Int? = null,
        savedCollectionOverride: String? = null
    ): PostDto {
        val likedBy = stringList(doc, "likedBy")
        val bookmarkedBy = stringList(doc, "bookmarkedBy")
        val collectionMap = doc.get("collectionMap") as? Map<*, *>
        val legacyCol = collectionMap?.get(myUid)?.toString().orEmpty()
        val finalCollection = savedCollectionOverride ?: legacyCol
        val primaryImg = doc.getString("imageUrl").orEmpty()
            .ifBlank { doc.getString("imageData").orEmpty() }
            .ifBlank { doc.getString("coverData").orEmpty() }
            .ifBlank { doc.getString("thumbnailUrl").orEmpty() }
        val videoUrl = doc.getString("videoUrl").orEmpty()
            .ifBlank { doc.getString("videoData").orEmpty() }
            .ifBlank {
                val mType = doc.getString("mediaType").orEmpty()
                if (mType == "video") doc.getString("mediaData").orEmpty() else ""
            }
        val thumbUrl = doc.getString("thumbnailUrl").orEmpty()
            .ifBlank { doc.getString("coverData").orEmpty() }
            .ifBlank { primaryImg }
        val mediaType = doc.getString("mediaType").orEmpty()
            .ifBlank { if (videoUrl.isNotBlank()) "video" else "image" }
        val storedLikes = (doc.getLong("likeCount") ?: doc.getLong("likesCount") ?: 0L).toInt()
        return PostDto(
            id = doc.id,
            imageUrl = primaryImg.ifBlank { thumbUrl },
            caption = doc.getString("caption").orEmpty(),
            location = doc.getString("location").orEmpty(),
            createdAt = doc.getString("createdAt").orEmpty(),
            likesCount = likesCountOverride ?: maxOf(storedLikes, likedBy.size),
            commentsCount = commentsCountOverride ?: (doc.getLong("commentsCount") ?: 0L).toInt(),
            isLiked = likedOverride ?: likedBy.contains(myUid),
            isBookmarked = savedCollectionOverride != null || bookmarkedBy.contains(myUid),
            author = AuthorDto(
                id = doc.getString("authorId").orEmpty(),
                username = doc.getString("authorUsername").orEmpty().ifBlank { doc.getString("authorName").orEmpty() },
                fullName = doc.getString("authorFullName").orEmpty().ifBlank { doc.getString("authorName").orEmpty() },
                avatarUrl = doc.getString("authorAvatarUrl").orEmpty().ifBlank { doc.getString("authorPhoto").orEmpty() },
                isVerified = doc.getBoolean("authorIsVerified") ?: false,
                verifiedTier = doc.getString("authorVerifiedTier").orEmpty()
            ),
            mediaList = stringList(doc, "mediaList"),
            isPinned = doc.getBoolean("isPinned") ?: false,
            isArchived = doc.getBoolean("isArchived") ?: false,
            hideLikeCount = doc.getBoolean("hideLikeCount") ?: false,
            hideShareCount = doc.getBoolean("hideShareCount") ?: false,
            shareCount = (doc.getLong("shareCount") ?: 0L).toInt(),
            pinnedCommentId = doc.getString("pinnedCommentId").orEmpty(),
            collectionName = finalCollection,
            musicTitle = doc.getString("musicTitle").orEmpty(),
            musicArtist = doc.getString("musicArtist").orEmpty(),
            musicUrl = doc.getString("musicUrl").orEmpty(),
            isReel = doc.getBoolean("isReel") ?: (doc.reference.parent.id == "reels"),
            audience = doc.getString("audience") ?: "everyone",
            videoUrl = videoUrl,
            thumbnailUrl = thumbUrl,
            mediaType = mediaType
        )
    }

    private suspend fun mySavedMap(myUid: String): Map<String, String> =
        runCatching {
            db().collection("users").document(myUid).collection("saved").get().await().documents
                .associate { it.id to (it.getString("collectionName") ?: "All") }
        }.getOrDefault(emptyMap())

    private suspend fun myFollowingSet(myUid: String): Set<String> {
        val subIds = runCatching {
            db().collection("users").document(myUid).collection("following").get().await().documents.map { it.id }
        }.getOrDefault(emptyList())
        val docIds = runCatching {
            stringList(db().collection("users").document(myUid).get().await(), "following")
        }.getOrDefault(emptyList())
        return (subIds + docIds).toSet() + myUid
    }

    private suspend fun loadAuthorBadgeMap(uids: Collection<String>): Map<String, Pair<Boolean, String>> {
        val result = mutableMapOf<String, Pair<Boolean, String>>()
        for (uid in uids.filter { it.isNotBlank() }.distinct()) {
            val userDoc = runCatching { db().collection("users").document(uid).get().await() }.getOrNull()
            if (userDoc != null && userDoc.exists()) {
                result[uid] = (userDoc.getBoolean("isVerified") ?: false) to userDoc.getString("verifiedTier").orEmpty()
            }
        }
        return result
    }

    private suspend fun hydratePosts(docs: List<DocumentSnapshot>, myUid: String): List<PostDto> {
        val savedMap = mySavedMap(myUid)
        val badgeMap = loadAuthorBadgeMap(docs.mapNotNull { it.getString("authorId") })
        return docs.map { doc ->
            val likesSnap = runCatching { doc.reference.collection("likes").get().await().documents }.getOrDefault(emptyList())
            val commentsSnap = runCatching { doc.reference.collection("comments").get().await().documents }.getOrNull()
            val likedByMe = if (likesSnap.isNotEmpty()) likesSnap.any { it.id == myUid } else stringList(doc, "likedBy").contains(myUid)
            val storedLikes = (doc.getLong("likeCount") ?: 0L).toInt()
            val likesCount = maxOf(likesSnap.size, storedLikes, stringList(doc, "likedBy").size)
            val commentsCount = commentsSnap?.size ?: (doc.getLong("commentsCount") ?: 0L).toInt()
            val basePost = docToPost(
                doc = doc,
                myUid = myUid,
                likedOverride = likedByMe,
                likesCountOverride = likesCount,
                commentsCountOverride = commentsCount,
                savedCollectionOverride = savedMap[doc.id]
            )
            val badge = badgeMap[basePost.author.id]
            if (badge != null) {
                basePost.copy(
                    author = basePost.author.copy(
                        isVerified = badge.first,
                        verifiedTier = badge.second
                    )
                )
            } else {
                basePost
            }
        }
    }

    override suspend fun login(identifier: String, password: String): AuthResponse =
        withFirebaseTimeout("Firebase Login") {
            val clean = identifier.trim().lowercase()
            val email = if (clean.contains("@")) {
                clean
            } else {
                val snap = db().collection("users")
                    .whereEqualTo("username", clean)
                    .limit(1)
                    .get()
                    .await()
                val userDoc = snap.documents.firstOrNull()
                    ?: throw IllegalStateException("Invalid credentials")
                userDoc.getString("email")
                    ?: throw IllegalStateException("Invalid credentials")
            }

            val result = auth().signInWithEmailAndPassword(email, password).await()
            val fbUser = result.user ?: throw IllegalStateException("Login failed")
            val doc = ensureOwnUserDoc(
                uid = fbUser.uid,
                username = email.substringBefore("@"),
                fullName = fbUser.displayName ?: email.substringBefore("@"),
                email = email,
                preferredLang = sessionManager.language.value.code
            )
            runCatching {
                val updates = hashMapOf<String, Any>(
                    "isOnline" to true,
                    "lastActiveMs" to System.currentTimeMillis()
                )
                if (doc.getBoolean("isDeactivated") == true) {
                    updates["isDeactivated"] = false
                    updates["reactivatedAt"] = nowIso()
                }
                db().collection("users").document(fbUser.uid).update(updates).await()
            }
            val user = docToUser(doc, fbUser.uid)
            AuthResponse(token = fbUser.uid, user = user)
        }

    override suspend fun register(
        username: String,
        fullName: String,
        email: String,
        password: String,
        preferredLang: String
    ): AuthResponse = withFirebaseTimeout("Firebase Register") {
        val cleanUsername = username.trim().lowercase()
        val cleanFullName = fullName.trim()
        val cleanEmail = email.trim().lowercase()

        if (!Regex("^[a-z0-9_.]{3,30}$").matches(cleanUsername)) {
            throw IllegalArgumentException("Username must be 3-30 characters (letters, numbers, _ or .)")
        }
        if (cleanFullName.length < 2) {
            throw IllegalArgumentException("Full name is required")
        }
        if (!cleanEmail.contains("@")) {
            throw IllegalArgumentException("Valid email is required")
        }
        if (password.length < 6) {
            throw IllegalArgumentException("Password must be at least 6 characters")
        }

        val existing = db().collection("users")
            .whereEqualTo("username", cleanUsername)
            .limit(1)
            .get()
            .await()
        if (!existing.isEmpty) {
            throw IllegalStateException("Username already exists")
        }

        val authResult = auth().createUserWithEmailAndPassword(cleanEmail, password).await()
        val fbUser = authResult.user ?: throw IllegalStateException("Registration failed")
        val createdAt = nowIso()

        val data = hashMapOf(
            "username" to cleanUsername,
            "fullName" to cleanFullName,
            "email" to cleanEmail,
            "bio" to "",
            "avatarUrl" to "",
            "preferredLang" to preferredLang,
            "createdAt" to createdAt,
            "followers" to emptyList<String>(),
            "following" to emptyList<String>()
        )
        db().collection("users").document(fbUser.uid).set(data).await()

        val user = UserDto(
            id = fbUser.uid,
            username = cleanUsername,
            fullName = cleanFullName,
            email = cleanEmail,
            preferredLang = preferredLang,
            createdAt = createdAt,
            isOwnProfile = true
        )
        AuthResponse(token = fbUser.uid, user = user)
    }

    override suspend fun getFeed(scope: String): FeedResponse {
        val myUid = requireUid()
        val blocked = helper.blockedIdsFor(myUid)
        val allPosts = db().collection("posts").get().await()
            .documents
            .filter { d ->
                d.getBoolean("isArchived") != true && !blocked.contains(d.getString("authorId"))
            }
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }

        val myDoc = db().collection("users").document(myUid).get().await()
        val followingSet = myFollowingSet(myUid)
        val favoritesSet = stringList(myDoc, "favoriteUids").toSet() + myUid

        val filtered = when (scope) {
            "favorites" -> allPosts.filter { favoritesSet.contains(it.getString("authorId")) }
            "following" -> allPosts.filter { followingSet.contains(it.getString("authorId")) }
            else -> allPosts.filter {
                val aud = it.getString("audience") ?: "everyone"
                aud != "followers" || followingSet.contains(it.getString("authorId"))
            }
        }
        return FeedResponse(posts = hydratePosts(filtered.take(40), myUid))
    }

    override suspend fun getReels(scope: String): FeedResponse {
        val myUid = requireUid()
        val blocked = helper.blockedIdsFor(myUid)
        val followingSet = myFollowingSet(myUid)

        val postsReels = db().collection("posts").get().await()
            .documents
            .filter { d ->
                d.getBoolean("isReel") == true &&
                    d.getBoolean("isArchived") != true &&
                    !blocked.contains(d.getString("authorId")) &&
                    (scope != "following" || followingSet.contains(d.getString("authorId")))
            }
        val legacyReels = runCatching {
            db().collection("reels").get().await().documents.filter { d ->
                d.getBoolean("isArchived") != true &&
                    !blocked.contains(d.getString("authorId")) &&
                    (scope != "following" || followingSet.contains(d.getString("authorId")))
            }
        }.getOrDefault(emptyList())

        val combined = (postsReels + legacyReels)
            .distinctBy { it.id }
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        return FeedResponse(posts = hydratePosts(combined.take(40), myUid))
    }

    override suspend fun getExplore(query: String): FeedResponse {
        val myUid = requireUid()
        val blocked = helper.blockedIdsFor(myUid)
        val q = query.trim().lowercase()
        val docs = db().collection("posts").get().await()
            .documents
            .filter { d ->
                d.getBoolean("isArchived") != true && !blocked.contains(d.getString("authorId"))
            }
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }

        val filtered = if (q.isBlank()) {
            docs
        } else {
            docs.filter { d ->
                d.getString("caption").orEmpty().lowercase().contains(q) ||
                    d.getString("location").orEmpty().lowercase().contains(q) ||
                    d.getString("authorUsername").orEmpty().lowercase().contains(q) ||
                    d.getString("authorFullName").orEmpty().lowercase().contains(q)
            }
        }
        return FeedResponse(posts = hydratePosts(filtered.take(45), myUid))
    }

    override suspend fun getSavedPosts(): FeedResponse {
        val myUid = requireUid()
        val savedIds = mySavedMap(myUid).keys
        val docs = db().collection("posts")
            .get()
            .await()
            .documents
            .filter { d ->
                (savedIds.contains(d.id) || stringList(d, "bookmarkedBy").contains(myUid)) &&
                    d.getBoolean("isArchived") != true
            }
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        return FeedResponse(posts = hydratePosts(docs, myUid))
    }

    override suspend fun getArchivedPosts(): FeedResponse {
        val myUid = requireUid()
        val docs = db().collection("posts")
            .whereEqualTo("authorId", myUid)
            .get()
            .await()
            .documents
            .filter { it.getBoolean("isArchived") == true }
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        return FeedResponse(posts = hydratePosts(docs, myUid))
    }

    override suspend fun createPost(
        imageUri: Uri,
        caption: String,
        location: String
    ): PostSingleResponse = createMultiPost(
        imageUris = listOf(imageUri),
        caption = caption,
        location = location,
        isReel = false
    )

    override suspend fun createMultiPost(
        imageUris: List<Uri>,
        caption: String,
        location: String,
        isReel: Boolean,
        audience: String,
        musicTitle: String,
        musicArtist: String,
        musicUrl: String,
        videoEditConfig: VideoEditConfig,
        hideLikeCount: Boolean,
        hideShareCount: Boolean,
        allowRemix: Boolean
    ): PostSingleResponse {
        val myUid = requireUid()
        val userDoc = db().collection("users").document(myUid).get().await()
        val username = userDoc.getString("username") ?: sessionManager.currentUser.value?.username.orEmpty()
        val fullName = userDoc.getString("fullName") ?: sessionManager.currentUser.value?.fullName.orEmpty()
        val avatarUrl = userDoc.getString("avatarUrl") ?: sessionManager.currentUser.value?.avatarUrl.orEmpty()
        val isVerified = userDoc.getBoolean("isVerified") ?: false
        val verifiedTier = userDoc.getString("verifiedTier").orEmpty()

        val limitedUris = imageUris.take(8)
        val firstUri = limitedUris.firstOrNull()
        val isVideoReel = isReel && firstUri != null && ImageCompressor.isVideoUri(context, firstUri)

        var uploadedVideoUrl = ""
        var uploadedThumbUrl = ""
        var primaryUrl = ""
        val mediaUrls: List<String>

        if (isVideoReel && firstUri != null) {
            val videoRes = helper.uploadCompressedVideoWithThumb(
                uri = firstUri,
                preset = VideoCompressionPreset.REEL,
                prefix = "reel",
                editConfig = videoEditConfig
            )
            uploadedVideoUrl = videoRes.videoUrl
            uploadedThumbUrl = videoRes.thumbnailUrl
            primaryUrl = uploadedThumbUrl
            mediaUrls = listOf(uploadedVideoUrl)
        } else {
            mediaUrls = limitedUris.mapIndexed { idx, uri ->
                helper.uploadScaledImage(
                    uri = uri,
                    maxDim = ImageCompressor.PHOTO_MAX_DIMENSION,
                    maxBytes = 240_000,
                    quality = ImageCompressor.PHOTO_QUALITY,
                    prefix = if (isReel) "reel-img-$idx" else "post-$idx"
                )
            }
            primaryUrl = mediaUrls.firstOrNull().orEmpty()
            uploadedThumbUrl = if (firstUri != null) {
                helper.uploadScaledThumbnail(
                    uri = firstUri,
                    prefix = if (isReel) "reel-thumb" else "post-thumb"
                )
            } else {
                primaryUrl
            }
        }
        val mediaType = if (isVideoReel) "video" else "image"

        val now = System.currentTimeMillis()
        val createdAt = nowIso(now)
        val docRef = db().collection("posts").document()

        val payload = hashMapOf(
            "authorId" to myUid,
            "authorName" to fullName,
            "authorUsername" to username,
            "authorFullName" to fullName,
            "authorPhoto" to avatarUrl,
            "authorAvatarUrl" to avatarUrl,
            "authorIsVerified" to isVerified,
            "authorVerifiedTier" to verifiedTier,
            "imageUrl" to primaryUrl,
            "imageData" to primaryUrl,
            "thumbnailUrl" to uploadedThumbUrl,
            "coverData" to uploadedThumbUrl,
            "videoUrl" to uploadedVideoUrl,
            "videoData" to uploadedVideoUrl,
            "mediaData" to (if (isVideoReel) uploadedVideoUrl else primaryUrl),
            "mediaType" to mediaType,
            "mediaList" to mediaUrls,
            "caption" to caption.trim(),
            "location" to location.trim(),
            "isReel" to isReel,
            "audience" to audience,
            "musicTitle" to musicTitle.trim(),
            "musicArtist" to musicArtist.trim(),
            "musicUrl" to musicUrl.trim(),
            "isPinned" to false,
            "isArchived" to false,
            "hideLikeCount" to hideLikeCount,
            "hideShareCount" to hideShareCount,
            "allowRemix" to allowRemix,
            "likeCount" to 0,
            "shareCount" to 0,
            "pinnedCommentId" to "",
            "createdAt" to createdAt,
            "createdAtMillis" to now
        )
        docRef.set(payload).await()

        val post = PostDto(
            id = docRef.id,
            imageUrl = primaryUrl,
            caption = caption.trim(),
            location = location.trim(),
            createdAt = createdAt,
            likesCount = 0,
            commentsCount = 0,
            isLiked = false,
            isBookmarked = false,
            author = AuthorDto(myUid, username, fullName, avatarUrl, isVerified, verifiedTier),
            mediaList = mediaUrls,
            musicTitle = musicTitle.trim(),
            musicArtist = musicArtist.trim(),
            isPinned = false,
            isArchived = false,
            hideLikeCount = hideLikeCount,
            hideShareCount = hideShareCount,
            musicUrl = musicUrl.trim(),
            isReel = isReel,
            audience = audience,
            videoUrl = uploadedVideoUrl,
            thumbnailUrl = uploadedThumbUrl,
            mediaType = mediaType
        )
        return PostSingleResponse(post)
    }

    override suspend fun updatePost(postId: String, caption: String, location: String): PostSingleResponse? {
        val myUid = requireUid()
        val ref = db().collection("posts").document(postId)
        ref.update(
            mapOf(
                "caption" to caption.trim(),
                "location" to location.trim()
            )
        ).await()
        return PostSingleResponse(docToPost(ref.get().await(), myUid))
    }

    override suspend fun togglePinPost(postId: String): Boolean {
        val myUid = requireUid()
        val ref = db().collection("posts").document(postId)
        val snap = ref.get().await()
        val next = !(snap.getBoolean("isPinned") ?: false)
        if (next) {
            val pinnedCount = db().collection("posts")
                .whereEqualTo("authorId", myUid)
                .get()
                .await()
                .documents
                .count { it.getBoolean("isPinned") == true }
            if (pinnedCount >= 3) {
                throw IllegalStateException("You can pin up to 3 posts on your profile.")
            }
        }
        ref.update("isPinned", next).await()
        return next
    }

    override suspend fun toggleArchivePost(postId: String): Boolean {
        requireUid()
        val ref = db().collection("posts").document(postId)
        val snap = ref.get().await()
        val next = !(snap.getBoolean("isArchived") ?: false)
        ref.update(
            mapOf(
                "isArchived" to next,
                "isPinned" to if (next) false else (snap.getBoolean("isPinned") ?: false)
            )
        ).await()
        return next
    }

    override suspend fun toggleHidePostCounts(postId: String): Boolean {
        requireUid()
        val ref = db().collection("posts").document(postId)
        val snap = ref.get().await()
        val next = !(snap.getBoolean("hideLikeCount") ?: false)
        ref.update(mapOf("hideLikeCount" to next, "hideShareCount" to next)).await()
        return next
    }

    override suspend fun toggleBookmarkWithCollection(postId: String, collectionName: String): BookmarkResponse {
        val myUid = requireUid()
        val userSaveRef = db().collection("users").document(myUid).collection("saved").document(postId)
        val postSaveRef = db().collection("posts").document(postId).collection("saves").document(myUid)
        val cleanCol = collectionName.trim().ifBlank { "All" }
        val existing = userSaveRef.get().await()
        val nowSaved = if (existing.exists() && cleanCol == "All") {
            userSaveRef.delete().await()
            runCatching { postSaveRef.delete().await() }
            false
        } else {
            val now = nowIso()
            userSaveRef.set(
                mapOf("postId" to postId, "collectionName" to cleanCol, "savedAt" to now)
            ).await()
            runCatching { postSaveRef.set(mapOf("uid" to myUid, "createdAt" to now)).await() }
            true
        }
        return BookmarkResponse(bookmarked = nowSaved)
    }

    override suspend fun getSavedCollections(): List<String> {
        val myUid = requireUid()
        val custom = mySavedMap(myUid).values
            .filter { it.isNotBlank() && it != "All" }
            .distinct()
            .sorted()
        return (listOf("All", "Favorites") + custom).distinct()
    }

    override suspend fun reportPost(postId: String, reason: String) {
        val myUid = requireUid()
        val now = System.currentTimeMillis()
        db().collection("reports").document().set(
            hashMapOf(
                "reporterId" to myUid,
                "postId" to postId,
                "reason" to reason.trim().ifBlank { "Inappropriate content" },
                "status" to "open",
                "createdAt" to nowIso(now)
            )
        ).await()
    }

    override suspend fun sharePostCount(postId: String) {
        requireUid()
        runCatching {
            db().collection("posts").document(postId)
                .update("shareCount", FieldValue.increment(1))
                .await()
        }
    }

    override suspend fun deletePost(postId: String): DeleteResponse {
        requireUid()
        db().collection("posts").document(postId).delete().await()
        return DeleteResponse(deleted = true)
    }

    override suspend fun toggleLike(postId: String): LikeResponse {
        val myUid = requireUid()
        val postRef = db().collection("posts").document(postId)
        val likeRef = postRef.collection("likes").document(myUid)
        val postSnap = postRef.get().await()
        val likeSnap = likeRef.get().await()
        val nowLiked = !likeSnap.exists()
        if (nowLiked) {
            likeRef.set(mapOf("userId" to myUid, "createdAt" to nowIso())).await()
            val authorId = postSnap.getString("authorId").orEmpty()
            helper.notifyUser(authorId, "liked your post", "post", postId)
        } else {
            likeRef.delete().await()
        }
        val likesCount = runCatching { postRef.collection("likes").get().await().size() }.getOrElse {
            val old = (postSnap.getLong("likeCount") ?: 0L).toInt()
            if (nowLiked) old + 1 else (old - 1).coerceAtLeast(0)
        }
        runCatching {
            postRef.update("likeCount", likesCount).await()
        }
        return LikeResponse(liked = nowLiked, likesCount = likesCount)
    }

    override suspend fun toggleBookmark(postId: String): BookmarkResponse =
        toggleBookmarkWithCollection(postId, "All")

    override suspend fun getComments(postId: String): CommentsResponse {
        requireUid()
        val postSnap = db().collection("posts").document(postId).get().await()
        val pinnedId = postSnap.getString("pinnedCommentId").orEmpty()
        val docs = db().collection("posts").document(postId)
            .collection("comments")
            .get()
            .await()
            .documents
            .sortedWith(
                compareByDescending<DocumentSnapshot> { it.id == pinnedId }
                    .thenBy { it.getLong("createdAtMillis") ?: 0L }
            )

        val comments = docs.map { d ->
            CommentDto(
                id = d.id,
                postId = postId,
                body = d.getString("body").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty(),
                author = AuthorDto(
                    id = d.getString("authorId").orEmpty(),
                    username = d.getString("authorUsername").orEmpty(),
                    fullName = d.getString("authorFullName").orEmpty(),
                    avatarUrl = d.getString("authorAvatarUrl").orEmpty()
                ),
                parentId = d.getString("parentId").orEmpty(),
                replyToName = d.getString("replyToName").orEmpty(),
                isPinned = d.id == pinnedId
            )
        }
        return CommentsResponse(comments = comments)
    }

    override suspend fun addComment(postId: String, body: String): CommentSingleResponse =
        addCommentReply(postId, body)

    override suspend fun addCommentReply(
        postId: String,
        body: String,
        parentId: String,
        replyToName: String
    ): CommentSingleResponse {
        val myUid = requireUid()
        val userDoc = db().collection("users").document(myUid).get().await()
        val username = userDoc.getString("username") ?: sessionManager.currentUser.value?.username.orEmpty()
        val fullName = userDoc.getString("fullName") ?: sessionManager.currentUser.value?.fullName.orEmpty()
        val avatarUrl = userDoc.getString("avatarUrl") ?: sessionManager.currentUser.value?.avatarUrl.orEmpty()

        val now = System.currentTimeMillis()
        val createdAt = nowIso(now)
        val postRef = db().collection("posts").document(postId)
        val postSnap = postRef.get().await()
        val commentRef = postRef.collection("comments").document()

        val payload = hashMapOf(
            "authorId" to myUid,
            "authorUsername" to username,
            "authorFullName" to fullName,
            "authorAvatarUrl" to avatarUrl,
            "body" to body.trim(),
            "parentId" to parentId,
            "replyToName" to replyToName,
            "createdAt" to createdAt,
            "createdAtMillis" to now
        )
        commentRef.set(payload).await()

        val authorId = postSnap.getString("authorId").orEmpty()
        helper.notifyUser(authorId, "commented: ${body.trim().take(40)}", "post", postId)

        return CommentSingleResponse(
            CommentDto(
                id = commentRef.id,
                postId = postId,
                body = body.trim(),
                createdAt = createdAt,
                author = AuthorDto(myUid, username, fullName, avatarUrl),
                parentId = parentId,
                replyToName = replyToName
            )
        )
    }

    override suspend fun togglePinComment(postId: String, commentId: String) {
        requireUid()
        val postRef = db().collection("posts").document(postId)
        val currentPinned = postRef.get().await().getString("pinnedCommentId").orEmpty()
        val next = if (currentPinned == commentId) "" else commentId
        postRef.update("pinnedCommentId", next).await()
    }

    override suspend fun deleteComment(commentId: String, postId: String): DeleteResponse {
        requireUid()
        if (postId.isNotBlank()) {
            db().collection("posts").document(postId).collection("comments").document(commentId).delete().await()
        }
        return DeleteResponse(deleted = true)
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun getStories(): StoriesResponse {
        val myUid = requireUid()
        val blocked = helper.blockedIdsFor(myUid)
        val now = System.currentTimeMillis()
        val docs = db().collection("stories")
            .whereGreaterThan("expiresAtMillis", now)
            .get()
            .await()
            .documents
            .filter { d ->
                val authorId = d.getString("authorId").orEmpty()
                if (blocked.contains(authorId)) return@filter false
                val audience = d.getString("audience") ?: "followers"
                if (audience == "close_friends" && authorId != myUid) {
                    val allowedCf = stringList(d, "allowedCloseFriends")
                    allowedCf.contains(myUid)
                } else {
                    true
                }
            }
            .sortedBy { it.getLong("createdAtMillis") ?: 0L }

        val grouped = linkedMapOf<String, MutableList<DocumentSnapshot>>()
        for (doc in docs) {
            val uid = doc.getString("authorId").orEmpty()
            grouped.getOrPut(uid) { mutableListOf() }.add(doc)
        }

        val badgeMap = loadAuthorBadgeMap(grouped.keys)
        val groups = grouped.entries.sortedBy { if (it.key == myUid) 0 else 1 }.map { (uid, list) ->
            val first = list.first()
            val badge = badgeMap[uid]
            val stories = list.map { d ->
                val viewsDocs = runCatching { d.reference.collection("views").get().await().documents }.getOrDefault(emptyList())
                val viewedByLegacy = stringList(d, "viewedBy")
                val isViewed = viewsDocs.any { it.id == myUid } || viewedByLegacy.contains(myUid)
                val viewersCount = maxOf(viewsDocs.size, viewedByLegacy.size)
                val stickerMap = d.get("interactiveSticker") as? Map<*, *>
                val sticker = stickerMap?.let { m ->
                    val type = m["type"]?.toString().orEmpty()
                    if (type.isBlank()) null
                    else StoryStickerDto(
                        type = type,
                        question = m["question"]?.toString().orEmpty(),
                        options = (m["options"] as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList(),
                        correctIdx = (m["correctIdx"] as? Number)?.toInt() ?: 0,
                        emoji = m["emoji"]?.toString() ?: "🔥"
                    )
                }
                val imgUrl = d.getString("imageUrl").orEmpty()
                    .ifBlank { d.getString("imageData").orEmpty() }
                    .ifBlank { d.getString("thumbnailUrl").orEmpty() }
                    .ifBlank { d.getString("coverData").orEmpty() }
                val vidUrl = d.getString("videoUrl").orEmpty().ifBlank { d.getString("videoData").orEmpty() }
                val thumbUrl = d.getString("thumbnailUrl").orEmpty()
                    .ifBlank { d.getString("coverData").orEmpty() }
                    .ifBlank { imgUrl }
                val storyMediaType = d.getString("mediaType").orEmpty()
                    .ifBlank { if (vidUrl.isNotBlank()) "video" else "image" }
                StoryDto(
                    id = d.id,
                    imageUrl = imgUrl,
                    caption = d.getString("caption").orEmpty(),
                    createdAt = d.getString("createdAt").orEmpty(),
                    expiresAt = d.getString("expiresAt").orEmpty(),
                    isViewed = isViewed,
                    audience = d.getString("audience") ?: "followers",
                    musicTitle = d.getString("musicTitle").orEmpty(),
                    musicArtist = d.getString("musicArtist").orEmpty(),
                    mention = d.getString("mention").orEmpty(),
                    sticker = sticker,
                    viewersCount = viewersCount,
                    videoUrl = vidUrl,
                    thumbnailUrl = thumbUrl,
                    mediaType = storyMediaType
                )
            }
            StoryGroupDto(
                author = AuthorDto(
                    id = uid,
                    username = first.getString("authorUsername").orEmpty().ifBlank { first.getString("authorName").orEmpty() },
                    fullName = first.getString("authorFullName").orEmpty().ifBlank { first.getString("authorName").orEmpty() },
                    avatarUrl = first.getString("authorAvatarUrl").orEmpty().ifBlank { first.getString("authorPhoto").orEmpty() },
                    isVerified = badge?.first ?: (first.getBoolean("authorIsVerified") ?: false),
                    verifiedTier = badge?.second ?: first.getString("authorVerifiedTier").orEmpty()
                ),
                isOwn = uid == myUid,
                hasUnseen = stories.any { !it.isViewed },
                stories = stories
            )
        }
        return StoriesResponse(groups = groups)
    }

    override suspend fun createStory(imageUri: Uri, caption: String): StorySingleResponse =
        createRichStory(imageUri, caption)

    override suspend fun createRichStory(
        imageUri: Uri,
        caption: String,
        audience: String,
        musicTitle: String,
        musicArtist: String,
        mention: String,
        sticker: StoryStickerDto?,
        videoEditConfig: VideoEditConfig
    ): StorySingleResponse {
        val myUid = requireUid()
        val userDoc = db().collection("users").document(myUid).get().await()
        val username = userDoc.getString("username") ?: sessionManager.currentUser.value?.username.orEmpty()
        val fullName = userDoc.getString("fullName") ?: sessionManager.currentUser.value?.fullName.orEmpty()
        val avatarUrl = userDoc.getString("avatarUrl") ?: sessionManager.currentUser.value?.avatarUrl.orEmpty()
        val isVerified = userDoc.getBoolean("isVerified") ?: false
        val verifiedTier = userDoc.getString("verifiedTier").orEmpty()
        val closeFriends = stringList(userDoc, "closeFriendsUids")

        val isVideo = ImageCompressor.isVideoUri(context, imageUri)
        val imageUrl: String
        val videoUrl: String
        val thumbnailUrl: String
        if (isVideo) {
            val res = helper.uploadCompressedVideoWithThumb(
                uri = imageUri,
                preset = VideoCompressionPreset.STORY_720P,
                prefix = "story",
                editConfig = videoEditConfig
            )
            videoUrl = res.videoUrl
            thumbnailUrl = res.thumbnailUrl
            imageUrl = thumbnailUrl
        } else {
            imageUrl = uploadImage("stories", imageUri)
            thumbnailUrl = helper.uploadScaledThumbnail(imageUri, prefix = "story-thumb")
            videoUrl = ""
        }
        val mediaType = if (isVideo) "video" else "image"
        val now = System.currentTimeMillis()
        val expires = now + 86_400_000L
        val createdAt = nowIso(now)
        val expiresAt = nowIso(expires)

        val payload = hashMapOf<String, Any>(
            "authorId" to myUid,
            "authorName" to fullName,
            "authorUsername" to username,
            "authorFullName" to fullName,
            "authorPhoto" to avatarUrl,
            "authorAvatarUrl" to avatarUrl,
            "authorIsVerified" to isVerified,
            "authorVerifiedTier" to verifiedTier,
            "imageUrl" to imageUrl,
            "imageData" to (if (isVideo) "" else imageUrl),
            "videoUrl" to videoUrl,
            "videoData" to videoUrl,
            "thumbnailUrl" to thumbnailUrl,
            "coverData" to thumbnailUrl,
            "mediaType" to mediaType,
            "caption" to caption.trim(),
            "audience" to audience,
            "allowedCloseFriends" to if (audience == "close_friends") closeFriends else emptyList<String>(),
            "musicTitle" to musicTitle.trim(),
            "musicArtist" to musicArtist.trim(),
            "mention" to mention.trim(),
            "createdAt" to createdAt,
            "createdAtMillis" to now,
            "expiresAt" to expiresAt,
            "expiresAtMillis" to expires
        )
        if (sticker != null && sticker.type.isNotBlank()) {
            payload["interactiveSticker"] = hashMapOf(
                "type" to sticker.type,
                "question" to sticker.question,
                "options" to sticker.options,
                "correctIdx" to sticker.correctIdx,
                "emoji" to sticker.emoji
            )
        }

        val ref = db().collection("stories").document()
        ref.set(payload).await()

        return StorySingleResponse(
            StoryDto(
                id = ref.id,
                imageUrl = imageUrl,
                caption = caption.trim(),
                createdAt = createdAt,
                expiresAt = expiresAt,
                isViewed = false,
                audience = audience,
                musicTitle = musicTitle.trim(),
                musicArtist = musicArtist.trim(),
                mention = mention.trim(),
                sticker = sticker,
                viewersCount = 0,
                videoUrl = videoUrl,
                thumbnailUrl = thumbnailUrl,
                mediaType = mediaType
            )
        )
    }

    override suspend fun interactWithStory(
        storyId: String,
        reaction: String,
        voteIdx: Int?,
        questionReply: String,
        sliderValue: Int?
    ) {
        helper.interactWithStory(storyId, reaction, voteIdx, questionReply, sliderValue)
    }

    override suspend fun getStoryViewers(storyId: String): List<StoryViewerDto> =
        helper.getStoryViewers(storyId)

    override suspend fun markStoryViewed(storyId: String): StoryViewResponse {
        helper.interactWithStory(storyId, "", null, "", null)
        return StoryViewResponse(viewed = true)
    }

    override suspend fun deleteStory(storyId: String): DeleteResponse {
        requireUid()
        db().collection("stories").document(storyId).delete().await()
        return DeleteResponse(deleted = true)
    }

    override suspend fun searchUsers(query: String): UsersListResponse {
        val myUid = requireUid()
        val blocked = helper.blockedIdsFor(myUid)
        val q = query.trim().lowercase()
        val docs = db().collection("users").get().await().documents
            .filter { !blocked.contains(it.id) }
        val filtered = if (q.isBlank()) {
            docs
        } else {
            docs.filter { d ->
                d.getString("username").orEmpty().lowercase().contains(q) ||
                    d.getString("fullName").orEmpty().lowercase().contains(q)
            }
        }
        val myFollowing = myFollowingSet(myUid)
        val users = filtered.take(30).map { d ->
            val followers = stringList(d, "followers")
            UserSummaryDto(
                id = d.id,
                username = d.getString("username").orEmpty(),
                fullName = d.getString("fullName") ?: d.getString("displayName").orEmpty(),
                bio = d.getString("bio").orEmpty(),
                avatarUrl = d.getString("avatarUrl") ?: d.getString("photoURL").orEmpty(),
                isFollowing = myFollowing.contains(d.id) || followers.contains(myUid)
            )
        }
        return UsersListResponse(users = users)
    }

    override suspend fun getUserProfile(username: String): ProfileResponse {
        val myUid = requireUid()
        val clean = username.trim().lowercase()
        val snap = db().collection("users")
            .whereEqualTo("username", clean)
            .limit(1)
            .get()
            .await()

        val userDoc = snap.documents.firstOrNull() ?: run {
            val sessionUser = sessionManager.currentUser.value
            val fbUser = auth().currentUser
            if (sessionUser != null && sessionUser.username.lowercase() == clean) {
                ensureOwnUserDoc(
                    uid = myUid,
                    username = sessionUser.username,
                    fullName = sessionUser.fullName,
                    email = fbUser?.email ?: sessionUser.email,
                    preferredLang = sessionManager.language.value.code
                )
            } else {
                throw IllegalStateException("User not found")
            }
        }

        val postDocs = db().collection("posts")
            .whereEqualTo("authorId", userDoc.id)
            .get()
            .await()
            .documents
            .filter { it.getBoolean("isArchived") != true }
            .sortedWith(
                compareByDescending<DocumentSnapshot> { it.getBoolean("isPinned") == true }
                    .thenByDescending { it.getLong("createdAtMillis") ?: 0L }
            )

        val blocked = helper.blockedIdsFor(myUid)
        val isBlockedByMe = blocked.contains(userDoc.id)
        val isPrivate = userDoc.getBoolean("isPrivate") ?: false
        val subFollowers = runCatching {
            userDoc.reference.collection("followers").get().await().documents.map { it.id }
        }.getOrDefault(emptyList())
        val subFollowing = runCatching {
            userDoc.reference.collection("following").get().await().documents.map { it.id }
        }.getOrDefault(emptyList())
        val allFollowers = (subFollowers + stringList(userDoc, "followers")).distinct()
        val allFollowing = (subFollowing + stringList(userDoc, "following")).distinct()
        val isFollowing = allFollowers.contains(myUid)
        val reqId = "${userDoc.id}_$myUid"
        val reqPending = if (userDoc.id != myUid && !isFollowing) {
            runCatching {
                db().collection("followRequests").document(reqId).get().await().exists()
            }.getOrDefault(false)
        } else {
            false
        }

        val visiblePosts = if (userDoc.id == myUid || !isPrivate || isFollowing) {
            hydratePosts(postDocs, myUid)
        } else {
            emptyList()
        }

        return ProfileResponse(
            user = docToUser(
                doc = userDoc,
                myUid = myUid,
                postsCount = postDocs.size,
                followRequestPending = reqPending,
                isBlockedByMe = isBlockedByMe,
                followersCountOverride = allFollowers.size,
                followingCountOverride = allFollowing.size,
                isFollowingOverride = isFollowing
            ),
            posts = visiblePosts
        )
    }

    override suspend fun updateProfile(
        fullName: String,
        bio: String,
        preferredLang: String,
        avatarUri: Uri?
    ): MeResponse {
        val existing = db().collection("users").document(requireUid()).get().await()
        return updateProfileExtended(
            fullName = fullName,
            bio = bio,
            website = existing.getString("website").orEmpty(),
            pronouns = existing.getString("pronouns").orEmpty(),
            gender = existing.getString("gender").orEmpty(),
            isPrivate = existing.getBoolean("isPrivate") ?: false,
            preferredLang = preferredLang,
            avatarUri = avatarUri
        )
    }

    override suspend fun updateProfileExtended(
        fullName: String,
        bio: String,
        website: String,
        pronouns: String,
        gender: String,
        isPrivate: Boolean,
        preferredLang: String,
        avatarUri: Uri?,
        username: String
    ): MeResponse {
        val myUid = requireUid()
        val userRef = db().collection("users").document(myUid)
        val existing = userRef.get().await()
        val currentUsername = existing.getString("username").orEmpty()
        val requestedUsername = username.trim()
            .removePrefix("@")
            .lowercase()
            .replace(Regex("[^a-z0-9_.]"), "")

        val updates = hashMapOf<String, Any>(
            "fullName" to fullName.trim(),
            "displayName" to fullName.trim(),
            "bio" to bio.trim(),
            "website" to website.trim(),
            "pronouns" to pronouns.trim(),
            "gender" to gender.trim(),
            "isPrivate" to isPrivate,
            "preferredLang" to preferredLang
        )

        if (requestedUsername.isNotBlank() && requestedUsername != currentUsername.lowercase()) {
            require(requestedUsername.length in 3..24) {
                "Username must be 3 to 24 characters (letters, numbers, _ or .)"
            }
            val now = System.currentTimeMillis()
            val lastChange = existing.getLong("lastUsernameChangeAtMillis") ?: 0L
            val cooldownMs = 14L * 86_400_000L
            if (lastChange > 0L && now - lastChange < cooldownMs) {
                val daysLeft = ((cooldownMs - (now - lastChange) + 86_399_999L) / 86_400_000L).coerceAtLeast(1L)
                throw IllegalStateException("You can change your username again in $daysLeft day(s).")
            }
            val takenDocs = db().collection("users")
                .whereEqualTo("username", requestedUsername)
                .get()
                .await()
                .documents
            if (takenDocs.any { it.id != myUid }) {
                throw IllegalStateException("Username @$requestedUsername is already taken.")
            }
            updates["username"] = requestedUsername
            updates["lastUsernameChangeAtMillis"] = now
        }

        val newAvatarUrl = if (avatarUri != null) {
            uploadImage("avatars", avatarUri)
        } else {
            existing.getString("avatarUrl").orEmpty()
        }
        updates["avatarUrl"] = newAvatarUrl
        updates["photoURL"] = newAvatarUrl

        userRef.update(updates).await()

        val finalUsername = updates["username"]?.toString()
        if (!finalUsername.isNullOrBlank()) {
            runCatching {
                val batch = db().batch()
                db().collection("posts").whereEqualTo("authorId", myUid).get().await().documents.take(40).forEach {
                    batch.update(it.reference, "authorUsername", finalUsername)
                }
                db().collection("stories").whereEqualTo("authorId", myUid).get().await().documents.take(20).forEach {
                    batch.update(it.reference, "authorUsername", finalUsername)
                }
                batch.commit().await()
            }
        }

        val updatedDoc = userRef.get().await()
        return MeResponse(user = docToUser(updatedDoc, myUid))
    }

    override suspend fun toggleFollow(userId: String): FollowResponse {
        val myUid = requireUid()
        if (userId == myUid) throw IllegalArgumentException("Cannot follow yourself")

        val targetRef = db().collection("users").document(userId)
        val myRef = db().collection("users").document(myUid)
        val targetDoc = targetRef.get().await()
        val targetFollowerRef = targetRef.collection("followers").document(myUid)
        val myFollowingRef = myRef.collection("following").document(userId)
        val existingFollowers = runCatching { targetRef.collection("followers").get().await().documents.map { it.id } }
            .getOrDefault(emptyList())
        val currentlyFollowing = existingFollowers.contains(myUid) || stringList(targetDoc, "followers").contains(myUid)

        if (!currentlyFollowing && (targetDoc.getBoolean("isPrivate") == true)) {
            val reqId = "${userId}_$myUid"
            val reqRef = db().collection("followRequests").document(reqId)
            val reqSnap = reqRef.get().await()
            if (reqSnap.exists()) {
                reqRef.delete().await()
            } else {
                val me = sessionManager.currentUser.value
                val now = System.currentTimeMillis()
                reqRef.set(
                    hashMapOf(
                        "from" to myUid,
                        "fromName" to (me?.fullName.orEmpty()),
                        "fromUsername" to (me?.username.orEmpty()),
                        "fromPhoto" to (me?.avatarUrl.orEmpty()),
                        "to" to userId,
                        "createdAt" to nowIso(now),
                        "createdAtMillis" to now
                    )
                ).await()
                helper.notifyUser(userId, "requested to follow you", "follow", myUid)
            }
            return FollowResponse(following = false, followersCount = existingFollowers.size)
        }

        val nowFollowing = !currentlyFollowing
        val nowIsoStr = nowIso()
        val batch = db().batch()
        if (nowFollowing) {
            batch.set(targetFollowerRef, mapOf("uid" to myUid, "createdAt" to nowIsoStr))
            batch.set(myFollowingRef, mapOf("uid" to userId, "createdAt" to nowIsoStr))
            batch.update(myRef, "following", FieldValue.arrayUnion(userId))
        } else {
            batch.delete(targetFollowerRef)
            batch.delete(myFollowingRef)
            batch.update(myRef, "following", FieldValue.arrayRemove(userId))
        }
        batch.commit().await()
        if (nowFollowing) {
            helper.notifyUser(userId, "started following you", "follow", myUid)
        }

        val count = if (nowFollowing) (existingFollowers.size + 1) else (existingFollowers.size - 1).coerceAtLeast(0)
        return FollowResponse(following = nowFollowing, followersCount = count)
    }

    override suspend fun getFollowers(userId: String): UsersListResponse =
        loadConnectionUsers(userId, "followers")

    override suspend fun getFollowing(userId: String): UsersListResponse =
        loadConnectionUsers(userId, "following")

    private suspend fun loadConnectionUsers(userId: String, field: String): UsersListResponse {
        val myUid = requireUid()
        val userRef = db().collection("users").document(userId)
        val doc = userRef.get().await()
        val subIds = runCatching { userRef.collection(field).get().await().documents.map { it.id } }.getOrDefault(emptyList())
        val ids = (subIds + stringList(doc, field)).distinct()
        val myFollowing = myFollowingSet(myUid)
        val users = ids.mapNotNull { id ->
            val uDoc = db().collection("users").document(id).get().await()
            if (!uDoc.exists()) null
            else UserSummaryDto(
                id = uDoc.id,
                username = uDoc.getString("username").orEmpty(),
                fullName = uDoc.getString("fullName") ?: uDoc.getString("displayName").orEmpty(),
                bio = uDoc.getString("bio").orEmpty(),
                avatarUrl = uDoc.getString("avatarUrl") ?: uDoc.getString("photoURL").orEmpty(),
                isFollowing = myFollowing.contains(uDoc.id) || stringList(uDoc, "followers").contains(myUid)
            )
        }
        return UsersListResponse(users = users)
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun getConversations(): ConversationsResponse {
        val myUid = requireUid()
        runCatching {
            db().collection("users").document(myUid).update(
                mapOf("isOnline" to true, "lastActiveMs" to System.currentTimeMillis())
            ).await()
        }
        val folderDocs = runCatching {
            db().collection("users").document(myUid).collection("chatFolders").get().await().documents
                .associateBy { it.id }
        }.getOrDefault(emptyMap())

        val chatDocs = db().collection("chats")
            .whereArrayContains("participants", myUid)
            .get()
            .await()
            .documents
            .sortedByDescending { it.getLong("lastMessageMillis") ?: 0L }

        val onlineCutoff = System.currentTimeMillis() - 120_000L
        val convos = chatDocs.mapNotNull { doc ->
            val prefDoc = folderDocs[doc.id]
            if (prefDoc?.getBoolean("deleted") == true) return@mapNotNull null
            val participants = stringList(doc, "participants")
            val partnerId = participants.firstOrNull { it != myUid } ?: return@mapNotNull null
            val pDoc = db().collection("users").document(partnerId).get().await()
            if (!pDoc.exists()) return@mapNotNull null
            val unreadFor = stringList(doc, "unreadFor")
            val partnerOnline = (pDoc.getBoolean("isOnline") ?: false) &&
                ((pDoc.getLong("lastActiveMs") ?: 0L) >= onlineCutoff)
            ConversationDto(
                partner = AuthorDto(
                    id = pDoc.id,
                    username = pDoc.getString("username").orEmpty(),
                    fullName = pDoc.getString("fullName") ?: pDoc.getString("displayName").orEmpty(),
                    avatarUrl = pDoc.getString("avatarUrl") ?: pDoc.getString("photoURL").orEmpty(),
                    isVerified = pDoc.getBoolean("isVerified") ?: false,
                    verifiedTier = pDoc.getString("verifiedTier").orEmpty()
                ),
                lastMessage = doc.getString("lastMessage").orEmpty(),
                lastMessageAt = doc.getString("lastMessageAt").orEmpty(),
                unreadCount = if (unreadFor.contains(myUid)) 1 else 0,
                folder = prefDoc?.getString("folder") ?: "primary",
                isPartnerOnline = partnerOnline,
                nickname = prefDoc?.getString("nickname").orEmpty(),
                themeKey = prefDoc?.getString("theme") ?: "default"
            )
        }
        return ConversationsResponse(conversations = convos)
    }

    @Suppress("UNCHECKED_CAST")
    override suspend fun getMessagesThread(partnerId: String): MessagesThreadResponse {
        val myUid = requireUid()
        val pDoc = db().collection("users").document(partnerId).get().await()
        val partner = AuthorDto(
            id = pDoc.id,
            username = pDoc.getString("username").orEmpty(),
            fullName = pDoc.getString("fullName") ?: pDoc.getString("displayName").orEmpty(),
            avatarUrl = pDoc.getString("avatarUrl") ?: pDoc.getString("photoURL").orEmpty(),
            isVerified = pDoc.getBoolean("isVerified") ?: false,
            verifiedTier = pDoc.getString("verifiedTier").orEmpty()
        )

        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        val chatRef = db().collection("chats").document(chatId)
        val chatSnap = runCatching { chatRef.get().await() }.getOrNull()
        val vanishMode = chatSnap?.getBoolean("vanishMode") ?: false
        val prefDoc = runCatching {
            db().collection("users").document(myUid).collection("chatFolders").document(chatId).get().await()
        }.getOrNull()

        runCatching {
            chatRef.update("unreadFor", FieldValue.arrayRemove(myUid)).await()
        }

        val msgs = chatRef.collection("messages")
            .get()
            .await()
            .documents
            .filter { !stringList(it, "hiddenFor").contains(myUid) }
            .sortedBy { it.getLong("createdAtMillis") ?: 0L }
            .map { m ->
                val rawReact = m.get("reactions") as? Map<*, *>
                val reactions = rawReact?.entries?.associate { (k, v) ->
                    k.toString() to v.toString()
                } ?: emptyMap()
                DirectMessageDto(
                    id = m.id,
                    senderId = m.getString("senderId").orEmpty(),
                    receiverId = m.getString("receiverId").orEmpty(),
                    body = m.getString("body") ?: m.getString("text").orEmpty(),
                    createdAt = m.getString("createdAt").orEmpty(),
                    imageUrl = m.getString("imageUrl") ?: m.getString("imageData").orEmpty(),
                    audioData = m.getString("audioUrl") ?: m.getString("audioData").orEmpty(),
                    audioDurationSec = (m.getLong("audioDurationSec") ?: m.getLong("durationSec") ?: 0L).toInt(),
                    replyToId = m.getString("replyToId").orEmpty(),
                    replyToSender = m.getString("replyToSender").orEmpty(),
                    replyToText = m.getString("replyToText").orEmpty(),
                    reactions = reactions,
                    sharedPostId = m.getString("sharedPostId").orEmpty(),
                    sharedPostAuthor = m.getString("sharedPostAuthor").orEmpty(),
                    sharedPostCaption = m.getString("sharedPostCaption").orEmpty(),
                    sharedPostThumb = m.getString("sharedPostThumb").orEmpty(),
                    seen = m.getBoolean("seen") ?: false
                )
            }

        // Mark incoming unseen messages as seen
        runCatching {
            val unseen = chatRef.collection("messages")
                .whereEqualTo("receiverId", myUid)
                .get()
                .await()
                .documents
                .filter { it.getBoolean("seen") != true }
            if (unseen.isNotEmpty()) {
                val batch = db().batch()
                unseen.take(30).forEach { batch.update(it.reference, "seen", true) }
                batch.commit().await()
            }
        }

        return MessagesThreadResponse(
            partner = partner,
            messages = msgs,
            vanishMode = vanishMode,
            themeKey = prefDoc?.getString("theme") ?: "default",
            nickname = prefDoc?.getString("nickname").orEmpty()
        )
    }

    override suspend fun sendMessage(partnerId: String, body: String): MessageSingleResponse =
        sendRichMessage(partnerId = partnerId, body = body)

    override suspend fun sendRichMessage(
        partnerId: String,
        body: String,
        imageUri: Uri?,
        audioBase64: String,
        audioDurationSec: Int,
        replyTo: DirectMessageDto?,
        sharedPost: PostDto?
    ): MessageSingleResponse {
        val myUid = requireUid()
        val text = body.trim()
        val imageUrl = if (imageUri != null) {
            helper.uploadScaledImage(imageUri, maxDim = 1080, maxBytes = 180_000, prefix = "chat-img")
        } else ""
        val audioUrl = if (audioBase64.isNotBlank()) {
            helper.uploadAudioToCloudflare(audioBase64, prefix = "chat-voice")
        } else ""
        val now = System.currentTimeMillis()
        val createdAt = nowIso(now)
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        val chatRef = db().collection("chats").document(chatId)
        val msgRef = chatRef.collection("messages").document()

        val summaryText = when {
            text.isNotBlank() -> text
            imageUrl.isNotBlank() -> "Photo"
            audioUrl.isNotBlank() -> "Voice message (${audioDurationSec}s)"
            sharedPost != null -> "Shared @${sharedPost.author.username}'s post"
            else -> "Message"
        }

        chatRef.set(
            hashMapOf(
                "participants" to listOf(myUid, partnerId).sorted(),
                "lastMessage" to summaryText,
                "lastMessageAt" to createdAt,
                "lastMessageMillis" to now,
                "unreadFor" to listOf(partnerId)
            ),
            SetOptions.merge()
        ).await()

        val payload = hashMapOf<String, Any>(
            "senderId" to myUid,
            "receiverId" to partnerId,
            "body" to text,
            "imageUrl" to imageUrl,
            "imageData" to imageUrl,
            "audioData" to audioUrl,
            "audioUrl" to audioUrl,
            "audioDurationSec" to audioDurationSec,
            "replyToId" to (replyTo?.id.orEmpty()),
            "replyToSender" to (replyTo?.replyToSender?.ifBlank { replyTo.senderId }.orEmpty()),
            "replyToText" to (replyTo?.body.orEmpty()),
            "sharedPostId" to (sharedPost?.id.orEmpty()),
            "sharedPostAuthor" to (sharedPost?.author?.username.orEmpty()),
            "sharedPostCaption" to (sharedPost?.caption.orEmpty()),
            "sharedPostThumb" to (sharedPost?.imageUrl.orEmpty()),
            "seen" to false,
            "createdAt" to createdAt,
            "createdAtMillis" to now
        )
        msgRef.set(payload).await()

        return MessageSingleResponse(
            DirectMessageDto(
                id = msgRef.id,
                senderId = myUid,
                receiverId = partnerId,
                body = text,
                createdAt = createdAt,
                imageUrl = imageUrl,
                audioData = audioUrl,
                audioDurationSec = audioDurationSec,
                replyToId = replyTo?.id.orEmpty(),
                replyToSender = replyTo?.replyToSender.orEmpty(),
                replyToText = replyTo?.body.orEmpty(),
                sharedPostId = sharedPost?.id.orEmpty(),
                sharedPostAuthor = sharedPost?.author?.username.orEmpty(),
                sharedPostCaption = sharedPost?.caption.orEmpty(),
                sharedPostThumb = sharedPost?.imageUrl.orEmpty()
            )
        )
    }

    override suspend fun reactToMessage(partnerId: String, messageId: String, emoji: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        db().collection("chats").document(chatId).collection("messages").document(messageId)
            .update("reactions.$myUid", emoji)
            .await()
    }

    override suspend fun deleteMessageForMe(partnerId: String, messageId: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        db().collection("chats").document(chatId).collection("messages").document(messageId)
            .update("hiddenFor", FieldValue.arrayUnion(myUid))
            .await()
    }

    override suspend fun unsendMessage(partnerId: String, messageId: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        db().collection("chats").document(chatId).collection("messages").document(messageId)
            .delete()
            .await()
    }

    override suspend fun toggleChatVanishMode(partnerId: String): Boolean {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        val ref = db().collection("chats").document(chatId)
        val next = !(ref.get().await().getBoolean("vanishMode") ?: false)
        ref.set(mapOf("vanishMode" to next, "participants" to listOf(myUid, partnerId).sorted()), SetOptions.merge()).await()
        return next
    }

    override suspend fun cleanupVanishSeenMessages(partnerId: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        val ref = db().collection("chats").document(chatId)
        val isVanish = runCatching { ref.get().await().getBoolean("vanishMode") == true }.getOrDefault(false)
        if (!isVanish) return
        runCatching {
            val docs = ref.collection("messages")
                .whereEqualTo("seen", true)
                .get()
                .await()
                .documents
            val batch = db().batch()
            docs.take(40).forEach { m ->
                if (m.getString("senderId") == myUid) {
                    batch.delete(m.reference)
                } else {
                    batch.update(m.reference, "hiddenFor", FieldValue.arrayUnion(myUid))
                }
            }
            if (docs.isNotEmpty()) batch.commit().await()
        }
    }

    override suspend fun setChatFolder(partnerId: String, folder: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        db().collection("users").document(myUid).collection("chatFolders").document(chatId)
            .set(mapOf("folder" to folder, "updatedAt" to nowIso()), SetOptions.merge())
            .await()
    }

    override suspend fun setChatPrefs(partnerId: String, themeKey: String, nickname: String) {
        val myUid = requireUid()
        val chatId = listOf(myUid, partnerId).sorted().joinToString("_")
        db().collection("users").document(myUid).collection("chatFolders").document(chatId)
            .set(mapOf("theme" to themeKey, "nickname" to nickname.trim(), "updatedAt" to nowIso()), SetOptions.merge())
            .await()
    }

    override suspend fun getNotifications(): List<NotificationDto> = helper.getNotifications()
    override suspend fun markAllNotificationsRead() = helper.markAllNotificationsRead()
    override suspend fun getFollowRequests(): List<FollowRequestDto> = helper.getFollowRequests()
    override suspend fun acceptFollowRequest(req: FollowRequestDto) = helper.acceptFollowRequest(req)
    override suspend fun declineFollowRequest(reqId: String) = helper.declineFollowRequest(reqId)
    override suspend fun toggleCloseFriend(userId: String): Boolean = helper.toggleCloseFriend(userId)
    override suspend fun toggleFavoriteUser(userId: String): Boolean = helper.toggleFavoriteUser(userId)
    override suspend fun toggleBlockUser(userId: String, displayName: String): Boolean = helper.toggleBlockUser(userId, displayName)
    override suspend fun getBlockedUsers(): List<UserSummaryDto> = helper.getBlockedUsers()
    override suspend fun getHighlights(userId: String): List<HighlightDto> = helper.getHighlights(userId)
    override suspend fun createHighlight(title: String, item: HighlightItemDto): HighlightDto? = helper.createHighlight(title, item)
    override suspend fun getMyStoryArchive(): List<StoryDto> {
        val myUid = requireUid()
        val docs = db().collection("stories")
            .whereEqualTo("authorId", myUid)
            .get()
            .await()
            .documents
            .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        return docs.map { d ->
            val imgUrl = d.getString("imageUrl").orEmpty()
                .ifBlank { d.getString("imageData").orEmpty() }
                .ifBlank { d.getString("thumbnailUrl").orEmpty() }
                .ifBlank { d.getString("coverData").orEmpty() }
            val vidUrl = d.getString("videoUrl").orEmpty().ifBlank { d.getString("videoData").orEmpty() }
            val thumbUrl = d.getString("thumbnailUrl").orEmpty()
                .ifBlank { d.getString("coverData").orEmpty() }
                .ifBlank { imgUrl }
            val storyMediaType = d.getString("mediaType").orEmpty()
                .ifBlank { if (vidUrl.isNotBlank()) "video" else "image" }
            StoryDto(
                id = d.id,
                imageUrl = imgUrl,
                caption = d.getString("caption").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty(),
                expiresAt = d.getString("expiresAt").orEmpty(),
                isViewed = true,
                audience = d.getString("audience") ?: "followers",
                musicTitle = d.getString("musicTitle").orEmpty(),
                musicArtist = d.getString("musicArtist").orEmpty(),
                mention = d.getString("mention").orEmpty(),
                videoUrl = vidUrl,
                thumbnailUrl = thumbUrl,
                mediaType = storyMediaType
            )
        }
    }
    override suspend fun createHighlightFromUri(title: String, imageUri: Uri, caption: String): HighlightDto? {
        val uploadedUrl = uploadImage("stories", imageUri)
        return helper.createHighlight(
            title = title,
            item = HighlightItemDto(
                id = System.currentTimeMillis().toString(),
                imageUrl = uploadedUrl,
                caption = caption
            )
        )
    }
    override suspend fun deleteHighlight(highlightId: String) = helper.deleteHighlight(highlightId)
    override suspend fun requestVerification(tier: String, note: String) = helper.requestVerification(tier, note)
    override suspend fun deactivateAccount(reason: String) = helper.deactivateAccount(reason)
    override suspend fun getInsights(): InsightsSummaryDto = helper.getInsights()
    override suspend fun getNotes(): List<NoteDto> = helper.getNotes()
    override suspend fun setMyNote(text: String) = helper.setMyNote(text)
    override suspend fun deleteMyNote() = helper.deleteMyNote()
    override suspend fun getGroupChats(): List<GroupChatDto> = helper.getGroupChats()
    override suspend fun createGroupChat(name: String, memberIds: List<String>): GroupChatDto? = helper.createGroupChat(name, memberIds)
    override suspend fun getGroupMessages(groupId: String): List<DirectMessageDto> = helper.getGroupMessages(groupId)
    override suspend fun sendGroupMessage(groupId: String, body: String): DirectMessageDto? = helper.sendGroupMessage(groupId, body)
    override suspend fun getBroadcastChannels(): List<BroadcastChannelDto> = helper.getBroadcastChannels()
    override suspend fun createBroadcastChannel(name: String): BroadcastChannelDto? = helper.createBroadcastChannel(name)
    override suspend fun sendChannelMessage(channelId: String, text: String) = helper.sendChannelMessage(channelId, text)
    override suspend fun getAudioTracks(): List<AudioTrackDto> = helper.getAudioTracks()
    override suspend fun getActiveLiveStreams(): List<LiveStreamDto> = helper.getActiveLiveStreams()
    override suspend fun startLiveStream(title: String, audience: String): LiveStreamDto? = helper.startLiveStream(title, audience)
    override suspend fun endLiveStream(streamId: String) = helper.endLiveStream(streamId)
    override suspend fun getLiveComments(streamId: String): List<LiveCommentDto> = helper.getLiveComments(streamId)
    override suspend fun sendLiveComment(streamId: String, text: String) = helper.sendLiveComment(streamId, text)
    override suspend fun sendLiveHeart(streamId: String) = helper.sendLiveHeart(streamId)
    override suspend fun startCall(
        calleeId: String,
        calleeName: String,
        calleeAvatar: String,
        callType: String
    ): CallSessionDto? = helper.startCall(calleeId, calleeName, calleeAvatar, callType)
    override suspend fun updateCallStatus(callId: String, status: String) = helper.updateCallStatus(callId, status)
    override fun observeActiveCall(): Flow<CallSessionDto?> = helper.observeActiveCall()
}
