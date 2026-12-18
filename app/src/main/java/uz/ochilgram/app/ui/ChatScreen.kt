package uz.ochilgram.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import java.io.File
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.Mic
import android.view.accessibility.AccessibilityManager
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import uz.ochilgram.app.audio.ActionSoundKind
import uz.ochilgram.app.audio.SoundFeedbackManager
import uz.ochilgram.app.audio.VoicePlayerAndRecorder
import uz.ochilgram.app.settings.AccessibilitySettings
import uz.ochilgram.app.settings.ProgressInterval
import uz.ochilgram.app.settings.TypingAnnounceMode
import org.drinkless.tdlib.TdApi
import uz.ochilgram.app.tdlib.BotCommandItem
import uz.ochilgram.app.tdlib.ChatEvent
import uz.ochilgram.app.tdlib.ChatMessageItem
import uz.ochilgram.app.tdlib.ChatSummary
import uz.ochilgram.app.tdlib.TelegramManager

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    chat: ChatSummary,
    allChats: List<ChatSummary>,
    messages: List<ChatMessageItem>,
    settings: AccessibilitySettings,
    telegram: TelegramManager,
    soundManager: SoundFeedbackManager,
    voiceHelper: VoicePlayerAndRecorder,
    onBack: () -> Unit,
    onOpenCommentsChat: (Long) -> Unit,
    onOpenChatSummary: (ChatSummary) -> Unit = {},
    onUpdateGeminiKey: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val view = LocalView.current
    val listState = rememberLazyListState()

    var messageInput by remember { mutableStateOf("") }
    var replyToId by remember { mutableLongStateOf(0L) }
    var selectedMenuMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var repliesPickerList by remember { mutableStateOf<List<ChatMessageItem>>(emptyList()) }
    var deleteConfirmMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var deleteForBoth by remember { mutableStateOf(true) }
    var jumpTargetMessageId by remember { mutableStateOf<Long?>(null) }
    val focusRequesters = remember { mutableMapOf<Long, FocusRequester>() }
    var forwardTargetMessages by remember { mutableStateOf<Pair<List<Long>, Boolean>?>(null) }
    var selectedMessageIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var showMoreActions by remember { mutableStateOf(false) }
    var showGeminiAnalysis by remember(chat.id) { mutableStateOf(false) }
    var geminiHistory by remember(chat.id) { mutableStateOf<List<uz.ochilgram.app.ai.GeminiQaTurn>>(emptyList()) }
    var geminiLoading by remember(chat.id) { mutableStateOf(false) }
    var geminiQuestionInput by remember(chat.id) { mutableStateOf("") }
    var geminiInlineKeyInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var showDatePicker by remember { mutableStateOf(false) }
    var phoneActionTarget by remember { mutableStateOf<String?>(null) }
    var showContactEditDialog by remember { mutableStateOf(false) }
    var showCallTypeDialog by remember { mutableStateOf(false) }
    val activeCallStatus by telegram.activeCallStatus.collectAsState()
    var contactEditUserId by remember { mutableLongStateOf(0L) }
    var contactEditPhone by remember { mutableStateOf("") }
    var contactEditFirst by remember { mutableStateOf("") }
    var contactEditLast by remember { mutableStateOf("") }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<String>>(emptyList()) }
    var confirmAction by remember { mutableStateOf<String?>(null) }
    var showChatDetails by remember { mutableStateOf(false) }
    val chatDetails by telegram.chatDetails.collectAsState()
    var sharedMediaTitle by remember { mutableStateOf<String?>(null) }
    var sharedMediaItems by remember { mutableStateOf<List<ChatMessageItem>>(emptyList()) }
    var videoChatStatusText by remember { mutableStateOf<String?>(null) }
    var showInviteDialog by remember { mutableStateOf(false) }
    var inviteContacts by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    val botPanel by telegram.botPanel.collectAsState()
    var miniAppUrl by remember { mutableStateOf<String?>(null) }
    var showBotCommandsDialog by remember { mutableStateOf(false) }
    var callbackPopupText by remember { mutableStateOf<String?>(null) }
    var editingMessage by remember { mutableStateOf<ChatMessageItem?>(null) }
    var editMessageTextInput by remember { mutableStateOf("") }
    var showCreatePollDialog by remember { mutableStateOf(false) }
    var pollQuestionInput by remember { mutableStateOf("") }
    var pollOption1Input by remember { mutableStateOf("") }
    var pollOption2Input by remember { mutableStateOf("") }
    var pollOption3Input by remember { mutableStateOf("") }
    var isJoinedLocal by remember(chat.id) { mutableStateOf(chat.isMember) }
    var showEditChatDialog by remember { mutableStateOf(false) }
    var editChatTitleInput by remember(chat.id) { mutableStateOf(chat.title) }
    var editChatDescInput by remember(chat.id) { mutableStateOf("") }
    var pendingVideoCaptureFile by remember { mutableStateOf<File?>(null) }
    val videoCaptureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CaptureVideo()
    ) { success ->
        val f = pendingVideoCaptureFile
        pendingVideoCaptureFile = null
        if (success && f != null && f.exists()) {
            telegram.sendVideoNoteMessage(chat.id, f.absolutePath, 10, replyToId); replyToId = 0L
            view.announceForAccessibility("Videoxabar yuborildi")
        }
    }
    val showBotControls = !(settings.blindModeEnabled && settings.hideBotButtons)
    val contactsPermForInvite = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            telegram.syncDeviceContacts {
                telegram.loadContactsForInvite { list ->
                    inviteContacts = list
                    showInviteDialog = true
                }
            }
        } else {
            telegram.loadContactsForInvite { list ->
                inviteContacts = list
                showInviteDialog = true
            }
        }
    }

    var activeDownloadFileId by remember { mutableStateOf<Int?>(null) }
    var activeUploadFileId by remember { mutableStateOf<Int?>(null) }
    var pendingAutoPlayMessageId by remember { mutableStateOf<Long?>(null) }
    var downloadStartTime by remember { mutableLongStateOf(0L) }

    val fileStates by telegram.fileStates.collectAsState()
    val playingMessageId by voiceHelper.playingMessageId.collectAsState()
    val activeMediaMessageId by voiceHelper.activeMediaMessageId.collectAsState()
    val playbackPosMs by voiceHelper.currentPositionMs.collectAsState()
    val playbackDurMs by voiceHelper.durationMs.collectAsState()
    var activeActionKind by remember(chat.id) { mutableStateOf<ActionSoundKind?>(null) }
    var lastActionAt by remember(chat.id) { mutableLongStateOf(0L) }
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    val isRecording by voiceHelper.isRecording.collectAsState()
    var isVideoMode by remember { mutableStateOf(false) }
    var isRecordingLocked by remember(chat.id) { mutableStateOf(false) }
    var playingVideoPath by remember { mutableStateOf<String?>(null) }
    var recordStartMs by remember { mutableLongStateOf(0L) }

    var lastRecordEndMs by remember { mutableLongStateOf(0L) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            view.announceForAccessibility("Mikrofon ruxsati berildi. Endi yozish uchun 1 soniya bosib turing")
        }
    }

    val isInitialReady by telegram.isInitialHistoryReady.collectAsState()
    val firstUnreadIndex = remember(messages, chat.lastReadInboxMessageId, chat.unreadCount) {
        if (chat.unreadCount > 0) {
            if (chat.lastReadInboxMessageId > 0L) {
                messages.indexOfFirst { it.id > chat.lastReadInboxMessageId && !it.isOutgoing }
            } else {
                messages.indexOfFirst { !it.isOutgoing }.takeIf { it >= 0 } ?: 0
            }
        } else -1
    }
    var didScrollToUnread by remember(chat.id) { mutableStateOf(false) }
    var fileOpenFallbackMsg by remember { mutableStateOf<ChatMessageItem?>(null) }
    var fileOpenFallbackText by remember { mutableStateOf<String?>(null) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val copied = copyUriToCacheFile(context, uri)
            if (copied != null) {
                telegram.sendDocumentMessage(chat.id, copied.absolutePath, replyToId); replyToId = 0L
                view.announceForAccessibility("Fayl yuborilmoqda: ${copied.name}")
            } else {
                view.announceForAccessibility("Faylni o‘qib bo‘lmadi")
            }
        }
    }

    LaunchedEffect(jumpTargetMessageId, messages.size) {
        val tid = jumpTargetMessageId ?: return@LaunchedEffect
        val idx = messages.indexOfFirst { it.id == tid }
        if (idx >= 0) {
            listState.scrollToItem(idx + 1)
            delay(160)
            runCatching { focusRequesters[tid]?.requestFocus() }
            val targetMsg = messages[idx]
            val preview = targetMsg.text.ifBlank { targetMsg.mediaTypeLabel ?: "Xabar" }.take(80)
            view.announceForAccessibility("${targetMsg.senderName}: $preview")
            delay(1500)
            if (jumpTargetMessageId == tid) jumpTargetMessageId = null
        }
    }

    LaunchedEffect(isInitialReady, messages.size, firstUnreadIndex) {
        if (isInitialReady && messages.isNotEmpty() && !didScrollToUnread) {
            if (chat.unreadCount > 0 && firstUnreadIndex >= 0) {
                listState.scrollToItem(firstUnreadIndex + 1)
                delay(60)
                listState.scrollToItem(firstUnreadIndex + 1)
                didScrollToUnread = true
                view.announceForAccessibility("O‘qilmagan xabarlar: ${chat.unreadCount} ta")
            } else {
                listState.scrollToItem(messages.lastIndex + 1)
                delay(60)
                listState.scrollToItem(messages.lastIndex + 1)
                didScrollToUnread = true
            }
        }
    }

    LaunchedEffect(chat.id, messages, didScrollToUnread) {
        if (!didScrollToUnread) return@LaunchedEffect
        delay(200)
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val idx = info.index - 1
                messages.getOrNull(idx)?.id
            }
        }
            .distinctUntilChanged()
            .collect { visibleIds ->
                if (visibleIds.isNotEmpty()) {
                    telegram.markMessagesRead(chat.id, visibleIds.toLongArray())
                }
            }
    }

    DisposableEffect(chat.id) {
        onDispose {
            val visibleIds = listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val idx = info.index - 1
                messages.getOrNull(idx)?.id
            }.toLongArray()
            if (visibleIds.isNotEmpty()) {
                telegram.markMessagesRead(chat.id, visibleIds)
            }
            soundManager.stopActionLoop()
            if (voiceHelper.isRecording.value) {
                voiceHelper.cancelRecording()
            }
        }
    }

    // Auto-stop typing/recording loop if remote user stops typing for 6s
    LaunchedEffect(activeActionKind, lastActionAt) {
        if (activeActionKind != null) {
            delay(6000L)
            activeActionKind = null
            soundManager.stopActionLoop()
        }
    }

    // Listen to chat events (typing announcements + send/receive/typing sounds)
    LaunchedEffect(chat.id, settings) {
        telegram.events.collect { event ->
            when (event) {
                is ChatEvent.IncomingMessage -> {
                    if (event.chatId == chat.id) {
                        activeActionKind = null
                        soundManager.stopActionLoop()
                        soundManager.playReceive(settings.chatSoundLevel)
                    }
                }
                is ChatEvent.OutgoingUploadStarted -> {
                    if (event.chatId == chat.id && event.fileId != null) {
                        activeUploadFileId = event.fileId
                        view.announceForAccessibility("Yuborilmoqda")
                    }
                }
                is ChatEvent.OutgoingSent -> {
                    if (event.chatId == chat.id) {
                        if (activeUploadFileId != null) {
                            activeUploadFileId = null
                            view.announceForAccessibility("Yuborildi")
                        }
                        soundManager.playSend(settings.chatSoundLevel)
                    }
                }
                is ChatEvent.ActionState -> {
                    if (event.chatId == chat.id) {
                        if (!event.isActive || event.kind == "CANCEL") {
                            activeActionKind = null
                            soundManager.stopActionLoop()
                        } else if (voiceHelper.playingMessageId.value == null) {
                            val soundKind = when (event.kind) {
                                "TYPING" -> ActionSoundKind.TYPING
                                "RECORDING_VOICE" -> ActionSoundKind.RECORDING_VOICE
                                else -> null
                            }
                            if (soundKind != null) {
                                activeActionKind = soundKind
                                lastActionAt = System.currentTimeMillis()
                                soundManager.startActionLoop(soundKind, settings.chatSoundLevel)
                            }
                        }
                    }
                }
                is ChatEvent.ActionAnnouncement -> {
                    if (event.chatId == chat.id && settings.blindModeEnabled && voiceHelper.playingMessageId.value == null) {
                        val allowed = when (settings.typingAnnounceMode) {
                            TypingAnnounceMode.OFF -> false
                            TypingAnnounceMode.PRIVATE_ONLY -> chat.isPrivate
                            TypingAnnounceMode.ALL_CHATS -> true
                        }
                        if (allowed) {
                            view.announceForAccessibility(event.text)
                        }
                    }
                }
            }
        }
    }

    // Timed upload progress announcements regardless of TalkBack focus
    LaunchedEffect(activeUploadFileId, settings.progressInterval) {
        val ufid = activeUploadFileId ?: return@LaunchedEffect
        val intervalMs = settings.progressInterval.millis.takeIf { it > 0L } ?: 1500L
        while (activeUploadFileId == ufid) {
            delay(intervalMs)
            val st = fileStates[ufid] ?: continue
            if (st.isUploadingCompleted) break
            view.announceForAccessibility("Yuborilmoqda: ${st.uploadPercent}%")
        }
    }

    // Timed progress announcements (0.5s / 1s / 2s)
    LaunchedEffect(activeDownloadFileId, settings.progressInterval) {
        val fid = activeDownloadFileId ?: return@LaunchedEffect
        val intervalMs = settings.progressInterval.millis
        if (intervalMs <= 0L) return@LaunchedEffect
        while (activeDownloadFileId == fid) {
            delay(intervalMs)
            val st = fileStates[fid] ?: continue
            if (st.isCompleted) break
            view.announceForAccessibility("${st.percent}%")
        }
    }

    // Detect completion & auto-play if voice/audio
    LaunchedEffect(fileStates, activeDownloadFileId) {
        val fid = activeDownloadFileId ?: return@LaunchedEffect
        val st = fileStates[fid] ?: return@LaunchedEffect
        if (st.isCompleted) {
            activeDownloadFileId = null
            val targetId = pendingAutoPlayMessageId
            pendingAutoPlayMessageId = null
            val targetMsg = if (targetId != null) messages.firstOrNull { it.id == targetId } else null
            val isAudioOrVoice = targetMsg?.mediaTypeLabel?.startsWith("Ovozli") == true ||
                targetMsg?.mediaTypeLabel?.startsWith("Audio") == true
            if (!isAudioOrVoice) {
                val elapsed = System.currentTimeMillis() - downloadStartTime
                val intervalMs = settings.progressInterval.millis
                if (intervalMs <= 0L || elapsed < intervalMs) {
                    view.announceForAccessibility("Yuklandi")
                } else {
                    view.announceForAccessibility("100%, yuklandi")
                }
                soundManager.playDone(settings.chatSoundLevel)
            }

            if (targetId != null) {
                val path = st.localPath ?: targetMsg?.localFilePath
                if (!path.isNullOrBlank()) {
                    val isVideo = targetMsg?.mediaTypeLabel?.startsWith("Video") == true
                    val playTitle = if (targetMsg?.mediaTypeLabel?.startsWith("Audio") == true) {
                        "Musiqa ijro qilinmoqda"
                    } else {
                        "Ovozli xabar ijro qilinmoqda"
                    }
                    when {
                        isAudioOrVoice -> {
                            soundManager.stopActionLoop()
                            voiceHelper.togglePlay(targetId, path, chat.id, playTitle)
                        }
                        isVideo -> playingVideoPath = path
                        else -> {
                            val openRes = openLocalFile(context, path)
                            if (openRes != null) view.announceForAccessibility(openRes)
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val connStatus by telegram.connectionStatusText.collectAsState()
                    val liveChat = allChats.firstOrNull { it.id == chat.id } ?: chat
                    val statusLine = connStatus.ifBlank { liveChat.subtitleText }
                    val headerDesc = buildString {
                        append(liveChat.title)
                        if (statusLine.isNotBlank()) {
                            append(", ")
                            append(statusLine)
                        }
                        append(". Tafsilotlarni ochish uchun ikki marta bosing")
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                telegram.loadChatDetails(chat.id, liveChat)
                                showChatDetails = true
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = headerDesc
                            }
                    ) {
                        Text(liveChat.title, maxLines = 1)
                        if (statusLine.isNotBlank()) {
                            Text(
                                text = statusLine,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Orqaga")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        if (firstUnreadIndex >= 0 && firstUnreadIndex < messages.size) {
                            jumpTargetMessageId = messages[firstUnreadIndex].id
                        } else if (chat.unreadCount > 0 && chat.lastReadInboxMessageId > 0L) {
                            telegram.jumpToMessage(chat.id, chat.lastReadInboxMessageId) {
                                val loaded = telegram.messages.value
                                val nextIdx = loaded.indexOfFirst { it.id > chat.lastReadInboxMessageId && !it.isOutgoing }
                                if (nextIdx >= 0) {
                                    jumpTargetMessageId = loaded[nextIdx].id
                                } else {
                                    view.announceForAccessibility("O‘qilmagan xabarlar topilmadi")
                                }
                            }
                        } else {
                            view.announceForAccessibility("O‘qilmagan xabarlar yo‘q")
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "O‘qilmagan xabarlarni topish"
                        )
                    }
                    IconButton(onClick = { showMoreActions = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Boshqa amallar"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    OutlinedButton(
                        onClick = { telegram.loadOlderMessages(chat.id) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                    ) {
                        Text("Oldingi xabarlarni yuklash")
                    }
                }
                items(messages.size, key = { idx -> messages[idx].id }) { idx ->
                    val msg = messages[idx]
                    val showDateHeader = msg.dateSeconds > 0 && (
                        idx == 0 || !isSameCalendarDay(messages[idx - 1].dateSeconds, msg.dateSeconds)
                    )
                    if (showDateHeader) {
                        val dateLabel = formatUzbekDateHeader(msg.dateSeconds)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            OutlinedButton(
                                onClick = { showDatePicker = true },
                                modifier = Modifier.semantics {
                                    contentDescription = "Sana: $dateLabel. Kalendardan sana tanlash uchun ikki marta bosing"
                                }
                            ) {
                                Text(dateLabel, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    if (idx == firstUnreadIndex) {
                        Text(
                            text = "O‘qilmagan xabarlar (${chat.unreadCount})",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                        )
                    }
                    val hideSender = chat.isChannel || (chat.isBot && !msg.isOutgoing)
                    val isMsgSelected = msg.id in selectedMessageIds
                    val photoRunInfo: Pair<Int, Int>? = if (msg.mediaTypeLabel == "Rasm" && msg.text.isBlank()) {
                        var start = idx
                        while (start > 0 && messages[start - 1].mediaTypeLabel == "Rasm" && messages[start - 1].text.isBlank()) {
                            start--
                        }
                        var end = idx
                        while (end < messages.lastIndex && messages[end + 1].mediaTypeLabel == "Rasm" && messages[end + 1].text.isBlank()) {
                            end++
                        }
                        val total = end - start + 1
                        if (total >= 2) (idx - start + 1) to total else null
                    } else null
                    val baseDesc = buildAccessibleMessageDescription(msg, settings, false, hideSender, photoRunInfo)
                    val desc = if (isMsgSelected) "Tanlangan. $baseDesc" else baseDesc
                    val onPrimaryClick = {
                        if (selectedMessageIds.isNotEmpty()) {
                            selectedMessageIds = if (isMsgSelected) {
                                selectedMessageIds - msg.id
                            } else {
                                selectedMessageIds + msg.id
                            }
                            view.announceForAccessibility(
                                if (isMsgSelected) "Tanlovdan olindi. Jami: ${selectedMessageIds.size} ta"
                                else "Tanlandi. Jami: ${selectedMessageIds.size} ta"
                            )
                        } else if (msg.fileId != null) {
                            if (msg.isDownloaded && msg.localFilePath != null) {
                                val isAudioOrVoice = msg.mediaTypeLabel?.startsWith("Ovozli") == true ||
                                    msg.mediaTypeLabel?.startsWith("Audio") == true
                                val isVideo = msg.mediaTypeLabel?.startsWith("Video") == true
                                val playTitle = if (msg.mediaTypeLabel?.startsWith("Audio") == true) {
                                    "Musiqa ijro qilinmoqda"
                                } else {
                                    "Ovozli xabar ijro qilinmoqda"
                                }
                                when {
                                    isAudioOrVoice -> {
                                        soundManager.stopActionLoop()
                                        voiceHelper.togglePlay(msg.id, msg.localFilePath, chat.id, playTitle)
                                    }
                                    isVideo -> playingVideoPath = msg.localFilePath
                                    else -> {
                                        val openRes = openLocalFile(context, msg.localFilePath)
                                        if (openRes != null) {
                                            fileOpenFallbackMsg = msg
                                            fileOpenFallbackText = openRes
                                            view.announceForAccessibility(openRes)
                                        }
                                    }
                                }
                            } else {
                                val isStreamableVideo = msg.mediaTypeLabel?.startsWith("Video") == true
                                val isStreamableAudio = msg.mediaTypeLabel?.startsWith("Audio") == true
                                if (isStreamableVideo) {
                                    playingVideoPath = telegram.startStreamingUrl(msg.fileId, isVideo = true)
                                } else if (isStreamableAudio) {
                                    soundManager.stopActionLoop()
                                    val streamUrl = telegram.startStreamingUrl(msg.fileId, isVideo = false)
                                    voiceHelper.playStreamUrl(msg.id, streamUrl, chat.id, "Musiqa ijro qilinmoqda")
                                } else {
                                    downloadStartTime = System.currentTimeMillis()
                                    activeDownloadFileId = msg.fileId
                                    pendingAutoPlayMessageId = msg.id
                                    telegram.downloadFile(msg.fileId)
                                }
                            }
                        } else if (settings.blindModeEnabled && settings.singleTapMenuForText) {
                            selectedMenuMessage = msg
                        }
                    }

                    val msgFocusRequester = focusRequesters.getOrPut(msg.id) { FocusRequester() }
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = when {
                                jumpTargetMessageId == msg.id -> MaterialTheme.colorScheme.secondaryContainer
                                isMsgSelected -> MaterialTheme.colorScheme.tertiaryContainer
                                msg.isOutgoing -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(msgFocusRequester)
                            .combinedClickable(
                                onClick = onPrimaryClick,
                                onLongClick = { selectedMenuMessage = msg }
                            )
                            .semantics(mergeDescendants = true) {
                                contentDescription = desc
                                customActions = buildCustomActions(
                                    msg = msg,
                                    onReply = { replyToId = msg.id },
                                    onCopy = { copyToClipboard(context, msg.text) },
                                    onForwardNormal = { forwardTargetMessages = listOf(msg.id) to false },
                                    onForwardNoAuthor = { forwardTargetMessages = listOf(msg.id) to true },
                                    onOpenComments = {
                                        telegram.openCommentsThread(msg.chatId, msg.id, onOpenCommentsChat)
                                    },
                                    onOpenAuthorChat = if (!chat.isPrivate && !msg.isOutgoing && msg.senderUserId != 0L) {
                                        {
                                            telegram.openPrivateChatByUserId(msg.senderUserId) { summary, err ->
                                                if (summary != null) onOpenChatSummary(summary)
                                                else view.announceForAccessibility(err ?: "Shaxsiy chatni ochib bo‘lmadi")
                                            }
                                        }
                                    } else null,
                                    onDelete = {
                                        deleteForBoth = true
                                        deleteConfirmMessage = msg
                                    }
                                )
                            }
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Column(modifier = Modifier.clearAndSetSemantics { }) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (hideSender) Arrangement.End else Arrangement.SpaceBetween
                            ) {
                                if (!hideSender) {
                                    Text(msg.senderName, style = MaterialTheme.typography.labelLarge)
                                }
                                val statusMark = if (msg.isOutgoing) {
                                    if (msg.isRead) " • O‘qildi ✓✓" else " • O‘qilmagan ✓"
                                } else ""
                                Text("${msg.timeText}$statusMark", style = MaterialTheme.typography.labelSmall)
                            }
                            if (!msg.forwardSourceName.isNullOrBlank()) {
                                Text(
                                    text = "Uzatilgan: ${msg.forwardSourceName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (msg.replyToMessageId != 0L || msg.replyToSenderName != null) {
                                val rSenderLabel = msg.replyToSenderName ?: "Xabar"
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "$rSenderLabel ga javob",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (!msg.mediaTypeLabel.isNullOrBlank()) {
                                val status = when {
                                    playingMessageId == msg.id -> "Ijro etilmoqda"
                                    msg.isDownloaded -> "Yuklangan"
                                    msg.downloadProgress in 1..99 -> "Yuklanmoqda: ${msg.downloadProgress}%"
                                    else -> "Yuklanmagan"
                                }
                                Text(
                                    text = "${msg.mediaTypeLabel} — $status",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (msg.text.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(msg.text, style = MaterialTheme.typography.bodyLarge)
                            }
                            }
                            if (msg.pollOptions.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    msg.pollOptions.forEach { opt ->
                                        val chosenTag = if (opt.isChosen) " ✓ (tanlangan)" else ""
                                        OutlinedButton(
                                            onClick = {
                                                if (!msg.pollIsClosed) {
                                                    telegram.votePoll(msg.chatId, msg.id, opt.index, retract = opt.isChosen)
                                                    view.announceForAccessibility(
                                                        if (opt.isChosen) "Ovoz qaytarib olindi" else "${opt.text} ga ovoz berildi"
                                                    )
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Text("${opt.text} — ${opt.votePercentage}% (${opt.voterCount})$chosenTag")
                                        }
                                    }
                                    Text(
                                        text = "Jami ovozlar: ${msg.pollTotalVoters}" + if (msg.pollIsClosed) " (Yopilgan)" else "",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                            if (showBotControls && msg.inlineButtons.isNotEmpty()) {
                                Spacer(Modifier.height(6.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    msg.inlineButtons.forEach { row ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            row.forEach { btn ->
                                                OutlinedButton(
                                                    onClick = {
                                                        when (btn.kind) {
                                                            "callback" -> {
                                                                val dBytes = btn.data ?: ByteArray(0)
                                                                telegram.clickCallbackButton(msg.chatId, msg.id, dBytes) { ans, resUrl ->
                                                                    if (!ans.isNullOrBlank()) {
                                                                        view.announceForAccessibility(ans)
                                                                    } else if (resUrl.isNullOrBlank()) {
                                                                        view.announceForAccessibility("Tugma bajarildi")
                                                                    }
                                                                    if (!resUrl.isNullOrBlank()) {
                                                                        runCatching {
                                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(resUrl)))
                                                                        }
                                                                    }
                                                                }
                                                            }
                                                            "copy" -> {
                                                                if (btn.url.isNotBlank()) {
                                                                    copyToClipboard(context, btn.url)
                                                                    view.announceForAccessibility("Nusxa olindi")
                                                                }
                                                            }
                                                            "url" -> {
                                                                if (btn.url.isNotBlank()) {
                                                                    runCatching {
                                                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(btn.url)))
                                                                    }
                                                                }
                                                            }
                                                            "webapp" -> {
                                                                if (btn.url.isNotBlank()) {
                                                                    telegram.openWebAppUrl(chat.id, botPanel.botUserId, btn.url) { signedUrl ->
                                                                        miniAppUrl = signedUrl
                                                                    }
                                                                }
                                                            }
                                                            "switch_inline" -> {
                                                                val prefix = if (botPanel.botUsername.isNotBlank()) "@${botPanel.botUsername} " else ""
                                                                messageInput = "$prefix${btn.switchQuery}"
                                                            }
                                                        }
                                                    },
                                                    modifier = Modifier.weight(1f)
                                                ) {
                                                    Text(btn.text)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            if (!settings.blindModeEnabled || settings.showQuickForwardButton) {
                                TextButton(onClick = { forwardTargetMessages = listOf(msg.id) to false }) {
                                    Text("Ulashish")
                                }
                            }
                            if ((!settings.blindModeEnabled || settings.showChannelCommentsButton) && msg.canGetComments) {
                                TextButton(onClick = {
                                    telegram.openCommentsThread(msg.chatId, msg.id, onOpenCommentsChat)
                                }) {
                                    Text("Izohlar (${msg.commentCount})")
                                }
                            }
                        }
                    }

                }
            }

                val isAtBottom = !listState.canScrollForward
                if (messages.isNotEmpty() && !isAtBottom) {
                    androidx.compose.material3.SmallFloatingActionButton(
                        onClick = {
                            coroutineScope.launch {
                                listState.scrollToItem(messages.lastIndex + 1)
                                telegram.markChatReadUpToLatest(chat.id)
                                view.announceForAccessibility("Oxirgi xabarga o‘tildi")
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = if (playingMessageId != null) 68.dp else 16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "Oxirgi xabarga o‘tish"
                        )
                    }
                }

                if (activeMediaMessageId != null) {
                    val totalSec = (playbackDurMs / 1000f).coerceAtLeast(10f)
                    val currentSec = (playbackPosMs / 1000f).coerceIn(0f, totalSec)
                    val stepsCount = ((totalSec / 10f).toInt() - 1).coerceAtLeast(0)
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.95f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {
                                    contentDescription = "O‘tkazish slayderi. Tepaga yoki pastga surib 10 soniyadan o‘tkazing"
                                    progressBarRangeInfo = ProgressBarRangeInfo(
                                        current = currentSec,
                                        range = 0f..totalSec,
                                        steps = stepsCount
                                    )
                                    setProgress { targetSec ->
                                        val delta = targetSec - currentSec
                                        val newSec = when {
                                            delta > 0.1f -> (currentSec + 10f).coerceAtMost(totalSec)
                                            delta < -0.1f -> (currentSec - 10f).coerceAtLeast(0f)
                                            else -> targetSec.coerceIn(0f, totalSec)
                                        }
                                        voiceHelper.seekToMs((newSec * 1000f).toLong())
                                        true
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                val posSec = (playbackPosMs / 1000L).toInt()
                                val durSec = (playbackDurMs / 1000L).toInt()
                                Text(
                                    text = "O‘tkazish: ${posSec / 60}:${(posSec % 60).toString().padStart(2, '0')} / ${durSec / 60}:${(durSec % 60).toString().padStart(2, '0')}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                                Text("↕ ±10s", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = { voiceHelper.seekRelative(-10_000) }) { Text("-10s") }
                            OutlinedButton(onClick = { voiceHelper.seekRelative(10_000) }) { Text("+10s") }
                            OutlinedButton(onClick = {
                                val sp = voiceHelper.cycleSpeed()
                                view.announceForAccessibility("Tezlik ${sp}x")
                            }) { Text("${voiceHelper.playbackSpeed.value}x") }
                            OutlinedButton(onClick = { voiceHelper.stopPlaying() }) { Text("To‘xtatish") }
                        }
                    }
                }
            }

            if (selectedMessageIds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("${selectedMessageIds.size} ta", style = MaterialTheme.typography.labelLarge)
                    Button(onClick = { forwardTargetMessages = selectedMessageIds to false }) {
                        Text("Yo‘naltirish")
                    }
                    OutlinedButton(onClick = { forwardTargetMessages = selectedMessageIds to true }) {
                        Text("Muallifsiz")
                    }
                    TextButton(onClick = { selectedMessageIds = emptyList() }) {
                        Text("Bekor")
                    }
                }
            }

            if (replyToId != 0L) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Xabarga javob yozilmoqda", style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { replyToId = 0L }) { Text("Bekor qilish") }
                }
            }

            if (showBotControls && (chat.isBot || botPanel.replyKeyboardRows.isNotEmpty())) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (chat.isBot) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showBotCommandsDialog = true },
                                modifier = Modifier.weight(1f)
                            ) { Text("Bot buyruqlari") }
                            if (botPanel.menuWebAppUrl.isNotBlank()) {
                                Button(
                                    onClick = {
                                        telegram.openWebAppUrl(chat.id, botPanel.botUserId, botPanel.menuWebAppUrl) { signedUrl ->
                                            miniAppUrl = signedUrl
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(botPanel.menuWebAppText.ifBlank { "Mini ilova" }) }
                            }
                        }
                    }
                    botPanel.replyKeyboardRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            row.forEach { rBtn ->
                                OutlinedButton(
                                    onClick = {
                                        when (rBtn.kind) {
                                            "contact" -> {
                                                telegram.sendMyContact(chat.id)
                                                view.announceForAccessibility("Kontakt yuborildi")
                                            }
                                            "webapp" -> {
                                                telegram.openWebAppUrl(chat.id, botPanel.botUserId, rBtn.url) { signedUrl ->
                                                    miniAppUrl = signedUrl
                                                }
                                            }
                                            else -> telegram.sendTextMessage(chat.id, rBtn.text)
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(rBtn.text) }
                            }
                        }
                    }
                }
            }

            if (!isJoinedLocal && (chat.isChannel || chat.isGroup)) {
                Button(
                    onClick = {
                        telegram.joinChat(chat.id) { resMsg ->
                            isJoinedLocal = true
                            view.announceForAccessibility(resMsg)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(if (chat.isChannel) "Kanalga obuna bo‘lish" else "Guruhga qo‘shilish")
                }
            }

            if (!chat.canSendMessages) {
                Text(
                    text = if (chat.isChannel) "Kanal — faqat o‘qish uchun" else "Xabar yozish cheklangan",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp)
                )
            } else Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!settings.blindModeEnabled || settings.showEmojiButton) {
                    IconButton(onClick = { /* Emodzi paneli keyingi bosqichda */ }) {
                        Icon(Icons.Default.Mood, contentDescription = "Emodzi")
                    }
                }
                if (!settings.blindModeEnabled || settings.showAttachButton) {
                    IconButton(onClick = { filePickerLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Fayl biriktirish")
                    }
                }
                OutlinedTextField(
                    value = messageInput,
                    onValueChange = { messageInput = it },
                    placeholder = { Text("Xabar yozing...") },
                    modifier = Modifier.weight(1f),
                    maxLines = 4
                )
                if (messageInput.isNotBlank()) {
                    IconButton(onClick = {
                        telegram.sendTextMessage(chat.id, messageInput, replyToId)
                        messageInput = ""
                        replyToId = 0L
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Yuborish")
                    }
                } else {
                    val modeLabel = if (isVideoMode) {
                        "Videoxabar yozish. Yozish uchun 1 soniya bosib turing, qo‘yib yuborganda ketadi. Ovozli rejimga o‘tish uchun ikki marta bosing"
                    } else {
                        "Ovozli xabar yozish. Yozish uchun 1 soniya bosib turing, qo‘yib yuborganda ketadi. Videoxabar rejimiga o‘tish uchun ikki marta bosing"
                    }
                    OutlinedButton(
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (!isRecording && (now - lastRecordEndMs > 700L)) {
                                isVideoMode = !isVideoMode
                                view.announceForAccessibility(
                                    if (isVideoMode) "Videoxabar rejimiga o‘tildi" else "Ovozli xabar rejimiga o‘tildi"
                                )
                            }
                        },
                        modifier = Modifier
                            .pointerInput(chat.id, isVideoMode) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val earlyUp = withTimeoutOrNull(1000L) {
                                        waitForUpOrCancellation()
                                    }
                                    if (earlyUp == null) {
                                        val hasPerm = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasPerm) {
                                            lastRecordEndMs = System.currentTimeMillis()
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        } else if (isVideoMode) {
                                            lastRecordEndMs = System.currentTimeMillis()
                                            val outF = File(context.cacheDir, "cam_vid_${System.currentTimeMillis()}.mp4")
                                            pendingVideoCaptureFile = outF
                                            val capUri = androidx.core.content.FileProvider.getUriForFile(
                                                context,
                                                "${context.packageName}.fileprovider",
                                                outF
                                            )
                                            videoCaptureLauncher.launch(capUri)
                                        } else {
                                            val amRec = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
                                            runCatching { amRec?.interrupt() }
                                            val started = voiceHelper.startRecording()
                                            if (started) {
                                                recordStartMs = System.currentTimeMillis()
                                                isRecordingLocked = false
                                                soundManager.playRecordStart(settings.chatSoundLevel)
                                                var cancelled = false
                                                var locked = false
                                                val startPos = down.position
                                                while (true) {
                                                    val event = awaitPointerEvent()
                                                    val change = event.changes.firstOrNull { it.id == down.id }
                                                        ?: event.changes.firstOrNull()
                                                    if (change == null || !change.pressed) {
                                                        break
                                                    }
                                                    val dx = change.position.x - startPos.x
                                                    val dy = change.position.y - startPos.y
                                                    if (dx < -110f) {
                                                        cancelled = true
                                                        change.consume()
                                                        break
                                                    }
                                                    if (dy < -110f) {
                                                        locked = true
                                                        change.consume()
                                                        break
                                                    }
                                                }
                                                if (cancelled) {
                                                    lastRecordEndMs = System.currentTimeMillis()
                                                    isRecordingLocked = false
                                                    voiceHelper.cancelRecording()
                                                    soundManager.vibrateShort()
                                                    view.announceForAccessibility("Ovozli xabar bekor qilindi")
                                                } else if (locked) {
                                                    isRecordingLocked = true
                                                    soundManager.vibrateShort()
                                                } else {
                                                    lastRecordEndMs = System.currentTimeMillis()
                                                    val file = voiceHelper.stopRecording()
                                                    val secs = ((System.currentTimeMillis() - recordStartMs) / 1000L).toInt().coerceAtLeast(1)
                                                    soundManager.playRecordStop(settings.chatSoundLevel)
                                                    if (file != null) {
                                                        telegram.sendVoiceMessage(chat.id, file.absolutePath, secs, replyToId)
                                                        replyToId = 0L
                                                        view.announceForAccessibility("Ovozli xabar yuborilmoqda")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            .semantics {
                                contentDescription = modeLabel
                                customActions = listOf(
                                    CustomAccessibilityAction("Ovozli va videoxabar rejimini almashtirish") {
                                        if (!isRecording) {
                                            isVideoMode = !isVideoMode
                                            view.announceForAccessibility(
                                                if (isVideoMode) "Videoxabar rejimiga o‘tildi" else "Ovozli xabar rejimiga o‘tildi"
                                            )
                                        }
                                        true
                                    }
                                )
                            }
                    ) {
                        Icon(
                            imageVector = when {
                                isRecording -> Icons.Default.Stop
                                isVideoMode -> Icons.Default.Videocam
                                else -> Icons.Default.Mic
                            },
                            contentDescription = null
                        )
                    }
                }
            }
        }
    }

    if (isRecordingLocked && isRecording) {
        val sendLockedVoice = {
            isRecordingLocked = false
            lastRecordEndMs = System.currentTimeMillis()
            val file = voiceHelper.stopRecording()
            val secs = ((System.currentTimeMillis() - recordStartMs) / 1000L).toInt().coerceAtLeast(1)
            soundManager.playRecordStop(settings.chatSoundLevel)
            if (file != null) {
                telegram.sendVoiceMessage(chat.id, file.absolutePath, secs, replyToId)
                replyToId = 0L
                view.announceForAccessibility("Ovozli xabar yuborilmoqda")
            }
        }
        val cancelLockedVoice = {
            isRecordingLocked = false
            lastRecordEndMs = System.currentTimeMillis()
            voiceHelper.cancelRecording()
            soundManager.vibrateShort()
            view.announceForAccessibility("Ovozli xabar bekor qilindi")
        }
        val isTalkBackOn = remember(isRecordingLocked) {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            am?.isTouchExplorationEnabled == true
        }
        var overlayModifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.28f))
        overlayModifier = if (isTalkBackOn) {
            overlayModifier
                .clickable(onClickLabel = "Ovozli xabarni yuborish") { sendLockedVoice() }
                .semantics {
                    contentDescription = "Ovozli xabar yozilmoqda. Yuborish uchun ekranning istalgan joyiga ikki marta bosing"
                    customActions = listOf(
                        CustomAccessibilityAction("Ovozli xabarni bekor qilish") {
                            cancelLockedVoice()
                            true
                        }
                    )
                }
        } else {
            overlayModifier
                .pointerInput(isRecordingLocked) {
                    detectTapGestures(onDoubleTap = { sendLockedVoice() })
                }
                .pointerInput(isRecordingLocked) {
                    var totalDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { totalDrag = 0f },
                        onHorizontalDrag = { _, dragAmount ->
                            totalDrag += dragAmount
                            if (totalDrag < -110f && isRecordingLocked) {
                                cancelLockedVoice()
                            }
                        }
                    )
                }
        }
        Box(
            modifier = overlayModifier,
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Ovozli xabar yozilmoqda (qulflangan)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Yuborish uchun ekranning istalgan joyiga ikki marta bosing, bekor qilish uchun chapga suring.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { cancelLockedVoice() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Bekor qilish")
                        }
                        Button(
                            onClick = { sendLockedVoice() },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Yuborish")
                        }
                    }
                }
            }
        }
    }

    selectedMenuMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedMenuMessage = null },
            title = { Text("Xabar amallari") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = {
                            replyToId = msg.id
                            selectedMenuMessage = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Javob berish") }

                    if (msg.replyToMessageId != 0L) {
                        OutlinedButton(
                            onClick = {
                                val targetId = msg.replyToMessageId
                                selectedMenuMessage = null
                                val idx = messages.indexOfFirst { it.id == targetId }
                                if (idx >= 0) {
                                    jumpTargetMessageId = targetId
                                } else {
                                    telegram.jumpToMessage(chat.id, targetId) {
                                        jumpTargetMessageId = targetId
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Javob yozilgan xabarga o‘tish") }
                    }

                    val repliesToMsg = messages.filter { it.replyToMessageId == msg.id }
                    if (repliesToMsg.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                selectedMenuMessage = null
                                if (repliesToMsg.size == 1) {
                                    jumpTargetMessageId = repliesToMsg.first().id
                                } else {
                                    repliesPickerList = repliesToMsg
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (repliesToMsg.size == 1) "Javobli xabarga o‘tish"
                                else "Javobli xabarlarga o‘tish (${repliesToMsg.size})"
                            )
                        }
                    }

                    if (msg.text.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                copyToClipboard(context, msg.text)
                                selectedMenuMessage = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Nusxa olish") }
                    }

                    OutlinedButton(
                        onClick = {
                            if (msg.id !in selectedMessageIds) {
                                selectedMessageIds = selectedMessageIds + msg.id
                            }
                            selectedMenuMessage = null
                            view.announceForAccessibility("Tanlash rejimi yoqildi. Endi boshqa xabarlarni ham ikki marta bosib tanlashingiz mumkin")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Xabarni yo‘naltirish uchun tanlash") }

                    OutlinedButton(
                        onClick = {
                            forwardTargetMessages = listOf(msg.id) to false
                            selectedMenuMessage = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Yo‘naltirish") }

                    OutlinedButton(
                        onClick = {
                            forwardTargetMessages = listOf(msg.id) to true
                            selectedMenuMessage = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Muallifsiz yo‘naltirish (Без автора)") }

                    if (msg.fileId != null && msg.isDownloaded && !msg.localFilePath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = {
                                val path = msg.localFilePath
                                selectedMenuMessage = null
                                val openRes = openLocalFile(context, path)
                                if (openRes != null) view.announceForAccessibility(openRes)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Boshqa ilovada ochish (Mi Video va b.)") }
                        OutlinedButton(
                            onClick = {
                                val resMsg = saveFileToDownloads(context, msg.localFilePath)
                                selectedMenuMessage = null
                                view.announceForAccessibility(resMsg)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Galereyaga / Yuklamalarga saqlash") }
                    }

                    if (msg.forwardChatId != 0L || msg.forwardUserId != 0L) {
                        val srcLabel = msg.forwardSourceName?.takeIf { it.isNotBlank() } ?: "Asl manba"
                        OutlinedButton(
                            onClick = {
                                val targetChatId = msg.forwardChatId
                                val targetUserId = msg.forwardUserId
                                selectedMenuMessage = null
                                if (targetChatId != 0L) {
                                    telegram.openChatById(targetChatId) { summary, err ->
                                        if (summary != null) {
                                            onOpenChatSummary(summary)
                                        } else {
                                            view.announceForAccessibility(err ?: "Asl manbaga o‘tib bo‘lmadi")
                                        }
                                    }
                                } else if (targetUserId != 0L) {
                                    telegram.openPrivateChatByUserId(targetUserId) { summary, err ->
                                        if (summary != null) {
                                            onOpenChatSummary(summary)
                                        } else {
                                            view.announceForAccessibility(err ?: "Asl manbaga o‘tib bo‘lmadi")
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Asl manbaga o‘tish ($srcLabel)") }
                    }

                    if (msg.canGetComments) {
                        OutlinedButton(
                            onClick = {
                                selectedMenuMessage = null
                                telegram.openCommentsThread(msg.chatId, msg.id, onOpenCommentsChat)
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Izohlarni ko‘rish (${msg.commentCount})") }
                    }

                    if (!chat.isPrivate && !msg.isOutgoing && msg.senderUserId != 0L) {
                        OutlinedButton(
                            onClick = {
                                selectedMenuMessage = null
                                telegram.openPrivateChatByUserId(msg.senderUserId) { summary, err ->
                                    if (summary != null) {
                                        onOpenChatSummary(summary)
                                    } else {
                                        view.announceForAccessibility(err ?: "Shaxsiy chatni ochib bo‘lmadi")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Shaxsiy chatga o‘tish (${msg.senderName})") }
                    }

                    if (msg.isOutgoing && msg.text.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                editMessageTextInput = msg.text
                                editingMessage = msg
                                selectedMenuMessage = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Xabarni tahrirlash") }
                    }

                    OutlinedButton(
                        onClick = {
                            telegram.pinMessage(msg.chatId, msg.id)
                            selectedMenuMessage = null
                            view.announceForAccessibility("Xabar yuqoriga qadaldi")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Xabarni qadash (Pin)") }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("👍", "❤️", "🔥", "👏").forEach { em ->
                            OutlinedButton(
                                onClick = {
                                    telegram.addReaction(msg.chatId, msg.id, em)
                                    selectedMenuMessage = null
                                    view.announceForAccessibility("$em reaksiyasi qo‘yildi")
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text(em) }
                        }
                    }

                    if (msg.canBeDeleted) {
                        OutlinedButton(
                            onClick = {
                                deleteForBoth = true
                                deleteConfirmMessage = msg
                                selectedMenuMessage = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("O‘chirish") }
                    }

                    if (msg.links.isNotEmpty()) {
                        msg.links.forEach { url ->
                            val isTel = url.startsWith("tel:")
                            val displayLabel = if (isTel) {
                                "Telefon raqami: ${url.removePrefix("tel:")}"
                            } else {
                                "Havolani ochish: $url"
                            }
                            Button(
                                onClick = {
                                    selectedMenuMessage = null
                                    if (isTel) {
                                        phoneActionTarget = url.removePrefix("tel:")
                                    } else {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(displayLabel)
                            }
                        }
                    } else {
                        OutlinedButton(
                            onClick = {},
                            enabled = false,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Havola yo‘q")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { selectedMenuMessage = null }) { Text("Yopish") }
            }
        )
    }

    if (repliesPickerList.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { repliesPickerList = emptyList() },
            title = { Text("Javobli xabarlar (${repliesPickerList.size} ta)") },
            text = {
                LazyColumn(
                    modifier = Modifier.height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(repliesPickerList.size) { rIdx ->
                        val r = repliesPickerList[rIdx]
                        val snippet = r.text.ifBlank { r.mediaTypeLabel ?: "Xabar" }.take(50)
                        OutlinedButton(
                            onClick = {
                                repliesPickerList = emptyList()
                                jumpTargetMessageId = r.id
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${r.senderName} (${r.timeText}): $snippet")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { repliesPickerList = emptyList() }) { Text("Yopish") }
            }
        )
    }

    deleteConfirmMessage?.let { delMsg ->
        AlertDialog(
            onDismissRequest = { deleteConfirmMessage = null },
            title = { Text("Xabarni o‘chirish") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Ushbu xabarni o‘chirmoqchimisiz?")
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { deleteForBoth = !deleteForBoth },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        androidx.compose.material3.Checkbox(
                            checked = deleteForBoth,
                            onCheckedChange = { deleteForBoth = it }
                        )
                        Text("Ikkala tomon uchun ham o‘chirish")
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val rev = deleteForBoth
                    deleteConfirmMessage = null
                    telegram.deleteMessage(delMsg.chatId, delMsg.id, revoke = rev) { statusMsg ->
                        if (!statusMsg.isNullOrBlank()) view.announceForAccessibility(statusMsg)
                    }
                }) { Text("O‘chirish") }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmMessage = null }) { Text("Bekor qilish") }
            }
        )
    }

    forwardTargetMessages?.let { (msgIds, withoutAuthor) ->
        ChatPickerDialog(
            title = if (withoutAuthor) "Muallifsiz qayerga yuborilsin?" else "Qayerga yo‘naltirilsin?",
            chats = allChats,
            showStripLinksOption = withoutAuthor,
            allowMultiSelect = true,
            onSelectConfigured = { targets, stripLinks ->
                telegram.forwardMessages(
                    fromChatId = chat.id,
                    messageIds = msgIds,
                    toChatIds = targets.map { it.id },
                    withoutAuthor = withoutAuthor,
                    stripLinks = stripLinks
                )
                forwardTargetMessages = null
                selectedMessageIds = emptyList()
                val label = if (targets.size == 1) targets.first().title else "${targets.size} ta chatga"
                view.announceForAccessibility("$label yuborildi")
            },
            onDismiss = { forwardTargetMessages = null }
        )
    }

    if (showMoreActions) {
        AlertDialog(
            onDismissRequest = { showMoreActions = false },
            title = { Text("Boshqa amallar") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            if (firstUnreadIndex >= 0 && firstUnreadIndex < messages.size) {
                                jumpTargetMessageId = messages[firstUnreadIndex].id
                            } else if (chat.unreadCount > 0 && chat.lastReadInboxMessageId > 0L) {
                                telegram.jumpToMessage(chat.id, chat.lastReadInboxMessageId) {
                                    val loaded = telegram.messages.value
                                    val nextIdx = loaded.indexOfFirst { it.id > chat.lastReadInboxMessageId && !it.isOutgoing }
                                    if (nextIdx >= 0) {
                                        jumpTargetMessageId = loaded[nextIdx].id
                                    } else {
                                        view.announceForAccessibility("O‘qilmagan xabarlar topilmadi")
                                    }
                                }
                            } else {
                                view.announceForAccessibility("O‘qilmagan xabarlar yo‘q")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("O‘qilmagan xabarlarni topish") }
                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            telegram.loadOlderMessages(chat.id)
                            coroutineScope.launch {
                                if (messages.isNotEmpty()) listState.scrollToItem(0)
                                view.announceForAccessibility("Birinchi xabarga o‘tildi")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Birinchi xabarga o‘tish") }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            coroutineScope.launch {
                                if (messages.isNotEmpty()) {
                                    listState.scrollToItem(messages.lastIndex + 1)
                                    telegram.markChatReadUpToLatest(chat.id)
                                }
                                view.announceForAccessibility("Oxirgi xabarga o‘tildi")
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Oxirgi xabarga o‘tish") }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            showDatePicker = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sana bo‘yicha o‘tish (Kalendar)") }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            showSearchDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Xabarlardan qidirish") }

                    if (chat.canSendMessages) {
                        OutlinedButton(
                            onClick = {
                                showMoreActions = false
                                showCreatePollDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("So‘rovnoma yaratish") }
                    }
                    if (chat.isGroup || chat.isChannel) {
                        OutlinedButton(
                            onClick = {
                                showMoreActions = false
                                showEditChatDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Nomi va tavsifini tahrirlash") }
                        OutlinedButton(
                            onClick = {
                                showMoreActions = false
                                telegram.getOrCreateInviteLink(chat.id) { link ->
                                    if (!link.isNullOrBlank()) {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("Invite", link))
                                        view.announceForAccessibility("Taklif havolasi nusxalandi")
                                    } else {
                                        view.announceForAccessibility("Taklif havolasini olish imkoni bo‘lmadi")
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Taklif havolasini nusxalash") }
                    }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            telegram.toggleMuteChat(chat.id, chat.isMuted)
                            view.announceForAccessibility(
                                if (chat.isMuted) "Bildirishnomalar yoqildi" else "Bildirishnomalar o‘chirildi"
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (chat.isMuted) "Bildirishnomalarni yoqish" else "Bildirishnomalarni o‘chirish")
                    }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            confirmAction = "clear"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Tarixni tozalash") }

                    OutlinedButton(
                        onClick = {
                            showMoreActions = false
                            confirmAction = "delete"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (chat.isChannel || chat.isGroup) "Guruh/kanaldan chiqish" else "Chatni o‘chirish")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMoreActions = false }) { Text("Yopish") }
            }
        )
    }

    if (showEditChatDialog) {
        AlertDialog(
            onDismissRequest = { showEditChatDialog = false },
            title = { Text("Guruh / kanalni tahrirlash") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = editChatTitleInput,
                        onValueChange = { editChatTitleInput = it },
                        label = { Text("Yangi nom") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editChatDescInput,
                        onValueChange = { editChatDescInput = it },
                        label = { Text("Tavsif") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        telegram.updateChatTitleAndDescription(chat.id, editChatTitleInput, editChatDescInput) { msg ->
                            view.announceForAccessibility(msg)
                        }
                        showEditChatDialog = false
                    }
                ) { Text("Saqlash") }
            },
            dismissButton = {
                TextButton(onClick = { showEditChatDialog = false }) { Text("Bekor qilish") }
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val picked = datePickerState.selectedDateMillis
                        showDatePicker = false
                        if (picked != null) {
                            telegram.jumpToDate(chat.id, picked) { targetMsgId ->
                                if (targetMsgId != 0L) {
                                    coroutineScope.launch {
                                        delay(120)
                                        val currentList = telegram.messages.value
                                        val tIdx = currentList.indexOfFirst { it.id == targetMsgId }
                                        if (tIdx >= 0) {
                                            listState.scrollToItem(tIdx + 1)
                                            view.announceForAccessibility("Tanlangan sanadagi xabarlarga o‘tildi")
                                        }
                                    }
                                } else {
                                    view.announceForAccessibility("Bu sanada xabar topilmadi")
                                }
                            }
                        }
                    }
                ) { Text("O‘tish") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("Bekor qilish") }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    phoneActionTarget?.let { phone ->
        AlertDialog(
            onDismissRequest = { phoneActionTarget = null },
            title = { Text("Telefon raqami: $phone") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            phoneActionTarget = null
                            telegram.openChatByPhone(phone) { summary, err ->
                                if (summary != null) {
                                    onOpenChatSummary(summary)
                                } else {
                                    view.announceForAccessibility(err ?: "Foydalanuvchi topilmadi")
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Telegramda yozish") }
                    OutlinedButton(
                        onClick = {
                            phoneActionTarget = null
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Oddiy telefondan qo‘ng‘iroq qilish") }
                    OutlinedButton(
                        onClick = {
                            phoneActionTarget = null
                            view.announceForAccessibility("Ochilgramda jonli Telegram qo‘ng‘iroq ovozi hozircha qo‘llab-quvvatlanmaydi. Oddiy telefondan qo‘ng‘iroq qilishingiz mumkin")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Telegramdan qo‘ng‘iroq qilish") }
                    OutlinedButton(
                        onClick = {
                            phoneActionTarget = null
                            contactEditUserId = 0L
                            contactEditPhone = phone
                            contactEditFirst = ""
                            contactEditLast = ""
                            showContactEditDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Telegram kontaktlariga saqlash") }
                    OutlinedButton(
                        onClick = {
                            copyToClipboard(context, phone)
                            phoneActionTarget = null
                            view.announceForAccessibility("Raqam nusxalandi")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Raqamni nusxalash") }
                }
            },
            confirmButton = {
                TextButton(onClick = { phoneActionTarget = null }) { Text("Yopish") }
            }
        )
    }

    if (showCallTypeDialog && chatDetails?.userId != null && chatDetails?.userId != 0L) {
        val targetUid = chatDetails!!.userId
        AlertDialog(
            onDismissRequest = { showCallTypeDialog = false },
            title = { Text("Telegram qo‘ng‘iroq") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            showCallTypeDialog = false
                            telegram.startTelegramCall(targetUid, isVideo = false)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Ovozli qo‘ng‘iroq") }
                    OutlinedButton(
                        onClick = {
                            showCallTypeDialog = false
                            telegram.startTelegramCall(targetUid, isVideo = true)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Video qo‘ng‘iroq") }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCallTypeDialog = false }) { Text("Bekor qilish") }
            }
        )
    }

    activeCallStatus?.let { cStatus ->
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Telegram qo‘ng‘iroq") },
            text = { Text(cStatus) },
            confirmButton = {
                Button(onClick = { telegram.discardTelegramCall() }) {
                    Text("Tugatish")
                }
            }
        )
    }

    if (showContactEditDialog) {
        AlertDialog(
            onDismissRequest = { showContactEditDialog = false },
            title = { Text(if (contactEditUserId != 0L) "Telegram kontakti" else "Kontaktga saqlash") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = contactEditFirst,
                        onValueChange = { contactEditFirst = it },
                        label = { Text("Ism") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactEditLast,
                        onValueChange = { contactEditLast = it },
                        label = { Text("Familiya (ixtiyoriy)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = contactEditPhone,
                        onValueChange = { contactEditPhone = it },
                        label = { Text("Telefon raqami") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        telegram.saveTelegramContact(
                            userId = contactEditUserId,
                            phone = contactEditPhone,
                            firstName = contactEditFirst,
                            lastName = contactEditLast
                        ) { resMsg ->
                            view.announceForAccessibility(resMsg)
                        }
                        showContactEditDialog = false
                    }
                ) { Text("Saqlash") }
            },
            dismissButton = {
                TextButton(onClick = { showContactEditDialog = false }) { Text("Bekor qilish") }
            }
        )
    }

    if (showSearchDialog) {
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Xabarlardan qidirish") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = { Text("Qidirilayotgan so‘z") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            telegram.searchMessagesInChat(chat.id, searchQuery) { hits ->
                                searchResults = hits
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Qidirish") }

                    LazyColumn(modifier = Modifier.height(220.dp)) {
                        items(searchResults.size) { i ->
                            Text(
                                text = searchResults[i],
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) { Text("Yopish") }
            }
        )
    }

    confirmAction?.let { action ->
        val isClear = action == "clear"
        AlertDialog(
            onDismissRequest = { confirmAction = null },
            title = { Text(if (isClear) "Tarixni tozalash" else "Chatni o‘chirish / Chiqish") },
            text = {
                Text(
                    if (isClear) "Haqiqatan ham ushbu chat tarixini tozalamoqchimisiz?"
                    else "Haqiqatan ham bu amalni bajarmoqchimisiz?"
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmAction = null
                    if (isClear) {
                        telegram.clearChatHistory(chat.id)
                        view.announceForAccessibility("Tarix tozalandi")
                    } else {
                        telegram.deleteOrLeaveChat(chat.id, chat.isChannel || chat.isGroup) {
                            onBack()
                        }
                    }
                }) { Text("Ha, tasdiqlayman") }
            },
            dismissButton = {
                TextButton(onClick = { confirmAction = null }) { Text("Bekor qilish") }
            }
        )
    }

    if (showChatDetails && chatDetails != null) {
        val d = chatDetails!!
        AlertDialog(
            onDismissRequest = {
                showChatDetails = false
                telegram.clearChatDetails()
            },
            title = { Text(d.title) },
            text = {
                LazyColumn(
                    modifier = Modifier.height(380.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item {
                        if (d.subtitle.isNotBlank()) Text(d.subtitle, style = MaterialTheme.typography.titleSmall)
                        if (d.phone.isNotBlank()) Text("Telefon: ${d.phone}")
                        if (d.username.isNotBlank()) Text("Username: ${d.username}")
                        if (d.bio.isNotBlank()) Text("Ma’lumot: ${d.bio}")
                        if (d.inviteLink.isNotBlank()) {
                            OutlinedButton(
                                onClick = { copyToClipboard(context, d.inviteLink) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Havolani nusxalash: ${d.inviteLink}") }
                        }
                        if (d.userId != 0L) {
                            Button(
                                onClick = { showCallTypeDialog = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Telegram qo‘ng‘iroq") }
                            if (!d.isContact) {
                                Button(
                                    onClick = {
                                        contactEditUserId = d.userId
                                        contactEditPhone = d.phone
                                        contactEditFirst = d.firstName
                                        contactEditLast = d.lastName
                                        showContactEditDialog = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Kontaktga qo‘shish") }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        contactEditUserId = d.userId
                                        contactEditPhone = d.phone
                                        contactEditFirst = d.firstName
                                        contactEditLast = d.lastName
                                        showContactEditDialog = true
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Kontaktni tahrirlash") }
                                OutlinedButton(
                                    onClick = {
                                        telegram.removeTelegramContact(d.userId) { msg ->
                                            view.announceForAccessibility(msg)
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Kontaktdan o‘chirish") }
                            }
                        }
                        if (d.canAddMembers) {
                            Button(
                                onClick = {
                                    val hasPerm = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.READ_CONTACTS
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (hasPerm) {
                                        telegram.loadContactsForInvite { list ->
                                            inviteContacts = list
                                            showInviteDialog = true
                                        }
                                    } else {
                                        contactsPermForInvite.launch(Manifest.permission.READ_CONTACTS)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("A’zolar qo‘shish") }
                        }
                        if (d.hasActiveVideoChat && d.groupCallId != 0) {
                            Button(
                                onClick = {
                                    telegram.loadGroupCallDetails(d.groupCallId) { info ->
                                        videoChatStatusText = info
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Videochat: Mavjud (kirish)") }
                        } else {
                            OutlinedButton(
                                onClick = {},
                                enabled = false,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Videochat: Mavjud emas") }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("Umumiy media va havolalar (ochish uchun bosing):", style = MaterialTheme.typography.titleSmall)
                    }
                    val mediaButtons: List<Triple<String, TdApi.SearchMessagesFilter, String>> = listOf(
                        Triple("Fayllar (${d.fileCount})", TdApi.SearchMessagesFilterDocument(), "Fayllar"),
                        Triple("Musiqalar (${d.audioCount})", TdApi.SearchMessagesFilterAudio(), "Musiqalar"),
                        Triple("Havolalar (${d.linkCount})", TdApi.SearchMessagesFilterUrl(), "Havolalar"),
                        Triple("Ovozli xabarlar (${d.voiceCount})", TdApi.SearchMessagesFilterVoiceNote(), "Ovozli xabarlar"),
                        Triple("Rasmlar (${d.photoCount})", TdApi.SearchMessagesFilterPhoto(), "Rasmlar"),
                        Triple("Videolar (${d.videoCount})", TdApi.SearchMessagesFilterVideo(), "Videolar")
                    )
                    items(mediaButtons.size) { idx ->
                        val itemTuple = mediaButtons[idx]
                        val label = itemTuple.first
                        val filter = itemTuple.second
                        val title = itemTuple.third
                        OutlinedButton(
                            onClick = {
                                telegram.searchSharedMedia(d.chatId, filter) { items ->
                                    sharedMediaItems = items
                                    sharedMediaTitle = title
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(label) }
                    }
                    if (d.members.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            Text("Guruh a’zolari (${d.members.size} ta):", style = MaterialTheme.typography.titleSmall)
                        }
                        items(d.members.size) { mIdx ->
                            val member = d.members[mIdx]
                            OutlinedButton(
                                onClick = {
                                    telegram.openPrivateChatByUserId(member.userId) { summary, err ->
                                        if (summary != null) {
                                            showChatDetails = false
                                            telegram.clearChatDetails()
                                            onOpenChatSummary(summary)
                                        } else {
                                            view.announceForAccessibility(err ?: "Shaxsiy chatni ochib bo‘lmadi")
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .semantics {
                                        contentDescription = "${member.displayName}. Shaxsiy chatga o‘tish uchun ikki marta bosing"
                                    }
                            ) {
                                Text(member.displayName)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showChatDetails = false
                    telegram.clearChatDetails()
                }) { Text("Yopish") }
            }
        )
    }

    sharedMediaTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { sharedMediaTitle = null },
            title = { Text(title) },
            text = {
                if (sharedMediaItems.isEmpty()) {
                    Text("Hech narsa topilmadi")
                } else {
                    LazyColumn(
                        modifier = Modifier.height(340.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sharedMediaItems.size) { idx ->
                            val item = sharedMediaItems[idx]
                            OutlinedButton(
                                onClick = {
                                    if (item.links.isNotEmpty()) {
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.links.first())))
                                        }.onFailure {
                                            view.announceForAccessibility("Havolani ochib bo‘lmadi")
                                        }
                                    } else if (item.fileId == null) {
                                        view.announceForAccessibility("Ushbu xabarda ochiladigan havola topilmadi")
                                    } else if (item.fileId != null) {
                                        if (item.isDownloaded && item.localFilePath != null) {
                                            val isAudioOrVoice = item.mediaTypeLabel?.startsWith("Ovozli") == true ||
                                                item.mediaTypeLabel?.startsWith("Audio") == true
                                            val isVideo = item.mediaTypeLabel?.startsWith("Video") == true
                                            when {
                                                isAudioOrVoice -> voiceHelper.togglePlay(item.id, item.localFilePath, chat.id, if (item.mediaTypeLabel?.startsWith("Audio") == true) "Musiqa ijro qilinmoqda" else "Ovozli xabar ijro qilinmoqda")
                                                isVideo -> playingVideoPath = item.localFilePath
                                                else -> {
                                                    val openRes = openLocalFile(context, item.localFilePath)
                                                    if (openRes != null) view.announceForAccessibility(openRes)
                                                }
                                            }
                                        } else {
                                            downloadStartTime = System.currentTimeMillis()
                                            activeDownloadFileId = item.fileId
                                            pendingAutoPlayMessageId = item.id
                                            telegram.downloadFile(item.fileId)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                val summary = listOfNotNull(
                                    item.mediaTypeLabel,
                                    item.text.takeIf { it.isNotBlank() },
                                    item.links.firstOrNull(),
                                    item.timeText
                                ).joinToString(" — ")
                                Text(summary.ifBlank { "Xabar (${item.timeText})" })
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { sharedMediaTitle = null }) { Text("Yopish") }
            }
        )
    }

    videoChatStatusText?.let { info ->
        AlertDialog(
            onDismissRequest = { videoChatStatusText = null },
            title = { Text("Videochat") },
            text = { Text(info) },
            confirmButton = {
                TextButton(onClick = { videoChatStatusText = null }) { Text("Yopish") }
            }
        )
    }

    if (showBotCommandsDialog) {
        AlertDialog(
            onDismissRequest = { showBotCommandsDialog = false },
            title = { Text("Bot buyruqlari") },
            text = {
                val cmds = if (botPanel.commands.isNotEmpty()) botPanel.commands else listOf(
                    BotCommandItem("/start", "Botni ishga tushirish"),
                    BotCommandItem("/help", "Yordam")
                )
                LazyColumn(
                    modifier = Modifier.height(280.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(cmds.size) { idx ->
                        val c = cmds[idx]
                        OutlinedButton(
                            onClick = {
                                telegram.sendTextMessage(chat.id, c.command)
                                showBotCommandsDialog = false
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (c.description.isNotBlank()) "${c.command} — ${c.description}" else c.command)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showBotCommandsDialog = false }) { Text("Yopish") }
            }
        )
    }

    callbackPopupText?.let { msgText ->
        AlertDialog(
            onDismissRequest = { callbackPopupText = null },
            title = { Text("Bot javobi") },
            text = { Text(msgText) },
            confirmButton = {
                TextButton(onClick = { callbackPopupText = null }) { Text("OK") }
            }
        )
    }

    playingVideoPath?.let { videoPath ->
        val exoVideoPlayer = remember(videoPath) {
            ExoPlayer.Builder(context).setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(uz.ochilgram.app.audio.TdlibDataSourceFactory(context))).build().apply {
                val uri = if (videoPath.startsWith("http://") || videoPath.startsWith("https://")) {
                    Uri.parse(videoPath)
                } else {
                    Uri.fromFile(File(videoPath))
                }
                setMediaItem(MediaItem.fromUri(uri))
                prepare()
                playWhenReady = true
            }
        }
        var isVideoPaused by remember(videoPath) { mutableStateOf(false) }
        DisposableEffect(videoPath) {
            if (voiceHelper.isActivelyPlaying.value) {
                voiceHelper.pausePlaying()
            }
            onDispose {
                runCatching {
                    exoVideoPlayer.stop()
                    exoVideoPlayer.release()
                }
            }
        }
        AlertDialog(
            onDismissRequest = { playingVideoPath = null },
            title = { Text("Video ijrochi") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoVideoPlayer
                                useController = false
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(240.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                exoVideoPlayer.seekTo((exoVideoPlayer.currentPosition - 10_000L).coerceAtLeast(0L))
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("-10s") }
                        Button(
                            onClick = {
                                if (exoVideoPlayer.isPlaying) {
                                    exoVideoPlayer.pause()
                                    isVideoPaused = true
                                } else {
                                    exoVideoPlayer.play()
                                    isVideoPaused = false
                                }
                            },
                            modifier = Modifier.weight(1.4f)
                        ) { Text(if (isVideoPaused) "Davom etish" else "To‘xtatish") }
                        OutlinedButton(
                            onClick = {
                                val dur = exoVideoPlayer.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
                                exoVideoPlayer.seekTo((exoVideoPlayer.currentPosition + 10_000L).coerceAtMost(dur))
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("+10s") }
                    }
                    OutlinedButton(
                        onClick = {
                            playingVideoPath = null
                            val openRes = openLocalFile(context, videoPath)
                            if (openRes != null) view.announceForAccessibility(openRes)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Boshqa ilovada ochish (Mi Video va b.)") }
                }
            },
            confirmButton = {
                TextButton(onClick = { playingVideoPath = null }) { Text("Yopish") }
            }
        )
    }

    miniAppUrl?.let { webUrl ->
        AlertDialog(
            onDismissRequest = { miniAppUrl = null },
            title = { Text("Mini ilova") },
            text = {
                androidx.compose.ui.viewinterop.AndroidView(
                    factory = { ctx ->
                        android.webkit.WebView(ctx).apply {
                            val ws = this.settings
                            ws.javaScriptEnabled = true
                            ws.domStorageEnabled = true
                            webViewClient = android.webkit.WebViewClient()
                            loadUrl(webUrl)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp)
                )
            },
            confirmButton = {
                TextButton(onClick = { miniAppUrl = null }) { Text("Yopish") }
            }
        )
    }

    fileOpenFallbackText?.let { errMsg ->
        AlertDialog(
            onDismissRequest = {
                fileOpenFallbackText = null
                fileOpenFallbackMsg = null
            },
            title = { Text("Faylni ochish") },
            text = { Text(errMsg) },
            confirmButton = {
                val targetPath = fileOpenFallbackMsg?.localFilePath
                if (!targetPath.isNullOrBlank()) {
                    Button(onClick = {
                        val saved = saveFileToDownloads(context, targetPath)
                        fileOpenFallbackText = null
                        fileOpenFallbackMsg = null
                        view.announceForAccessibility(saved)
                    }) {
                        Text("Yuklamalarga saqlash")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    fileOpenFallbackText = null
                    fileOpenFallbackMsg = null
                }) { Text("Yopish") }
            }
        )
    }

    editingMessage?.let { targetMsg ->
        AlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text("Xabarni tahrirlash") },
            text = {
                OutlinedTextField(
                    value = editMessageTextInput,
                    onValueChange = { editMessageTextInput = it },
                    label = { Text("Yangi matn") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    telegram.editMessageText(targetMsg.chatId, targetMsg.id, editMessageTextInput)
                    editingMessage = null
                    view.announceForAccessibility("Xabar tahrirlandi")
                }) { Text("Saqlash") }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) { Text("Bekor qilish") }
            }
        )
    }

    if (showCreatePollDialog) {
        AlertDialog(
            onDismissRequest = { showCreatePollDialog = false },
            title = { Text("So‘rovnoma yaratish") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = pollQuestionInput,
                        onValueChange = { pollQuestionInput = it },
                        label = { Text("Savol") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOption1Input,
                        onValueChange = { pollOption1Input = it },
                        label = { Text("1-variant") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOption2Input,
                        onValueChange = { pollOption2Input = it },
                        label = { Text("2-variant") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOption3Input,
                        onValueChange = { pollOption3Input = it },
                        label = { Text("3-variant (ixtiyoriy)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val opts = listOf(pollOption1Input, pollOption2Input, pollOption3Input).filter { it.isNotBlank() }
                    if (pollQuestionInput.isNotBlank() && opts.size >= 2) {
                        telegram.sendPoll(chat.id, pollQuestionInput, opts)
                        pollQuestionInput = ""
                        pollOption1Input = ""
                        pollOption2Input = ""
                        pollOption3Input = ""
                        showCreatePollDialog = false
                        view.announceForAccessibility("So‘rovnoma yuborildi")
                    }
                }) { Text("Yuborish") }
            },
            dismissButton = {
                TextButton(onClick = { showCreatePollDialog = false }) { Text("Bekor qilish") }
            }
        )
    }

    if (showInviteDialog) {
        AlertDialog(
            onDismissRequest = { showInviteDialog = false },
            title = { Text("A’zo qo‘shish (kontaktlar)") },
            text = {
                if (inviteContacts.isEmpty()) {
                    Text("Kontaktlar topilmadi")
                } else {
                    LazyColumn(modifier = Modifier.height(300.dp)) {
                        items(inviteContacts.size) { i ->
                            val (uid, name) = inviteContacts[i]
                            TextButton(
                                onClick = {
                                    telegram.addMemberToChat(chat.id, uid) { msg ->
                                        view.announceForAccessibility(msg)
                                    }
                                    showInviteDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(name) }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showInviteDialog = false }) { Text("Yopish") }
            }
        )
    }
}

private fun buildAccessibleMessageDescription(
    msg: ChatMessageItem,
    settings: AccessibilitySettings,
    isPlaying: Boolean,
    hideSender: Boolean = false,
    photoRunInfo: Pair<Int, Int>? = null
): String {
    val parts = mutableListOf<String>()
    val bodyParts = mutableListOf<String>()
    if (!msg.forwardSourceName.isNullOrBlank()) {
        bodyParts.add("Uzatilgan: ${msg.forwardSourceName}")
    }
    if (msg.replyToMessageId != 0L || msg.replyToSenderName != null) {
        val rWho = msg.replyToSenderName ?: "Xabar"
        bodyParts.add("$rWho ga javob")
    }
    if (!msg.mediaTypeLabel.isNullOrBlank()) {
        val status = if (isPlaying) "ijro etilmoqda" else if (msg.isDownloaded) "yuklangan" else "yuklanmagan"
        val sizeText = if (!msg.isDownloaded && msg.fileSizeBytes > 0L && msg.mediaTypeLabel != "Rasm") {
            if (msg.fileSizeBytes >= 1024L * 1024L) {
                String.format(java.util.Locale.US, "%.1f MB", msg.fileSizeBytes / (1024.0 * 1024.0))
            } else {
                "${(msg.fileSizeBytes / 1024L).coerceAtLeast(1L)} KB"
            }
        } else null
        val mediaTitle = if (photoRunInfo != null && msg.mediaTypeLabel == "Rasm") {
            "Rasm, ${photoRunInfo.second} tadan ${photoRunInfo.first}-rasm"
        } else {
            msg.mediaTypeLabel
        }
        if (sizeText != null) {
            bodyParts.add("$mediaTitle, $sizeText, $status")
        } else {
            bodyParts.add("$mediaTitle, $status")
        }
    }
    if (msg.text.isNotBlank()) bodyParts.add(msg.text)
    val body = bodyParts.joinToString(". ")

    val showSender = settings.readSender && !hideSender
    if (settings.readOrderSenderFirst) {
        if (showSender) parts.add(msg.senderName)
        if (body.isNotBlank()) parts.add(body)
    } else {
        if (body.isNotBlank()) parts.add(body)
        if (showSender) parts.add(msg.senderName)
    }
    if (settings.readTime) parts.add(msg.timeText)
    if (msg.isOutgoing) {
        if (msg.isSending) {
            val pct = if (msg.uploadProgress > 0) " ${msg.uploadProgress}%" else ""
            parts.add("Yuborilmoqda$pct")
        } else {
            parts.add(if (msg.isRead) "O‘qilgan" else "O‘qilmagan")
        }
    }
    if (settings.readReactions && !(settings.blindModeEnabled && settings.hideReactions) && !msg.reactionSummary.isNullOrBlank()) {
        parts.add("Reaksiyalar: ${msg.reactionSummary}")
    }
    return parts.joinToString(". ")
}

private fun buildCustomActions(
    msg: ChatMessageItem,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForwardNormal: () -> Unit,
    onForwardNoAuthor: () -> Unit,
    onOpenComments: () -> Unit,
    onOpenAuthorChat: (() -> Unit)? = null,
    onDelete: () -> Unit
): List<CustomAccessibilityAction> {
    val list = mutableListOf(
        CustomAccessibilityAction("Javob berish") { onReply(); true },
        CustomAccessibilityAction("Yo‘naltirish") { onForwardNormal(); true },
        CustomAccessibilityAction("Muallifsiz yo‘naltirish") { onForwardNoAuthor(); true }
    )
    if (msg.text.isNotBlank()) {
        list.add(CustomAccessibilityAction("Nusxa olish") { onCopy(); true })
    }
    if (msg.canGetComments) {
        list.add(CustomAccessibilityAction("Izohlarni ko‘rish (${msg.commentCount})") { onOpenComments(); true })
    }
    if (onOpenAuthorChat != null) {
        list.add(CustomAccessibilityAction("Shaxsiy chatga o‘tish (${msg.senderName})") { onOpenAuthorChat(); true })
    }
    if (msg.canBeDeleted) {
        list.add(CustomAccessibilityAction("O‘chirish") { onDelete(); true })
    }
    return list
}

fun copyUriToCacheFile(context: Context, uri: Uri): File? {
    return runCatching {
        var name = "fayl_${System.currentTimeMillis()}"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                val n = cursor.getString(idx)
                if (!n.isNullOrBlank()) name = n
            }
        }
        val outFile = File(context.cacheDir, name)
        context.contentResolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
        outFile
    }.getOrNull()
}

fun openLocalFile(context: Context, localPath: String): String? {
    return runCatching {
        val file = File(localPath)
        if (!file.exists()) return "Fayl qurilmada topilmadi"
        val ext = file.extension.lowercase()
        if (ext == "apk" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (!context.packageManager.canRequestPackageInstalls()) {
                val permIntent = Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                return "APK o‘rnatish uchun «Noma’lum ilovalarni o‘rnatish» ruxsatini yoqing va qayta bosing"
            }
        }
        val mime = when (ext) {
            "apk" -> "application/vnd.android.package-archive"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "rar" -> "application/x-rar-compressed"
            "txt" -> "text/plain"
            "doc", "docx" -> "application/msword"
            "xls", "xlsx" -> "application/vnd.ms-excel"
            "mp4", "mkv" -> "video/mp4"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            else -> android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        null
    }.getOrElse {
        "Bu faylni to‘g‘ridan-to‘g‘ri ochadigan ilova topilmadi. «Yuklamalarga saqlash»ni bosib, fayl menejerdan ochishingiz mumkin"
    }
}

fun saveFileToDownloads(context: Context, sourcePath: String): String {
    return runCatching {
        val src = File(sourcePath)
        if (!src.exists()) return "Fayl topilmadi"
        val fileName = src.name.ifBlank { "ochilgram_${System.currentTimeMillis()}" }
        val ext = src.extension.lowercase()
        val isImg = ext in setOf("jpg", "jpeg", "png", "webp", "gif")
        val isVid = ext in setOf("mp4", "mkv", "mov", "webm")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, relDir, label) = when {
                isImg -> Triple(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_PICTURES + "/Ochilgram", "Galereyaga saqlandi")
                isVid -> Triple(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_MOVIES + "/Ochilgram", "Galereyaga saqlandi")
                else -> Triple(MediaStore.Downloads.EXTERNAL_CONTENT_URI, Environment.DIRECTORY_DOWNLOADS + "/Ochilgram", "Yuklamalarga saqlandi")
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: return "Saqlab bo‘lmadi"
            context.contentResolver.openOutputStream(uri)?.use { out ->
                src.inputStream().use { inp -> inp.copyTo(out) }
            }
            "$label: $fileName"
        } else {
            @Suppress("DEPRECATION")
            val baseDir = when {
                isImg -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                isVid -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                else -> Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            }
            val dir = File(baseDir, "Ochilgram")
            if (!dir.exists()) dir.mkdirs()
            val dst = File(dir, fileName)
            src.copyTo(dst, overwrite = true)
            if (isImg || isVid) {
                android.media.MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), null, null)
                "Galereyaga saqlandi: $fileName"
            } else {
                "Yuklamalarga saqlandi: $fileName"
            }
        }
    }.getOrElse { "Saqlashda xatolik: ${it.message}" }
}

private fun isSameCalendarDay(secA: Int, secB: Int): Boolean {
    val c1 = java.util.Calendar.getInstance().apply { timeInMillis = secA * 1000L }
    val c2 = java.util.Calendar.getInstance().apply { timeInMillis = secB * 1000L }
    return c1.get(java.util.Calendar.YEAR) == c2.get(java.util.Calendar.YEAR) &&
        c1.get(java.util.Calendar.DAY_OF_YEAR) == c2.get(java.util.Calendar.DAY_OF_YEAR)
}

private fun formatUzbekDateHeader(sec: Int): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = sec * 1000L }
    val now = java.util.Calendar.getInstance()
    val yesterday = java.util.Calendar.getInstance().apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    if (cal.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) &&
        cal.get(java.util.Calendar.DAY_OF_YEAR) == now.get(java.util.Calendar.DAY_OF_YEAR)
    ) return "Bugun"
    if (cal.get(java.util.Calendar.YEAR) == yesterday.get(java.util.Calendar.YEAR) &&
        cal.get(java.util.Calendar.DAY_OF_YEAR) == yesterday.get(java.util.Calendar.DAY_OF_YEAR)
    ) return "Kecha"
    val months = arrayOf(
        "yanvar", "fevral", "mart", "aprel", "may", "iyun",
        "iyul", "avgust", "sentabr", "oktabr", "noyabr", "dekabr"
    )
    val day = cal.get(java.util.Calendar.DAY_OF_MONTH)
    val month = months[cal.get(java.util.Calendar.MONTH)]
    val year = cal.get(java.util.Calendar.YEAR)
    return if (year == now.get(java.util.Calendar.YEAR)) "$day-$month" else "$year-yil $day-$month"
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText("Ochilgram", text))
}
