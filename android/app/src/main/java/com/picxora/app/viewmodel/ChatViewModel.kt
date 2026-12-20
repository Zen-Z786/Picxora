package com.picxora.app.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.picxora.app.PicxoraApp
import com.picxora.app.data.model.AuthorDto
import com.picxora.app.data.model.BroadcastChannelDto
import com.picxora.app.data.model.CallSessionDto
import com.picxora.app.data.model.ConversationDto
import com.picxora.app.data.model.DirectMessageDto
import com.picxora.app.data.model.GroupChatDto
import com.picxora.app.data.model.NoteDto
import com.picxora.app.data.model.PostDto
import com.picxora.app.data.model.UserSummaryDto
import com.picxora.app.data.remote.readableError
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ChatListUiState(
    val conversations: List<ConversationDto> = emptyList(),
    val notes: List<NoteDto> = emptyList(),
    val groupChats: List<GroupChatDto> = emptyList(),
    val channels: List<BroadcastChannelDto> = emptyList(),
    val searchQuery: String = "",
    val suggestedUsers: List<UserSummaryDto> = emptyList(),
    val isLoading: Boolean = false,
    val error: String? = null
)

data class ChatThreadUiState(
    val partner: AuthorDto? = null,
    val messages: List<DirectMessageDto> = emptyList(),
    val vanishMode: Boolean = false,
    val themeKey: String = "default",
    val nickname: String = "",
    val isGroup: Boolean = false,
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val error: String? = null
)

class ChatViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as PicxoraApp

    private val _listState = MutableStateFlow(ChatListUiState())
    val listState: StateFlow<ChatListUiState> = _listState.asStateFlow()

    private val _threadState = MutableStateFlow(ChatThreadUiState())
    val threadState: StateFlow<ChatThreadUiState> = _threadState.asStateFlow()

    private val _activeCall = MutableStateFlow<CallSessionDto?>(null)
    val activeCall: StateFlow<CallSessionDto?> = _activeCall.asStateFlow()

    private var callListenerJob: Job? = null

    fun loadInbox() {
        viewModelScope.launch {
            _listState.update { it.copy(isLoading = true, error = null) }
            runCatching {
                val repo = app.repository()
                val convosDef = async { repo.getConversations().conversations }
                val usersDef = async { repo.searchUsers(_listState.value.searchQuery.trim()).users }
                val notesDef = async { runCatching { repo.getNotes() }.getOrDefault(emptyList()) }
                val groupsDef = async { runCatching { repo.getGroupChats() }.getOrDefault(emptyList()) }
                val channelsDef = async { runCatching { repo.getBroadcastChannels() }.getOrDefault(emptyList()) }
                Triple(convosDef.await(), usersDef.await(), notesDef.await()) to
                    (groupsDef.await() to channelsDef.await())
            }.onSuccess { (top, bottom) ->
                _listState.update {
                    it.copy(
                        conversations = top.first,
                        suggestedUsers = top.second,
                        notes = top.third,
                        groupChats = bottom.first,
                        channels = bottom.second,
                        isLoading = false
                    )
                }
            }.onFailure { err ->
                _listState.update {
                    it.copy(isLoading = false, error = err.readableError("Failed to load chats"))
                }
            }
        }
    }

    fun updateSearch(query: String) {
        _listState.update { it.copy(searchQuery = query) }
        viewModelScope.launch {
            runCatching {
                app.repository().searchUsers(query.trim())
            }.onSuccess { res ->
                _listState.update { it.copy(suggestedUsers = res.users) }
            }
        }
    }

    fun setMyNote(text: String) {
        viewModelScope.launch {
            runCatching {
                if (text.isBlank()) app.repository().deleteMyNote()
                else app.repository().setMyNote(text)
            }.onSuccess { loadInbox() }
        }
    }

    fun createGroupChat(name: String, memberIds: List<String>, onCreated: (GroupChatDto) -> Unit = {}) {
        viewModelScope.launch {
            runCatching { app.repository().createGroupChat(name, memberIds) }
                .onSuccess { grp ->
                    if (grp != null) {
                        _listState.update { it.copy(groupChats = listOf(grp) + it.groupChats) }
                        onCreated(grp)
                    }
                }
        }
    }

    fun createChannel(name: String) {
        viewModelScope.launch {
            runCatching { app.repository().createBroadcastChannel(name) }
                .onSuccess { ch ->
                    if (ch != null) {
                        _listState.update { it.copy(channels = listOf(ch) + it.channels) }
                    }
                }
        }
    }

    fun sendChannelMessage(channelId: String, text: String) {
        if (text.isBlank()) return
        viewModelScope.launch {
            runCatching { app.repository().sendChannelMessage(channelId, text) }
                .onSuccess { loadInbox() }
        }
    }

    fun setChatFolder(partnerId: String, folder: String) {
        viewModelScope.launch {
            runCatching { app.repository().setChatFolder(partnerId, folder) }
                .onSuccess {
                    _listState.update { state ->
                        state.copy(
                            conversations = state.conversations.map {
                                if (it.partner.id == partnerId) it.copy(folder = folder) else it
                            }
                        )
                    }
                }
        }
    }

    fun loadThread(partnerId: String, showSpinner: Boolean = true) {
        val isGroup = partnerId.startsWith("grp:")
        val realId = partnerId.removePrefix("grp:")
        viewModelScope.launch {
            if (showSpinner) {
                _threadState.update { it.copy(isLoading = true, isGroup = isGroup, error = null) }
            }
            if (isGroup) {
                runCatching {
                    val grp = _listState.value.groupChats.firstOrNull { it.id == realId }
                    val msgs = app.repository().getGroupMessages(realId)
                    grp to msgs
                }.onSuccess { (grp, msgs) ->
                    _threadState.update {
                        it.copy(
                            partner = AuthorDto(
                                id = realId,
                                username = grp?.name ?: "Group Chat",
                                fullName = "${grp?.members?.size ?: 0} members"
                            ),
                            messages = msgs,
                            isGroup = true,
                            isLoading = false
                        )
                    }
                }.onFailure { err ->
                    _threadState.update {
                        it.copy(isLoading = false, error = err.readableError("Failed to load group"))
                    }
                }
            } else {
                runCatching {
                    app.repository().getMessagesThread(realId)
                }.onSuccess { res ->
                    _threadState.update {
                        it.copy(
                            partner = res.partner,
                            messages = res.messages,
                            vanishMode = res.vanishMode,
                            themeKey = res.themeKey,
                            nickname = res.nickname,
                            isGroup = false,
                            isLoading = false
                        )
                    }
                }.onFailure { err ->
                    _threadState.update {
                        it.copy(isLoading = false, error = err.readableError("Failed to load messages"))
                    }
                }
            }
        }
    }

    fun sendMessage(
        partnerId: String,
        body: String,
        imageUri: Uri? = null,
        audioBase64: String = "",
        audioDurationSec: Int = 0,
        replyTo: DirectMessageDto? = null,
        sharedPost: PostDto? = null
    ) {
        val isGroup = partnerId.startsWith("grp:")
        val realId = partnerId.removePrefix("grp:")
        val text = body.trim()
        if (text.isEmpty() && imageUri == null && audioBase64.isEmpty() && sharedPost == null) return

        viewModelScope.launch {
            _threadState.update { it.copy(isSending = true) }
            if (isGroup) {
                runCatching { app.repository().sendGroupMessage(realId, text) }
                    .onSuccess { msg ->
                        _threadState.update { state ->
                            state.copy(
                                messages = if (msg != null) state.messages + msg else state.messages,
                                isSending = false
                            )
                        }
                    }
                    .onFailure { _threadState.update { it.copy(isSending = false) } }
            } else {
                runCatching {
                    app.repository().sendRichMessage(
                        partnerId = realId,
                        body = text,
                        imageUri = imageUri,
                        audioBase64 = audioBase64,
                        audioDurationSec = audioDurationSec,
                        replyTo = replyTo,
                        sharedPost = sharedPost
                    )
                }.onSuccess { res ->
                    _threadState.update { state ->
                        state.copy(messages = state.messages + res.message, isSending = false)
                    }
                }.onFailure { _threadState.update { it.copy(isSending = false) } }
            }
        }
    }

    fun reactToMessage(partnerId: String, messageId: String, emoji: String) {
        val realId = partnerId.removePrefix("grp:")
        val myId = app.sessionManager.currentUser.value?.id.orEmpty()
        viewModelScope.launch {
            runCatching { app.repository().reactToMessage(realId, messageId, emoji) }
                .onSuccess {
                    _threadState.update { state ->
                        state.copy(
                            messages = state.messages.map { m ->
                                if (m.id == messageId) m.copy(reactions = m.reactions + (myId to emoji)) else m
                            }
                        )
                    }
                }
        }
    }

    fun unsendMessage(partnerId: String, messageId: String) {
        val realId = partnerId.removePrefix("grp:")
        viewModelScope.launch {
            runCatching { app.repository().unsendMessage(realId, messageId) }
                .onSuccess {
                    _threadState.update { state ->
                        state.copy(messages = state.messages.filterNot { it.id == messageId })
                    }
                }
        }
    }

    fun deleteMessageForMe(partnerId: String, messageId: String) {
        val realId = partnerId.removePrefix("grp:")
        viewModelScope.launch {
            runCatching { app.repository().deleteMessageForMe(realId, messageId) }
                .onSuccess {
                    _threadState.update { state ->
                        state.copy(messages = state.messages.filterNot { it.id == messageId })
                    }
                }
        }
    }

    fun toggleVanishMode(partnerId: String) {
        if (partnerId.startsWith("grp:")) return
        viewModelScope.launch {
            runCatching { app.repository().toggleChatVanishMode(partnerId) }
                .onSuccess { next -> _threadState.update { it.copy(vanishMode = next) } }
        }
    }

    fun cleanupVanishOnExit(partnerId: String) {
        if (partnerId.startsWith("grp:")) return
        viewModelScope.launch {
            runCatching { app.repository().cleanupVanishSeenMessages(partnerId) }
        }
    }

    fun updateChatPrefs(partnerId: String, themeKey: String, nickname: String) {
        if (partnerId.startsWith("grp:")) return
        viewModelScope.launch {
            runCatching { app.repository().setChatPrefs(partnerId, themeKey, nickname) }
                .onSuccess {
                    _threadState.update { it.copy(themeKey = themeKey, nickname = nickname.trim()) }
                }
        }
    }

    fun startCallObserver() {
        if (callListenerJob?.isActive == true) return
        callListenerJob = viewModelScope.launch {
            runCatching {
                app.repository().observeActiveCall().collectLatest { call ->
                    _activeCall.value = call
                }
            }
        }
    }

    fun startCall(partnerId: String, partnerName: String, partnerAvatar: String, callType: String) {
        if (partnerId.startsWith("grp:") || partnerId.isBlank()) return
        startCallObserver()
        viewModelScope.launch {
            runCatching {
                app.repository().startCall(
                    calleeId = partnerId,
                    calleeName = partnerName,
                    calleeAvatar = partnerAvatar,
                    callType = callType
                )
            }.onSuccess { created ->
                if (created != null) {
                    _activeCall.value = created
                    val iconLabel = if (callType == "video") "📹 Video call started" else "📞 Voice call started"
                    runCatching { app.repository().sendRichMessage(partnerId = partnerId, body = iconLabel) }
                }
            }
        }
    }

    fun answerCall(call: CallSessionDto) {
        viewModelScope.launch {
            app.repository().updateCallStatus(call.id, "connected")
            _activeCall.value = call.copy(status = "connected", answeredAtMillis = System.currentTimeMillis())
        }
    }

    fun declineCall(call: CallSessionDto) {
        viewModelScope.launch {
            app.repository().updateCallStatus(call.id, "declined")
            _activeCall.value = null
        }
    }

    fun endCall(call: CallSessionDto) {
        viewModelScope.launch {
            app.repository().updateCallStatus(call.id, "ended")
            _activeCall.value = null
        }
    }
}
