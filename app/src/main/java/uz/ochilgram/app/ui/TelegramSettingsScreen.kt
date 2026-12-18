package uz.ochilgram.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.drinkless.tdlib.TdApi
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import uz.ochilgram.app.tdlib.ChatSummary
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalView
import uz.ochilgram.app.tdlib.TelegramManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uz.ochilgram.app.calls.NTgCallsInspector

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TelegramSettingsScreen(
    me: TdApi.User?,
    storageBytes: Long,
    accounts: List<TelegramManager.AccountInfo>,
    activeSlot: String,
    onUpdateName: (String, String) -> Unit,
    onUpdateBioUsername: (String, String, (String) -> Unit) -> Unit,
    onRefreshStorage: () -> Unit,
    onClearCache: ((Long) -> Unit) -> Unit,
    onLoadPrivacy: ((Map<String, String>) -> Unit) -> Unit,
    onSetPrivacy: (String, String, (String) -> Unit) -> Unit,
    onLoadSessions: ((List<Pair<Long, String>>) -> Unit) -> Unit,
    onTerminateSession: (Long, (String) -> Unit) -> Unit,
    onSwitchAccount: (String) -> Unit,
    onAddAccount: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onSyncContacts: ((String) -> Unit) -> Unit,
    onCreateGroupOrChannel: (String, String, Boolean, String, (ChatSummary?, String?) -> Unit) -> Unit,
    onOpenSavedMessages: ((ChatSummary?, String?) -> Unit) -> Unit,
    onOpenCreatedChat: (ChatSummary) -> Unit,
    geminiApiKey: String = "",
    onUpdateGeminiKey: (String) -> Unit = {},
    onLogOut: () -> Unit,
    onBack: () -> Unit
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var createIsChannel by remember { mutableStateOf(false) }
    var createTitle by remember { mutableStateOf("") }
    var createDesc by remember { mutableStateOf("") }
    var createUsername by remember { mutableStateOf("") }
    var createError by remember { mutableStateOf<String?>(null) }
    var geminiKeyInput by remember(geminiApiKey) { mutableStateOf(geminiApiKey) }
    var geminiKeyStatus by remember { mutableStateOf<String?>(null) }
    val coroutineScope = rememberCoroutineScope()
    var showCallEngineDialog by remember { mutableStateOf(false) }
    var callEngineReport by remember { mutableStateOf("Tekshirilmoqda...") }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var privacyRules by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var activeSessions by remember { mutableStateOf<List<Pair<Long, String>>>(emptyList()) }
    val view = LocalView.current
    LaunchedEffect(Unit) { onRefreshStorage() }
    val context = LocalContext.current
    var contactsStatus by remember { mutableStateOf<String?>(null) }
    val contactsPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onSyncContacts { msg -> contactsStatus = msg }
        } else {
            contactsStatus = "Kontaktlarga ruxsat berilmadi"
        }
    }
    var firstName by remember(me) { mutableStateOf(me?.firstName ?: "") }
    var lastName by remember(me) { mutableStateOf(me?.lastName ?: "") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Telegram sozlamalari") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Orqaga")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onOpenAccessibility,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Maxsus qulayliklar (TalkBack sozlamalari)")
            }
            OutlinedButton(
                onClick = {
                    val hasPerm = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.READ_CONTACTS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasPerm) {
                        onSyncContacts { msg -> contactsStatus = msg }
                    } else {
                        contactsPermLauncher.launch(Manifest.permission.READ_CONTACTS)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Qurilma kontaktlarini sinxronlash")
            }
            contactsStatus?.let { st ->
                Text(st, color = MaterialTheme.colorScheme.primary)
            }

            HorizontalDivider()
            Text("Hisoblar (${accounts.size} / 10)", style = MaterialTheme.typography.titleMedium)
            accounts.forEach { acc ->
                val isCurrent = acc.slotId == activeSlot
                if (isCurrent) {
                    Button(onClick = {}, modifier = Modifier.fillMaxWidth()) {
                        Text("${acc.label} — faol")
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            onSwitchAccount(acc.slotId)
                            onBack()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("${acc.label} — o‘tish")
                    }
                }
            }
            if (accounts.size < 10) {
                OutlinedButton(
                    onClick = {
                        onAddAccount()
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("+ Yangi hisob (akkaunt) qo‘shish")
                }
            }

            HorizontalDivider()
            Text("Guruh, kanal va Saqlangan xabarlar", style = MaterialTheme.typography.titleMedium)
            Button(
                onClick = {
                    createError = null
                    showCreateDialog = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Yangi guruh yoki kanal yaratish")
            }
            OutlinedButton(
                onClick = {
                    onOpenSavedMessages { chatSummary, err ->
                        if (chatSummary != null) {
                            onOpenCreatedChat(chatSummary)
                        } else if (!err.isNullOrBlank()) {
                            contactsStatus = err
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Saqlangan xabarlarga (Saved Messages) o‘tish")
            }

            HorizontalDivider()
            Text("Profil ma’lumotlari", style = MaterialTheme.typography.titleMedium)
            if (me != null) {
                Text("Telefon: +${me.phoneNumber}")
                val uname = me.usernames?.editableUsername
                if (!uname.isNullOrBlank()) {
                    Text("Foydalanuvchi nomi: @$uname")
                }
            }
            OutlinedTextField(
                value = firstName,
                onValueChange = { firstName = it },
                label = { Text("Ism") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = lastName,
                onValueChange = { lastName = it },
                label = { Text("Familiya") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Button(
                onClick = { onUpdateName(firstName, lastName) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Ismni saqlash")
            }

            var bioInput by remember(me?.id) { mutableStateOf("") }
            var usernameInput by remember(me?.id) { mutableStateOf(me?.usernames?.editableUsername ?: "") }
            var profileExtraStatus by remember { mutableStateOf<String?>(null) }
            OutlinedTextField(
                value = usernameInput,
                onValueChange = { usernameInput = it },
                label = { Text("Username (@siz)") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            OutlinedTextField(
                value = bioInput,
                onValueChange = { bioInput = it },
                label = { Text("Bio (o‘zingiz haqingizda)") },
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = { onUpdateBioUsername(bioInput, usernameInput) { profileExtraStatus = it } },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Bio va Username ni saqlash")
            }
            profileExtraStatus?.let { st ->
                Text(st, style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider()
            Text("Gemini AI (Xabarlarni tahlil qilish)", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = geminiKeyInput,
                onValueChange = { geminiKeyInput = it },
                label = { Text("Gemini API kaliti") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    val trimmed = geminiKeyInput.trim()
                    onUpdateGeminiKey(trimmed)
                    geminiKeyStatus = if (trimmed.isBlank()) "Gemini kaliti tozalandi" else "Gemini kaliti saqlandi"
                    view.announceForAccessibility(geminiKeyStatus!!)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Gemini kalitini saqlash")
            }
            geminiKeyStatus?.let { st ->
                Text(st, style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider()
            Text("Qo‘ng‘iroq dvigateli (NTgCalls)", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = {
                    callEngineReport = "Tekshirilmoqda..."
                    showCallEngineDialog = true
                    coroutineScope.launch {
                        val report = withContext(Dispatchers.IO) {
                            NTgCallsInspector.inspect(context)
                        }
                        callEngineReport = report
                        view.announceForAccessibility("Qo‘ng‘iroq dvigateli tekshirildi. Nusxa olish tugmasi tayyor.")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Qo‘ng‘iroq dvigatelini tekshirish")
            }

            HorizontalDivider()
            Text("Maxfiylik va xavfsizlik", style = MaterialTheme.typography.titleMedium)
            OutlinedButton(
                onClick = {
                    onLoadPrivacy { privacyRules = it }
                    onLoadSessions { activeSessions = it }
                    showPrivacyDialog = true
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Maxfiylik va xavfsizlik sozlamalari")
            }

            HorizontalDivider()
            Text("Xotira va kesh", style = MaterialTheme.typography.titleMedium)
            val cacheText = when {
                storageBytes >= 1024L * 1024L * 1024L -> "${"%.2f".format(storageBytes / (1024.0 * 1024.0 * 1024.0))} GB"
                storageBytes >= 1024L * 1024L -> "${"%.1f".format(storageBytes / (1024.0 * 1024.0))} MB"
                else -> "${storageBytes / 1024L} KB"
            }
            Text("Telefondagi kesh: $cacheText")
            OutlinedButton(
                onClick = {
                    onClearCache { newBytes ->
                        val remText = when {
                            newBytes >= 1024L * 1024L * 1024L -> "${"%.2f".format(newBytes / (1024.0 * 1024.0 * 1024.0))} GB"
                            newBytes >= 1024L * 1024L -> "${"%.1f".format(newBytes / (1024.0 * 1024.0))} MB"
                            else -> "${newBytes / 1024L} KB"
                        }
                        view.announceForAccessibility("Kesh tozalandi. Hozirgi kesh: $remText")
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Kesh ma’lumotlarini tozalash ($cacheText)")
            }

            Button(
                onClick = onLogOut,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Akkauntdan chiqish")
            }
        }
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Maxfiylik va xavfsizlik") },
            text = {
                LazyColumn(
                    modifier = Modifier.height(380.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text("Maxfiylik qoidalari (almashtirish uchun bosing):", style = MaterialTheme.typography.titleSmall)
                    }
                    items(privacyRules.entries.toList().size) { idx ->
                        val entry = privacyRules.entries.toList()[idx]
                        val nextMode = when (entry.value) {
                            "Hamma" -> "Kontaktlarim"
                            "Kontaktlarim" -> "Hech kim"
                            else -> "Hamma"
                        }
                        OutlinedButton(
                            onClick = {
                                onSetPrivacy(entry.key, nextMode) { msg ->
                                    privacyRules = privacyRules.toMutableMap().apply { put(entry.key, nextMode) }
                                    view.announceForAccessibility(msg)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("${entry.key}: ${entry.value}")
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("Faol seanslar (${activeSessions.size} ta):", style = MaterialTheme.typography.titleSmall)
                    }
                    items(activeSessions.size) { sIdx ->
                        val (sid, sLabel) = activeSessions[sIdx]
                        OutlinedButton(
                            onClick = {
                                if (!sLabel.contains("(Joriy)")) {
                                    onTerminateSession(sid) { msg ->
                                        view.announceForAccessibility(msg)
                                        onLoadSessions { activeSessions = it }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(sLabel)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Yopish") }
            }
        )
    }

    if (showCallEngineDialog) {
        AlertDialog(
            onDismissRequest = { showCallEngineDialog = false },
            title = { Text("NTgCalls tekshiruv natijasi") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(callEngineReport, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cb.setPrimaryClip(ClipData.newPlainText("NTgCalls API", callEngineReport))
                        view.announceForAccessibility("Hisobot nusxa olindi")
                    }
                ) { Text("Nusxa olish") }
            },
            dismissButton = {
                TextButton(onClick = { showCallEngineDialog = false }) { Text("Yopish") }
            }
        )
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Yangi guruh yoki kanal yaratish") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!createIsChannel) {
                            Button(
                                onClick = { createIsChannel = false },
                                modifier = Modifier.weight(1f)
                            ) { Text("Yangi guruh") }
                            OutlinedButton(
                                onClick = { createIsChannel = true },
                                modifier = Modifier.weight(1f)
                            ) { Text("Yangi kanal") }
                        } else {
                            OutlinedButton(
                                onClick = { createIsChannel = false },
                                modifier = Modifier.weight(1f)
                            ) { Text("Yangi guruh") }
                            Button(
                                onClick = { createIsChannel = true },
                                modifier = Modifier.weight(1f)
                            ) { Text("Yangi kanal") }
                        }
                    }
                    OutlinedTextField(
                        value = createTitle,
                        onValueChange = { createTitle = it },
                        label = { Text(if (createIsChannel) "Kanal nomi" else "Guruh nomi") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = createDesc,
                        onValueChange = { createDesc = it },
                        label = { Text("Tavsif (ixtiyoriy)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = createUsername,
                        onValueChange = { createUsername = it },
                        label = { Text("Ommaviy havola @username (ixtiyoriy)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    createError?.let { err ->
                        Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreateGroupOrChannel(createTitle, createDesc, createIsChannel, createUsername) { created, err ->
                            if (created != null) {
                                createTitle = ""
                                createDesc = ""
                                createUsername = ""
                                createError = null
                                showCreateDialog = false
                                onOpenCreatedChat(created)
                            } else {
                                createError = err ?: "Yaratib bo‘lmadi"
                            }
                        }
                    }
                ) { Text("Yaratish") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) { Text("Bekor qilish") }
            }
        )
    }
}
