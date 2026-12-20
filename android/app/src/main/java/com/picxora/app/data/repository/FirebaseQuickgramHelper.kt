package com.picxora.app.data.repository

import android.content.Context
import android.net.Uri
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.picxora.app.data.local.ImageCompressor
import com.picxora.app.data.local.SessionManager
import com.picxora.app.data.local.VideoCompressionPreset
import com.picxora.app.data.model.*
import com.picxora.app.data.remote.CloudflareR2Uploader
import com.picxora.app.data.remote.UploadedVideoResult
import com.picxora.app.media.editor.VideoEditConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

internal class FirebaseQuickgramHelper(
    private val context: Context,
    private val sessionManager: SessionManager,
    private val dbProvider: () -> FirebaseFirestore,
    private val uidProvider: () -> String
) {
    private fun db() = dbProvider()
    private fun requireUid() = uidProvider()

    private fun nowIso(millis: Long = System.currentTimeMillis()): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return fmt.format(Date(millis))
    }

    @Suppress("UNCHECKED_CAST")
    private fun strList(doc: DocumentSnapshot, field: String): List<String> =
        (doc.get(field) as? List<*>)?.mapNotNull { it?.toString() } ?: emptyList()

    private fun userBucketFolder(): String {
        val uname = sessionManager.currentUser.value?.username
            ?.trim()
            ?.lowercase()
            ?.replace(Regex("[^a-z0-9._-]"), "")
            .orEmpty()
        return uname.ifBlank { uidProvider().ifBlank { "user" } }
    }

    suspend fun uploadScaledImage(
        uri: Uri,
        maxDim: Int = ImageCompressor.PHOTO_MAX_DIMENSION,
        maxBytes: Int = 220_000,
        quality: Int = ImageCompressor.PHOTO_QUALITY,
        prefix: String = "media"
    ): String = withContext(Dispatchers.IO) {
        val folder = userBucketFolder()
        runCatching {
            CloudflareR2Uploader.uploadImageUri(
                context = context,
                workerUrl = sessionManager.cloudflareWorkerUrl.value,
                uri = uri,
                fileName = "$folder/$prefix-${System.currentTimeMillis()}.webp",
                maxDimension = maxDim,
                quality = quality
            )
        }.getOrElse {
            ImageCompressor.compressToDataUri(
                context = context,
                uri = uri,
                maxDimension = maxDim.coerceAtMost(ImageCompressor.PHOTO_MAX_DIMENSION),
                maxBytes = maxBytes,
                quality = quality
            )
        }
    }

    suspend fun uploadScaledThumbnail(
        uri: Uri,
        prefix: String = "thumb"
    ): String = withContext(Dispatchers.IO) {
        val folder = userBucketFolder()
        runCatching {
            CloudflareR2Uploader.uploadThumbnailUri(
                context = context,
                workerUrl = sessionManager.cloudflareWorkerUrl.value,
                uri = uri,
                fileName = "$folder/$prefix-${System.currentTimeMillis()}.webp"
            )
        }.getOrElse {
            val bytes = ImageCompressor.compressThumbnailToWebpBytes(context, uri)
            val encoded = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            "data:image/webp;base64,$encoded"
        }
    }

    suspend fun uploadCompressedVideoWithThumb(
        uri: Uri,
        preset: VideoCompressionPreset,
        prefix: String,
        editConfig: VideoEditConfig = VideoEditConfig()
    ): UploadedVideoResult = withContext(Dispatchers.IO) {
        val folder = userBucketFolder()
        CloudflareR2Uploader.uploadCompressedVideoUri(
            context = context,
            workerUrl = sessionManager.cloudflareWorkerUrl.value,
            uri = uri,
            preset = preset,
            prefix = "$folder/$prefix",
            editConfig = editConfig
        )
    }

    suspend fun uploadAudioToCloudflare(audioDataUri: String, prefix: String = "voice"): String =
        withContext(Dispatchers.IO) {
            if (audioDataUri.startsWith("http://") || audioDataUri.startsWith("https://")) {
                return@withContext audioDataUri
            }
            val folder = userBucketFolder()
            val isOggOpus = audioDataUri.startsWith("data:audio/ogg", ignoreCase = true)
            val ext = if (isOggOpus) "ogg" else "m4a"
            val mime = if (isOggOpus) "audio/ogg" else "audio/mp4"
            val bytes = CloudflareR2Uploader.decodeDataUriBytes(audioDataUri)
            runCatching {
                CloudflareR2Uploader.uploadAudioBase64OrBytes(
                    workerUrl = sessionManager.cloudflareWorkerUrl.value,
                    audioDataUriOrBytes = bytes,
                    fileName = "$folder/$prefix-${System.currentTimeMillis()}.$ext",
                    mimeType = mime
                )
            }.getOrElse {
                audioDataUri
            }
        }

    suspend fun blockedIdsFor(myUid: String): Set<String> {
        val myDoc = runCatching { db().collection("users").document(myUid).get().await() }.getOrNull()
        val fromArray = myDoc?.let { strList(it, "blockedUids") } ?: emptyList()
        val fromSub = runCatching {
            db().collection("users").document(myUid).collection("blocked").get().await().documents.map { it.id }
        }.getOrDefault(emptyList())
        return (fromArray + fromSub).toSet()
    }

    suspend fun notifyUser(
        toUid: String,
        text: String,
        kind: String = "activity",
        targetId: String = ""
    ) {
        val myUid = requireUid()
        if (toUid.isBlank() || toUid == myUid) return
        val me = sessionManager.currentUser.value
        val myDoc = runCatching { db().collection("users").document(myUid).get().await() }.getOrNull()
        val fromName = myDoc?.getString("fullName") ?: me?.fullName.orEmpty()
        val fromUsername = myDoc?.getString("username") ?: me?.username.orEmpty()
        val fromPhoto = myDoc?.getString("avatarUrl") ?: me?.avatarUrl.orEmpty()
        val now = System.currentTimeMillis()
        runCatching {
            db().collection("notifications").document().set(
                hashMapOf(
                    "toUid" to toUid,
                    "fromUid" to myUid,
                    "fromName" to fromName,
                    "fromUsername" to fromUsername,
                    "fromPhoto" to fromPhoto,
                    "text" to text,
                    "kind" to kind,
                    "targetId" to targetId,
                    "read" to false,
                    "createdAt" to nowIso(now),
                    "createdAtMillis" to now
                )
            ).await()
        }
    }

    suspend fun getNotifications(): List<NotificationDto> {
        val myUid = requireUid()
        val docs = runCatching {
            db().collection("notifications")
                .whereEqualTo("toUid", myUid)
                .get()
                .await()
                .documents
                .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
                .take(60)
        }.getOrDefault(emptyList())

        return docs.map { d ->
            NotificationDto(
                id = d.id,
                fromUid = d.getString("fromUid").orEmpty(),
                fromName = d.getString("fromName").orEmpty(),
                fromUsername = d.getString("fromUsername").orEmpty(),
                fromPhoto = d.getString("fromPhoto").orEmpty(),
                text = d.getString("text").orEmpty(),
                kind = d.getString("kind") ?: "activity",
                targetId = d.getString("targetId").orEmpty(),
                read = d.getBoolean("read") ?: false,
                createdAt = d.getString("createdAt").orEmpty(),
                createdAtMillis = d.getLong("createdAtMillis") ?: 0L
            )
        }
    }

    suspend fun markAllNotificationsRead() {
        val myUid = requireUid()
        runCatching {
            val docs = db().collection("notifications")
                .whereEqualTo("toUid", myUid)
                .whereEqualTo("read", false)
                .get()
                .await()
                .documents
            val batch = db().batch()
            docs.take(50).forEach { batch.update(it.reference, "read", true) }
            if (docs.isNotEmpty()) batch.commit().await()
        }
    }

    suspend fun getFollowRequests(): List<FollowRequestDto> {
        val myUid = requireUid()
        val docs = runCatching {
            db().collection("followRequests")
                .whereEqualTo("to", myUid)
                .get()
                .await()
                .documents
                .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            FollowRequestDto(
                id = d.id,
                fromUid = d.getString("from").orEmpty(),
                fromName = d.getString("fromName").orEmpty(),
                fromUsername = d.getString("fromUsername").orEmpty(),
                fromPhoto = d.getString("fromPhoto").orEmpty(),
                toUid = d.getString("to").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty()
            )
        }
    }

    suspend fun acceptFollowRequest(req: FollowRequestDto) {
        val myUid = requireUid()
        val now = nowIso()
        val batch = db().batch()
        batch.set(
            db().collection("users").document(myUid).collection("followers").document(req.fromUid),
            mapOf("uid" to req.fromUid, "createdAt" to now)
        )
        batch.set(
            db().collection("users").document(req.fromUid).collection("following").document(myUid),
            mapOf("uid" to myUid, "createdAt" to now)
        )
        batch.delete(db().collection("followRequests").document(req.id))
        batch.commit().await()
        notifyUser(req.fromUid, "accepted your follow request", "follow", myUid)
    }

    suspend fun declineFollowRequest(reqId: String) {
        requireUid()
        db().collection("followRequests").document(reqId).delete().await()
    }

    suspend fun toggleCloseFriend(userId: String): Boolean {
        val myUid = requireUid()
        val myRef = db().collection("users").document(myUid)
        val doc = myRef.get().await()
        val current = strList(doc, "closeFriendsUids")
        val added = !current.contains(userId)
        myRef.update(
            "closeFriendsUids",
            if (added) FieldValue.arrayUnion(userId) else FieldValue.arrayRemove(userId)
        ).await()
        return added
    }

    suspend fun toggleFavoriteUser(userId: String): Boolean {
        val myUid = requireUid()
        val myRef = db().collection("users").document(myUid)
        val doc = myRef.get().await()
        val current = strList(doc, "favoriteUids")
        val added = !current.contains(userId)
        myRef.update(
            "favoriteUids",
            if (added) FieldValue.arrayUnion(userId) else FieldValue.arrayRemove(userId)
        ).await()
        return added
    }

    suspend fun toggleBlockUser(userId: String, displayName: String): Boolean {
        val myUid = requireUid()
        val myRef = db().collection("users").document(myUid)
        val blockRef = myRef.collection("blocked").document(userId)
        val existing = blockRef.get().await()
        return if (existing.exists()) {
            blockRef.delete().await()
            myRef.update("blockedUids", FieldValue.arrayRemove(userId)).await()
            false
        } else {
            val now = System.currentTimeMillis()
            blockRef.set(
                mapOf(
                    "uid" to userId,
                    "displayName" to displayName,
                    "createdAt" to nowIso(now)
                )
            ).await()
            val batch = db().batch()
            batch.update(myRef, "blockedUids", FieldValue.arrayUnion(userId))
            batch.delete(myRef.collection("following").document(userId))
            batch.delete(myRef.collection("followers").document(userId))
            batch.delete(db().collection("users").document(userId).collection("followers").document(myUid))
            batch.delete(db().collection("users").document(userId).collection("following").document(myUid))
            batch.commit().await()
            true
        }
    }

    suspend fun getBlockedUsers(): List<UserSummaryDto> {
        val myUid = requireUid()
        val docs = db().collection("users").document(myUid).collection("blocked").get().await().documents
        return docs.mapNotNull { b ->
            val uDoc = runCatching { db().collection("users").document(b.id).get().await() }.getOrNull()
            UserSummaryDto(
                id = b.id,
                username = uDoc?.getString("username") ?: b.id.take(8),
                fullName = uDoc?.getString("fullName") ?: b.getString("displayName").orEmpty(),
                avatarUrl = uDoc?.getString("avatarUrl").orEmpty()
            )
        }
    }

    suspend fun interactWithStory(
        storyId: String,
        reaction: String,
        voteIdx: Int?,
        questionReply: String,
        sliderValue: Int?
    ) {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val viewRef = db().collection("stories").document(storyId).collection("views").document(myUid)
        val data = hashMapOf<String, Any>(
            "uid" to myUid,
            "username" to (me?.username.orEmpty()),
            "displayName" to (me?.fullName.orEmpty()),
            "avatarUrl" to (me?.avatarUrl.orEmpty()),
            "viewedAt" to nowIso(now),
            "viewedAtMillis" to now
        )
        if (reaction.isNotBlank()) data["reaction"] = reaction
        if (voteIdx != null) data["voteIdx"] = voteIdx
        if (questionReply.isNotBlank()) data["questionReply"] = questionReply
        if (sliderValue != null) data["sliderValue"] = sliderValue

        viewRef.set(data, com.google.firebase.firestore.SetOptions.merge()).await()
    }

    suspend fun getStoryViewers(storyId: String): List<StoryViewerDto> {
        requireUid()
        val docs = db().collection("stories").document(storyId).collection("views")
            .get()
            .await()
            .documents
            .sortedByDescending { it.getLong("viewedAtMillis") ?: 0L }

        return docs.map { d ->
            StoryViewerDto(
                uid = d.id,
                username = d.getString("username").orEmpty(),
                displayName = d.getString("displayName").orEmpty(),
                avatarUrl = d.getString("avatarUrl").orEmpty(),
                reaction = d.getString("reaction").orEmpty(),
                voteIdx = d.getLong("voteIdx")?.toInt(),
                questionReply = d.getString("questionReply").orEmpty(),
                sliderValue = d.getLong("sliderValue")?.toInt(),
                viewedAt = d.getString("viewedAt").orEmpty()
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun getHighlights(userId: String): List<HighlightDto> {
        val docs = runCatching {
            db().collection("users").document(userId).collection("highlights").get().await().documents
                .sortedByDescending { (it.getBoolean("pinned") ?: false) }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            val rawItems = d.get("items") as? List<Map<String, Any?>> ?: emptyList()
            val items = rawItems.map { m ->
                HighlightItemDto(
                    id = m["id"]?.toString().orEmpty(),
                    imageUrl = m["imageUrl"]?.toString().orEmpty(),
                    caption = m["caption"]?.toString().orEmpty(),
                    savedAt = m["savedAt"]?.toString().orEmpty(),
                    videoUrl = m["videoUrl"]?.toString().orEmpty(),
                    thumbnailUrl = m["thumbnailUrl"]?.toString().orEmpty(),
                    mediaType = m["mediaType"]?.toString().orEmpty().ifBlank {
                        if (m["videoUrl"]?.toString().orEmpty().isNotBlank()) "video" else "image"
                    },
                    musicTitle = m["musicTitle"]?.toString().orEmpty()
                )
            }
            HighlightDto(
                id = d.id,
                title = d.getString("title").orEmpty(),
                pinned = d.getBoolean("pinned") ?: false,
                items = items
            )
        }
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun createHighlight(title: String, item: HighlightItemDto): HighlightDto {
        val myUid = requireUid()
        val now = System.currentTimeMillis()
        val cleanTitle = title.trim().ifBlank { "Highlight" }
        val itemMap = hashMapOf(
            "id" to item.id.ifBlank { now.toString() },
            "imageUrl" to item.imageUrl,
            "thumbnailUrl" to item.thumbnailUrl.ifBlank { item.imageUrl },
            "videoUrl" to item.videoUrl,
            "mediaType" to item.mediaType.ifBlank { if (item.videoUrl.isNotBlank()) "video" else "image" },
            "musicTitle" to item.musicTitle,
            "caption" to item.caption,
            "savedAt" to nowIso(now)
        )
        val col = db().collection("users").document(myUid).collection("highlights")
        val existingDoc = runCatching { col.get().await().documents }
            .getOrDefault(emptyList())
            .firstOrNull { it.getString("title").orEmpty().equals(cleanTitle, ignoreCase = true) }

        if (existingDoc != null) {
            val prevMaps = (existingDoc.get("items") as? List<Map<String, Any?>>).orEmpty()
            val mergedMaps = prevMaps.filterNot { it["id"]?.toString() == itemMap["id"] } + itemMap
            existingDoc.reference.update("items", mergedMaps).await()
            val mergedItems = mergedMaps.map { m ->
                HighlightItemDto(
                    id = m["id"]?.toString().orEmpty(),
                    imageUrl = m["imageUrl"]?.toString().orEmpty(),
                    caption = m["caption"]?.toString().orEmpty(),
                    savedAt = m["savedAt"]?.toString().orEmpty(),
                    videoUrl = m["videoUrl"]?.toString().orEmpty(),
                    thumbnailUrl = m["thumbnailUrl"]?.toString().orEmpty(),
                    mediaType = m["mediaType"]?.toString().orEmpty().ifBlank { "image" },
                    musicTitle = m["musicTitle"]?.toString().orEmpty()
                )
            }
            return HighlightDto(id = existingDoc.id, title = cleanTitle, items = mergedItems)
        }

        val ref = col.document()
        ref.set(
            hashMapOf(
                "title" to cleanTitle,
                "pinned" to false,
                "items" to listOf(itemMap),
                "createdAt" to nowIso(now),
                "createdAtMillis" to now
            )
        ).await()
        return HighlightDto(id = ref.id, title = cleanTitle, items = listOf(item))
    }

    suspend fun deleteHighlight(highlightId: String) {
        val myUid = requireUid()
        db().collection("users").document(myUid).collection("highlights").document(highlightId).delete().await()
    }

    suspend fun getNotes(): List<NoteDto> {
        requireUid()
        val now = System.currentTimeMillis()
        val docs = runCatching {
            db().collection("notes")
                .whereGreaterThan("expiresAtMillis", now)
                .get()
                .await()
                .documents
                .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            NoteDto(
                uid = d.id,
                username = d.getString("username").orEmpty(),
                fullName = d.getString("fullName").orEmpty(),
                avatarUrl = d.getString("avatarUrl").orEmpty(),
                text = d.getString("text").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty()
            )
        }
    }

    suspend fun setMyNote(text: String) {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        db().collection("notes").document(myUid).set(
            hashMapOf(
                "uid" to myUid,
                "username" to (me?.username.orEmpty()),
                "fullName" to (me?.fullName.orEmpty()),
                "avatarUrl" to (me?.avatarUrl.orEmpty()),
                "text" to text.trim().take(60),
                "createdAt" to nowIso(now),
                "createdAtMillis" to now,
                "expiresAtMillis" to (now + 86_400_000L)
            )
        ).await()
    }

    suspend fun deleteMyNote() {
        val myUid = requireUid()
        db().collection("notes").document(myUid).delete().await()
    }

    suspend fun getGroupChats(): List<GroupChatDto> {
        val myUid = requireUid()
        val docs = runCatching {
            db().collection("groupChats")
                .whereArrayContains("members", myUid)
                .get()
                .await()
                .documents
                .sortedByDescending { it.getLong("lastMessageMillis") ?: it.getLong("createdAtMillis") ?: 0L }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            GroupChatDto(
                id = d.id,
                name = d.getString("name").orEmpty(),
                members = strList(d, "members"),
                lastMessage = d.getString("lastMessage").orEmpty(),
                lastMessageAt = d.getString("lastMessageAt").orEmpty()
            )
        }
    }

    suspend fun createGroupChat(name: String, memberIds: List<String>): GroupChatDto {
        val myUid = requireUid()
        val members = (memberIds + myUid).distinct()
        val now = System.currentTimeMillis()
        val created = nowIso(now)
        val ref = db().collection("groupChats").document()
        ref.set(
            hashMapOf(
                "name" to name.trim().ifBlank { "Group Chat" },
                "members" to members,
                "createdBy" to myUid,
                "lastMessage" to "Group created",
                "lastMessageAt" to created,
                "lastMessageMillis" to now,
                "createdAt" to created,
                "createdAtMillis" to now
            )
        ).await()
        return GroupChatDto(ref.id, name.trim(), members, "Group created", created)
    }

    suspend fun getGroupMessages(groupId: String): List<DirectMessageDto> {
        requireUid()
        val docs = db().collection("chats").document(groupId).collection("messages")
            .get()
            .await()
            .documents
            .sortedBy { it.getLong("createdAtMillis") ?: 0L }
        return docs.map { m ->
            DirectMessageDto(
                id = m.id,
                senderId = m.getString("senderId").orEmpty(),
                receiverId = groupId,
                body = m.getString("body").orEmpty(),
                createdAt = m.getString("createdAt").orEmpty(),
                replyToSender = m.getString("senderName").orEmpty()
            )
        }
    }

    suspend fun sendGroupMessage(groupId: String, body: String): DirectMessageDto {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val created = nowIso(now)
        val text = body.trim()
        val ref = db().collection("chats").document(groupId).collection("messages").document()
        ref.set(
            hashMapOf(
                "senderId" to myUid,
                "senderName" to (me?.username.orEmpty()),
                "body" to text,
                "createdAt" to created,
                "createdAtMillis" to now
            )
        ).await()
        runCatching {
            db().collection("groupChats").document(groupId).update(
                mapOf(
                    "lastMessage" to "${me?.username.orEmpty()}: $text",
                    "lastMessageAt" to created,
                    "lastMessageMillis" to now
                )
            ).await()
        }
        return DirectMessageDto(
            id = ref.id,
            senderId = myUid,
            receiverId = groupId,
            body = text,
            createdAt = created,
            replyToSender = me?.username.orEmpty()
        )
    }

    @Suppress("UNCHECKED_CAST")
    suspend fun getBroadcastChannels(): List<BroadcastChannelDto> {
        requireUid()
        val docs = runCatching {
            db().collection("broadcastChannels").get().await().documents
                .sortedByDescending { it.getLong("createdAtMillis") ?: 0L }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            val rawMsgs = d.get("msgs") as? List<Map<String, Any?>> ?: emptyList()
            val msgs = rawMsgs.mapIndexed { idx, m ->
                ChannelMessageDto(
                    id = m["id"]?.toString() ?: idx.toString(),
                    text = m["text"]?.toString().orEmpty(),
                    authorId = m["authorId"]?.toString().orEmpty(),
                    createdAt = m["createdAt"]?.toString().orEmpty()
                )
            }
            BroadcastChannelDto(
                id = d.id,
                name = d.getString("name").orEmpty(),
                ownerId = d.getString("ownerId").orEmpty(),
                ownerName = d.getString("ownerName").orEmpty(),
                messages = msgs
            )
        }
    }

    suspend fun createBroadcastChannel(name: String): BroadcastChannelDto {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val created = nowIso(now)
        val welcome = hashMapOf(
            "id" to now.toString(),
            "text" to "Welcome to ${name.trim()}!",
            "authorId" to myUid,
            "createdAt" to created
        )
        val ref = db().collection("broadcastChannels").document()
        ref.set(
            hashMapOf(
                "name" to name.trim().ifBlank { "Channel" },
                "ownerId" to myUid,
                "ownerName" to (me?.username.orEmpty()),
                "msgs" to listOf(welcome),
                "createdAt" to created,
                "createdAtMillis" to now
            )
        ).await()
        return BroadcastChannelDto(
            id = ref.id,
            name = name.trim(),
            ownerId = myUid,
            ownerName = me?.username.orEmpty(),
            messages = listOf(ChannelMessageDto(now.toString(), "Welcome to ${name.trim()}!", myUid, created))
        )
    }

    suspend fun sendChannelMessage(channelId: String, text: String) {
        val myUid = requireUid()
        val now = System.currentTimeMillis()
        val msgMap = hashMapOf(
            "id" to now.toString(),
            "text" to text.trim(),
            "authorId" to myUid,
            "createdAt" to nowIso(now)
        )
        db().collection("broadcastChannels").document(channelId)
            .update("msgs", FieldValue.arrayUnion(msgMap))
            .await()
    }

    suspend fun getAudioTracks(): List<AudioTrackDto> {
        val docs = runCatching {
            db().collection("audioTracks").limit(50).get().await().documents
        }.getOrDefault(emptyList())
        return docs.map { d ->
            AudioTrackDto(
                id = d.id,
                title = d.getString("title").orEmpty(),
                artist = d.getString("artist").orEmpty(),
                creatorName = d.getString("creatorName").orEmpty(),
                usesCount = (d.getLong("usesCount") ?: 0L).toInt(),
                audioUrl = d.getString("audioUrl").orEmpty()
            )
        }
    }

    suspend fun getActiveLiveStreams(): List<LiveStreamDto> {
        val cutoff = System.currentTimeMillis() - 90_000L
        val docs = runCatching {
            db().collection("liveStreams")
                .whereEqualTo("status", "live")
                .get()
                .await()
                .documents
                .filter { (it.getLong("lastHeartbeatMs") ?: 0L) >= cutoff }
        }.getOrDefault(emptyList())

        return docs.map { d ->
            LiveStreamDto(
                id = d.id,
                hostId = d.getString("hostId").orEmpty(),
                hostName = d.getString("hostName").orEmpty(),
                hostUsername = d.getString("hostUsername").orEmpty(),
                hostPhoto = d.getString("hostPhoto").orEmpty(),
                title = d.getString("title").orEmpty(),
                audience = d.getString("audience") ?: "everyone",
                status = d.getString("status") ?: "live",
                viewersCount = strList(d, "viewers").size.coerceAtLeast(1),
                heartCount = (d.getLong("heartCount") ?: 0L).toInt(),
                startedAtMillis = d.getLong("startedAtMillis") ?: 0L
            )
        }
    }

    suspend fun startLiveStream(title: String, audience: String): LiveStreamDto {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val ref = db().collection("liveStreams").document()
        ref.set(
            hashMapOf(
                "hostId" to myUid,
                "hostName" to (me?.fullName.orEmpty()),
                "hostUsername" to (me?.username.orEmpty()),
                "hostPhoto" to (me?.avatarUrl.orEmpty()),
                "title" to title.trim().ifBlank { "Live with @${me?.username.orEmpty()}" },
                "audience" to audience,
                "status" to "live",
                "viewers" to listOf(myUid),
                "heartCount" to 0,
                "camActive" to true,
                "lastHeartbeatMs" to now,
                "startedAtMillis" to now,
                "createdAt" to nowIso(now)
            )
        ).await()
        return LiveStreamDto(
            id = ref.id,
            hostId = myUid,
            hostName = me?.fullName.orEmpty(),
            hostUsername = me?.username.orEmpty(),
            hostPhoto = me?.avatarUrl.orEmpty(),
            title = title.trim().ifBlank { "Live" },
            audience = audience,
            status = "live",
            viewersCount = 1,
            heartCount = 0,
            startedAtMillis = now
        )
    }

    suspend fun endLiveStream(streamId: String) {
        requireUid()
        runCatching {
            db().collection("liveStreams").document(streamId).update(
                mapOf(
                    "status" to "ended",
                    "camActive" to false,
                    "endedAtMs" to System.currentTimeMillis()
                )
            ).await()
        }
    }

    suspend fun getLiveComments(streamId: String): List<LiveCommentDto> {
        val docs = runCatching {
            db().collection("liveStreams").document(streamId).collection("comments")
                .get()
                .await()
                .documents
                .sortedBy { it.getLong("createdAtMillis") ?: 0L }
                .takeLast(40)
        }.getOrDefault(emptyList())
        return docs.map { c ->
            LiveCommentDto(
                id = c.id,
                senderId = c.getString("senderId").orEmpty(),
                senderName = c.getString("senderName").orEmpty(),
                text = c.getString("text").orEmpty(),
                createdAt = c.getString("createdAt").orEmpty()
            )
        }
    }

    suspend fun sendLiveComment(streamId: String, text: String) {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        db().collection("liveStreams").document(streamId).collection("comments").document().set(
            hashMapOf(
                "senderId" to myUid,
                "senderName" to (me?.username.orEmpty()),
                "text" to text.trim(),
                "createdAt" to nowIso(now),
                "createdAtMillis" to now
            )
        ).await()
        runCatching {
            db().collection("liveStreams").document(streamId)
                .update("lastHeartbeatMs", now)
                .await()
        }
    }

    suspend fun sendLiveHeart(streamId: String) {
        val myUid = requireUid()
        runCatching {
            db().collection("liveStreams").document(streamId).update(
                mapOf(
                    "heartCount" to FieldValue.increment(1),
                    "viewers" to FieldValue.arrayUnion(myUid),
                    "lastHeartbeatMs" to System.currentTimeMillis()
                )
            ).await()
        }
    }

    suspend fun requestVerification(tier: String, note: String) {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val isPro = tier == "creator_699"
        val normalizedTier = if (isPro) "creator_699" else "verified_399"
        val amount = if (isPro) 699 else 399
        val planTitle = if (isPro) "Creator PRO · 30 Days" else "Blue Tick Verified · 30 Days"
        db().collection("paymentSubmissions").document().set(
            hashMapOf(
                "uid" to myUid,
                "userName" to (me?.fullName.orEmpty()),
                "userEmail" to (me?.email.orEmpty()),
                "tierKey" to normalizedTier,
                "planKey" to normalizedTier,
                "planTitle" to planTitle,
                "days" to 30,
                "referenceNote" to note.trim(),
                "status" to "pending",
                "amountRupees" to amount,
                "createdAt" to nowIso(now),
                "createdAtMillis" to now
            )
        ).await()
    }

    suspend fun deactivateAccount(reason: String) {
        val myUid = requireUid()
        db().collection("users").document(myUid).update(
            mapOf(
                "isDeactivated" to true,
                "deactivatedReason" to reason.trim(),
                "deactivatedAt" to nowIso()
            )
        ).await()
    }

    suspend fun getInsights(): InsightsSummaryDto {
        val myUid = requireUid()
        val now = System.currentTimeMillis()
        val dayCutoff = now - 86_400_000L
        val monthCutoff = now - 30L * 86_400_000L

        val uDoc = db().collection("users").document(myUid).get().await()
        val subFollowerDocs = runCatching {
            db().collection("users").document(myUid).collection("followers").get().await().documents
        }.getOrDefault(emptyList())
        val followers = maxOf(subFollowerDocs.size, strList(uDoc, "followers").size)
        val newFollowers1d = subFollowerDocs.count { (it.getLong("createdAtMillis") ?: 0L) >= dayCutoff }
        val newFollowers30d = subFollowerDocs.count { (it.getLong("createdAtMillis") ?: 0L) >= monthCutoff }
        val closeFriends = strList(uDoc, "closeFriendsUids").size

        val postDocs = db().collection("posts").whereEqualTo("authorId", myUid).get().await().documents
        val postItems = postDocs.map { d ->
            val isReel = d.getBoolean("isReel") == true
            val likes = maxOf((d.getLong("likesCount") ?: 0L).toInt(), strList(d, "likedBy").size)
            val comments = (d.getLong("commentsCount") ?: 0L).toInt()
            val shares = (d.getLong("shareCount") ?: 0L).toInt()
            val rawViews = (d.getLong("viewsCount") ?: 0L).toInt()
            val computedViews = maxOf(rawViews, likes * 3 + comments * 2 + shares * 4)
            val follows = (d.getLong("followsCount") ?: 0L).toInt()
            val thumb = d.getString("thumbnailUrl").orEmpty()
                .ifBlank { d.getString("imageUrl").orEmpty() }
                .ifBlank { d.getString("coverData").orEmpty() }
                .ifBlank { d.getString("imageData").orEmpty() }
            ContentInsightItemDto(
                id = d.id,
                type = if (isReel) "reel" else "post",
                thumbUrl = thumb,
                caption = d.getString("caption").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty(),
                createdAtMillis = d.getLong("createdAtMillis") ?: 0L,
                viewsCount = computedViews,
                likesCount = likes,
                commentsCount = comments,
                sharesCount = shares,
                followsCount = follows
            )
        }

        val storyDocs = runCatching {
            db().collection("stories").whereEqualTo("authorId", myUid).get().await().documents
        }.getOrDefault(emptyList())
        val storyItems = storyDocs.map { d ->
            val viewsDocs = runCatching {
                d.reference.collection("views").get().await().documents
            }.getOrDefault(emptyList())
            val viewersCount = maxOf(
                viewsDocs.size,
                strList(d, "viewedBy").size,
                (d.getLong("viewsCount") ?: 0L).toInt()
            )
            val likes = strList(d, "likedBy").size
            val shares = (d.getLong("shareCount") ?: 0L).toInt()
            val follows = (d.getLong("followsCount") ?: 0L).toInt()
            val thumb = d.getString("thumbnailUrl").orEmpty()
                .ifBlank { d.getString("imageUrl").orEmpty() }
                .ifBlank { d.getString("coverData").orEmpty() }
                .ifBlank { d.getString("imageData").orEmpty() }
            ContentInsightItemDto(
                id = "story_${d.id}",
                type = "story",
                thumbUrl = thumb,
                caption = d.getString("caption").orEmpty(),
                createdAt = d.getString("createdAt").orEmpty(),
                createdAtMillis = d.getLong("createdAtMillis") ?: 0L,
                viewsCount = viewersCount,
                likesCount = likes,
                commentsCount = 0,
                sharesCount = shares,
                followsCount = follows
            )
        }

        val allItems = (postItems + storyItems).sortedByDescending { it.createdAtMillis }
        val reelsCount = postItems.count { it.type == "reel" }
        val postsOnlyCount = postItems.count { it.type == "post" }
        val reelViews = postItems.filter { it.type == "reel" }.sumOf { it.viewsCount }
        val postViews = postItems.filter { it.type == "post" }.sumOf { it.viewsCount }
        val storyViews = storyItems.sumOf { it.viewsCount }
        val totalViews = reelViews + postViews + storyViews
        val totalLikes = allItems.sumOf { it.likesCount }
        val totalComments = allItems.sumOf { it.commentsCount }
        val totalShares = allItems.sumOf { it.sharesCount }
        val reach = maxOf(totalViews, (followers * 3) + (totalLikes * 5) + (postDocs.size * 18))

        return InsightsSummaryDto(
            postsCount = postsOnlyCount,
            reelsCount = reelsCount,
            storiesCount = storyItems.size,
            followersCount = followers,
            newFollowers1d = newFollowers1d,
            newFollowers30d = newFollowers30d,
            totalLikes = totalLikes,
            totalComments = totalComments,
            totalShares = totalShares,
            totalViews = totalViews,
            reelViews = reelViews,
            postViews = postViews,
            storyViews = storyViews,
            estimatedReach = reach,
            closeFriendsCount = closeFriends,
            contentItems = allItems
        )
    }

    suspend fun startCall(
        calleeId: String,
        calleeName: String,
        calleeAvatar: String,
        callType: String
    ): CallSessionDto {
        val myUid = requireUid()
        val me = sessionManager.currentUser.value
        val now = System.currentTimeMillis()
        val docRef = db().collection("calls").document()
        val myName = me?.username.orEmpty().ifBlank { me?.fullName.orEmpty().ifBlank { "Picxora User" } }
        val myAvatar = me?.avatarUrl.orEmpty()
        docRef.set(
            hashMapOf(
                "participants" to listOf(myUid, calleeId),
                "callerId" to myUid,
                "callerName" to myName,
                "callerAvatar" to myAvatar,
                "calleeId" to calleeId,
                "calleeName" to calleeName,
                "calleeAvatar" to calleeAvatar,
                "callType" to callType,
                "status" to "ringing",
                "createdAtMillis" to now,
                "answeredAtMillis" to 0L
            )
        ).await()
        return CallSessionDto(
            id = docRef.id,
            callerId = myUid,
            callerName = myName,
            callerAvatar = myAvatar,
            calleeId = calleeId,
            calleeName = calleeName,
            calleeAvatar = calleeAvatar,
            callType = callType,
            status = "ringing",
            createdAtMillis = now,
            answeredAtMillis = 0L
        )
    }

    suspend fun updateCallStatus(callId: String, status: String) {
        if (callId.isBlank()) return
        val updates = mutableMapOf<String, Any>("status" to status)
        if (status == "connected") {
            updates["answeredAtMillis"] = System.currentTimeMillis()
        }
        runCatching {
            db().collection("calls").document(callId).update(updates).await()
        }
    }

    fun observeActiveCall(): Flow<CallSessionDto?> = callbackFlow {
        val myUid = runCatching { requireUid() }.getOrElse {
            trySend(null)
            close()
            return@callbackFlow
        }
        val reg = db().collection("calls")
            .whereArrayContains("participants", myUid)
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val now = System.currentTimeMillis()
                val active = snap.documents
                    .mapNotNull { d ->
                        val status = d.getString("status").orEmpty()
                        val created = d.getLong("createdAtMillis") ?: 0L
                        val isRecentRinging = status == "ringing" && (now - created) <= 90_000L
                        val isConnected = status == "connected" && (now - created) <= 3_600_000L
                        if (!isRecentRinging && !isConnected) return@mapNotNull null
                        CallSessionDto(
                            id = d.id,
                            callerId = d.getString("callerId").orEmpty(),
                            callerName = d.getString("callerName").orEmpty(),
                            callerAvatar = d.getString("callerAvatar").orEmpty(),
                            calleeId = d.getString("calleeId").orEmpty(),
                            calleeName = d.getString("calleeName").orEmpty(),
                            calleeAvatar = d.getString("calleeAvatar").orEmpty(),
                            callType = d.getString("callType") ?: "voice",
                            status = status,
                            createdAtMillis = created,
                            answeredAtMillis = d.getLong("answeredAtMillis") ?: 0L
                        )
                    }
                    .maxByOrNull { it.createdAtMillis }
                trySend(active)
            }
        awaitClose { reg.remove() }
    }
}
