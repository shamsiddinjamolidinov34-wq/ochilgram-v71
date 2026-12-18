package uz.ochilgram.app.tdlib
import uz.ochilgram.app.calls.NTgCallsEngine
import uz.ochilgram.app.calls.CallTonePlayer

import android.content.Context
import android.provider.ContactsContract
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import uz.ochilgram.app.BuildConfig
import uz.ochilgram.app.audio.LocalStreamProxy
import uz.ochilgram.app.audio.StreamMeta
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

sealed class AuthState {
    data object Loading : AuthState()
    data object WaitPhone : AuthState()
    data object WaitCode : AuthState()
    data class WaitPassword(val hint: String) : AuthState()
    data object Ready : AuthState()
}

enum class ChatCategory(val label: String) {
    ALL("Barchasi"),
    PRIVATE("Chatlar"),
    GROUPS("Guruhlar"),
    CHANNELS("Kanallar"),
    BOTS("Botlar"),
    UNREAD("O‘qilmaganlar")
}

data class ChatSummary(
    val id: Long,
    val title: String,
    val lastMessageText: String,
    val unreadCount: Int,
    val order: Long,
    val isPrivate: Boolean,
    val isGroup: Boolean,
    val isChannel: Boolean,
    val isBot: Boolean,
    val canSendMessages: Boolean,
    val lastReadInboxMessageId: Long,
    val lastMessageId: Long,
    val subtitleText: String,
    val isMuted: Boolean,
    val isMember: Boolean = true
)

data class PollOptionItem(
    val index: Int,
    val text: String,
    val voterCount: Int,
    val votePercentage: Int,
    val isChosen: Boolean
)

data class BotInlineButton(
    val text: String,
    val kind: String,
    val data: ByteArray? = null,
    val url: String = "",
    val switchQuery: String = ""
)

data class BotCommandItem(
    val command: String,
    val description: String
)

data class BotReplyButton(
    val text: String,
    val kind: String = "text",
    val url: String = ""
)

data class BotPanelInfo(
    val botUserId: Long = 0L,
    val botUsername: String = "",
    val menuWebAppText: String = "",
    val menuWebAppUrl: String = "",
    val commands: List<BotCommandItem> = emptyList(),
    val replyKeyboardRows: List<List<BotReplyButton>> = emptyList()
)

data class ChatMessageItem(
    val id: Long,
    val chatId: Long,
    val senderName: String,
    val senderUserId: Long = 0L,
    val isOutgoing: Boolean,
    val isRead: Boolean,
    val timeText: String,
    val dateSeconds: Int = 0,
    val text: String,
    val mediaTypeLabel: String?,
    val fileId: Int?,
    val localFilePath: String?,
    val isDownloaded: Boolean,
    val downloadProgress: Int,
    val fileSizeBytes: Long = 0L,
    val isSending: Boolean = false,
    val uploadProgress: Int = 0,
    val reactionSummary: String?,
    val commentCount: Int,
    val canGetComments: Boolean,
    val canBeDeleted: Boolean,
    val links: List<String>,
    val inlineButtons: List<List<BotInlineButton>> = emptyList(),
    val pollOptions: List<PollOptionItem> = emptyList(),
    val pollTotalVoters: Int = 0,
    val pollIsClosed: Boolean = false,
    val replyToMessageId: Long = 0L,
    val replyToSenderName: String? = null,
    val replyToText: String? = null,
    val forwardSourceName: String? = null,
    val forwardChatId: Long = 0L,
    val forwardMessageId: Long = 0L,
    val forwardUserId: Long = 0L
)

data class UnreadChatDigest(
    val chatId: Long,
    val chatTitle: String,
    val chatType: String,
    val unreadCount: Int,
    val messages: List<String>
)

data class FileDownloadState(
    val fileId: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val isCompleted: Boolean,
    val localPath: String?,
    val uploadedBytes: Long = 0L,
    val isUploadingActive: Boolean = false,
    val isUploadingCompleted: Boolean = false
) {
    val percent: Int
        get() = if (totalBytes > 0) ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
    val uploadPercent: Int
        get() = if (totalBytes > 0) ((uploadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
}

data class GroupMemberItem(
    val userId: Long,
    val displayName: String
)

data class ChatDetailsInfo(
    val chatId: Long,
    val title: String,
    val subtitle: String,
    val phone: String,
    val username: String,
    val bio: String,
    val userId: Long = 0L,
    val isContact: Boolean = false,
    val firstName: String = "",
    val lastName: String = "",
    val inviteLink: String,
    val hasActiveVideoChat: Boolean,
    val groupCallId: Int,
    val canAddMembers: Boolean,
    val photoCount: Int,
    val videoCount: Int,
    val fileCount: Int,
    val audioCount: Int,
    val linkCount: Int,
    val voiceCount: Int,
    val members: List<GroupMemberItem> = emptyList()
)

sealed class ChatEvent {
    data class ActionAnnouncement(val chatId: Long, val text: String) : ChatEvent()
    data class ActionState(val chatId: Long, val senderName: String, val kind: String, val isActive: Boolean) : ChatEvent()
    data class IncomingMessage(val chatId: Long) : ChatEvent()
    data class OutgoingUploadStarted(val chatId: Long, val fileId: Int?) : ChatEvent()
    data class OutgoingSent(val chatId: Long) : ChatEvent()
}

class TelegramManager(private val context: Context) {
    companion object {
        @Volatile
        private var instance: TelegramManager? = null
        fun getInstance(context: Context): TelegramManager {
            return instance ?: synchronized(this) {
                instance ?: TelegramManager(context.applicationContext).also { instance = it }
            }
        }
    }

    @Volatile
    var isAppInForeground: Boolean = false

    private val scope = CoroutineScope(Dispatchers.IO)
    private var client: Client? = null

    private val _authState = MutableStateFlow<AuthState>(AuthState.Loading)
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()

    private val _chats = MutableStateFlow<List<ChatSummary>>(emptyList())
    val chats: StateFlow<List<ChatSummary>> = _chats.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessageItem>>(emptyList())
    val messages: StateFlow<List<ChatMessageItem>> = _messages.asStateFlow()

    private val _isInitialHistoryReady = MutableStateFlow(false)
    val isInitialHistoryReady: StateFlow<Boolean> = _isInitialHistoryReady.asStateFlow()

    private val _connectionStatusText = MutableStateFlow("Ulanmoqda...")
    val connectionStatusText: StateFlow<String> = _connectionStatusText.asStateFlow()

    private val _fileStates = MutableStateFlow<Map<Int, FileDownloadState>>(emptyMap())
    val fileStates: StateFlow<Map<Int, FileDownloadState>> = _fileStates.asStateFlow()

    private val _events = MutableSharedFlow<ChatEvent>(extraBufferCapacity = 32)
    val events: SharedFlow<ChatEvent> = _events.asSharedFlow()

    data class AccountInfo(val slotId: String, val label: String)
    private val accPrefs = context.getSharedPreferences("ochilgram_accounts", Context.MODE_PRIVATE)
    private val _accounts = MutableStateFlow<List<AccountInfo>>(loadAccounts())
    val accounts: StateFlow<List<AccountInfo>> = _accounts.asStateFlow()
    private val _activeSlot = MutableStateFlow(accPrefs.getString("active_slot", "account_1") ?: "account_1")
    val activeSlot: StateFlow<String> = _activeSlot.asStateFlow()
    private val _meInfo = MutableStateFlow<TdApi.User?>(null)
    val meInfo: StateFlow<TdApi.User?> = _meInfo.asStateFlow()
    private val _storageBytes = MutableStateFlow(0L)
    val storageBytes: StateFlow<Long> = _storageBytes.asStateFlow()
    data class CallUiInfo(
        val callId: Int = 0,
        val userId: Long = 0L,
        val peerName: String = "Foydalanuvchi",
        val isOutgoing: Boolean = true,
        val isVideo: Boolean = false,
        val stateName: String = "",
        val statusText: String = "",
        val isMuted: Boolean = false,
        val isSpeaker: Boolean = false
    )

    private val callTonePlayer: CallTonePlayer by lazy { CallTonePlayer(context) }
    @Volatile private var lastOutgoingCallUserId: Long = 0L

    private fun buildTdCallProtocol(): Any {
        val protoCls = Class.forName("org.drinkless.tdlib.TdApi\$CallProtocol")
        val proto = protoCls.getDeclaredConstructor().newInstance()
        val ntgProto = runCatching { io.github.pytgcalls.NTgCalls.getProtocol() }.getOrNull()
        val versions: Array<String> = runCatching {
            val raw = ntgProto?.javaClass?.getDeclaredField("libraryVersions")?.apply { isAccessible = true }?.get(ntgProto)
            when (raw) {
                is Array<*> -> raw.filterIsInstance<String>().toTypedArray()
                is List<*> -> raw.filterIsInstance<String>().toTypedArray()
                else -> emptyArray()
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: arrayOf("2.4.4", "2.7.7", "5.0.0", "8.0.0", "9.0.0", "10.0.0")
        val minL = runCatching {
            ntgProto?.javaClass?.getDeclaredField("minLayer")?.apply { isAccessible = true }?.getInt(ntgProto)
        }.getOrNull()?.takeIf { it > 0 } ?: 65
        val maxL = runCatching {
            ntgProto?.javaClass?.getDeclaredField("maxLayer")?.apply { isAccessible = true }?.getInt(ntgProto)
        }.getOrNull()?.takeIf { it >= minL } ?: 92
        runCatching { protoCls.getField("udpP2p").setBoolean(proto, true) }
        runCatching { protoCls.getField("udpReflector").setBoolean(proto, true) }
        runCatching { protoCls.getField("minLayer").setInt(proto, minL) }
        runCatching { protoCls.getField("maxLayer").setInt(proto, maxL) }
        runCatching { protoCls.getField("libraryVersions").set(proto, versions) }
        NTgCallsEngine.lastLog = (NTgCallsEngine.lastLog + "\nProtocol: min=$minL max=$maxL vers=${versions.joinToString()}").takeLast(4000)
        return proto
    }

    private val ntgCallsEngine: NTgCallsEngine by lazy {
        NTgCallsEngine(
            onSendSignaling = { cid, data -> sendCallSignalingData(cid, data) },
            onStatusText = { cid, msg ->
                if (_activeCallId.value == cid || cid == 0) {
                    _activeCallStatus.value = msg
                    _callUiInfo.value = _callUiInfo.value?.copy(statusText = msg)
                }
            }
        )
    }

    private val _activeCallStatus = MutableStateFlow<String?>(null)
    val activeCallStatus: StateFlow<String?> = _activeCallStatus.asStateFlow()

    private val _callUiInfo = MutableStateFlow<CallUiInfo?>(null)
    val callUiInfo: StateFlow<CallUiInfo?> = _callUiInfo.asStateFlow()
    private val _activeCallId = MutableStateFlow(0)
    val activeCallId: StateFlow<Int> = _activeCallId.asStateFlow()
    private val latestFiles = ConcurrentHashMap<Int, TdApi.File>()
    private val repliedMessagesCache = ConcurrentHashMap<Long, TdApi.Message>()
    private val pendingReplyFetch = ConcurrentHashMap.newKeySet<Long>()
    private val lastPreloadAt = ConcurrentHashMap<Long, Long>()
    @Volatile
    private var lastGlobalPreloadMs = 0L

    private val _chatDetails = MutableStateFlow<ChatDetailsInfo?>(null)
    val chatDetails: StateFlow<ChatDetailsInfo?> = _chatDetails.asStateFlow()

    private val _botPanel = MutableStateFlow(BotPanelInfo())
    val botPanel: StateFlow<BotPanelInfo> = _botPanel.asStateFlow()

    private fun loadAccounts(): List<AccountInfo> {
        val raw = accPrefs.getString("slots", "account_1:Asosiy hisob") ?: "account_1:Asosiy hisob"
        return raw.split("|").mapNotNull { entry ->
            val parts = entry.split(":", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank()) AccountInfo(parts[0], parts[1]) else null
        }.ifEmpty { listOf(AccountInfo("account_1", "Asosiy hisob")) }
    }

    private fun saveAccounts(list: List<AccountInfo>) {
        _accounts.value = list
        accPrefs.edit().putString("slots", list.joinToString("|") { "${it.slotId}:${it.label}" }).apply()
    }

    private val usersCache = ConcurrentHashMap<Long, TdApi.User>()
    private val basicGroupsCache = ConcurrentHashMap<Long, TdApi.BasicGroup>()
    private val supergroupsCache = ConcurrentHashMap<Long, TdApi.Supergroup>()
    private val chatsCache = ConcurrentHashMap<Long, TdApi.Chat>()
    private val rawMessages = ConcurrentHashMap<Long, MutableList<TdApi.Message>>()
    private val actionCooldowns = ConcurrentHashMap<String, Long>()

    @Volatile
    var activeChatId: Long? = null
        private set

    fun start() {
        if (client != null) return
        scope.launch {
            try {
                runCatching { System.loadLibrary("cryptox") }
                runCatching { System.loadLibrary("sslx") }
                runCatching { System.loadLibrary("tdjni") }
                Client.execute(TdApi.SetLogVerbosityLevel(1))
                client = Client.create(
                    { obj -> handleUpdate(obj) },
                    null,
                    null
                )
            } catch (t: Throwable) {
                _authError.value = "Ishga tushirish xatosi: ${t.javaClass.simpleName}: ${t.message}"
            }
        }
    }

    private fun handleUpdate(obj: TdApi.Object) {
        when (obj) {
            is TdApi.UpdateConnectionState -> {
                _connectionStatusText.value = when (obj.state) {
                    is TdApi.ConnectionStateWaitingForNetwork -> "Tarmoq kutilmoqda..."
                    is TdApi.ConnectionStateConnectingToProxy -> "Proksiga ulanmoqda..."
                    is TdApi.ConnectionStateConnecting -> "Ulanmoqda..."
                    is TdApi.ConnectionStateUpdating -> "Yangilanmoqda..."
                    is TdApi.ConnectionStateReady -> ""
                    else -> "Ulanmoqda..."
                }
            }
            is TdApi.UpdateAuthorizationState -> handleAuth(obj.authorizationState)
            is TdApi.UpdateUser -> {
                usersCache[obj.user.id] = obj.user
                refreshChatList()
            }
            is TdApi.UpdateUserStatus -> {
                usersCache[obj.userId]?.let {
                    it.status = obj.status
                    refreshChatList()
                }
            }
            is TdApi.UpdateBasicGroup -> {
                basicGroupsCache[obj.basicGroup.id] = obj.basicGroup
                refreshChatList()
            }
            is TdApi.UpdateSupergroup -> {
                supergroupsCache[obj.supergroup.id] = obj.supergroup
                refreshChatList()
            }
            is TdApi.UpdateNewChat -> {
                chatsCache[obj.chat.id] = obj.chat
                prefetchChatMeta(obj.chat)
                refreshChatList()
            }
            is TdApi.UpdateChatTitle -> {
                chatsCache[obj.chatId]?.let { it.title = obj.title }
                refreshChatList()
            }
            is TdApi.UpdateChatPermissions -> {
                chatsCache[obj.chatId]?.let { it.permissions = obj.permissions }
                refreshChatList()
            }
            is TdApi.UpdateChatLastMessage -> {
                chatsCache[obj.chatId]?.let {
                    it.lastMessage = obj.lastMessage
                    for (pos in obj.positions) {
                        if (pos.list is TdApi.ChatListMain) {
                            it.positions = arrayOf(pos)
                        }
                    }
                }
                refreshChatList()
            }
            is TdApi.UpdateChatPosition -> {
                if (obj.position.list is TdApi.ChatListMain) {
                    chatsCache[obj.chatId]?.let { it.positions = arrayOf(obj.position) }
                    refreshChatList()
                }
            }
            is TdApi.UpdateChatReadInbox -> {
                chatsCache[obj.chatId]?.let {
                    it.unreadCount = obj.unreadCount
                    it.lastReadInboxMessageId = obj.lastReadInboxMessageId
                }
                refreshChatList()
            }
            is TdApi.UpdateChatReadOutbox -> {
                chatsCache[obj.chatId]?.let {
                    it.lastReadOutboxMessageId = obj.lastReadOutboxMessageId
                }
                if (activeChatId == obj.chatId) {
                    refreshActiveMessages(obj.chatId)
                }
            }
            is TdApi.UpdateChatNotificationSettings -> {
                chatsCache[obj.chatId]?.let {
                    it.notificationSettings = obj.notificationSettings
                }
                refreshChatList()
            }
            is TdApi.UpdateNewMessage -> {
                val msg = obj.message
                val list = rawMessages.getOrPut(msg.chatId) { mutableListOf() }
                synchronized(list) {
                    if (list.none { it.id == msg.id }) {
                        list.add(msg)
                        list.sortBy { it.date }
                    }
                }
                if (activeChatId == msg.chatId && isAppInForeground) {
                    refreshActiveMessages(msg.chatId)
                    markMessagesRead(msg.chatId, longArrayOf(msg.id))
                    if (!msg.isOutgoing) {
                        _events.tryEmit(ChatEvent.IncomingMessage(msg.chatId))
                    }
                } else {
                    if (activeChatId == msg.chatId) refreshActiveMessages(msg.chatId)
                    if (!msg.isOutgoing) {
                        maybePostIncomingNotification(msg)
                    }
                }
            }
            is TdApi.UpdateMessageSendSucceeded -> {
                val msg = obj.message
                val list = rawMessages.getOrPut(msg.chatId) { mutableListOf() }
                synchronized(list) {
                    list.removeAll { it.id == obj.oldMessageId }
                    list.add(msg)
                    list.sortBy { it.date }
                }
                if (activeChatId == msg.chatId) {
                    refreshActiveMessages(msg.chatId)
                    _events.tryEmit(ChatEvent.OutgoingSent(msg.chatId))
                }
            }
            is TdApi.UpdateDeleteMessages -> {
                if (obj.isPermanent || obj.fromCache.not()) {
                    rawMessages[obj.chatId]?.let { list ->
                        synchronized(list) {
                            list.removeAll { it.id in obj.messageIds }
                        }
                    }
                    if (activeChatId == obj.chatId) {
                        refreshActiveMessages(obj.chatId)
                    }
                }
            }
            is TdApi.UpdateMessageContent -> {
                rawMessages[obj.chatId]?.let { list ->
                    synchronized(list) {
                        list.firstOrNull { it.id == obj.messageId }?.let { it.content = obj.newContent }
                    }
                }
                if (activeChatId == obj.chatId) {
                    refreshActiveMessages(obj.chatId)
                }
            }
            is TdApi.UpdateMessageEdited -> {
                rawMessages[obj.chatId]?.let { list ->
                    synchronized(list) {
                        list.firstOrNull { it.id == obj.messageId }?.let {
                            it.editDate = obj.editDate
                            it.replyMarkup = obj.replyMarkup
                        }
                    }
                }
                if (activeChatId == obj.chatId) {
                    refreshActiveMessages(obj.chatId)
                }
            }
            is TdApi.UpdateMessageInteractionInfo -> {
                rawMessages[obj.chatId]?.let { list ->
                    synchronized(list) {
                        list.firstOrNull { it.id == obj.messageId }?.let {
                            it.interactionInfo = obj.interactionInfo
                        }
                    }
                }
                if (activeChatId == obj.chatId) {
                    refreshActiveMessages(obj.chatId)
                }
            }
            is TdApi.UpdateFile -> {
                val f = obj.file
                latestFiles[f.id] = f
                val state = FileDownloadState(
                    fileId = f.id,
                    downloadedBytes = f.local.downloadedSize,
                    totalBytes = f.expectedSize.takeIf { it > 0 } ?: f.size,
                    isCompleted = f.local.isDownloadingCompleted,
                    localPath = f.local.path?.takeIf { it.isNotBlank() },
                    uploadedBytes = f.remote.uploadedSize,
                    isUploadingActive = f.remote.isUploadingActive,
                    isUploadingCompleted = f.remote.isUploadingCompleted
                )
                val updated = _fileStates.value.toMutableMap()
                updated[f.id] = state
                _fileStates.value = updated
                activeChatId?.let { refreshActiveMessages(it) }
            }
            is TdApi.UpdateChatAction -> handleChatAction(obj)
            else -> {
                if (obj.javaClass.simpleName == "UpdateCall") {
                    val callObj = readField(obj, "call")
                    if (callObj != null) {
                        val cid = (readField(callObj, "id") as? Int) ?: 0
                        val uid = (readField(callObj, "userId") as? Long) ?: 0L
                        val rawIsOut = readField(callObj, "isOutgoing") as? Boolean
                        val isOut = rawIsOut ?: (uid != 0L && uid == lastOutgoingCallUserId)
                        val isVid = (readField(callObj, "isVideo") as? Boolean) ?: false
                        val st = readField(callObj, "state")
                        val stName = st?.javaClass?.simpleName.orEmpty()
                        val peer = if (uid != 0L) resolveUserDisplayName(uid) else (_callUiInfo.value?.peerName ?: "Foydalanuvchi")
                        val isReceived = (st?.let { readField(it, "isReceived") } as? Boolean) ?: false
                        val isCreated = (st?.let { readField(it, "isCreated") } as? Boolean) ?: false
                        val discardReasonName = st?.let { readField(it, "reason")?.javaClass?.simpleName }.orEmpty()
                        NTgCallsEngine.lastLog = (NTgCallsEngine.lastLog + "\nUpdateCall cid=$cid out=$isOut rawOut=$rawIsOut st=$stName rcv=$isReceived crt=$isCreated rsn=$discardReasonName").takeLast(4000)
                        val errMsg = (st?.let { readField(it, "error") }?.let { readField(it, "message") } as? String).orEmpty()

                        val text = when (stName) {
                            "CallStatePending" -> {
                                if (isOut) {
                                    if (isReceived) "Gudok ketmoqda (suhbatdoshga yetib bordi)..."
                                    else if (isCreated) "Chaqirilmoqda (ulanmoqda)..."
                                    else "Chaqirilmoqda..."
                                } else {
                                    "Kiruvchi qo‘ng‘iroq: $peer"
                                }
                            }
                            "CallStateExchangingKeys" -> "Ulanmoqda (kalitlar almashilmoqda)..."
                            "CallStateReady" -> "Qo‘ng‘iroq ulandi (ovoz oqimi ulanmoqda...)"
                            "CallStateHangingUp" -> "Qo‘ng‘iroq tugatilmoqda..."
                            "CallStateDiscarded" -> when (discardReasonName) {
                                "CallDiscardReasonMissed" -> "Javob bermadi"
                                "CallDiscardReasonDeclined" -> "Qo‘ng‘iroq rad etildi"
                                "CallDiscardReasonDisconnected" -> "Aloqa uzildi"
                                "CallDiscardReasonHungUp" -> "Qo‘ng‘iroq yakunlandi"
                                else -> "Qo‘ng‘iroq yakunlandi"
                            }
                            "CallStateError" -> if (errMsg.isNotBlank()) "Qo‘ng‘iroq xatoligi: $errMsg" else "Qo‘ng‘iroqda xatolik (sababi noma’lum)"
                            else -> null
                        }
                        if (stName == "CallStateDiscarded" || stName == "CallStateError") {
                            callTonePlayer.stop()
                            when {
                                stName == "CallStateError" -> callTonePlayer.playEnded(CallTonePlayer.EndTone.ERROR)
                                discardReasonName == "CallDiscardReasonDeclined" || discardReasonName == "CallDiscardReasonMissed" ->
                                    callTonePlayer.playEnded(CallTonePlayer.EndTone.BUSY)
                                else -> callTonePlayer.playEnded(CallTonePlayer.EndTone.NORMAL)
                            }
                            ntgCallsEngine.stopCall(cid)
                            lastOutgoingCallUserId = 0L
                            _activeCallId.value = 0
                            if (text != null) _activeCallStatus.value = text
                            val endText = text ?: "Qo‘ng‘iroq yakunlandi"
                            _callUiInfo.value = CallUiInfo(
                                callId = 0,
                                userId = uid,
                                peerName = peer,
                                isOutgoing = isOut,
                                isVideo = isVid,
                                stateName = stName,
                                statusText = endText
                            )
                            scope.launch {
                                kotlinx.coroutines.delay(2500L)
                                if (_activeCallId.value == 0 && _callUiInfo.value?.stateName == stName) {
                                    _callUiInfo.value = null
                                    _activeCallStatus.value = null
                                }
                            }
                            restoreAudioMode()
                        } else if (cid != 0) {
                            _activeCallId.value = cid
                            when (stName) {
                                "CallStatePending" -> {
                                    if (isOut) {
                                        if (isReceived) callTonePlayer.startRingback()
                                        else callTonePlayer.startDialingCue()
                                    } else {
                                        callTonePlayer.startIncomingRing()
                                    }
                                }
                                "CallStateExchangingKeys" -> callTonePlayer.playConnectingCue()
                                "CallStateReady" -> callTonePlayer.stop()
                                "CallStateHangingUp" -> callTonePlayer.stop()
                            }
                            if (stName == "CallStateReady" && st != null) {
                                enterCallAudioMode()
                                val encKey = readField(st, "encryptionKey") as? ByteArray
                                val servers = readField(st, "servers") as? Array<*>
                                val proto = readField(st, "protocol")
                                val allowP2p = (readField(st, "allowP2p") as? Boolean) ?: true
                                if (encKey != null && encKey.isNotEmpty()) {
                                    ntgCallsEngine.startP2PCall(cid, isOut, encKey, servers, proto, allowP2p)
                                }
                            }
                            val prev = _callUiInfo.value
                            _callUiInfo.value = CallUiInfo(
                                callId = cid,
                                userId = if (uid != 0L) uid else (prev?.userId ?: 0L),
                                peerName = peer,
                                isOutgoing = isOut,
                                isVideo = isVid,
                                stateName = stName,
                                statusText = text ?: (prev?.statusText ?: ""),
                                isMuted = prev?.isMuted ?: false,
                                isSpeaker = prev?.isSpeaker ?: false
                            )
                            if (text != null) _activeCallStatus.value = text
                        }
                    }
                } else if (obj.javaClass.simpleName == "UpdateNewCallSignalingData") {
                    val cid = (readField(obj, "callId") as? Int) ?: 0
                    val data = readField(obj, "data") as? ByteArray
                    if (cid != 0 && data != null && data.isNotEmpty()) {
                        ntgCallsEngine.onIncomingSignalingData(cid, data)
                    }
                }
            }
        }
    }

    private fun prefetchChatMeta(chat: TdApi.Chat) {
        when (val t = chat.type) {
            is TdApi.ChatTypePrivate -> {
                if (!usersCache.containsKey(t.userId)) {
                    client?.send(TdApi.GetUser(t.userId), null)
                }
            }
            is TdApi.ChatTypeBasicGroup -> {
                if (!basicGroupsCache.containsKey(t.basicGroupId)) {
                    client?.send(TdApi.GetBasicGroup(t.basicGroupId), null)
                }
            }
            is TdApi.ChatTypeSupergroup -> {
                if (!supergroupsCache.containsKey(t.supergroupId)) {
                    client?.send(TdApi.GetSupergroup(t.supergroupId), null)
                }
            }
        }
    }

    private fun handleChatAction(obj: TdApi.UpdateChatAction) {
        if (obj.chatId != activeChatId) return
        if (obj.action.javaClass.simpleName == "ChatActionCancel") {
            _events.tryEmit(ChatEvent.ActionState(obj.chatId, "", "CANCEL", false))
            return
        }
        val actionLabel = when (obj.action) {
            is TdApi.ChatActionTyping -> "yozyapti"
            is TdApi.ChatActionRecordingVoiceNote -> "ovozli xabar yozmoqda"
            is TdApi.ChatActionUploadingVoiceNote -> "ovozli xabar yubormoqda"
            is TdApi.ChatActionRecordingVideoNote -> "videoxabar yozmoqda"
            is TdApi.ChatActionUploadingVideoNote -> "videoxabar yubormoqda"
            is TdApi.ChatActionUploadingVideo -> "video yubormoqda"
            is TdApi.ChatActionUploadingDocument -> "fayl yubormoqda"
            is TdApi.ChatActionUploadingPhoto -> "rasm yubormoqda"
            is TdApi.ChatActionChoosingSticker -> "stiker tanlamoqda"
            else -> return
        }
        val senderId = when (val s = obj.senderId) {
            is TdApi.MessageSenderUser -> s.userId
            is TdApi.MessageSenderChat -> s.chatId
            else -> 0L
        }
        val senderName = resolveSenderName(obj.senderId)
        val kind = when (obj.action) {
            is TdApi.ChatActionTyping -> "TYPING"
            is TdApi.ChatActionRecordingVoiceNote, is TdApi.ChatActionRecordingVideoNote -> "RECORDING_VOICE"
            else -> "OTHER"
        }
        _events.tryEmit(ChatEvent.ActionState(obj.chatId, senderName, kind, true))
        val key = "${obj.chatId}_${senderId}_${obj.action.javaClass.simpleName}"
        val now = System.currentTimeMillis()
        val last = actionCooldowns[key] ?: 0L
        if (now - last < 15_000L) return
        actionCooldowns[key] = now
        _events.tryEmit(ChatEvent.ActionAnnouncement(obj.chatId, "$senderName $actionLabel"))
    }

    private fun handleAuth(state: TdApi.AuthorizationState) {
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                val baseDir = File(context.filesDir, "tdlib/${_activeSlot.value}")
                val params = TdApi.SetTdlibParameters().apply {
                    databaseDirectory = File(baseDir, "db").absolutePath
                    filesDirectory = File(baseDir, "files").absolutePath
                    useMessageDatabase = true
                    useChatInfoDatabase = true
                    useFileDatabase = true
                    useSecretChats = false
                    apiId = BuildConfig.API_ID
                    apiHash = BuildConfig.API_HASH
                    systemLanguageCode = "uz"
                    deviceModel = Build.MODEL
                    systemVersion = Build.VERSION.RELEASE
                    applicationVersion = BuildConfig.VERSION_NAME
                }
                client?.send(params, null)
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> _authState.value = AuthState.WaitPhone
            is TdApi.AuthorizationStateWaitCode -> _authState.value = AuthState.WaitCode
            is TdApi.AuthorizationStateWaitPassword -> _authState.value = AuthState.WaitPassword(state.passwordHint)
            is TdApi.AuthorizationStateReady -> {
                _authError.value = null
                _authState.value = AuthState.Ready
                loadChats()
                refreshMe()
            }
            is TdApi.AuthorizationStateClosed -> {
                client = null
                usersCache.clear()
                chatsCache.clear()
                rawMessages.clear()
                _chats.value = emptyList()
                _messages.value = emptyList()
                _meInfo.value = null
                _authState.value = AuthState.Loading
                start()
            }
        }
    }

    fun sendPhoneNumber(phone: String) {
        _authError.value = null
        client?.send(TdApi.SetAuthenticationPhoneNumber(phone.trim(), null)) { res ->
            if (res is TdApi.Error) _authError.value = res.message
        }
    }

    fun sendCode(code: String) {
        _authError.value = null
        client?.send(TdApi.CheckAuthenticationCode(code.trim())) { res ->
            if (res is TdApi.Error) _authError.value = res.message
        }
    }

    fun sendPassword(password: String) {
        _authError.value = null
        client?.send(TdApi.CheckAuthenticationPassword(password)) { res ->
            if (res is TdApi.Error) _authError.value = res.message
        }
    }

    fun refreshMe() {
        client?.send(TdApi.GetMe()) { res ->
            if (res is TdApi.User) {
                _meInfo.value = res
                val name = listOf(res.firstName, res.lastName).filter { it.isNotBlank() }.joinToString(" ")
                    .ifBlank { res.phoneNumber }
                val updated = _accounts.value.map {
                    if (it.slotId == _activeSlot.value) it.copy(label = name) else it
                }
                saveAccounts(updated)
            }
        }
        client?.send(TdApi.GetStorageStatisticsFast()) { res ->
            if (res is TdApi.StorageStatisticsFast) {
                _storageBytes.value = res.filesSize
            }
        }
    }

    fun updateProfileName(firstName: String, lastName: String) {
        client?.send(TdApi.SetName(firstName.trim(), lastName.trim())) {
            refreshMe()
        }
    }

    fun updateProfileBioAndUsername(bio: String, username: String, onDone: (String) -> Unit) {
        val cleanUser = username.trim().removePrefix("@")
        client?.send(TdApi.SetBio().apply { this.bio = bio.trim() }) { bioRes ->
            client?.send(TdApi.SetUsername().apply { this.username = cleanUser }) { uRes ->
                refreshMe()
                val msg = when {
                    uRes is TdApi.Error -> "Username xatosi: ${uRes.message}"
                    bioRes is TdApi.Error -> "Bio xatosi: ${bioRes.message}"
                    else -> "Profil ma’lumotlari saqlandi"
                }
                scope.launch(Dispatchers.Main) { onDone(msg) }
            }
        }
    }

    fun createGroupOrChannel(
        title: String,
        description: String,
        isChannel: Boolean,
        username: String = "",
        onResult: (ChatSummary?, String?) -> Unit
    ) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) {
            scope.launch(Dispatchers.Main) { onResult(null, "Nom kiritilmadi") }
            return
        }
        val req = TdApi.CreateNewSupergroupChat().apply {
            this.title = cleanTitle
            this.isChannel = isChannel
            this.description = description.trim()
        }
        client?.send(req) { res ->
            if (res is TdApi.Chat) {
                chatsCache[res.id] = res
                val cleanUser = username.trim().removePrefix("@")
                if (cleanUser.isNotBlank()) {
                    val sgId = (res.type as? TdApi.ChatTypeSupergroup)?.supergroupId ?: 0L
                    if (sgId != 0L) {
                        client?.send(TdApi.SetSupergroupUsername().apply {
                            this.supergroupId = sgId
                            this.username = cleanUser
                        }, null)
                    }
                }
                refreshChatList()
                val summary = toChatSummary(res)
                scope.launch(Dispatchers.Main) { onResult(summary, null) }
            } else if (res is TdApi.Error) {
                scope.launch(Dispatchers.Main) { onResult(null, res.message) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null, "Yaratib bo‘lmadi") }
            }
        }
    }

    fun openSavedMessages(onReady: (ChatSummary?, String?) -> Unit) {
        val myId = _meInfo.value?.id ?: 0L
        if (myId == 0L) {
            scope.launch(Dispatchers.Main) { onReady(null, "Profil hali yuklanmadi") }
            return
        }
        client?.send(TdApi.CreatePrivateChat().apply {
            this.userId = myId
            this.force = false
        }) { res ->
            if (res is TdApi.Chat) {
                chatsCache[res.id] = res
                refreshChatList()
                val summary = toChatSummary(res).copy(title = "Saqlangan xabarlar")
                scope.launch(Dispatchers.Main) { onReady(summary, null) }
            } else if (res is TdApi.Error) {
                scope.launch(Dispatchers.Main) { onReady(null, res.message) }
            }
        }
    }

    fun updateChatTitleAndDescription(chatId: Long, newTitle: String, newDesc: String, onDone: (String) -> Unit) {
        val cleanTitle = newTitle.trim()
        if (cleanTitle.isBlank()) {
            scope.launch(Dispatchers.Main) { onDone("Nom bo‘sh bo‘lmasligi kerak") }
            return
        }
        client?.send(TdApi.SetChatTitle().apply {
            this.chatId = chatId
            this.title = cleanTitle
        }) { titleRes ->
            client?.send(TdApi.SetChatDescription().apply {
                this.chatId = chatId
                this.description = newDesc.trim()
            }) { descRes ->
                val msg = when {
                    titleRes is TdApi.Error -> "Nom xatosi: ${titleRes.message}"
                    descRes is TdApi.Error -> "Tavsif xatosi: ${descRes.message}"
                    else -> "Guruh/kanal ma’lumotlari yangilandi"
                }
                scope.launch(Dispatchers.Main) { onDone(msg) }
            }
        }
    }

    fun getOrCreateInviteLink(chatId: Long, onResult: (String?) -> Unit) {
        client?.send(TdApi.CreateChatInviteLink().apply {
            this.chatId = chatId
            this.name = ""
        }) { res ->
            val link = (res as? TdApi.ChatInviteLink)?.inviteLink?.takeIf { it.isNotBlank() }
            scope.launch(Dispatchers.Main) { onResult(link) }
        }
    }

    fun refreshStorageStats() {
        client?.send(TdApi.GetStorageStatisticsFast()) { res ->
            if (res is TdApi.StorageStatisticsFast) {
                val appCache = runCatching {
                    context.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                }.getOrDefault(0L)
                _storageBytes.value = res.filesSize + appCache
            }
        }
    }

    fun clearCache(onDone: ((Long) -> Unit)? = null) {
        runCatching {
            context.cacheDir.listFiles()?.forEach { f ->
                if (f.name != "tdlib") f.deleteRecursively()
            }
        }
        val opt = TdApi.OptimizeStorage().apply {
            size = 0
            ttl = 0
            count = 0
            immunityDelay = 0
        }
        client?.send(opt) {
            client?.send(TdApi.GetStorageStatisticsFast()) { res ->
                val newBytes = if (res is TdApi.StorageStatisticsFast) res.filesSize else 0L
                _storageBytes.value = newBytes
                scope.launch(Dispatchers.Main) { onDone?.invoke(newBytes) }
            }
        }
    }

    fun startStreamingUrl(fileId: Int, isVideo: Boolean): String {
        val f = latestFiles[fileId]
        val totalSize = f?.let { it.expectedSize.takeIf { s -> s > 0 } ?: it.size } ?: 0L
        val mime = if (isVideo) "video/mp4" else "audio/mpeg"
        return LocalStreamProxy.registerStream(
            StreamMeta(
                fileId = fileId,
                totalSize = totalSize,
                mimeType = mime,
                pathProvider = { id ->
                    latestFiles[id]?.local?.path?.takeIf { it.isNotBlank() }
                        ?: _fileStates.value[id]?.localPath
                },
                downloadedBytesProvider = { id ->
                    latestFiles[id]?.local?.downloadedSize ?: _fileStates.value[id]?.downloadedBytes ?: 0L
                },
                downloadedPrefixProvider = { id, offset ->
                    val c = client
                    if (c == null) 0L
                    else {
                        val latch = java.util.concurrent.CountDownLatch(1)
                        var prefix = 0L
                        c.send(TdApi.GetFileDownloadedPrefixSize(id, offset)) { res ->
                            if (res is TdApi.FileDownloadedPrefixSize) {
                                prefix = res.size
                            }
                            latch.countDown()
                        }
                        latch.await(250, java.util.concurrent.TimeUnit.MILLISECONDS)
                        prefix
                    }
                },
                isCompletedProvider = { id ->
                    latestFiles[id]?.local?.isDownloadingCompleted == true || _fileStates.value[id]?.isCompleted == true
                },
                requestDownloadAt = { id, offset, limit ->
                    val req = TdApi.DownloadFile().apply {
                        this.fileId = id
                        this.priority = 32
                        this.offset = offset
                        this.limit = limit
                        this.synchronous = false
                    }
                    client?.send(req, null)
                }
            )
        )
    }

    fun loadPrivacyRules(onResult: (Map<String, String>) -> Unit) {
        val settings = listOf(
            "Telefon raqami" to TdApi.UserPrivacySettingShowPhoneNumber(),
            "Oxirgi kirish" to TdApi.UserPrivacySettingShowStatus(),
            "Profil rasmi" to TdApi.UserPrivacySettingShowProfilePhoto(),
            "Qo‘ng‘iroqlar" to TdApi.UserPrivacySettingAllowCalls(),
            "Guruhlarga qo‘shish" to TdApi.UserPrivacySettingAllowChatInvites()
        )
        val result = linkedMapOf<String, String>()
        var remaining = settings.size
        settings.forEach { (label, settingObj) ->
            client?.send(TdApi.GetUserPrivacySettingRules(settingObj)) { res ->
                val value = if (res is TdApi.UserPrivacySettingRules) {
                    val firstName = res.rules.firstOrNull()?.javaClass?.simpleName.orEmpty()
                    when (firstName) {
                        "UserPrivacySettingRuleAllowAll" -> "Hamma"
                        "UserPrivacySettingRuleAllowContacts" -> "Kontaktlarim"
                        "UserPrivacySettingRuleRestrictAll", "UserPrivacySettingRuleDisallowAll" -> "Hech kim"
                        else -> "Kontaktlarim"
                    }
                } else {
                    "Noma’lum"
                }
                synchronized(result) {
                    result[label] = value
                    remaining--
                    if (remaining == 0) {
                        scope.launch(Dispatchers.Main) { onResult(result.toMap()) }
                    }
                }
            }
        }
    }

    fun setPrivacyRule(label: String, mode: String, onDone: (String) -> Unit) {
        val settingObj: TdApi.UserPrivacySetting = when (label) {
            "Telefon raqami" -> TdApi.UserPrivacySettingShowPhoneNumber()
            "Oxirgi kirish" -> TdApi.UserPrivacySettingShowStatus()
            "Profil rasmi" -> TdApi.UserPrivacySettingShowProfilePhoto()
            "Qo‘ng‘iroqlar" -> TdApi.UserPrivacySettingAllowCalls()
            else -> TdApi.UserPrivacySettingAllowChatInvites()
        }
        val rule: TdApi.UserPrivacySettingRule = when (mode) {
            "Hamma" -> TdApi.UserPrivacySettingRuleAllowAll()
            "Kontaktlarim" -> TdApi.UserPrivacySettingRuleAllowContacts()
            else -> runCatching {
                Class.forName("org.drinkless.tdlib.TdApi\$UserPrivacySettingRuleRestrictAll")
                    .getDeclaredConstructor().newInstance() as TdApi.UserPrivacySettingRule
            }.getOrElse {
                Class.forName("org.drinkless.tdlib.TdApi\$UserPrivacySettingRuleDisallowAll")
                    .getDeclaredConstructor().newInstance() as TdApi.UserPrivacySettingRule
            }
        }
        client?.send(TdApi.SetUserPrivacySettingRules(settingObj, TdApi.UserPrivacySettingRules(arrayOf(rule)))) { res ->
            val msg = if (res is TdApi.Ok) "$label: $mode qilib saqlandi" else "Saqlab bo‘lmadi"
            scope.launch(Dispatchers.Main) { onDone(msg) }
        }
    }

    fun loadActiveSessions(onResult: (List<Pair<Long, String>>) -> Unit) {
        client?.send(TdApi.GetActiveSessions()) { res ->
            val list = if (res is TdApi.Sessions) {
                res.sessions.map { s ->
                    val current = if (s.isCurrent) " (Joriy)" else ""
                    val loc = (readField(s, "location") as? String)?.takeIf { it.isNotBlank() }
                        ?: (readField(s, "country") as? String)?.takeIf { it.isNotBlank() }
                        ?: ""
                    val dev = (readField(s, "deviceModel") as? String) ?: ""
                    val app = (readField(s, "applicationName") as? String) ?: ""
                    val locPart = if (loc.isNotBlank()) " — $loc" else ""
                    s.id to "$dev, $app$locPart$current"
                }
            } else emptyList()
            scope.launch(Dispatchers.Main) { onResult(list) }
        }
    }

    fun terminateSession(sessionId: Long, onDone: (String) -> Unit) {
        client?.send(TdApi.TerminateSession(sessionId)) { res ->
            val msg = if (res is TdApi.Ok) "Seans yakunlandi" else "Yakunlab bo‘lmadi"
            scope.launch(Dispatchers.Main) { onDone(msg) }
        }
    }

    fun startTelegramCall(userId: Long, isVideo: Boolean) {
        if (userId == 0L) return
        lastOutgoingCallUserId = userId
        val peer = resolveUserDisplayName(userId)
        _activeCallStatus.value = "Chaqirilmoqda..."
        _callUiInfo.value = CallUiInfo(
            callId = 0,
            userId = userId,
            peerName = peer,
            isOutgoing = true,
            isVideo = isVideo,
            stateName = "CallStatePending",
            statusText = "Chaqirilmoqda..."
        )
        callTonePlayer.startDialingCue()
        runCatching {
            val proto = buildTdCallProtocol()
            val createCls = Class.forName("org.drinkless.tdlib.TdApi\$CreateCall")
            val req = createCls.getDeclaredConstructor().newInstance() as TdApi.Function<*>
            runCatching { createCls.getField("userId").setLong(req, userId) }
            runCatching { createCls.getField("protocol").set(req, proto) }
            runCatching { createCls.getField("isVideo").setBoolean(req, isVideo) }
            client?.send(req) { res ->
                if (res is TdApi.Error) {
                    callTonePlayer.stop()
                    callTonePlayer.playEnded(CallTonePlayer.EndTone.ERROR)
                    val msg = "Qo‘ng‘iroq xatoligi (${res.code}): ${res.message}"
                    NTgCallsEngine.lastLog = (NTgCallsEngine.lastLog + "\nCreateCall ERROR: $msg").takeLast(4000)
                    _activeCallStatus.value = msg
                    _activeCallId.value = 0
                    lastOutgoingCallUserId = 0L
                    _callUiInfo.value = _callUiInfo.value?.copy(
                        stateName = "CallStateError",
                        statusText = msg
                    )
                } else {
                    val cid = res?.let { readField(it, "id") as? Int } ?: 0
                    NTgCallsEngine.lastLog = (NTgCallsEngine.lastLog + "\nCreateCall OK cid=$cid").takeLast(4000)
                    if (cid != 0) {
                        _activeCallId.value = cid
                        _callUiInfo.value = _callUiInfo.value?.copy(callId = cid)
                    }
                }
            }
        }.onFailure { e ->
            callTonePlayer.stop()
            callTonePlayer.playEnded(CallTonePlayer.EndTone.ERROR)
            val msg = "Qo‘ng‘iroq xatoligi: ${e.javaClass.simpleName}: ${e.message}"
            NTgCallsEngine.lastLog = (NTgCallsEngine.lastLog + "\nCreateCall EXC: $msg").takeLast(4000)
            _activeCallStatus.value = msg
            lastOutgoingCallUserId = 0L
            _callUiInfo.value = _callUiInfo.value?.copy(
                stateName = "CallStateError",
                statusText = msg
            )
        }
    }

    fun acceptTelegramCall() {
        val cid = _callUiInfo.value?.callId ?: _activeCallId.value
        if (cid == 0) return
        callTonePlayer.stop()
        callTonePlayer.playConnectingCue()
        runCatching {
            val proto = buildTdCallProtocol()
            val cls = Class.forName("org.drinkless.tdlib.TdApi\$AcceptCall")
            val req = cls.getDeclaredConstructor().newInstance() as TdApi.Function<*>
            runCatching { cls.getField("callId").setInt(req, cid) }
            runCatching { cls.getField("protocol").set(req, proto) }
            client?.send(req) { res ->
                if (res is TdApi.Error) {
                    _activeCallStatus.value = "Qabul qilishda xatolik: ${res.message}"
                } else {
                    enterCallAudioMode()
                }
            }
        }.onFailure {
            _activeCallStatus.value = "Qo‘ng‘iroqni qabul qilish qo‘llab-quvvatlanmadi"
        }
    }

    fun sendCallSignalingData(callId: Int, data: ByteArray) {
        if (callId == 0 || data.isEmpty()) return
        runCatching {
            val cls = Class.forName("org.drinkless.tdlib.TdApi\$SendCallSignalingData")
            val req = cls.getDeclaredConstructor().newInstance() as TdApi.Function<*>
            runCatching { cls.getField("callId").setInt(req, callId) }
            runCatching { cls.getField("data").set(req, data) }
            client?.send(req, null)
        }
    }

    fun toggleCallMute() {
        val cur = _callUiInfo.value ?: return
        val nextMute = !cur.isMuted
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            am?.isMicrophoneMute = nextMute
        }
        ntgCallsEngine.setMuted(cur.callId, nextMute)
        _callUiInfo.value = cur.copy(isMuted = nextMute)
    }

    fun toggleCallSpeaker() {
        val cur = _callUiInfo.value ?: return
        val nextSpeaker = !cur.isSpeaker
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            @Suppress("DEPRECATION")
            am?.isSpeakerphoneOn = nextSpeaker
        }
        _callUiInfo.value = cur.copy(isSpeaker = nextSpeaker)
    }

    private fun enterCallAudioMode() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            am?.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
        }
    }

    private fun restoreAudioMode() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
            am?.isMicrophoneMute = false
            @Suppress("DEPRECATION")
            am?.isSpeakerphoneOn = false
            am?.mode = android.media.AudioManager.MODE_NORMAL
        }
    }

    fun discardTelegramCall() {
        val cid = _callUiInfo.value?.callId ?: _activeCallId.value
        callTonePlayer.stop()
        lastOutgoingCallUserId = 0L
        if (cid != 0) {
            ntgCallsEngine.stopCall(cid)
            runCatching {
                val cls = Class.forName("org.drinkless.tdlib.TdApi\$DiscardCall")
                val req = cls.getDeclaredConstructor().newInstance() as TdApi.Function<*>
                runCatching { cls.getField("callId").setInt(req, cid) }
                runCatching { cls.getField("isDisconnected").setBoolean(req, true) }
                client?.send(req, null)
            }
        }
        restoreAudioMode()
        _activeCallId.value = 0
        _activeCallStatus.value = null
        _callUiInfo.value = null
    }

    fun logOutCurrentAccount() {
        client?.send(TdApi.LogOut(), null)
    }

    fun switchAccount(slotId: String) {
        if (slotId == _activeSlot.value) return
        _activeSlot.value = slotId
        accPrefs.edit().putString("active_slot", slotId).apply()
        client?.send(TdApi.Close(), null)
    }

    fun addNewAccount(): Boolean {
        val list = _accounts.value
        if (list.size >= 10) return false
        val nextNum = (list.mapNotNull { it.slotId.removePrefix("account_").toIntOrNull() }.maxOrNull() ?: 1) + 1
        val newSlot = "account_$nextNum"
        saveAccounts(list + AccountInfo(newSlot, "Yangi hisob #$nextNum"))
        switchAccount(newSlot)
        return true
    }

    fun loadChats(limit: Int = 100) {
        client?.send(TdApi.LoadChats(TdApi.ChatListMain(), limit), null)
    }

    fun openChat(chatId: Long) {
        activeChatId = chatId
        _botPanel.value = BotPanelInfo()
        val chatObj = chatsCache[chatId]
        val existing = rawMessages[chatId]
        if (existing != null && existing.isNotEmpty()) {
            refreshActiveMessages(chatId)
            _isInitialHistoryReady.value = true
        } else if (chatObj?.lastMessage != null) {
            val seeded = rawMessages.getOrPut(chatId) { mutableListOf() }
            synchronized(seeded) {
                if (seeded.none { it.id == chatObj.lastMessage!!.id }) {
                    seeded.add(chatObj.lastMessage!!)
                }
            }
            refreshActiveMessages(chatId)
            _isInitialHistoryReady.value = true
        } else {
            _messages.value = emptyList()
            _isInitialHistoryReady.value = false
        }
        client?.send(TdApi.OpenChat(chatId), null)
        loadBotPanelInfo(chatId)
        val chat = chatsCache[chatId]
        val fromId = if (chat != null && chat.unreadCount > 0 && chat.lastReadInboxMessageId > 0L) chat.lastReadInboxMessageId else 0L
        val off = if (fromId > 0L) -25 else 0
        // 1) Darhol lokal bazadan o'qish (kutishsiz)
        fetchHistory(chatId, fromMessageId = 0L, offset = 0, autoContinue = false, markInitialReady = true, onlyLocal = true)
        if (fromId > 0L) {
            fetchHistory(chatId, fromMessageId = fromId, offset = off, autoContinue = false, markInitialReady = true, onlyLocal = true)
        }
        // 2) Parallel ravishda tarmoqdan yangilash
        fetchHistory(chatId, fromMessageId = fromId, offset = off, autoContinue = false, markInitialReady = true, onlyLocal = false)
    }

    private fun loadBotPanelInfo(chatId: Long) {
        val chat = chatsCache[chatId] ?: return
        val type = chat.type
        if (type is TdApi.ChatTypePrivate) {
            val u = usersCache[type.userId]
            if (u?.type is TdApi.UserTypeBot) {
                val uname = u.usernames?.editableUsername ?: ""
                _botPanel.value = _botPanel.value.copy(botUserId = type.userId, botUsername = uname)
                client?.send(TdApi.GetUserFullInfo(type.userId)) { res ->
                    if (res is TdApi.UserFullInfo && activeChatId == chatId) {
                        val bi = res.botInfo
                        val cmds = bi?.commands?.map { BotCommandItem("/" + it.command, it.description ?: "") } ?: emptyList()
                        val menuBtn = bi?.menuButton
                        val webText = runCatching {
                            menuBtn?.javaClass?.getField("text")?.get(menuBtn) as? String
                        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "Mini ilova"
                        val webUrl = runCatching {
                            menuBtn?.javaClass?.getField("url")?.get(menuBtn) as? String
                        }.getOrNull().orEmpty()
                        _botPanel.value = _botPanel.value.copy(
                            botUserId = type.userId,
                            botUsername = uname,
                            menuWebAppText = webText,
                            menuWebAppUrl = webUrl,
                            commands = cmds
                        )
                    }
                }
            }
        }
    }

    fun onAppForeground() {
        client?.send(TdApi.SetOption("online", TdApi.OptionValueBoolean(true)), null)
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager
        val isWifi = runCatching {
            val net = cm?.activeNetwork
            val caps = cm?.getNetworkCapabilities(net)
            caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) == true
        }.getOrDefault(false)
        val netType: TdApi.NetworkType = if (isWifi) TdApi.NetworkTypeWiFi() else TdApi.NetworkTypeMobile()
        client?.send(TdApi.SetNetworkType(TdApi.NetworkTypeNone())) {
            client?.send(TdApi.SetNetworkType(netType), null)
        }
        preloadTopChatsHistory(force = true)
    }

    fun preloadTopChatsHistory(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastGlobalPreloadMs < 30_000L) return
        lastGlobalPreloadMs = now
        val topChats = _chats.value.take(20)
        topChats.forEach { summary ->
            val prev = lastPreloadAt[summary.id] ?: 0L
            if (!force && now - prev < 60_000L) return@forEach
            lastPreloadAt[summary.id] = now
            client?.send(TdApi.GetChatHistory(summary.id, 0L, 0, 20, false)) { res ->
                if (res is TdApi.Messages && res.messages.isNotEmpty()) {
                    val list = rawMessages.getOrPut(summary.id) { mutableListOf() }
                    synchronized(list) {
                        res.messages.forEach { m ->
                            if (list.none { it.id == m.id }) list.add(m)
                        }
                        list.sortBy { it.date }
                    }
                    if (activeChatId == summary.id) {
                        refreshActiveMessages(summary.id)
                        _isInitialHistoryReady.value = true
                    }
                }
            }
        }
    }

    fun jumpToMessage(chatId: Long, messageId: Long, onReady: () -> Unit) {
        if (messageId == 0L) return
        client?.send(TdApi.GetChatHistory(chatId, messageId, -25, 50, false)) { hRes ->
            if (hRes is TdApi.Messages) {
                val list = rawMessages.getOrPut(chatId) { mutableListOf() }
                synchronized(list) {
                    hRes.messages.forEach { m ->
                        if (list.none { it.id == m.id }) list.add(m)
                    }
                    list.sortBy { it.date }
                }
                if (activeChatId == chatId) {
                    refreshActiveMessages(chatId)
                    scope.launch(Dispatchers.Main) { onReady() }
                }
            }
        }
    }

    fun closeChat() {
        activeChatId?.let { client?.send(TdApi.CloseChat(it), null) }
        activeChatId = null
        _messages.value = emptyList()
        _isInitialHistoryReady.value = false
        _botPanel.value = BotPanelInfo()
    }

    private fun formatChatMembers(members: Array<TdApi.ChatMember>, onMissingUserLoaded: () -> Unit): List<GroupMemberItem> {
        var requestedMissing = false
        val lines = members.mapNotNull { m ->
            val uid = (m.memberId as? TdApi.MessageSenderUser)?.userId ?: return@mapNotNull null
            val u = usersCache[uid]
            if (u == null) {
                if (!requestedMissing) {
                    requestedMissing = true
                    client?.send(TdApi.GetUser(uid)) { uRes ->
                        if (uRes is TdApi.User) {
                            usersCache[uRes.id] = uRes
                            onMissingUserLoaded()
                        }
                    }
                } else {
                    client?.send(TdApi.GetUser(uid), null)
                }
            }
            val name = if (u != null) {
                listOf(u.firstName, u.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Foydalanuvchi" }
            } else {
                "Foydalanuvchi $uid"
            }
            val role = when (m.status) {
                is TdApi.ChatMemberStatusCreator -> " (Egasi)"
                is TdApi.ChatMemberStatusAdministrator -> " (Admin)"
                else -> ""
            }
            val st = if (u != null) formatUserStatus(u.status) else ""
            val label = if (st.isNotBlank()) "$name$role — $st" else "$name$role"
            GroupMemberItem(userId = uid, displayName = label)
        }
        return lines
    }

    fun jumpToDate(chatId: Long, selectedUtcMillis: Long, onFound: (Long) -> Unit) {
        val endOfDaySec = ((selectedUtcMillis / 1000L) + 86399L).toInt()
        client?.send(TdApi.GetChatMessageByDate().apply {
            this.chatId = chatId
            this.date = endOfDaySec
        }) { res ->
            if (res is TdApi.Message) {
                rawMessages.remove(chatId)
                client?.send(TdApi.GetChatHistory(chatId, res.id, -25, 50, false)) { hRes ->
                    if (hRes is TdApi.Messages) {
                        val list = rawMessages.getOrPut(chatId) { mutableListOf() }
                        synchronized(list) {
                            hRes.messages.forEach { m ->
                                if (list.none { it.id == m.id }) list.add(m)
                            }
                            list.sortBy { it.date }
                        }
                        if (activeChatId == chatId) {
                            refreshActiveMessages(chatId)
                        }
                        scope.launch(Dispatchers.Main) { onFound(res.id) }
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) { onFound(0L) }
            }
        }
    }

    fun loadOlderMessages(chatId: Long) {
        val oldestId = rawMessages[chatId]?.let { synchronized(it) { it.minOfOrNull { m -> m.id } } } ?: 0L
        fetchHistory(chatId, fromMessageId = oldestId, offset = 0, autoContinue = false)
    }

    fun markChatReadUpToLatest(chatId: Long) {
        val list = rawMessages[chatId]?.let { synchronized(it) { it.map { m -> m.id }.toLongArray() } } ?: return
        if (list.isNotEmpty()) markMessagesRead(chatId, list)
    }

    fun fetchHistory(
        chatId: Long,
        fromMessageId: Long = 0L,
        offset: Int = 0,
        autoContinue: Boolean = false,
        markInitialReady: Boolean = false,
        onlyLocal: Boolean = false
    ) {
        client?.send(TdApi.GetChatHistory(chatId, fromMessageId, offset, 50, onlyLocal)) { res ->
            if (res is TdApi.Messages) {
                val list = rawMessages.getOrPut(chatId) { mutableListOf() }
                var totalSize = 0
                var oldestId = 0L
                synchronized(list) {
                    res.messages.forEach { m ->
                        if (list.none { it.id == m.id }) list.add(m)
                    }
                    list.sortBy { it.date }
                    totalSize = list.size
                    oldestId = list.minOfOrNull { it.id } ?: 0L
                }
                if (markInitialReady && res.messages.size <= 1 && fromMessageId != 0L) {
                    // TDLib birinchi so'rovda faqat lokal keshdan 1 ta xabar qaytarishi mumkin; tarmoqdan ham olamiz
                    fetchHistory(chatId, fromMessageId = fromMessageId, offset = offset, autoContinue = false, markInitialReady = false)
                }
                if (activeChatId == chatId) {
                    refreshActiveMessages(chatId)
                    if (markInitialReady) {
                        _isInitialHistoryReady.value = true
                    }
                }
                if (autoContinue && res.messages.isNotEmpty() && totalSize < 30 && oldestId != 0L) {
                    fetchHistory(chatId, fromMessageId = oldestId, offset = 0, autoContinue = false)
                }
            } else if (markInitialReady && activeChatId == chatId) {
                _isInitialHistoryReady.value = true
            }
        }
    }

    fun markMessagesRead(chatId: Long, messageIds: LongArray) {
        if (messageIds.isEmpty()) return
        client?.send(TdApi.ViewMessages(chatId, messageIds, null, true), null)
    }

    fun sendTextMessage(chatId: Long, text: String, replyToMessageId: Long = 0L) {
        if (text.isBlank()) return
        val content = TdApi.InputMessageText().apply {
            this.text = TdApi.FormattedText(text.trim(), null)
        }
        val replyTo = if (replyToMessageId != 0L) {
            TdApi.InputMessageReplyToMessage().apply {
                messageId = replyToMessageId
            }
        } else null
        client?.send(TdApi.SendMessage(chatId, null, replyTo, null, null, content)) { res ->
            if (res is TdApi.Ok || res is TdApi.Message) {
                _events.tryEmit(ChatEvent.OutgoingSent(chatId))
            }
        }
    }

    fun sendDocumentMessage(chatId: Long, filePath: String, replyToMessageId: Long = 0L) {
        val inputFile = TdApi.InputFileLocal(filePath)
        val content = TdApi.InputMessageDocument().apply {
            document = inputFile
        }
        val replyTo = if (replyToMessageId != 0L) {
            TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
        } else null
        client?.send(TdApi.SendMessage(chatId, null, replyTo, null, null, content)) { res ->
            if (res is TdApi.Message) {
                val (_, fObj) = extractMedia(res.content)
                _events.tryEmit(ChatEvent.OutgoingUploadStarted(chatId, fObj?.id))
            }
        }
    }

    fun sendVoiceMessage(chatId: Long, filePath: String, durationSeconds: Int, replyToMessageId: Long = 0L) {
        val inputFile = TdApi.InputFileLocal(filePath)
        val content = TdApi.InputMessageVoiceNote().apply {
            voiceNote = inputFile
            duration = durationSeconds
        }
        val replyTo = if (replyToMessageId != 0L) {
            TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
        } else null
        client?.send(TdApi.SendMessage(chatId, null, replyTo, null, null, content)) { res ->
            if (res is TdApi.Message) {
                val (_, fObj) = extractMedia(res.content)
                _events.tryEmit(ChatEvent.OutgoingUploadStarted(chatId, fObj?.id))
            }
        }
    }

    fun sendVideoNoteMessage(chatId: Long, filePath: String, durationSeconds: Int, replyToMessageId: Long = 0L) {
        val inputFile = TdApi.InputFileLocal(filePath)
        val content = TdApi.InputMessageVideoNote().apply {
            videoNote = inputFile
            duration = durationSeconds
            length = 360
        }
        val replyTo = if (replyToMessageId != 0L) {
            TdApi.InputMessageReplyToMessage().apply { messageId = replyToMessageId }
        } else null
        client?.send(TdApi.SendMessage(chatId, null, replyTo, null, null, content)) { res ->
            if (res is TdApi.Message) {
                val (_, fObj) = extractMedia(res.content)
                _events.tryEmit(ChatEvent.OutgoingUploadStarted(chatId, fObj?.id))
            }
        }
    }

    fun markChatsAsRead(targetChats: List<ChatSummary>) {
        targetChats.filter { it.unreadCount > 0 }.forEach { ch ->
            val msgId = ch.lastMessageId.takeIf { it != 0L } ?: chatsCache[ch.id]?.lastMessage?.id ?: 0L
            if (msgId != 0L) {
                client?.send(TdApi.ViewMessages(ch.id, longArrayOf(msgId), null, true), null)
            }
        }
    }

    fun forwardMessage(fromChatId: Long, messageId: Long, toChatId: Long, withoutAuthor: Boolean) {
        forwardMessages(fromChatId, listOf(messageId), listOf(toChatId), withoutAuthor, false)
    }

    private fun stripLinksFromText(input: String): String {
        if (input.isBlank()) return ""
        var cleaned = android.util.Patterns.WEB_URL.matcher(input).replaceAll("")
        cleaned = cleaned.replace(Regex("@[A-Za-z0-9_]{3,}"), "")
        cleaned = cleaned.replace(Regex("[ 	]{2,}"), " ").trim()
        return cleaned
    }

    fun forwardMessages(
        fromChatId: Long,
        messageIds: List<Long>,
        toChatIds: List<Long>,
        withoutAuthor: Boolean,
        stripLinks: Boolean
    ) {
        if (messageIds.isEmpty() || toChatIds.isEmpty()) return
        if (!(withoutAuthor && stripLinks)) {
            val idsArray = messageIds.toLongArray()
            for (toId in toChatIds) {
                client?.send(
                    TdApi.ForwardMessages(
                        toId,
                        null,
                        fromChatId,
                        idsArray,
                        null,
                        withoutAuthor,
                        false
                    ),
                    null
                )
            }
            return
        }

        val sourceMsgs = rawMessages[fromChatId]?.let { synchronized(it) { it.toList() } } ?: emptyList()
        val msgMap = sourceMsgs.associateBy { it.id }
        for (toId in toChatIds) {
            for (mid in messageIds) {
                val m = msgMap[mid]
                if (m == null) {
                    client?.send(TdApi.ForwardMessages(toId, null, fromChatId, longArrayOf(mid), null, true, false), null)
                    continue
                }
                val content: TdApi.InputMessageContent? = when (val c = m.content) {
                    is TdApi.MessageText -> {
                        val cleaned = stripLinksFromText(c.text.text)
                        if (cleaned.isNotBlank()) TdApi.InputMessageText().apply {
                            text = TdApi.FormattedText(cleaned, null)
                        } else null
                    }
                    is TdApi.MessagePhoto -> {
                        val fid = c.photo.sizes.lastOrNull()?.photo?.id
                        if (fid != null) TdApi.InputMessagePhoto().apply {
                            photo = TdApi.InputFileId(fid)
                            caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                        } else null
                    }
                    is TdApi.MessageVideo -> TdApi.InputMessageVideo().apply {
                        video = TdApi.InputFileId(c.video.video.id)
                        caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                    }
                    is TdApi.MessageAudio -> TdApi.InputMessageAudio().apply {
                        audio = TdApi.InputFileId(c.audio.audio.id)
                        caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                    }
                    is TdApi.MessageDocument -> TdApi.InputMessageDocument().apply {
                        document = TdApi.InputFileId(c.document.document.id)
                        caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                    }
                    is TdApi.MessageVoiceNote -> TdApi.InputMessageVoiceNote().apply {
                        voiceNote = TdApi.InputFileId(c.voiceNote.voice.id)
                        caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                    }
                    is TdApi.MessageAnimation -> TdApi.InputMessageAnimation().apply {
                        animation = TdApi.InputFileId(c.animation.animation.id)
                        caption = TdApi.FormattedText(stripLinksFromText(c.caption.text), null)
                    }
                    else -> null
                }
                if (content != null) {
                    client?.send(TdApi.SendMessage(toId, null, null, null, null, content), null)
                } else {
                    client?.send(TdApi.ForwardMessages(toId, null, fromChatId, longArrayOf(mid), null, true, false), null)
                }
            }
        }
    }

    fun votePoll(chatId: Long, messageId: Long, optionIndex: Int, retract: Boolean = false) {
        val ids = if (retract) intArrayOf() else intArrayOf(optionIndex)
        client?.send(TdApi.SetPollAnswer(chatId, messageId, ids), null)
    }

    fun sendPoll(chatId: Long, questionText: String, optionTexts: List<String>) {
        if (questionText.isBlank() || optionTexts.size < 2) return
        val content = TdApi.InputMessagePoll().apply {
            question = TdApi.FormattedText(questionText.trim(), null)
            options = optionTexts.map { TdApi.InputPollOption(TdApi.FormattedText(it.trim(), null), null) }.toTypedArray()
            isAnonymous = true
            type = TdApi.InputPollTypeRegular()
        }
        client?.send(TdApi.SendMessage(chatId, null, null, null, null, content)) { res ->
            if (res is TdApi.Ok || res is TdApi.Message) {
                _events.tryEmit(ChatEvent.OutgoingSent(chatId))
            }
        }
    }

    fun editMessageText(chatId: Long, messageId: Long, newText: String) {
        if (newText.isBlank()) return
        val content = TdApi.InputMessageText().apply {
            text = TdApi.FormattedText(newText.trim(), null)
        }
        client?.send(TdApi.EditMessageText(chatId, messageId, null, content), null)
    }

    fun pinMessage(chatId: Long, messageId: Long) {
        client?.send(TdApi.PinChatMessage(chatId, messageId, false, false), null)
    }

    fun addReaction(chatId: Long, messageId: Long, emoji: String) {
        client?.send(
            TdApi.AddMessageReaction(chatId, messageId, TdApi.ReactionTypeEmoji(emoji), false, false),
            null
        )
    }

    fun joinChat(chatId: Long, onDone: (String) -> Unit) {
        client?.send(TdApi.JoinChat(chatId)) { res ->
            val msg = if (res is TdApi.Error) "Xatolik: ${res.message}" else "Muvaffaqiyatli qo‘shildingiz"
            scope.launch(Dispatchers.Main) { onDone(msg) }
        }
    }

    fun deleteMessage(chatId: Long, messageId: Long, revoke: Boolean = true, onResult: ((String?) -> Unit)? = null) {
        client?.send(TdApi.DeleteMessages(chatId, longArrayOf(messageId), revoke)) { res ->
            if (res is TdApi.Ok) {
                rawMessages[chatId]?.let { list ->
                    synchronized(list) { list.removeAll { it.id == messageId } }
                }
                if (activeChatId == chatId) refreshActiveMessages(chatId)
                scope.launch(Dispatchers.Main) {
                    onResult?.invoke(if (revoke) "Xabar ikkala tomon uchun o‘chirildi" else "Xabar faqat siz uchun o‘chirildi")
                }
            } else {
                val err = (res as? TdApi.Error)?.message ?: "Xabarni o‘chirib bo‘lmadi"
                scope.launch(Dispatchers.Main) { onResult?.invoke("O‘chirib bo‘lmadi: $err") }
            }
        }
    }

    fun toggleMuteChat(chatId: Long, currentlyMuted: Boolean) {
        val current = chatsCache[chatId]?.notificationSettings ?: TdApi.ChatNotificationSettings()
        val updated = TdApi.ChatNotificationSettings().apply {
            useDefaultMuteFor = false
            muteFor = if (currentlyMuted) 0 else 2_000_000_000
            useDefaultSound = current.useDefaultSound
            soundId = current.soundId
            useDefaultShowPreview = current.useDefaultShowPreview
            showPreview = current.showPreview
            useDefaultDisablePinnedMessageNotifications = current.useDefaultDisablePinnedMessageNotifications
            disablePinnedMessageNotifications = current.disablePinnedMessageNotifications
            useDefaultDisableMentionNotifications = current.useDefaultDisableMentionNotifications
            disableMentionNotifications = current.disableMentionNotifications
        }
        client?.send(TdApi.SetChatNotificationSettings(chatId, updated), null)
    }

    fun clearChatHistory(chatId: Long) {
        client?.send(TdApi.DeleteChatHistory(chatId, false, false)) {
            rawMessages[chatId]?.clear()
            if (activeChatId == chatId) refreshActiveMessages(chatId)
        }
    }

    fun saveTelegramContact(
        userId: Long,
        phone: String,
        firstName: String,
        lastName: String,
        onDone: (String) -> Unit
    ) {
        val cleanFirst = firstName.trim().ifBlank { phone.trim() }
        val cleanLast = lastName.trim()
        val cleanPhone = phone.trim()
        if (userId != 0L) {
            val req = TdApi.AddContact()
            runCatching {
                req.javaClass.getField("userId").setLong(req, userId)
            }
            runCatching {
                req.javaClass.getField("sharePhoneNumber").setBoolean(req, true)
            }
            runCatching {
                val cField = req.javaClass.getField("contact")
                val cType = cField.type
                val cObj = cType.getDeclaredConstructor().newInstance()
                runCatching { cType.getField("phoneNumber").set(cObj, cleanPhone) }
                runCatching { cType.getField("firstName").set(cObj, cleanFirst) }
                runCatching { cType.getField("lastName").set(cObj, cleanLast) }
                runCatching { cType.getField("userId").setLong(cObj, userId) }
                cField.set(req, cObj)
            }
            client?.send(req) { res ->
                if (res is TdApi.Ok) {
                    client?.send(TdApi.GetUser(userId)) { uRes ->
                        if (uRes is TdApi.User) usersCache[uRes.id] = uRes
                    }
                    _chatDetails.value = _chatDetails.value?.copy(
                        isContact = true,
                        firstName = cleanFirst,
                        lastName = cleanLast,
                        phone = cleanPhone
                    )
                    scope.launch(Dispatchers.Main) { onDone("Kontakt Telegramga saqlandi") }
                } else {
                    val err = (res as? TdApi.Error)?.message ?: "Saqlab bo‘lmadi"
                    scope.launch(Dispatchers.Main) { onDone("Xatolik: $err") }
                }
            }
        } else if (cleanPhone.isNotBlank()) {
            val imp = TdApi.ImportedContact(
                cleanPhone,
                cleanFirst,
                cleanLast,
                TdApi.FormattedText("", null)
            )
            client?.send(TdApi.ImportContacts(arrayOf(imp))) { res ->
                val ok = res is TdApi.ImportedContacts && (res.userIds?.any { it != 0L } == true)
                scope.launch(Dispatchers.Main) {
                    onDone(if (ok) "Kontakt Telegramga saqlandi" else "Raqam Telegramda topilmadi")
                }
            }
        } else {
            scope.launch(Dispatchers.Main) { onDone("Telefon raqami kiritilmadi") }
        }
    }

    fun removeTelegramContact(userId: Long, onDone: (String) -> Unit) {
        if (userId == 0L) return
        client?.send(TdApi.RemoveContacts(longArrayOf(userId))) { res ->
            if (res is TdApi.Ok) {
                client?.send(TdApi.GetUser(userId)) { uRes ->
                    if (uRes is TdApi.User) usersCache[uRes.id] = uRes
                }
                _chatDetails.value = _chatDetails.value?.copy(isContact = false)
                scope.launch(Dispatchers.Main) { onDone("Kontakt Telegramdan o‘chirildi") }
            } else {
                val err = (res as? TdApi.Error)?.message ?: "O‘chirib bo‘lmadi"
                scope.launch(Dispatchers.Main) { onDone("Xatolik: $err") }
            }
        }
    }

    fun openChatByPhone(phone: String, onResult: (ChatSummary?, String?) -> Unit) {
        val clean = phone.replace(Regex("[^+0-9]"), "")
        if (clean.isBlank()) {
            scope.launch(Dispatchers.Main) { onResult(null, "Noto‘g‘ri raqam") }
            return
        }
        client?.send(TdApi.SearchUserByPhoneNumber().apply {
            this.phoneNumber = clean
            this.onlyLocal = false
        }) { res ->
            if (res is TdApi.User) {
                usersCache[res.id] = res
                client?.send(TdApi.CreatePrivateChat().apply {
                    this.userId = res.id
                    this.force = false
                }) { cRes ->
                    if (cRes is TdApi.Chat) {
                        chatsCache[cRes.id] = cRes
                        refreshChatList()
                        val summary = toChatSummary(cRes)
                        scope.launch(Dispatchers.Main) { onResult(summary, null) }
                    } else {
                        scope.launch(Dispatchers.Main) { onResult(null, "Chatni ochib bo‘lmadi") }
                    }
                }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null, "Bu raqam Telegramda topilmadi") }
            }
        }
    }

    fun openPrivateChatByUserId(userId: Long, onResult: (ChatSummary?, String?) -> Unit) {
        if (userId == 0L) {
            scope.launch(Dispatchers.Main) { onResult(null, "Foydalanuvchi topilmadi") }
            return
        }
        client?.send(TdApi.CreatePrivateChat().apply {
            this.userId = userId
            this.force = false
        }) { cRes ->
            if (cRes is TdApi.Chat) {
                chatsCache[cRes.id] = cRes
                refreshChatList()
                val summary = toChatSummary(cRes)
                scope.launch(Dispatchers.Main) { onResult(summary, null) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null, "Shaxsiy chatni ochib bo‘lmadi") }
            }
        }
    }

    fun deleteOrLeaveChat(chatId: Long, isGroupOrChannel: Boolean, onDone: () -> Unit) {
        if (isGroupOrChannel) {
            client?.send(TdApi.LeaveChat(chatId)) {
                scope.launch(Dispatchers.Main) { onDone() }
            }
        } else {
            client?.send(TdApi.DeleteChatHistory(chatId, true, false)) {
                scope.launch(Dispatchers.Main) { onDone() }
            }
        }
    }

    fun loadChatDetails(chatId: Long, summary: ChatSummary) {
        val chat = chatsCache[chatId]
        val callId = chat?.videoChat?.groupCallId ?: 0
        val hasVideoChat = callId != 0
        val chatType = chat?.type
        val canInvite: Boolean = if (chatType is TdApi.ChatTypeBasicGroup) {
            chat.permissions.canInviteUsers
        } else if (chatType is TdApi.ChatTypeSupergroup) {
            val st = supergroupsCache[chatType.supergroupId]?.status
            if (st is TdApi.ChatMemberStatusCreator) {
                true
            } else if (st is TdApi.ChatMemberStatusAdministrator) {
                st.rights.canInviteUsers
            } else {
                !chatType.isChannel && chat.permissions.canInviteUsers
            }
        } else {
            false
        }
        var details = ChatDetailsInfo(
            chatId = chatId,
            title = summary.title,
            subtitle = summary.subtitleText,
            phone = "",
            username = "",
            bio = "",
            inviteLink = "",
            hasActiveVideoChat = hasVideoChat,
            groupCallId = callId,
            canAddMembers = canInvite,
            photoCount = 0,
            videoCount = 0,
            fileCount = 0,
            audioCount = 0,
            linkCount = 0,
            voiceCount = 0
        )

        when (val type = chat?.type) {
            is TdApi.ChatTypePrivate -> {
                val u = usersCache[type.userId]
                details = details.copy(
                    userId = type.userId,
                    isContact = u?.isContact == true,
                    firstName = u?.firstName ?: "",
                    lastName = u?.lastName ?: "",
                    phone = u?.phoneNumber?.takeIf { it.isNotBlank() }?.let { "+$it" } ?: "",
                    username = u?.usernames?.editableUsername?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: ""
                )
                _chatDetails.value = details
                client?.send(TdApi.GetUserFullInfo(type.userId)) { res ->
                    if (res is TdApi.UserFullInfo) {
                        _chatDetails.value = (_chatDetails.value ?: details).copy(
                            bio = res.bio?.text ?: ""
                        )
                    }
                }
            }
            is TdApi.ChatTypeBasicGroup -> {
                _chatDetails.value = details
                client?.send(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) { res ->
                    if (res is TdApi.BasicGroupFullInfo) {
                        val memberLines = formatChatMembers(res.members ?: emptyArray()) {
                            client?.send(TdApi.GetBasicGroupFullInfo(type.basicGroupId)) { r2 ->
                                if (r2 is TdApi.BasicGroupFullInfo) {
                                    val updated = formatChatMembers(r2.members ?: emptyArray()) {}
                                    _chatDetails.value = (_chatDetails.value ?: details).copy(members = updated)
                                }
                            }
                        }
                        _chatDetails.value = (_chatDetails.value ?: details).copy(
                            bio = res.description ?: "",
                            inviteLink = res.inviteLink?.inviteLink ?: "",
                            members = memberLines
                        )
                    }
                }
            }
            is TdApi.ChatTypeSupergroup -> {
                val sg = supergroupsCache[type.supergroupId]
                details = details.copy(
                    username = sg?.usernames?.editableUsername?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: ""
                )
                _chatDetails.value = details
                client?.send(TdApi.GetSupergroupFullInfo(type.supergroupId)) { res ->
                    if (res is TdApi.SupergroupFullInfo) {
                        _chatDetails.value = (_chatDetails.value ?: details).copy(
                            bio = res.description ?: "",
                            inviteLink = res.inviteLink?.inviteLink ?: ""
                        )
                    }
                }
                if (!type.isChannel) {
                    val mReq = TdApi.GetSupergroupMembers().apply {
                        this.supergroupId = type.supergroupId
                        this.filter = TdApi.SupergroupMembersFilterRecent()
                        this.offset = 0
                        this.limit = 100
                    }
                    client?.send(mReq) { mRes ->
                        if (mRes is TdApi.ChatMembers) {
                            val memberLines = formatChatMembers(mRes.members ?: emptyArray()) {
                                val updated = formatChatMembers(mRes.members ?: emptyArray()) {}
                                _chatDetails.value = (_chatDetails.value ?: details).copy(members = updated)
                            }
                            _chatDetails.value = (_chatDetails.value ?: details).copy(members = memberLines)
                        }
                    }
                }
            }
            else -> _chatDetails.value = details
        }

        fun fetchCount(filter: TdApi.SearchMessagesFilter, applyCount: (ChatDetailsInfo, Int) -> ChatDetailsInfo) {
            val req = TdApi.GetChatMessageCount().apply {
                this.chatId = chatId
                this.filter = filter
                this.returnLocal = false
            }
            client?.send(req) { res ->
                if (res is TdApi.Count) {
                    _chatDetails.value = (_chatDetails.value ?: details).let { applyCount(it, res.count) }
                }
            }
        }

        fetchCount(TdApi.SearchMessagesFilterPhoto()) { d, c -> d.copy(photoCount = c) }
        fetchCount(TdApi.SearchMessagesFilterVideo()) { d, c -> d.copy(videoCount = c) }
        fetchCount(TdApi.SearchMessagesFilterDocument()) { d, c -> d.copy(fileCount = c) }
        fetchCount(TdApi.SearchMessagesFilterAudio()) { d, c -> d.copy(audioCount = c) }
        fetchCount(TdApi.SearchMessagesFilterUrl()) { d, c -> d.copy(linkCount = c) }
        fetchCount(TdApi.SearchMessagesFilterVoiceNote()) { d, c -> d.copy(voiceCount = c) }
    }

    fun clearChatDetails() {
        _chatDetails.value = null
    }

    fun searchGlobal(
        query: String,
        onChatsResult: (List<ChatSummary>) -> Unit,
        onMessagesResult: (List<Pair<ChatSummary, String>>) -> Unit
    ) {
        val q = query.trim()
        if (q.isBlank()) {
            onChatsResult(emptyList())
            onMessagesResult(emptyList())
            return
        }
        val foundChatMap = LinkedHashMap<Long, ChatSummary>()
        _chats.value.filter {
            it.title.contains(q, ignoreCase = true) ||
                it.subtitleText.contains(q, ignoreCase = true) ||
                it.lastMessageText.contains(q, ignoreCase = true)
        }.forEach { foundChatMap[it.id] = it }
        scope.launch(Dispatchers.Main) { onChatsResult(foundChatMap.values.toList()) }

        fun addChatById(cid: Long) {
            val cached = _chats.value.firstOrNull { it.id == cid }
            if (cached != null) {
                synchronized(foundChatMap) { foundChatMap[cid] = cached }
                scope.launch(Dispatchers.Main) {
                    val snap = synchronized(foundChatMap) { foundChatMap.values.toList() }
                    onChatsResult(snap)
                }
            } else {
                client?.send(TdApi.GetChat(cid)) { cRes ->
                    if (cRes is TdApi.Chat) {
                        chatsCache[cRes.id] = cRes
                        val t = cRes.type
                        val isPriv = t is TdApi.ChatTypePrivate
                        val isCh = (t as? TdApi.ChatTypeSupergroup)?.isChannel == true
                        val isGrp = (t is TdApi.ChatTypeBasicGroup) || (t is TdApi.ChatTypeSupergroup && !t.isChannel)
                        val summary = ChatSummary(
                            id = cRes.id,
                            title = cRes.title.ifBlank { "Nomsiz chat" },
                            lastMessageText = cRes.lastMessage?.let { describeContentShort(it.content) } ?: "",
                            unreadCount = cRes.unreadCount,
                            order = 0L,
                            isPrivate = isPriv && !(t is TdApi.ChatTypePrivate && usersCache[t.userId]?.type is TdApi.UserTypeBot),
                            isGroup = isGrp,
                            isChannel = isCh,
                            isBot = (t is TdApi.ChatTypePrivate && usersCache[t.userId]?.type is TdApi.UserTypeBot),
                            canSendMessages = !isCh,
                            lastReadInboxMessageId = cRes.lastReadInboxMessageId,
                            lastMessageId = cRes.lastMessage?.id ?: 0L,
                            subtitleText = if (isCh) "Kanal" else if (isGrp) "Guruh" else "Chat",
                            isMuted = cRes.notificationSettings.muteFor > 0,
                            isMember = cRes.positions.isNotEmpty()
                        )
                        synchronized(foundChatMap) { foundChatMap[cRes.id] = summary }
                        scope.launch(Dispatchers.Main) {
                            val snap = synchronized(foundChatMap) { foundChatMap.values.toList() }
                            onChatsResult(snap)
                        }
                    }
                }
            }
        }

        client?.send(TdApi.SearchChatsOnServer(q, 20)) { res ->
            if (res is TdApi.Chats) {
                val ids = res.chatIds ?: LongArray(0)
                for (cid in ids) addChatById(cid)
            }
        }
        client?.send(TdApi.SearchPublicChats(q)) { res ->
            if (res is TdApi.Chats) {
                val ids = res.chatIds ?: LongArray(0)
                for (cid in ids) addChatById(cid)
            }
        }

        val msgReq = TdApi.SearchMessages().apply {
            this.query = q
            this.limit = 20
        }
        client?.send(msgReq) { res ->
            if (res is TdApi.FoundMessages) {
                val hits = mutableListOf<Pair<ChatSummary, String>>()
                val msgs = res.messages ?: emptyArray()
                for (m in msgs) {
                    val chatObj = _chats.value.firstOrNull { it.id == m.chatId }
                        ?: chatsCache[m.chatId]?.let { c ->
                            ChatSummary(
                                id = c.id,
                                title = c.title.ifBlank { "Chat" },
                                lastMessageText = "",
                                unreadCount = c.unreadCount,
                                order = 0L,
                                isPrivate = c.type is TdApi.ChatTypePrivate,
                                isGroup = c.type is TdApi.ChatTypeBasicGroup,
                                isChannel = (c.type as? TdApi.ChatTypeSupergroup)?.isChannel == true,
                                isBot = false,
                                canSendMessages = true,
                                lastReadInboxMessageId = c.lastReadInboxMessageId,
                                lastMessageId = c.lastMessage?.id ?: 0L,
                                subtitleText = "",
                                isMuted = false
                            )
                        }
                    if (chatObj != null) {
                        val txt = extractText(m.content).ifBlank { describeContentShort(m.content) }
                        if (txt.isNotBlank()) hits.add(Pair(chatObj, txt))
                    }
                }
                scope.launch(Dispatchers.Main) { onMessagesResult(hits) }
            }
        }
    }

    fun searchSharedMedia(chatId: Long, filter: TdApi.SearchMessagesFilter, onResult: (List<ChatMessageItem>) -> Unit) {
        val req = TdApi.SearchChatMessages().apply {
            this.chatId = chatId
            this.query = ""
            this.limit = 40
            this.filter = filter
        }
        client?.send(req) { res ->
            if (res is TdApi.FoundChatMessages) {
                val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                val items = res.messages.map { m ->
                    val (mediaLabel, fileObj) = extractMedia(m.content)
                    val fileId = fileObj?.id
                    val fileState = fileId?.let { _fileStates.value[it] }
                    val isDownloaded = fileState?.isCompleted ?: (fileObj?.local?.isDownloadingCompleted == true)
                    val progress = fileState?.percent ?: if (isDownloaded) 100 else 0
                    val localPath = fileState?.localPath?.takeIf { it.isNotBlank() }
                        ?: fileObj?.local?.path?.takeIf { it.isNotBlank() }
                    ChatMessageItem(
                        id = m.id,
                        chatId = m.chatId,
                        senderName = if (m.isOutgoing) "Siz" else resolveSenderName(m.senderId),
                        senderUserId = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L,
                        isOutgoing = m.isOutgoing,
                        isRead = false,
                        timeText = sdf.format(Date(m.date * 1000L)),
                        text = extractText(m.content),
                        mediaTypeLabel = mediaLabel,
                        fileId = fileId,
                        localFilePath = localPath,
                        isDownloaded = isDownloaded,
                        downloadProgress = progress,
                        fileSizeBytes = fileObj?.let { it.size.takeIf { s -> s > 0L } ?: it.expectedSize } ?: 0L,
                        reactionSummary = null,
                        commentCount = 0,
                        canGetComments = false,
                        canBeDeleted = false,
                        links = extractLinks(m)
                    )
                }
                scope.launch(Dispatchers.Main) { onResult(items) }
            }
        }
    }

    fun loadGroupCallDetails(groupCallId: Int, onResult: (String) -> Unit) {
        client?.send(TdApi.GetGroupCall(groupCallId)) { res ->
            if (res is TdApi.GroupCall) {
                client?.send(TdApi.LoadGroupCallParticipants(groupCallId, 30), null)
                val title = res.title?.ifBlank { "Videochat" } ?: "Videochat"
                val info = "$title — Ishtirokchilar soni: ${res.participantCount}. (Eslatma: jonli ovozli WebRTC qo‘ng‘iroqqa ulanish keyingi versiyada qo‘shiladi)"
                scope.launch(Dispatchers.Main) { onResult(info) }
            }
        }
    }

    fun loadContactsForInvite(onResult: (List<Pair<Long, String>>) -> Unit) {
        client?.send(TdApi.GetContacts()) { res ->
            if (res is TdApi.Users) {
                val list = mutableListOf<Pair<Long, String>>()
                val ids = res.userIds ?: LongArray(0)
                for (uid in ids) {
                    val u = usersCache[uid]
                    if (u != null) {
                        val name = listOf(u.firstName, u.lastName).filter { it.isNotBlank() }.joinToString(" ")
                        list.add(Pair(uid, name.ifBlank { "Foydalanuvchi $uid" }))
                    } else {
                        client?.send(TdApi.GetUser(uid), null)
                    }
                }
                scope.launch(Dispatchers.Main) { onResult(list) }
            }
        }
    }

    fun openWebAppUrl(chatId: Long, botUserId: Long, rawUrl: String, onReady: (String) -> Unit) {
        val targetBotId = if (botUserId != 0L) botUserId else {
            val t = chatsCache[chatId]?.type
            if (t is TdApi.ChatTypePrivate) t.userId else 0L
        }
        if (targetBotId == 0L || rawUrl.isBlank()) {
            scope.launch(Dispatchers.Main) { onReady(rawUrl) }
            return
        }
        val req = TdApi.OpenWebApp().apply {
            this.chatId = chatId
            this.botUserId = targetBotId
            this.url = rawUrl
        }
        runCatching {
            val paramsClass = Class.forName("org.drinkless.tdlib.TdApi\$WebAppOpenParameters")
            val paramsObj = paramsClass.getDeclaredConstructor().newInstance()
            req.javaClass.getField("parameters").set(req, paramsObj)
        }
        runCatching {
            req.javaClass.getField("applicationName").set(req, "ochilgram")
        }
        client?.send(req) { res ->
            val finalUrl = if (res is TdApi.WebAppInfo && !res.url.isNullOrBlank()) res.url else rawUrl
            scope.launch(Dispatchers.Main) { onReady(finalUrl) }
        }
    }

    fun sendMyContact(chatId: Long) {
        val me = _meInfo.value ?: return
        val contact = TdApi.Contact().apply {
            phoneNumber = me.phoneNumber ?: ""
            firstName = me.firstName ?: ""
            lastName = me.lastName ?: ""
            userId = me.id
        }
        val content = TdApi.InputMessageContact().apply {
            this.contact = contact
        }
        client?.send(TdApi.SendMessage(chatId, null, null, null, null, content)) { res ->
            if (res is TdApi.Ok || res is TdApi.Message) {
                _events.tryEmit(ChatEvent.OutgoingSent(chatId))
            }
        }
    }

    fun clickCallbackButton(chatId: Long, messageId: Long, data: ByteArray, onResult: (String?, String?) -> Unit) {
        val payload = TdApi.CallbackQueryPayloadData(data)
        client?.send(TdApi.GetCallbackQueryAnswer(chatId, messageId, payload)) { res ->
            if (res is TdApi.CallbackQueryAnswer) {
                val msgText = res.text?.takeIf { it.isNotBlank() }
                val resUrl = res.url?.takeIf { it.isNotBlank() }
                scope.launch(Dispatchers.Main) { onResult(msgText, resUrl) }
            } else if (res is TdApi.Error) {
                client?.send(TdApi.GetMessage(chatId, messageId)) { mRes ->
                    if (mRes is TdApi.Message) {
                        rawMessages[chatId]?.let { list ->
                            synchronized(list) {
                                list.removeAll { it.id == mRes.id }
                                list.add(mRes)
                                list.sortBy { it.date }
                            }
                        }
                        if (activeChatId == chatId) {
                            refreshActiveMessages(chatId)
                        }
                    }
                }
                scope.launch(Dispatchers.Main) { onResult("Xatolik: ${res.message}", null) }
            }
        }
    }

    fun syncDeviceContacts(onDone: (String) -> Unit) {
        scope.launch {
            val imported = mutableListOf<TdApi.ImportedContact>()
            runCatching {
                val cursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    ),
                    null,
                    null,
                    null
                )
                cursor?.use { c ->
                    val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                    val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                    val seen = HashSet<String>()
                    while (c.moveToNext() && imported.size < 500) {
                        val rawNum = if (numIdx >= 0) c.getString(numIdx) ?: "" else ""
                        val cleanNum = rawNum.replace(Regex("[^+0-9]"), "")
                        if (cleanNum.length >= 7 && seen.add(cleanNum)) {
                            val name = if (nameIdx >= 0) c.getString(nameIdx) ?: "Kontakt" else "Kontakt"
                            val contact = TdApi.ImportedContact(
                                cleanNum,
                                name,
                                "",
                                TdApi.FormattedText("", null)
                            )
                            imported.add(contact)
                        }
                    }
                }
            }
            if (imported.isEmpty()) {
                scope.launch(Dispatchers.Main) { onDone("Qurilmada mos kontaktlar topilmadi") }
                return@launch
            }
            client?.send(TdApi.ImportContacts(imported.toTypedArray())) { res ->
                val msg = if (res is TdApi.ImportedContacts) {
                    "Kontaktlar sinxronlandi: ${imported.size} ta"
                } else {
                    "Kontaktlarni sinxronlash yakunlandi"
                }
                scope.launch(Dispatchers.Main) { onDone(msg) }
            }
        }
    }

    fun addMemberToChat(chatId: Long, userId: Long, onDone: (String) -> Unit) {
        val req = TdApi.AddChatMember().apply {
            this.chatId = chatId
            this.userId = userId
            this.forwardLimit = 50
        }
        client?.send(req) { res ->
            val msg = if (res is TdApi.Error) "Xatolik: ${res.message}" else "A’zo muvaffaqiyatli qo‘shildi"
            scope.launch(Dispatchers.Main) { onDone(msg) }
        }
    }

    fun searchMessagesInChat(chatId: Long, query: String, onResult: (List<String>) -> Unit) {
        if (query.isBlank()) return
        client?.send(TdApi.SearchChatMessages(chatId, null, query.trim(), null, 0, 0, 20, null)) { res ->
            if (res is TdApi.FoundChatMessages) {
                val hits = res.messages.mapNotNull { m ->
                    val txt = extractText(m.content).ifBlank { describeContentShort(m.content) }
                    if (txt.isNotBlank()) txt else null
                }
                scope.launch(Dispatchers.Main) { onResult(hits) }
            }
        }
    }

    fun downloadFile(fileId: Int) {
        client?.send(TdApi.DownloadFile(fileId, 32, 0, 0, false), null)
    }

    fun openCommentsThread(chatId: Long, messageId: Long, onReady: (Long) -> Unit) {
        client?.send(TdApi.GetMessageThread(chatId, messageId)) { res ->
            if (res is TdApi.MessageThreadInfo) {
                scope.launch(Dispatchers.Main) {
                    onReady(res.chatId)
                }
            }
        }
    }

    private fun refreshChatList() {
        val items = chatsCache.values.mapNotNull { chat ->
            val pos = chat.positions.firstOrNull { it.list is TdApi.ChatListMain }
            val order = pos?.order ?: 0L
            if (order == 0L && chat.lastMessage == null) return@mapNotNull null

            val type = chat.type
            val isPrivate = type is TdApi.ChatTypePrivate
            val isBot = if (type is TdApi.ChatTypePrivate) {
                usersCache[type.userId]?.type is TdApi.UserTypeBot
            } else false
            val isChannel = (type as? TdApi.ChatTypeSupergroup)?.isChannel == true
            val isGroup = (type is TdApi.ChatTypeBasicGroup) || (type is TdApi.ChatTypeSupergroup && !type.isChannel)

            val canSend: Boolean = if (type is TdApi.ChatTypePrivate || type is TdApi.ChatTypeSecret) {
                true
            } else if (type is TdApi.ChatTypeBasicGroup) {
                chat.permissions.canSendBasicMessages
            } else if (type is TdApi.ChatTypeSupergroup) {
                val sg = supergroupsCache[type.supergroupId]
                if (type.isChannel) {
                    val st = sg?.status
                    if (st is TdApi.ChatMemberStatusCreator) {
                        true
                    } else if (st is TdApi.ChatMemberStatusAdministrator) {
                        st.rights.canPostMessages
                    } else {
                        false
                    }
                } else {
                    chat.permissions.canSendBasicMessages
                }
            } else {
                false
            }

            val subtitle = when (type) {
                is TdApi.ChatTypePrivate -> {
                    val u = usersCache[type.userId]
                    if (u?.type is TdApi.UserTypeBot) "Bot"
                    else formatUserStatus(u?.status)
                }
                is TdApi.ChatTypeBasicGroup -> {
                    val bg = basicGroupsCache[type.basicGroupId]
                    if (bg != null) "${bg.memberCount} ta a’zo" else "Guruh"
                }
                is TdApi.ChatTypeSupergroup -> {
                    val sg = supergroupsCache[type.supergroupId]
                    if (sg != null) {
                        if (type.isChannel) "${sg.memberCount} ta obunachi" else "${sg.memberCount} ta a’zo"
                    } else {
                        if (type.isChannel) "Kanal" else "Guruh"
                    }
                }
                else -> ""
            }

            ChatSummary(
                id = chat.id,
                title = chat.title.ifBlank { "Nomsiz chat" },
                lastMessageText = chat.lastMessage?.let { describeContentShort(it.content) } ?: "",
                unreadCount = chat.unreadCount,
                order = order,
                isPrivate = isPrivate && !isBot,
                isGroup = isGroup,
                isChannel = isChannel,
                isBot = isBot,
                canSendMessages = canSend,
                lastReadInboxMessageId = chat.lastReadInboxMessageId,
                lastMessageId = chat.lastMessage?.id ?: 0L,
                subtitleText = subtitle,
                isMuted = chat.notificationSettings.muteFor > 0
            )
        }.sortedByDescending { it.order }
        _chats.value = items
        if (items.isNotEmpty()) {
            preloadTopChatsHistory(force = false)
        }
    }

    private fun toChatSummary(chat: TdApi.Chat): ChatSummary {
        val existing = _chats.value.firstOrNull { it.id == chat.id }
        if (existing != null) return existing
        val t = chat.type
        val isPrivate = t is TdApi.ChatTypePrivate
        val isCh = (t as? TdApi.ChatTypeSupergroup)?.isChannel == true
        val isGrp = (t is TdApi.ChatTypeBasicGroup) || (t is TdApi.ChatTypeSupergroup && !t.isChannel)
        val isBot = if (t is TdApi.ChatTypePrivate) usersCache[t.userId]?.type is TdApi.UserTypeBot else false
        return ChatSummary(
            id = chat.id,
            title = chat.title.ifBlank { "Nomsiz chat" },
            lastMessageText = chat.lastMessage?.let { describeContentShort(it.content) } ?: "",
            unreadCount = chat.unreadCount,
            order = 0L,
            isPrivate = isPrivate && !isBot,
            isGroup = isGrp,
            isChannel = isCh,
            isBot = isBot,
            canSendMessages = chat.permissions?.canSendBasicMessages ?: true,
            lastReadInboxMessageId = chat.lastReadInboxMessageId,
            lastMessageId = chat.lastMessage?.id ?: 0L,
            subtitleText = if (isCh) "Kanal" else if (isGrp) "Guruh" else "Suhbat",
            isMuted = chat.notificationSettings?.muteFor ?: 0 > 0
        )
    }

    private fun refreshActiveMessages(chatId: Long) {
        val list = rawMessages[chatId]?.let { synchronized(it) { it.toList() } } ?: return
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        var latestReplyKeyboard: List<List<BotReplyButton>>? = null
        for (m in list) {
            val rm = m.replyMarkup
            if (rm is TdApi.ReplyMarkupShowKeyboard) {
                latestReplyKeyboard = rm.rows?.map { row ->
                    row?.mapNotNull { btn ->
                        val label = btn.text?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                        when (val bt = btn.type) {
                            is TdApi.KeyboardButtonTypeRequestPhoneNumber -> BotReplyButton(label, "contact")
                            is TdApi.KeyboardButtonTypeWebApp -> BotReplyButton(label, "webapp", bt.url ?: "")
                            else -> BotReplyButton(label, "text")
                        }
                    } ?: emptyList()
                }?.filter { it.isNotEmpty() } ?: emptyList()
            } else if (rm is TdApi.ReplyMarkupRemoveKeyboard) {
                latestReplyKeyboard = emptyList()
            }
        }
        if (latestReplyKeyboard != null) {
            _botPanel.value = _botPanel.value.copy(replyKeyboardRows = latestReplyKeyboard)
        }

        _messages.value = list.map { m ->
            val (mediaLabel, fileObj) = extractMedia(m.content)
            val fileId = fileObj?.id
            val fileState = fileId?.let { _fileStates.value[it] }
            val isDownloaded = fileState?.isCompleted ?: (fileObj?.local?.isDownloadingCompleted == true)
            val progress = fileState?.percent ?: if (isDownloaded) 100 else 0
            val localPath = fileState?.localPath?.takeIf { it.isNotBlank() }
                ?: fileObj?.local?.path?.takeIf { it.isNotBlank() }

            val replyCount = (m.interactionInfo?.replyInfo?.replyCount) ?: 0
            val canComments = m.isChannelPost && m.interactionInfo?.replyInfo != null
            val reactions = m.interactionInfo?.reactions?.reactions?.joinToString(", ") { r ->
                val emoji = (r.type as? TdApi.ReactionTypeEmoji)?.emoji ?: "reaksiya"
                "$emoji ${r.totalCount}"
            }

            val rMsgId = m.replyTo?.let { readField(it, "messageId") as? Long } ?: 0L
            var rSender: String? = null
            var rText: String? = null
            if (rMsgId != 0L) {
                val rChatId = (m.replyTo?.let { readField(it, "chatId") as? Long })?.takeIf { it != 0L } ?: m.chatId
                val targetMsg = synchronized(list) { list.firstOrNull { it.id == rMsgId } }
                    ?: rawMessages[rChatId]?.let { synchronized(it) { it.firstOrNull { rm -> rm.id == rMsgId } } }
                    ?: repliedMessagesCache[rMsgId]
                if (targetMsg != null) {
                    rSender = if (targetMsg.isOutgoing) "Siz" else resolveSenderName(targetMsg.senderId)
                    rText = extractText(targetMsg.content).ifBlank { describeContentShort(targetMsg.content) }.take(70)
                } else {
                    val quoteObj = m.replyTo?.let { readField(it, "quote") }
                    val quoteFt = quoteObj?.let { readField(it, "text") as? TdApi.FormattedText }?.text?.takeIf { it.isNotBlank() }
                    if (quoteFt != null) rText = quoteFt.take(70)
                    if (pendingReplyFetch.add(rMsgId)) {
                        client?.send(TdApi.GetMessage(rChatId, rMsgId)) { rRes ->
                            pendingReplyFetch.remove(rMsgId)
                            if (rRes is TdApi.Message) {
                                repliedMessagesCache[rMsgId] = rRes
                                if (activeChatId == chatId) refreshActiveMessages(chatId)
                            }
                        }
                    }
                }
            }

            var fSourceName: String? = null
            var fChatId = 0L
            var fMessageId = 0L
            var fUserId = 0L
            val fwdInfo = readField(m, "forwardInfo")
            if (fwdInfo != null) {
                val origin = readField(fwdInfo, "origin")
                if (origin != null) {
                    val oName = origin.javaClass.simpleName
                    when (oName) {
                        "MessageOriginChannel", "MessageForwardOriginChannel" -> {
                            fChatId = (readField(origin, "chatId") as? Long) ?: 0L
                            fMessageId = (readField(origin, "messageId") as? Long) ?: 0L
                            val cachedChat = chatsCache[fChatId]
                            fSourceName = cachedChat?.title?.takeIf { it.isNotBlank() }
                                ?: (readField(origin, "authorSignature") as? String)?.takeIf { it.isNotBlank() }
                                ?: "Kanal"
                            if (cachedChat == null && fChatId != 0L) {
                                client?.send(TdApi.GetChat(fChatId)) { cr ->
                                    if (cr is TdApi.Chat) {
                                        chatsCache[cr.id] = cr
                                        if (activeChatId == chatId) refreshActiveMessages(chatId)
                                    }
                                }
                            }
                        }
                        "MessageOriginChat", "MessageForwardOriginChat" -> {
                            fChatId = (readField(origin, "senderChatId") as? Long) ?: 0L
                            val cachedChat = chatsCache[fChatId]
                            fSourceName = cachedChat?.title?.takeIf { it.isNotBlank() }
                                ?: (readField(origin, "authorSignature") as? String)?.takeIf { it.isNotBlank() }
                                ?: "Guruh"
                            if (cachedChat == null && fChatId != 0L) {
                                client?.send(TdApi.GetChat(fChatId)) { cr ->
                                    if (cr is TdApi.Chat) {
                                        chatsCache[cr.id] = cr
                                        if (activeChatId == chatId) refreshActiveMessages(chatId)
                                    }
                                }
                            }
                        }
                        "MessageOriginUser", "MessageForwardOriginUser" -> {
                            fUserId = (readField(origin, "senderUserId") as? Long) ?: 0L
                            fSourceName = if (fUserId != 0L) resolveUserDisplayName(fUserId) else "Foydalanuvchi"
                        }
                        "MessageOriginHiddenUser", "MessageForwardOriginHiddenUser" -> {
                            fSourceName = (readField(origin, "senderName") as? String)?.takeIf { it.isNotBlank() }
                                ?: "Yashirin foydalanuvchi"
                        }
                        else -> {
                            val fromCh = (readField(fwdInfo, "fromChatId") as? Long) ?: 0L
                            if (fromCh != 0L) {
                                fChatId = fromCh
                                fMessageId = (readField(fwdInfo, "fromMessageId") as? Long) ?: 0L
                                fSourceName = chatsCache[fromCh]?.title?.takeIf { it.isNotBlank() } ?: "Kanal"
                            } else {
                                fSourceName = "Uzatilgan manba"
                            }
                        }
                    }
                } else {
                    val fromCh = (readField(fwdInfo, "fromChatId") as? Long) ?: 0L
                    if (fromCh != 0L) {
                        fChatId = fromCh
                        fMessageId = (readField(fwdInfo, "fromMessageId") as? Long) ?: 0L
                        fSourceName = chatsCache[fromCh]?.title?.takeIf { it.isNotBlank() } ?: "Kanal"
                    }
                }
            }

            ChatMessageItem(
                id = m.id,
                chatId = m.chatId,
                senderName = if (m.isOutgoing) "Siz" else resolveSenderName(m.senderId),
                senderUserId = (m.senderId as? TdApi.MessageSenderUser)?.userId ?: 0L,
                isOutgoing = m.isOutgoing,
                isRead = m.isOutgoing && m.id <= (chatsCache[chatId]?.lastReadOutboxMessageId ?: 0L),
                timeText = sdf.format(Date(m.date * 1000L)),
                dateSeconds = m.date,
                text = extractText(m.content),
                mediaTypeLabel = mediaLabel,
                fileId = fileId,
                localFilePath = localPath,
                isDownloaded = isDownloaded,
                downloadProgress = progress,
                fileSizeBytes = fileObj?.let { it.size.takeIf { s -> s > 0L } ?: it.expectedSize } ?: 0L,
                isSending = m.sendingState is TdApi.MessageSendingStatePending,
                uploadProgress = fileState?.uploadPercent ?: 0,
                reactionSummary = reactions?.takeIf { it.isNotBlank() },
                commentCount = replyCount,
                canGetComments = canComments,
                canBeDeleted = true,
                links = extractLinks(m),
                inlineButtons = extractInlineButtons(m),
                pollOptions = extractPollOptions(m.content),
                pollTotalVoters = (m.content as? TdApi.MessagePoll)?.poll?.totalVoterCount ?: 0,
                pollIsClosed = (m.content as? TdApi.MessagePoll)?.poll?.isClosed ?: false,
                replyToMessageId = rMsgId,
                replyToSenderName = rSender,
                replyToText = rText,
                forwardSourceName = fSourceName,
                forwardChatId = fChatId,
                forwardMessageId = fMessageId,
                forwardUserId = fUserId
            )
        }
    }

    private fun resolveSenderName(sender: TdApi.MessageSender): String {
        return when (sender) {
            is TdApi.MessageSenderUser -> {
                val u = usersCache[sender.userId]
                if (u != null) listOf(u.firstName, u.lastName).filter { it.isNotBlank() }.joinToString(" ")
                else {
                    client?.send(TdApi.GetUser(sender.userId), null)
                    "Foydalanuvchi"
                }
            }
            is TdApi.MessageSenderChat -> chatsCache[sender.chatId]?.title ?: "Kanal"
            else -> "Noma’lum"
        }
    }

    private fun formatUserStatus(status: TdApi.UserStatus?): String {
        return when (status) {
            is TdApi.UserStatusOnline -> "Onlayn"
            is TdApi.UserStatusRecently -> "Yaqinda kirgan"
            is TdApi.UserStatusLastWeek -> "O‘tgan haftada kirgan"
            is TdApi.UserStatusLastMonth -> "O‘tgan oyda kirgan"
            is TdApi.UserStatusOffline -> {
                val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
                "Oxirgi marta: ${sdf.format(Date(status.wasOnline * 1000L))}"
            }
            else -> ""
        }
    }

    private fun extractPollOptions(content: TdApi.MessageContent): List<PollOptionItem> {
        val poll = (content as? TdApi.MessagePoll)?.poll ?: return emptyList()
        val opts = poll.options ?: return emptyList()
        return opts.mapIndexed { idx, opt ->
            PollOptionItem(
                index = idx,
                text = opt.text?.text ?: "",
                voterCount = opt.voterCount,
                votePercentage = opt.votePercentage,
                isChosen = opt.isChosen
            )
        }
    }

    private fun extractInlineButtons(msg: TdApi.Message): List<List<BotInlineButton>> {
        val markup = msg.replyMarkup as? TdApi.ReplyMarkupInlineKeyboard ?: return emptyList()
        val rows = markup.rows ?: return emptyList()
        return rows.mapNotNull { row ->
            val btns = row?.mapNotNull { btn ->
                val label = btn.text?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                when (val t = btn.type) {
                    is TdApi.InlineKeyboardButtonTypeCallback -> BotInlineButton(label, "callback", data = t.data)
                    is TdApi.InlineKeyboardButtonTypeUrl -> BotInlineButton(label, "url", url = t.url ?: "")
                    is TdApi.InlineKeyboardButtonTypeWebApp -> BotInlineButton(label, "webapp", url = t.url ?: "")
                    is TdApi.InlineKeyboardButtonTypeSwitchInline -> BotInlineButton(label, "switch_inline", switchQuery = t.query ?: "")
                    is TdApi.InlineKeyboardButtonTypeLoginUrl -> BotInlineButton(label, "url", url = t.url ?: "")
                    is TdApi.InlineKeyboardButtonTypeCopyText -> BotInlineButton(label, "copy", url = t.text ?: "")
                    else -> BotInlineButton(label, "other")
                }
            } ?: emptyList()
            btns.takeIf { it.isNotEmpty() }
        }
    }

    private fun extractLinks(msg: TdApi.Message): List<String> {
        val result = linkedSetOf<String>()
        val content = msg.content

        if (content is TdApi.MessageText) {
            val previewUrl = content.linkPreview?.url
            if (!previewUrl.isNullOrBlank()) result.add(previewUrl)
        }

        val markup = msg.replyMarkup
        if (markup is TdApi.ReplyMarkupInlineKeyboard) {
            markup.rows?.forEach { row ->
                row?.forEach { btn ->
                    val btnType = btn.type
                    if (btnType is TdApi.InlineKeyboardButtonTypeUrl && btnType.url.isNotBlank()) {
                        result.add(btnType.url)
                    }
                }
            }
        }

        val ft = when (content) {
            is TdApi.MessageText -> content.text
            is TdApi.MessagePhoto -> content.caption
            is TdApi.MessageVideo -> content.caption
            is TdApi.MessageAnimation -> content.caption
            is TdApi.MessageVoiceNote -> content.caption
            is TdApi.MessageAudio -> content.caption
            is TdApi.MessageDocument -> content.caption
            else -> null
        }

        if (ft != null) {
            ft.entities?.forEach { entity ->
                when (val t = entity.type) {
                    is TdApi.TextEntityTypeUrl -> {
                        val start = entity.offset.coerceIn(0, ft.text.length)
                        val end = (entity.offset + entity.length).coerceIn(start, ft.text.length)
                        val raw = ft.text.substring(start, end)
                        if (raw.isNotBlank()) {
                            val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
                            result.add(url)
                        }
                    }
                    is TdApi.TextEntityTypeTextUrl -> {
                        if (t.url.isNotBlank()) result.add(t.url)
                    }
                    is TdApi.TextEntityTypeMention -> {
                        val start = entity.offset.coerceIn(0, ft.text.length)
                        val end = (entity.offset + entity.length).coerceIn(start, ft.text.length)
                        val raw = ft.text.substring(start, end)
                        if (raw.startsWith("@") && raw.length > 1) {
                            result.add("https://t.me/${raw.drop(1)}")
                        }
                    }
                    is TdApi.TextEntityTypePhoneNumber -> {
                        val start = entity.offset.coerceIn(0, ft.text.length)
                        val end = (entity.offset + entity.length).coerceIn(start, ft.text.length)
                        val raw = ft.text.substring(start, end).trim()
                        val digits = raw.filter { it.isDigit() }
                        if (digits.length >= 7) {
                            result.add("tel:$raw")
                        }
                    }
                }
            }

            val matcher = android.util.Patterns.WEB_URL.matcher(ft.text)
            while (matcher.find()) {
                val raw = matcher.group() ?: continue
                if (raw.isNotBlank()) {
                    val url = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
                    result.add(url)
                }
            }
            val phoneRegex = Regex("[+]?[0-9][0-9 ()-]{6,16}[0-9]")
            phoneRegex.findAll(ft.text).forEach { m ->
                val raw = m.value.trim()
                val digits = raw.filter { it.isDigit() }
                if (digits.length in 7..15) {
                    result.add("tel:$raw")
                }
            }
        }
        if (content is TdApi.MessageContact) {
            val ph = content.contact?.phoneNumber?.trim()
            if (!ph.isNullOrBlank()) {
                val formatted = if (ph.startsWith("+")) ph else "+$ph"
                result.add("tel:$formatted")
            }
        }
        val plain = extractText(content)
        if (plain.isNotBlank()) {
            val urlRegex = Regex("https?://[^ \t\n\r<>]+|www[.][^ \t\n\r<>]+")
            urlRegex.findAll(plain).forEach { m ->
                val raw = m.value.trimEnd('.', ',', ')', ';')
                val u = if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
                result.add(u)
            }
        }
        return result.toList()
    }

    private fun extractText(content: TdApi.MessageContent): String {
        return when (content) {
            is TdApi.MessageText -> content.text.text
            is TdApi.MessagePhoto -> content.caption.text
            is TdApi.MessageVideo -> content.caption.text
            is TdApi.MessageAnimation -> content.caption.text
            is TdApi.MessageVoiceNote -> content.caption.text
            is TdApi.MessageAudio -> listOf(content.audio.performer, content.audio.title, content.caption.text)
                .filter { it.isNotBlank() }.joinToString(" — ")
            is TdApi.MessageDocument -> listOf(content.document.fileName, content.caption.text)
                .filter { it.isNotBlank() }.joinToString(" — ")
            is TdApi.MessageSticker -> ""
            is TdApi.MessageVideoNote -> ""
            is TdApi.MessagePoll -> "So‘rovnoma: ${content.poll.question.text}"
            is TdApi.MessageContact -> {
                val fullName = listOfNotNull(content.contact?.firstName, content.contact?.lastName)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                val ph = content.contact?.phoneNumber?.trim().orEmpty()
                listOf("Kontakt:", fullName, ph).filter { it.isNotBlank() }.joinToString(" ")
            }
            else -> describeOtherContent(content)
        }
    }

    private fun readField(obj: Any, name: String): Any? =
        runCatching { obj.javaClass.getField(name).get(obj) }.getOrNull()

    private fun resolveUserDisplayName(uid: Long): String {
        val u = usersCache[uid]
        return if (u != null) {
            listOf(u.firstName, u.lastName).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Foydalanuvchi" }
        } else {
            client?.send(TdApi.GetUser(uid), null)
            "Foydalanuvchi"
        }
    }

    private fun describeOtherContent(content: TdApi.MessageContent): String {
        val name = content.javaClass.simpleName
        return when (name) {
            "MessageAnimatedEmoji" -> {
                val emoji = (readField(content, "emoji") as? String)?.takeIf { it.isNotBlank() }
                emoji ?: "Emotsiya"
            }
            "MessageDice" -> {
                val emoji = (readField(content, "emoji") as? String)?.takeIf { it.isNotBlank() } ?: "🎲"
                val value = (readField(content, "value") as? Int) ?: 0
                if (value > 0) "$emoji (natija: $value)" else emoji
            }
            "MessageLocation" -> "Joylashuv yuborildi"
            "MessageVenue" -> {
                val venue = readField(content, "venue")
                val title = venue?.let { readField(it, "title") as? String }?.takeIf { it.isNotBlank() }
                if (title != null) "Manzil: $title" else "Manzil yuborildi"
            }
            "MessageCall" -> {
                val isVideo = (readField(content, "isVideo") as? Boolean) == true
                val dur = (readField(content, "duration") as? Int) ?: 0
                val kind = if (isVideo) "Video qo‘ng‘iroq" else "Ovozli qo‘ng‘iroq"
                if (dur > 0) "$kind (${formatDurationText(dur)})" else kind
            }
            "MessageChatAddMembers" -> {
                val ids = readField(content, "memberUserIds") as? LongArray
                val names = ids?.map { resolveUserDisplayName(it) }?.filter { it.isNotBlank() }?.joinToString(", ")
                if (!names.isNullOrBlank()) "Guruhga qo‘shildi: $names" else "Yangi a’zo qo‘shildi"
            }
            "MessageChatJoinByLink" -> "Havola orqali guruhga qo‘shildi"
            "MessageChatJoinByRequest" -> "So‘rov orqali guruhga qo‘shildi"
            "MessageChatDeleteMember" -> {
                val uid = readField(content, "userId") as? Long
                val who = uid?.let { resolveUserDisplayName(it) }
                if (!who.isNullOrBlank()) "Guruhdan chiqdi: $who" else "A’zo guruhdan chiqdi"
            }
            "MessageChatChangeTitle" -> {
                val title = (readField(content, "title") as? String)?.takeIf { it.isNotBlank() }
                if (title != null) "Guruh nomi o‘zgartirildi: $title" else "Guruh nomi o‘zgartirildi"
            }
            "MessageChatChangePhoto" -> "Guruh rasmi o‘zgartirildi"
            "MessageChatDeletePhoto" -> "Guruh rasmi o‘chirildi"
            "MessagePinMessage" -> "Xabar qadaldi"
            "MessageVideoChatStarted" -> "Ovozli / video chat boshlandi"
            "MessageVideoChatEnded" -> "Ovozli / video chat yakunlandi"
            "MessageVideoChatScheduled" -> "Ovozli / video chat rejalashtirildi"
            "MessageStory" -> "Hikoya (Story)"
            "MessagePaidMedia" -> {
                val cap = (readField(content, "caption") as? TdApi.FormattedText)?.text?.takeIf { it.isNotBlank() }
                cap ?: "Pullik media"
            }
            "MessageGiveaway", "MessageGiveawayWinners" -> "Sovrinli o‘yin"
            "MessageChatBoost" -> "Kanal/guruhga ovoz (Boost) berildi"
            "MessageGiveawayPrizeStars" -> "Yulduzlar sovrini"
            "MessageChecklist" -> "Tekshiruv ro‘yxati"
            "MessagePaidMessagesRefunded" -> "Pullik xabarlar qaytarildi"
            "MessageGift", "MessageUpgradedGift", "MessageRefundedUpgradedGift" -> "Sovg‘a (Gift)"
            "MessagePremiumGiftCode" -> "Telegram Premium sovg‘a kodi"
            "MessageGiveawayCreated" -> "Sovrinli o‘yin boshlandi"
            "MessageGiveawayCompleted" -> "Sovrinli o‘yin yakunlandi"
            "MessageForumTopicCreated" -> {
                val t = (readField(content, "name") as? String)?.takeIf { it.isNotBlank() }
                if (t != null) "Mavzu ochildi: $t" else "Yangi mavzu ochildi"
            }
            "MessageForumTopicEdited" -> "Mavzu nomi o‘zgartirildi"
            "MessageForumTopicIsClosedToggled" -> "Mavzu yopildi yoki ochildi"
            "MessageForumTopicIsHiddenToggled" -> "Mavzu ko‘rinishi o‘zgartirildi"
            "MessageChatSetBackground" -> "Chat foni o‘zgartirildi"
            "MessageChatSetTheme" -> "Chat mavzusi o‘zgartirildi"
            "MessageChatSetMessageAutoDeleteTime" -> "Xabarlarni avtomatik o‘chirish vaqti o‘zgartirildi"
            "MessageScreenshotTaken" -> "Skrinshot olindi"
            "MessageCustomServiceAction" -> (readField(content, "text") as? String)?.takeIf { it.isNotBlank() } ?: "Tizim xabari"
            "MessageUsersShared", "MessageChatShared" -> "Foydalanuvchi yoki chat ulashildi"
            "MessagePaymentSuccessful" -> "To‘lov amalga oshirildi"
            "MessageInvoice" -> {
                val t = (readField(content, "title") as? String)?.takeIf { it.isNotBlank() }
                if (t != null) "Hisob-faktura: $t" else "Hisob-faktura"
            }
            "MessageWebAppDataSent", "MessageWebAppDataReceived" -> "Mini ilova ma’lumoti"
            "MessageBotWriteAccessAllowed" -> "Botga yozish ruxsati berildi"
            "MessagePaidReactionPrivacyChanged" -> "Pullik reaksiya maxfiyligi o‘zgartirildi"
            "MessageDirectMessagePriceChanged" -> "Pullik xabar narxi o‘zgartirildi"
            "MessageSuggestedPostInfo" -> "Taklif qilingan post"
            "MessageUnsupported" -> "Yangi turdagi xabar (Telegramning yangi formati)"
            else -> {
                val cap = (readField(content, "caption") as? TdApi.FormattedText)?.text?.takeIf { it.isNotBlank() }
                val txt = (readField(content, "text") as? TdApi.FormattedText)?.text?.takeIf { it.isNotBlank() }
                cap ?: txt ?: "Xabar (${name.removePrefix("Message")})"
            }
        }
    }

    private fun formatDurationText(totalSec: Int): String {
        if (totalSec <= 0) return "0 soniya"
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        val parts = mutableListOf<String>()
        if (h > 0) parts.add("$h soat")
        if (m > 0) parts.add("$m daqiqa")
        if (s > 0 || parts.isEmpty()) parts.add("$s soniya")
        return parts.joinToString(" ")
    }

    private fun extractMedia(content: TdApi.MessageContent): Pair<String?, TdApi.File?> {
        return when (content) {
            is TdApi.MessageVoiceNote -> "Ovozli xabar (${formatDurationText(content.voiceNote.duration)})" to content.voiceNote.voice
            is TdApi.MessageAudio -> "Audio (${formatDurationText(content.audio.duration)})" to content.audio.audio
            is TdApi.MessageVideo -> "Video (${formatDurationText(content.video.duration)})" to content.video.video
            is TdApi.MessageVideoNote -> "Videoxabar (${formatDurationText(content.videoNote.duration)})" to content.videoNote.video
            is TdApi.MessageAnimation -> "GIF animatsiya" to content.animation.animation
            is TdApi.MessagePhoto -> "Rasm" to content.photo.sizes.lastOrNull()?.photo
            is TdApi.MessageDocument -> "Fayl" to content.document.document
            is TdApi.MessageSticker -> "Stiker ${content.sticker.emoji}" to null
            else -> null to null
        }
    }

    private fun describeContentShort(content: TdApi.MessageContent): String {
        return when (content) {
            is TdApi.MessageText -> content.text.text
            is TdApi.MessageVoiceNote -> "Ovozli xabar"
            is TdApi.MessageAudio -> "Audio: ${content.audio.title}"
            is TdApi.MessageVideo -> "Video"
            is TdApi.MessageAnimation -> "GIF"
            is TdApi.MessagePhoto -> "Rasm"
            is TdApi.MessageDocument -> "Fayl: ${content.document.fileName}"
            is TdApi.MessageSticker -> "Stiker ${content.sticker.emoji}"
            is TdApi.MessagePoll -> "So‘rovnoma"
            is TdApi.MessageContact -> "Kontakt"
            else -> describeOtherContent(content)
        }
    }

    fun collectUnreadMessagesForAnalysis(onReady: (List<UnreadChatDigest>) -> Unit) {
        val unreadChats = chatsCache.values
            .filter { it.unreadCount > 0 }
            .sortedByDescending { it.lastMessage?.date ?: 0 }
            .take(15)
        if (unreadChats.isEmpty()) {
            scope.launch(Dispatchers.Main) { onReady(emptyList()) }
            return
        }
        val results = java.util.Collections.synchronizedList(mutableListOf<UnreadChatDigest>())
        val remaining = java.util.concurrent.atomic.AtomicInteger(unreadChats.size)
        val sdf = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())
        unreadChats.forEach { ch ->
            val fetchCount = ch.unreadCount.coerceIn(1, 15)
            val req = TdApi.GetChatHistory(ch.id, 0L, 0, fetchCount, false)
            client?.send(req) { res ->
                if (res is TdApi.Messages) {
                    val msgs = res.messages.orEmpty()
                        .filter { m -> !m.isOutgoing && (ch.lastReadInboxMessageId == 0L || m.id > ch.lastReadInboxMessageId) }
                        .sortedBy { it.date }
                        .ifEmpty { res.messages.orEmpty().sortedBy { it.date }.takeLast(fetchCount) }
                    val formatted = msgs.map { m ->
                        val sender = resolveSenderName(m.senderId)
                        val body = extractText(m.content).ifBlank { describeContentShort(m.content) }
                        "[${sdf.format(Date(m.date * 1000L))}] $sender: $body"
                    }
                    if (formatted.isNotEmpty()) {
                        val cType = when (ch.type) {
                            is TdApi.ChatTypePrivate -> "Shaxsiy chat"
                            is TdApi.ChatTypeSupergroup -> if ((ch.type as TdApi.ChatTypeSupergroup).isChannel) "Kanal" else "Guruh"
                            is TdApi.ChatTypeBasicGroup -> "Guruh"
                            else -> "Chat"
                        }
                        results.add(UnreadChatDigest(ch.id, ch.title.ifBlank { "Chat" }, cType, ch.unreadCount, formatted))
                    }
                }
                if (remaining.decrementAndGet() == 0) {
                    val sorted = results.sortedByDescending { it.unreadCount }
                    scope.launch(Dispatchers.Main) { onReady(sorted) }
                }
            }
        }
    }

    fun openChatById(chatId: Long, onResult: (ChatSummary?, String?) -> Unit) {
        if (chatId == 0L) {
            scope.launch(Dispatchers.Main) { onResult(null, "Asl manba topilmadi") }
            return
        }
        client?.send(TdApi.GetChat(chatId)) { res ->
            if (res is TdApi.Chat) {
                chatsCache[res.id] = res
                val summary = toChatSummary(res)
                scope.launch(Dispatchers.Main) { onResult(summary, null) }
            } else {
                scope.launch(Dispatchers.Main) { onResult(null, "Asl manba chatini ochib bo‘lmadi (yopiq kanal bo‘lishi mumkin)") }
            }
        }
    }

    private fun maybePostIncomingNotification(msg: TdApi.Message) {
        val chat = chatsCache[msg.chatId]
        val muteFor = chat?.notificationSettings?.muteFor ?: 0
        if (muteFor > 0) return
        val chatTitle = chat?.title?.takeIf { it.isNotBlank() } ?: resolveSenderName(msg.senderId)
        val preview = extractText(msg.content).ifBlank { describeContentShort(msg.content) }.take(120)
        val senderPrefix = if (chat != null && chat.type !is TdApi.ChatTypePrivate) {
            "${resolveSenderName(msg.senderId)}: "
        } else ""
        val body = "$senderPrefix$preview"
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager ?: return
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                val ch = android.app.NotificationChannel(
                    "ochilgram_messages",
                    "Yangi xabarlar",
                    android.app.NotificationManager.IMPORTANCE_HIGH
                )
                nm.createNotificationChannel(ch)
            }
            val launchIntent = context.packageManager.getLaunchIntentForPackage(context.packageName)?.apply {
                flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pi = android.app.PendingIntent.getActivity(
                context,
                msg.chatId.toInt(),
                launchIntent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            val notif = androidx.core.app.NotificationCompat.Builder(context, "ochilgram_messages")
                .setSmallIcon(android.R.drawable.sym_action_chat)
                .setContentTitle(chatTitle)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build()
            nm.notify(msg.chatId.toInt(), notif)
        }
    }
}
