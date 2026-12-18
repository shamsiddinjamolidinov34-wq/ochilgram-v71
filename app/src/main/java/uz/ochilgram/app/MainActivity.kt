package uz.ochilgram.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.IntentCompat
import android.os.Bundle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import uz.ochilgram.app.ui.copyUriToCacheFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import uz.ochilgram.app.audio.ActionSoundKind
import uz.ochilgram.app.audio.SoundFeedbackManager
import uz.ochilgram.app.audio.VoicePlayerAndRecorder
import uz.ochilgram.app.settings.AccessibilityPrefs
import uz.ochilgram.app.tdlib.AuthState
import uz.ochilgram.app.tdlib.ChatCategory
import uz.ochilgram.app.tdlib.ChatSummary
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import uz.ochilgram.app.tdlib.TelegramManager
import uz.ochilgram.app.ui.AccessibilitySettingsScreen
import uz.ochilgram.app.ui.ChatListScreen
import uz.ochilgram.app.ui.ChatPickerDialog
import uz.ochilgram.app.ui.ChatScreen
import uz.ochilgram.app.ui.LoginScreen
import uz.ochilgram.app.ui.TelegramSettingsScreen

class MainActivity : ComponentActivity() {
    private lateinit var telegram: TelegramManager
    private lateinit var prefs: AccessibilityPrefs
    private lateinit var soundManager: SoundFeedbackManager
    private lateinit var voiceHelper: VoicePlayerAndRecorder

    override fun onResume() {
        super.onResume()
        if (::telegram.isInitialized) {
            telegram.isAppInForeground = true
            telegram.onAppForeground()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::telegram.isInitialized) {
            telegram.isAppInForeground = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        telegram = TelegramManager.getInstance(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 101)
        }
        runCatching {
            ContextCompat.startForegroundService(
                this,
                Intent(this, uz.ochilgram.app.service.OchilgramSyncService::class.java)
            )
        }
        prefs = AccessibilityPrefs(applicationContext)
        soundManager = SoundFeedbackManager(applicationContext)
        voiceHelper = VoicePlayerAndRecorder(applicationContext)

        telegram.start()

        val sharedUris = extractSharedUris(intent)

        setContent {
            MaterialTheme {
                val authState by telegram.authState.collectAsState()
                val authError by telegram.authError.collectAsState()
                val chats by telegram.chats.collectAsState()
                val connectionStatusText by telegram.connectionStatusText.collectAsState()
                val messages by telegram.messages.collectAsState()
                val settings by prefs.state.collectAsState()

                var currentChat by remember { mutableStateOf<ChatSummary?>(null) }
                var selectedCategory by remember { mutableStateOf(ChatCategory.ALL) }
                var pendingShareUris by remember { mutableStateOf(sharedUris) }
                var showSettings by remember { mutableStateOf(false) }
                var showAccessibilitySettings by remember { mutableStateOf(false) }
                val meInfo by telegram.meInfo.collectAsState()
                val storageBytes by telegram.storageBytes.collectAsState()
                val accounts by telegram.accounts.collectAsState()
                val activeSlot by telegram.activeSlot.collectAsState()
                val callUiInfo by telegram.callUiInfo.collectAsState()

                BackHandler(enabled = showAccessibilitySettings || showSettings || currentChat != null) {
                    when {
                        showAccessibilitySettings -> showAccessibilitySettings = false
                        showSettings -> showSettings = false
                        currentChat != null -> {
                            telegram.closeChat()
                            currentChat = null
                        }
                    }
                }

                val isActivelyPlaying by voiceHelper.isActivelyPlaying.collectAsState()
                val playingChatId by voiceHelper.playingChatId.collectAsState()
                val playingTitle by voiceHelper.playingTitle.collectAsState()
                Column(modifier = Modifier.fillMaxSize()) {
                    if (isActivelyPlaying && (currentChat == null || currentChat?.id != playingChatId)) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = playingTitle ?: "Ovozli xabar ijro qilinmoqda",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { voiceHelper.pausePlaying() }) {
                                    Text("Pauza")
                                }
                                TextButton(onClick = { voiceHelper.stopPlaying() }) {
                                    Text("O‘chirish")
                                }
                            }
                        }
                    }
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val callView = androidx.compose.ui.platform.LocalView.current
                androidx.compose.runtime.LaunchedEffect(callUiInfo?.stateName, callUiInfo?.statusText) {
                    val txt = callUiInfo?.statusText
                    if (!txt.isNullOrBlank()) {
                        callView.announceForAccessibility(txt)
                    }
                }
                callUiInfo?.let { info ->
                    val isEnded = info.stateName == "CallStateDiscarded" || info.stateName == "CallStateError"
                    val isIncomingPending = !info.isOutgoing && (info.stateName == "CallStatePending" || info.stateName.isEmpty())
                    val kindLabel = if (info.isVideo) "Video qo‘ng‘iroq" else "Ovozli qo‘ng‘iroq"
                    AlertDialog(
                        onDismissRequest = { },
                        title = { Text("$kindLabel: ${info.peerName}") },
                        text = {
                            Column {
                                Text(info.statusText)
                                if (!isIncomingPending && !isEnded) {
                                    Row {
                                        TextButton(onClick = { telegram.toggleCallMute() }) {
                                            Text(if (info.isMuted) "Mikrofonni yoqish" else "Mikrofonni o‘chirish")
                                        }
                                        TextButton(onClick = { telegram.toggleCallSpeaker() }) {
                                            Text(if (info.isSpeaker) "Quloqchin" else "Dinamik")
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = {
                            when {
                                isEnded -> TextButton(onClick = { telegram.discardTelegramCall() }) {
                                    Text("Yopish")
                                }
                                isIncomingPending -> TextButton(onClick = { telegram.acceptTelegramCall() }) {
                                    Text("Qabul qilish")
                                }
                                else -> TextButton(onClick = { telegram.discardTelegramCall() }) {
                                    Text("Yakunlash")
                                }
                            }
                        },
                        dismissButton = {
                            if (isIncomingPending) {
                                TextButton(onClick = { telegram.discardTelegramCall() }) {
                                    Text("Rad etish")
                                }
                            }
                        }
                    )
                }

                if (authState != AuthState.Ready) {
                    LoginScreen(
                        authState = authState,
                        error = authError,
                        onSendPhone = { telegram.sendPhoneNumber(it) },
                        onSendCode = { telegram.sendCode(it) },
                        onSendPassword = { telegram.sendPassword(it) }
                    )
                } else if (showAccessibilitySettings) {
                    AccessibilitySettingsScreen(
                        settings = settings,
                        onUpdate = { prefs.update(it) },
                        onBack = { showAccessibilitySettings = false }
                    )
                } else if (showSettings) {
                    TelegramSettingsScreen(
                        me = meInfo,
                        storageBytes = storageBytes,
                        accounts = accounts,
                        activeSlot = activeSlot,
                        onUpdateName = { f, l -> telegram.updateProfileName(f, l) },
                        onUpdateBioUsername = { b, u, cb -> telegram.updateProfileBioAndUsername(b, u, cb) },
                        onRefreshStorage = { telegram.refreshStorageStats() },
                        onClearCache = { cb -> telegram.clearCache(cb) },
                        onLoadPrivacy = { cb -> telegram.loadPrivacyRules(cb) },
                        onSetPrivacy = { l, m, cb -> telegram.setPrivacyRule(l, m, cb) },
                        onLoadSessions = { cb -> telegram.loadActiveSessions(cb) },
                        onTerminateSession = { sid, cb -> telegram.terminateSession(sid, cb) },
                        onSwitchAccount = { telegram.switchAccount(it) },
                        onAddAccount = { telegram.addNewAccount() },
                        onOpenAccessibility = { showAccessibilitySettings = true },
                        onSyncContacts = { cb -> telegram.syncDeviceContacts(cb) },
                        onCreateGroupOrChannel = { t, d, ch, u, cb -> telegram.createGroupOrChannel(t, d, ch, u, cb) },
                        onOpenSavedMessages = { cb -> telegram.openSavedMessages(cb) },
                        onOpenCreatedChat = { created ->
                            showSettings = false
                            currentChat = created
                        },
                        geminiApiKey = settings.geminiApiKey,
                        onUpdateGeminiKey = { key -> prefs.update { it.copy(geminiApiKey = key) } },
                        onLogOut = { telegram.logOutCurrentAccount() },
                        onBack = { showSettings = false }
                    )
                } else if (currentChat != null) {
                    val chat = currentChat!!
                    LaunchedEffect(chat.id) {
                        telegram.openChat(chat.id)
                    }
                    ChatScreen(
                        chat = chat,
                        allChats = chats,
                        messages = messages,
                        settings = settings,
                        telegram = telegram,
                        soundManager = soundManager,
                        voiceHelper = voiceHelper,
                        onBack = {
                            telegram.closeChat()
                            currentChat = null
                        },
                        onOpenCommentsChat = { commentChatId ->
                            val found = chats.firstOrNull { it.id == commentChatId }
                                ?: ChatSummary(commentChatId, "Izohlar", "", 0, 0, isPrivate = false, isGroup = true, isChannel = false, isBot = false, canSendMessages = true, lastReadInboxMessageId = 0L, lastMessageId = 0L, subtitleText = "Izohlar", isMuted = false)
                            currentChat = found
                        },
                        onOpenChatSummary = { target -> currentChat = target },
                        onUpdateGeminiKey = { key -> prefs.update { it.copy(geminiApiKey = key) } }
                    )
                } else {
                    ChatListScreen(
                        chats = chats,
                        connectionStatusText = connectionStatusText,
                        selectedCategory = selectedCategory,
                        onSelectCategory = { selectedCategory = it },
                        settings = settings,
                        onUpdateSettings = { prefs.update(it) },
                        onMarkCategoryRead = { telegram.markChatsAsRead(it) },
                        onGlobalSearch = { q, onC, onM -> telegram.searchGlobal(q, onC, onM) },
                        onOpenChat = { currentChat = it },
                        onOpenSettings = { showSettings = true },
                        onCollectUnreadForGemini = { cb -> telegram.collectUnreadMessagesForAnalysis(cb) },
                        onUpdateGeminiKey = { key -> prefs.update { it.copy(geminiApiKey = key) } }
                    )
                    if (pendingShareUris.isNotEmpty()) {
                        ChatPickerDialog(
                            title = "Faylni qaysi chatga yuborilsin?",
                            chats = chats,
                            onSelect = { target ->
                                pendingShareUris.forEach { uri ->
                                    copyUriToCacheFile(applicationContext, uri)?.let { f ->
                                        telegram.sendDocumentMessage(target.id, f.absolutePath)
                                    }
                                }
                                pendingShareUris = emptyList()
                                currentChat = target
                            },
                            onDismiss = { pendingShareUris = emptyList() }
                        )
                    }
                }
                    }
                }
            }
        }
    }

    private fun extractSharedUris(intent: Intent?): List<Uri> {
        if (intent == null) return emptyList()
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val u: Uri? = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                listOfNotNull(u)
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val list: List<Uri> = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: emptyList()
                list
            }
            else -> emptyList()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceHelper.stopPlaying()
    }
}
