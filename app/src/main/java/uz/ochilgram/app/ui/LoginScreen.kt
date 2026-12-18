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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import uz.ochilgram.app.tdlib.AuthState
import uz.ochilgram.app.tdlib.ChatCategory

@Composable
fun LoginScreen(
    authState: AuthState,
    error: String?,
    onSendPhone: (String) -> Unit,
    onSendCode: (String) -> Unit,
    onSendPassword: (String) -> Unit
) {
    var input by remember(authState) { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Ochilgram’ga xush kelibsiz",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(16.dp))

        when (authState) {
            is AuthState.Loading -> {
                CircularProgressIndicator()
                Spacer(Modifier.height(12.dp))
                Text("Telegram serveriga ulanilmoqda...")
            }
            is AuthState.WaitPhone -> {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Telefon raqam (masalan, +998901234567)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { onSendPhone(input) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kodni yuborish")
                }
            }
            is AuthState.WaitCode -> {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Telegram’ga kelgan tasdiqlash kodi") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { onSendCode(input) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Tasdiqlash")
                }
            }
            is AuthState.WaitPassword -> {
                val hintText = if (authState.hint.isNotBlank()) " (${authState.hint})" else ""
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text("Ikki bosqichli parol$hintText") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = { onSendPassword(input) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kirish")
                }
            }
            is AuthState.Ready -> Unit
        }

        if (!error.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Xatolik: $error",
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}
