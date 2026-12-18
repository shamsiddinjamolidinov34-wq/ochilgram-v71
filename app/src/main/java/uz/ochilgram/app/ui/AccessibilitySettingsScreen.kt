package uz.ochilgram.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import uz.ochilgram.app.settings.AccessibilitySettings
import uz.ochilgram.app.settings.ProgressInterval
import uz.ochilgram.app.settings.SoundLevel
import uz.ochilgram.app.settings.TypingAnnounceMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccessibilitySettingsScreen(
    settings: AccessibilitySettings,
    onUpdate: ((AccessibilitySettings) -> AccessibilitySettings) -> Unit,
    onBack: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Maxsus qulayliklar") },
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
                .padding(16.dp)
        ) {
            SettingSwitchRow(
                title = "Ko‘zi ojizlar uchun maxsus rejim",
                subtitle = "O‘chirilsa, ilova oddiy Telegram kabi ishlaydi",
                checked = settings.blindModeEnabled,
                onCheckedChange = { v -> onUpdate { it.copy(blindModeEnabled = v) } }
            )

            Spacer(Modifier.height(12.dp))
            SectionHeader("Xabar va kanal ko‘rinishi")

            SettingSwitchRow(
                title = "Tezkor «Ulashish» tugmasini ko‘rsatish",
                subtitle = "O‘chirilsa, har bir xabardan keyin «Ulashish» deb o‘qilmaydi",
                checked = settings.showQuickForwardButton,
                onCheckedChange = { v -> onUpdate { it.copy(showQuickForwardButton = v) } }
            )
            SettingSwitchRow(
                title = "Kanal ostidagi «Izohlar» tugmasini ko‘rsatish",
                subtitle = "O‘chirilsa, izohlar «Xabar amallari» menyusida bo‘ladi",
                checked = settings.showChannelCommentsButton,
                onCheckedChange = { v -> onUpdate { it.copy(showChannelCommentsButton = v) } }
            )
            SettingSwitchRow(
                title = "Matnli xabarda bir tegishda menyu ochish",
                subtitle = "O‘chirilsa, menyu faqat bosib turganda ochiladi",
                checked = settings.singleTapMenuForText,
                onCheckedChange = { v -> onUpdate { it.copy(singleTapMenuForText = v) } }
            )

            Spacer(Modifier.height(12.dp))
            SectionHeader("Yozish paneli tugmalari")

            SettingSwitchRow(
                title = "Fayl biriktirish tugmasini ko‘rsatish",
                subtitle = "Matn yozish joyi yonidagi skrepka tugmasi",
                checked = settings.showAttachButton,
                onCheckedChange = { v -> onUpdate { it.copy(showAttachButton = v) } }
            )
            SettingSwitchRow(
                title = "Emodzi tugmasini ko‘rsatish",
                subtitle = "Matn yozish joyi yonidagi emodzi tugmasi",
                checked = settings.showEmojiButton,
                onCheckedChange = { v -> onUpdate { it.copy(showEmojiButton = v) } }
            )
            SettingSwitchRow(
                title = "Bot tugmalarini yashirish",
                subtitle = "Yoqilsa, botlardagi buyruqlar, mini ilova va tezkor tugmalar ko‘rinmaydi",
                checked = settings.hideBotButtons,
                onCheckedChange = { v -> onUpdate { it.copy(hideBotButtons = v) } }
            )

            Spacer(Modifier.height(12.dp))
            SectionHeader("Ovoz, yuklash va e’lonlar")

            CycleSettingRow(
                title = "Chatda xabar tovushlari balandligi",
                valueLabel = settings.chatSoundLevel.label,
                onClick = {
                    val values = SoundLevel.entries
                    val next = values[(settings.chatSoundLevel.ordinal + 1) % values.size]
                    onUpdate { it.copy(chatSoundLevel = next) }
                }
            )
            CycleSettingRow(
                title = "Yuklanish foizini aytish tezligi",
                valueLabel = settings.progressInterval.label,
                onClick = {
                    val values = ProgressInterval.entries
                    val next = values[(settings.progressInterval.ordinal + 1) % values.size]
                    onUpdate { it.copy(progressInterval = next) }
                }
            )
            CycleSettingRow(
                title = "Yozayotganini ovozli bildirish",
                valueLabel = settings.typingAnnounceMode.label,
                onClick = {
                    val values = TypingAnnounceMode.entries
                    val next = values[(settings.typingAnnounceMode.ordinal + 1) % values.size]
                    onUpdate { it.copy(typingAnnounceMode = next) }
                }
            )

            Spacer(Modifier.height(12.dp))
            SectionHeader("Xabar o‘qish tartibi")

            SettingSwitchRow(
                title = "Yuboruvchi ismini o‘qish",
                subtitle = "",
                checked = settings.readSender,
                onCheckedChange = { v -> onUpdate { it.copy(readSender = v) } }
            )
            SettingSwitchRow(
                title = "Vaqtni o‘qish",
                subtitle = "",
                checked = settings.readTime,
                onCheckedChange = { v -> onUpdate { it.copy(readTime = v) } }
            )
            SettingSwitchRow(
                title = "Emotsiyalarni (reaksiyalarni) yashirish",
                subtitle = "Yoqilsa, xabarlardagi emotsiya va reaksiyalar ko‘rinmaydi",
                checked = settings.hideReactions,
                onCheckedChange = { v -> onUpdate { it.copy(hideReactions = v) } }
            )
            SettingSwitchRow(
                title = "Reaksiyalarni o‘qish",
                subtitle = "",
                checked = settings.readReactions,
                onCheckedChange = { v -> onUpdate { it.copy(readReactions = v) } }
            )
            SettingSwitchRow(
                title = "O‘qish tartibi",
                subtitle = if (settings.readOrderSenderFirst) "Avval yuboruvchi, keyin matn" else "Avval matn, keyin yuboruvchi",
                checked = settings.readOrderSenderFirst,
                onCheckedChange = { v -> onUpdate { it.copy(readOrderSenderFirst = v) } }
            )
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(vertical = 8.dp)
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val stateText = if (checked) "yoqilgan" else "o‘chirilgan"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .semantics(mergeDescendants = true) {
                contentDescription = "$title. $subtitle. Holati: $stateText"
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotBlank()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun CycleSettingRow(
    title: String,
    valueLabel: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title: $valueLabel. O‘zgartirish uchun ikki marta bosing"
            }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(valueLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }
}
