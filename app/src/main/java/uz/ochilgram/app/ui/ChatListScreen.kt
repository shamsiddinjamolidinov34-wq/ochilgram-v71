package uz.ochilgram.app.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.focusable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import uz.ochilgram.app.settings.AccessibilitySettings
import uz.ochilgram.app.tdlib.ChatCategory
import uz.ochilgram.app.tdlib.ChatSummary

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(
    chats: List<ChatSummary>,
    connectionStatusText: String,
    selectedCategory: ChatCategory,
    onSelectCategory: (ChatCategory) -> Unit,
    settings: AccessibilitySettings,
    onUpdateSettings: ((AccessibilitySettings) -> AccessibilitySettings) -> Unit,
    onMarkCategoryRead: (List<ChatSummary>) -> Unit,
    onGlobalSearch: (String, (List<ChatSummary>) -> Unit, (List<Pair<ChatSummary, String>>) -> Unit) -> Unit,
    onOpenChat: (ChatSummary) -> Unit,
    onOpenSettings: () -> Unit,
    onCollectUnreadForGemini: ((List<uz.ochilgram.app.tdlib.UnreadChatDigest>) -> Unit) -> Unit = { cb -> cb(emptyList()) },
    onUpdateGeminiKey: (String) -> Unit = {}
) {
    var showGlobalSearch by remember { mutableStateOf(false) }
    var showGeminiAnalysis by remember { mutableStateOf(false) }
    var geminiDigests by remember { mutableStateOf<List<uz.ochilgram.app.tdlib.UnreadChatDigest>>(emptyList()) }
    var geminiHistory by remember { mutableStateOf<List<uz.ochilgram.app.ai.GeminiQaTurn>>(emptyList()) }
    var geminiLoading by remember { mutableStateOf(false) }
    var geminiQuestionInput by remember { mutableStateOf("") }
    var geminiInlineKeyInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val view = LocalView.current

    LaunchedEffect(selectedCategory) {
        listState.scrollToItem(0)
    }
    var globalQuery by remember { mutableStateOf("") }
    var searchChats by remember { mutableStateOf<List<ChatSummary>>(emptyList()) }
    var searchMessages by remember { mutableStateOf<List<Pair<ChatSummary, String>>>(emptyList()) }
    var showCategoryDialog by remember { mutableStateOf(false) }
    var categoryMenuTarget by remember { mutableStateOf<ChatCategory?>(null) }

    val orderedCategories = remember(settings.categoryOrder, settings.hiddenCategories) {
        val all = ChatCategory.entries.associateBy { it.name }
        val ordered = settings.categoryOrder.mapNotNull { all[it] } +
            ChatCategory.entries.filter { it.name !in settings.categoryOrder }
        ordered.filter { it == ChatCategory.ALL || it.name !in settings.hiddenCategories }
    }

    fun chatsFor(cat: ChatCategory): List<ChatSummary> = when (cat) {
        ChatCategory.ALL -> chats
        ChatCategory.PRIVATE -> chats.filter { it.isPrivate }
        ChatCategory.GROUPS -> chats.filter { it.isGroup }
        ChatCategory.CHANNELS -> chats.filter { it.isChannel }
        ChatCategory.BOTS -> chats.filter { it.isBot }
        ChatCategory.UNREAD -> chats.filter { it.unreadCount > 0 }
    }

    val filteredChats = remember(chats, selectedCategory) { chatsFor(selectedCategory) }
    val currentUnreadChatsCount = remember(filteredChats) { filteredChats.count { it.unreadCount > 0 } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(connectionStatusText.ifBlank { "Ochilgram" }) },
                actions = {
                    TextButton(
                        onClick = {
                            showGeminiAnalysis = true
                            if (settings.geminiApiKey.isNotBlank() && !geminiLoading) {
                                geminiHistory = emptyList()
                                geminiLoading = true
                                view.announceForAccessibility("O‘qilmagan xabarlar Gemini bilan tahlil qilinmoqda")
                                onCollectUnreadForGemini { digests ->
                                    geminiDigests = digests
                                    coroutineScope.launch {
                                        val res = uz.ochilgram.app.ai.GeminiAnalyzer.analyzeUnreadOverview(
                                            apiKey = settings.geminiApiKey,
                                            digests = digests,
                                            history = emptyList(),
                                            question = null
                                        )
                                        geminiLoading = false
                                        res.onSuccess { ans ->
                                            geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = ans))
                                            view.announceForAccessibility("Umumiy tahlil tayyor")
                                        }.onFailure { err ->
                                            val msgErr = err.message ?: "Tahlil qilishda xatolik"
                                            geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = msgErr))
                                            view.announceForAccessibility(msgErr)
                                        }
                                    }
                                }
                            }
                        },
                        modifier = Modifier.semantics {
                            contentDescription = "O‘qilmagan xabarlarning umumiy tahlili"
                        }
                    ) {
                        Text("Tahlil")
                    }
                    if (filteredChats.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
                        IconButton(onClick = {
                            coroutineScope.launch {
                                listState.scrollToItem(0)
                                view.announceForAccessibility("Eng yangi chatlarga qaytildi")
                            }
                        }) {
                            Icon(
                                imageVector = Icons.Default.ArrowUpward,
                                contentDescription = "Ro‘yxat boshiga (yangi chatlarga) o‘tish"
                            )
                        }
                    }
                    IconButton(onClick = { showGlobalSearch = true }) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Qidiruv"
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            imageVector = Icons.Default.Settings,
                            contentDescription = "Maxsus qulayliklar sozlamalari"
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
            OutlinedButton(
                onClick = { showCategoryDialog = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .combinedClickable(
                        onClick = { showCategoryDialog = true },
                        onLongClick = { categoryMenuTarget = selectedCategory }
                    )
                    .semantics {
                        contentDescription = "Toifani tanlang: hozir ${selectedCategory.label} bo‘limida turibdi, ${filteredChats.size} ta suhbat, $currentUnreadChatsCount ta o‘qilmagan chat. Toifani tanlash uchun ikki marta bosing"
                    }
            ) {
                Icon(Icons.Default.FilterList, contentDescription = null)
                Text(
                    text = "  ${selectedCategory.label}: ${filteredChats.size} ta (${currentUnreadChatsCount} o‘qilmagan)",
                    style = MaterialTheme.typography.titleSmall
                )
            }

            Box(modifier = Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
            ) {
                items(filteredChats.size, key = { idx -> filteredChats[idx].id }) { idx ->
                    val chat = filteredChats[idx]
                    val unreadDesc = if (chat.unreadCount > 0) ", ${chat.unreadCount} ta o‘qilmagan xabar" else ""
                    val fullDesc = "${chat.title}$unreadDesc. Oxirgi xabar: ${chat.lastMessageText}"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenChat(chat) }
                            .semantics(mergeDescendants = true) {
                                contentDescription = fullDesc
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chat.title,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            if (chat.lastMessageText.isNotBlank()) {
                                Text(
                                    text = chat.lastMessageText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (chat.unreadCount > 0) {
                            Text(
                                text = chat.unreadCount.toString(),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    HorizontalDivider()
                }
            }
            if (filteredChats.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
                androidx.compose.material3.SmallFloatingActionButton(
                    onClick = {
                        coroutineScope.launch {
                            listState.scrollToItem(0)
                            view.announceForAccessibility("Eng yangi chatlarga qaytildi")
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.ArrowUpward,
                        contentDescription = "Yangi chatlarga (tepaga) o‘tish"
                    )
                }
            }
            }
        }
    }

    if (showCategoryDialog) {
        AlertDialog(
            onDismissRequest = { showCategoryDialog = false },
            title = { Text("Toifani tanlang (bosib tursangiz amallar chiqadi)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    orderedCategories.forEach { cat ->
                        val list = chatsFor(cat)
                        val unreadChats = list.count { it.unreadCount > 0 }
                        val isSelected = cat == selectedCategory
                        val label = "${cat.label} (${list.size} ta, $unreadChats o‘qilmagan)" +
                            if (isSelected) " — tanlangan" else ""
                        OutlinedButton(
                            onClick = {
                                onSelectCategory(cat)
                                showCategoryDialog = false
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        onSelectCategory(cat)
                                        showCategoryDialog = false
                                    },
                                    onLongClick = {
                                        showCategoryDialog = false
                                        categoryMenuTarget = cat
                                    }
                                )
                        ) {
                            Text(label)
                        }
                    }
                    Button(
                        onClick = {
                            onMarkCategoryRead(chats)
                            view.announceForAccessibility("Barcha xabarlar o‘qilgan deb belgilandi")
                            showCategoryDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Barcha xabarlarni o‘qilgan deb belgilash")
                    }
                    if (settings.hiddenCategories.isNotEmpty()) {
                        TextButton(
                            onClick = {
                                onUpdateSettings { it.copy(hiddenCategories = emptySet()) }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("O‘chirilgan toifalarni tiklash")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCategoryDialog = false }) {
                    Text("Yopish")
                }
            }
        )
    }

    if (showGeminiAnalysis) {
        AlertDialog(
            onDismissRequest = { showGeminiAnalysis = false },
            title = { Text("O‘qilmagan xabarlar tahlili") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (settings.geminiApiKey.isBlank()) {
                        Text(
                            "Tahlil uchun avval Gemini API kalitini kiriting:",
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = geminiInlineKeyInput,
                            onValueChange = { geminiInlineKeyInput = it },
                            label = { Text("Gemini API kaliti") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                val trimmed = geminiInlineKeyInput.trim()
                                if (trimmed.isNotBlank()) {
                                    onUpdateGeminiKey(trimmed)
                                    geminiHistory = emptyList()
                                    geminiLoading = true
                                    view.announceForAccessibility("Kalit saqlandi, o‘qilmagan xabarlar tahlil qilinmoqda")
                                    onCollectUnreadForGemini { digests ->
                                        geminiDigests = digests
                                        coroutineScope.launch {
                                            val res = uz.ochilgram.app.ai.GeminiAnalyzer.analyzeUnreadOverview(
                                                apiKey = trimmed,
                                                digests = digests,
                                                history = emptyList(),
                                                question = null
                                            )
                                            geminiLoading = false
                                            res.onSuccess { ans ->
                                                geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = ans))
                                                view.announceForAccessibility("Umumiy tahlil tayyor")
                                            }.onFailure { err ->
                                                val msgErr = err.message ?: "Xatolik"
                                                geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = msgErr))
                                                view.announceForAccessibility(msgErr)
                                            }
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Saqlash va tahlil qilish") }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(300.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(geminiHistory.size) { idx ->
                                val turn = geminiHistory[idx]
                                Surface(
                                    color = if (turn.isUser) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = if (turn.isUser) "Siz:" else "Gemini:",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                        Text(
                                            text = turn.text,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                            if (geminiLoading) {
                                item {
                                    Text("Gemini o‘qilmagan xabarlarni tahlil qilmoqda...", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }

                        OutlinedTextField(
                            value = geminiQuestionInput,
                            onValueChange = { geminiQuestionInput = it },
                            label = { Text("Tahlil yuzasidan savol yozing...") },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = !geminiLoading && geminiQuestionInput.isNotBlank(),
                                onClick = {
                                    val q = geminiQuestionInput.trim()
                                    geminiQuestionInput = ""
                                    val prevHistory = geminiHistory
                                    geminiHistory = prevHistory + uz.ochilgram.app.ai.GeminiQaTurn(isUser = true, text = q)
                                    geminiLoading = true
                                    view.announceForAccessibility("Savol yuborildi")
                                    coroutineScope.launch {
                                        val res = uz.ochilgram.app.ai.GeminiAnalyzer.analyzeUnreadOverview(
                                            apiKey = settings.geminiApiKey,
                                            digests = geminiDigests,
                                            history = prevHistory,
                                            question = q
                                        )
                                        geminiLoading = false
                                        res.onSuccess { ans ->
                                            geminiHistory = geminiHistory + uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = ans)
                                            view.announceForAccessibility("Gemini javob berdi")
                                        }.onFailure { err ->
                                            val msgErr = err.message ?: "Xatolik"
                                            geminiHistory = geminiHistory + uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = msgErr)
                                            view.announceForAccessibility(msgErr)
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f)
                            ) { Text("Yuborish") }
                            OutlinedButton(
                                enabled = !geminiLoading,
                                onClick = {
                                    geminiHistory = emptyList()
                                    geminiLoading = true
                                    view.announceForAccessibility("Qayta tahlil qilinmoqda")
                                    onCollectUnreadForGemini { digests ->
                                        geminiDigests = digests
                                        coroutineScope.launch {
                                            val res = uz.ochilgram.app.ai.GeminiAnalyzer.analyzeUnreadOverview(
                                                apiKey = settings.geminiApiKey,
                                                digests = digests,
                                                history = emptyList(),
                                                question = null
                                            )
                                            geminiLoading = false
                                            res.onSuccess { ans ->
                                                geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = ans))
                                                view.announceForAccessibility("Umumiy tahlil tayyor")
                                            }.onFailure { err ->
                                                val msgErr = err.message ?: "Xatolik"
                                                geminiHistory = listOf(uz.ochilgram.app.ai.GeminiQaTurn(isUser = false, text = msgErr))
                                                view.announceForAccessibility(msgErr)
                                            }
                                        }
                                    }
                                }
                            ) { Text("Qayta") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGeminiAnalysis = false }) { Text("Yopish") }
            }
        )
    }

    if (showGlobalSearch) {
        AlertDialog(
            onDismissRequest = { showGlobalSearch = false },
            title = { Text("Qidiruv") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = globalQuery,
                        onValueChange = { q ->
                            globalQuery = q
                            onGlobalSearch(q, { searchChats = it }, { searchMessages = it })
                        },
                        label = { Text("Chat, kanal, bot yoki xabar qidirish") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.height(340.dp)) {
                        if (searchChats.isNotEmpty()) {
                            item {
                                Text(
                                    "Chatlar, kanallar va botlar:",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(searchChats.size) { idx ->
                                val c = searchChats[idx]
                                OutlinedButton(
                                    onClick = {
                                        showGlobalSearch = false
                                        onOpenChat(c)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text(if (c.subtitleText.isNotBlank()) "${c.title} (${c.subtitleText})" else c.title)
                                }
                            }
                        }
                        if (searchMessages.isNotEmpty()) {
                            item {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "Xabarlar:",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            items(searchMessages.size) { idx ->
                                val (c, snippet) = searchMessages[idx]
                                OutlinedButton(
                                    onClick = {
                                        showGlobalSearch = false
                                        onOpenChat(c)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                ) {
                                    Text("${c.title}: $snippet", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (globalQuery.isNotBlank() && searchChats.isEmpty() && searchMessages.isEmpty()) {
                            item { Text("Hech narsa topilmadi") }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGlobalSearch = false }) { Text("Yopish") }
            }
        )
    }

    categoryMenuTarget?.let { cat ->
        AlertDialog(
            onDismissRequest = { categoryMenuTarget = null },
            title = { Text("${cat.label} toifasi amallari") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            onMarkCategoryRead(chatsFor(cat))
                            categoryMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Barchasini o‘qilgandek belgilash")
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSettings { st ->
                                val list = st.categoryOrder.toMutableList()
                                val idx = list.indexOf(cat.name)
                                if (idx > 0) {
                                    list.removeAt(idx)
                                    list.add(idx - 1, cat.name)
                                }
                                st.copy(categoryOrder = list)
                            }
                            categoryMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Tepaga siljitish (Qayta tartiblash)")
                    }
                    OutlinedButton(
                        onClick = {
                            onUpdateSettings { st ->
                                val list = st.categoryOrder.toMutableList()
                                val idx = list.indexOf(cat.name)
                                if (idx >= 0 && idx < list.lastIndex) {
                                    list.removeAt(idx)
                                    list.add(idx + 1, cat.name)
                                }
                                st.copy(categoryOrder = list)
                            }
                            categoryMenuTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Pastga siljitish (Qayta tartiblash)")
                    }
                    if (cat != ChatCategory.ALL) {
                        OutlinedButton(
                            onClick = {
                                onUpdateSettings { st ->
                                    st.copy(hiddenCategories = st.hiddenCategories + cat.name)
                                }
                                if (selectedCategory == cat) onSelectCategory(ChatCategory.ALL)
                                categoryMenuTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Toifani o‘chirish")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { categoryMenuTarget = null }) {
                    Text("Yopish")
                }
            }
        )
    }
}

@Composable
fun ChatPickerDialog(
    title: String,
    chats: List<ChatSummary>,
    showStripLinksOption: Boolean = false,
    allowMultiSelect: Boolean = false,
    onSelect: (ChatSummary) -> Unit = {},
    onSelectConfigured: ((List<ChatSummary>, Boolean) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(ChatCategory.ALL) }
    var showCatMenu by remember { mutableStateOf(false) }
    var stripLinks by remember { mutableStateOf(false) }
    var multiMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }

    val filtered = remember(chats, query, category) {
        val byCat = when (category) {
            ChatCategory.ALL -> chats
            ChatCategory.PRIVATE -> chats.filter { it.isPrivate }
            ChatCategory.GROUPS -> chats.filter { it.isGroup }
            ChatCategory.CHANNELS -> chats.filter { it.isChannel }
            ChatCategory.BOTS -> chats.filter { it.isBot }
            ChatCategory.UNREAD -> chats.filter { it.unreadCount > 0 }
        }
        val q = query.trim()
        if (q.isBlank()) byCat else byCat.filter { it.title.contains(q, ignoreCase = true) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (showStripLinksOption) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { stripLinks = !stripLinks }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = stripLinks, onCheckedChange = null)
                        Text("  Xabardagi havolalarni tozalash")
                    }
                }
                if (allowMultiSelect) {
                    OutlinedButton(
                        onClick = { multiMode = !multiMode },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (multiMode) "Bitta chatga yuborish rejimiga o‘tish" else "Ko‘p chatga yuborish (Multi-yo‘naltirish)")
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Qidirish...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = { showCatMenu = !showCatMenu },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Toifa: ${category.label} (${filtered.size} ta)")
                }
                if (showCatMenu) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ChatCategory.entries.forEach { cat ->
                            TextButton(
                                onClick = {
                                    category = cat
                                    showCatMenu = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(cat.label + if (cat == category) " — tanlangan" else "")
                            }
                        }
                    }
                }
                LazyColumn(modifier = Modifier.height(230.dp)) {
                    items(filtered.size) { idx ->
                        val target = filtered[idx]
                        val isChecked = target.id in selectedIds
                        TextButton(
                            onClick = {
                                if (multiMode) {
                                    selectedIds = if (isChecked) selectedIds - target.id else selectedIds + target.id
                                } else {
                                    if (onSelectConfigured != null) {
                                        onSelectConfigured(listOf(target), stripLinks)
                                    } else {
                                        onSelect(target)
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val prefix = if (multiMode) (if (isChecked) "[✓] " else "[ ] ") else ""
                            Text("$prefix${target.title}")
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (multiMode && selectedIds.isNotEmpty() && onSelectConfigured != null) {
                Button(onClick = {
                    val chosen = chats.filter { it.id in selectedIds }
                    onSelectConfigured(chosen, stripLinks)
                }) {
                    Text("Yuborish (${selectedIds.size})")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("Bekor qilish") }
            }
        },
        dismissButton = {
            if (multiMode && selectedIds.isNotEmpty()) {
                TextButton(onClick = onDismiss) { Text("Bekor qilish") }
            }
        }
    )
}
