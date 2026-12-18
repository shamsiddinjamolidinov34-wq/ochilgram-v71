package uz.ochilgram.app.settings

import android.content.Context
import android.provider.ContactsContract
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class SoundLevel(val label: String, val gain: Float) {
    OFF("O‘chiq", 0f),
    NORMAL("Oddiy", 0.5f),
    LOUD("Baland", 1.0f)
}

enum class ProgressInterval(val label: String, val millis: Long) {
    HALF_SEC("Har 0.5 soniyada", 500L),
    ONE_SEC("Har 1 soniyada", 1000L),
    TWO_SEC("Har 2 soniyada", 2000L),
    FINISH_ONLY("Faqat yuklanganda", -1L)
}

enum class TypingAnnounceMode(val label: String) {
    OFF("O‘chiq"),
    PRIVATE_ONLY("Faqat shaxsiy chatlarda"),
    ALL_CHATS("Chat va guruhlarda")
}

data class AccessibilitySettings(
    val blindModeEnabled: Boolean = true,
    val categoryOrder: List<String> = listOf("ALL", "PRIVATE", "GROUPS", "CHANNELS", "BOTS", "UNREAD"),
    val hiddenCategories: Set<String> = emptySet(),
    val showQuickForwardButton: Boolean = false,
    val showChannelCommentsButton: Boolean = false,
    val showAttachButton: Boolean = false,
    val showEmojiButton: Boolean = false,
    val singleTapMenuForText: Boolean = false,
    val chatSoundLevel: SoundLevel = SoundLevel.LOUD,
    val progressInterval: ProgressInterval = ProgressInterval.ONE_SEC,
    val typingAnnounceMode: TypingAnnounceMode = TypingAnnounceMode.ALL_CHATS,
    val readSender: Boolean = true,
    val readTime: Boolean = true,
    val readReactions: Boolean = true,
    val readOrderSenderFirst: Boolean = true,
    val hideReactions: Boolean = false,
    val hideBotButtons: Boolean = false,
    val geminiApiKey: String = ""
)

class AccessibilityPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("ochilgram_a11y", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AccessibilitySettings> = _state.asStateFlow()

    private fun load(): AccessibilitySettings {
        val soundName = prefs.getString("chatSoundLevel", SoundLevel.LOUD.name) ?: SoundLevel.LOUD.name
        val intervalName = prefs.getString("progressInterval", ProgressInterval.ONE_SEC.name) ?: ProgressInterval.ONE_SEC.name
        val typingName = prefs.getString("typingAnnounceMode", TypingAnnounceMode.ALL_CHATS.name) ?: TypingAnnounceMode.ALL_CHATS.name

        val orderStr = prefs.getString("categoryOrder", "ALL,PRIVATE,GROUPS,CHANNELS,BOTS,UNREAD")
            ?: "ALL,PRIVATE,GROUPS,CHANNELS,BOTS,UNREAD"
        val hiddenStr = prefs.getString("hiddenCategories", "") ?: ""
        return AccessibilitySettings(
            blindModeEnabled = prefs.getBoolean("blindModeEnabled", true),
            categoryOrder = orderStr.split(",").filter { it.isNotBlank() },
            hiddenCategories = hiddenStr.split(",").filter { it.isNotBlank() }.toSet(),
            showQuickForwardButton = prefs.getBoolean("showQuickForwardButton", false),
            showChannelCommentsButton = prefs.getBoolean("showChannelCommentsButton", false),
            showAttachButton = prefs.getBoolean("showAttachButton", false),
            showEmojiButton = prefs.getBoolean("showEmojiButton", false),
            singleTapMenuForText = prefs.getBoolean("singleTapMenuForText", false),
            chatSoundLevel = runCatching { SoundLevel.valueOf(soundName) }.getOrDefault(SoundLevel.LOUD),
            progressInterval = runCatching { ProgressInterval.valueOf(intervalName) }.getOrDefault(ProgressInterval.ONE_SEC),
            typingAnnounceMode = runCatching { TypingAnnounceMode.valueOf(typingName) }.getOrDefault(TypingAnnounceMode.ALL_CHATS),
            readSender = prefs.getBoolean("readSender", true),
            readTime = prefs.getBoolean("readTime", true),
            readReactions = prefs.getBoolean("readReactions", true),
            readOrderSenderFirst = prefs.getBoolean("readOrderSenderFirst", true),
            hideReactions = prefs.getBoolean("hideReactions", false),
            hideBotButtons = prefs.getBoolean("hideBotButtons", false),
            geminiApiKey = prefs.getString("geminiApiKey", "") ?: ""
        )
    }

    fun update(transform: (AccessibilitySettings) -> AccessibilitySettings) {
        val next = transform(_state.value)
        _state.value = next
        prefs.edit()
            .putBoolean("blindModeEnabled", next.blindModeEnabled)
            .putString("categoryOrder", next.categoryOrder.joinToString(","))
            .putString("hiddenCategories", next.hiddenCategories.joinToString(","))
            .putBoolean("showQuickForwardButton", next.showQuickForwardButton)
            .putBoolean("showChannelCommentsButton", next.showChannelCommentsButton)
            .putBoolean("showAttachButton", next.showAttachButton)
            .putBoolean("showEmojiButton", next.showEmojiButton)
            .putBoolean("singleTapMenuForText", next.singleTapMenuForText)
            .putString("chatSoundLevel", next.chatSoundLevel.name)
            .putString("progressInterval", next.progressInterval.name)
            .putString("typingAnnounceMode", next.typingAnnounceMode.name)
            .putBoolean("readSender", next.readSender)
            .putBoolean("readTime", next.readTime)
            .putBoolean("readReactions", next.readReactions)
            .putBoolean("readOrderSenderFirst", next.readOrderSenderFirst)
            .putBoolean("hideReactions", next.hideReactions)
            .putBoolean("hideBotButtons", next.hideBotButtons)
            .putString("geminiApiKey", next.geminiApiKey)
            .apply()
    }
}
