package uz.ochilgram.app.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import uz.ochilgram.app.tdlib.UnreadChatDigest
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class GeminiQaTurn(
    val isUser: Boolean,
    val text: String
)

object GeminiAnalyzer {
    private val FALLBACK_MODELS = listOf(
        "models/gemini-2.5-flash",
        "models/gemini-2.5-flash-lite",
        "models/gemini-2.0-flash",
        "models/gemini-2.0-flash-lite",
        "models/gemini-2.5-pro"
    )

    suspend fun analyzeUnreadOverview(
        apiKey: String,
        digests: List<UnreadChatDigest>,
        history: List<GeminiQaTurn>,
        question: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.filter { ch -> !ch.isWhitespace() && ch.code != 34 && ch.code != 39 }
            if (cleanKey.isBlank()) {
                error("Gemini API kaliti kiritilmagan")
            }
            if (digests.isEmpty()) {
                return@runCatching "Hozircha o‘qilmagan xabarlar yo‘q."
            }

            val transcript = digests.joinToString("\n\n") { d ->
                val header = "=== ${d.chatTitle} (${d.chatType}, ${d.unreadCount} ta o‘qilmagan) ==="
                header + "\n" + d.messages.joinToString("\n")
            }

            val systemPrompt = buildString {
                append("Sen ko‘zi ojiz foydalanuvchilar uchun mo‘ljallangan Ochilgram ilovasining Gemini yordamchisisan. ")
                append("Javoblaringni o‘zbek tilida (lotin yozuvida), aniq, tushunarli va TalkBack o‘qishiga qulay qilib, ")
                append("ortiqcha yulduzcha (**) yoki murakkab markdown belgilarisiz yoz.")
                appendLine()
                appendLine()
                append("Quyida foydalanuvchining faqat O‘QILMAGAN xabarlari chatlar kesimida berilgan:")
                appendLine()
                append(transcript)
            }

            val initialPrompt = systemPrompt + "\n\nUshbu o‘qilmagan xabarlarni umumiy tahlil qilib ber: 1) Siz uchun muhim xabarlar va shaxsan murojaatlar; 2) Kirib kuzatishingiz kerak bo‘lgan guruh va kanallar; 3) Muhim bo‘lmagan yoki umumiy xabarlar. Qisqa va aniq xulosa ber."

            val contents = JSONArray()
            contents.put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", initialPrompt)))
                }
            )

            history.forEach { turn ->
                contents.put(
                    JSONObject().apply {
                        put("role", if (turn.isUser) "user" else "model")
                        put("parts", JSONArray().put(JSONObject().put("text", turn.text)))
                    }
                )
            }

            if (!question.isNullOrBlank()) {
                contents.put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", question.trim())))
                    }
                )
            }

            val payload = JSONObject().apply {
                put("contents", contents)
            }.toString()

            val encodedKey = URLEncoder.encode(cleanKey, "UTF-8")
            val discoveredModels = fetchAvailableModels(encodedKey)
            val candidateModels = (discoveredModels + FALLBACK_MODELS).distinct()

            val errors = mutableListOf<String>()
            for (modelName in candidateModels.take(6)) {
                val attempt = tryModel(encodedKey, modelName, payload)
                if (attempt.isSuccess) {
                    return@runCatching attempt.getOrThrow()
                } else {
                    errors.add(attempt.exceptionOrNull()?.message ?: modelName)
                }
            }
            error("Gemini modellarida xatolik: ${errors.take(3).joinToString(" | ")}")
        }
    }

    private fun fetchAvailableModels(encodedKey: String): List<String> {
        return runCatching {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models?key=$encodedKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 15_000
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            conn.disconnect()
            if (code !in 200..299) return emptyList()

            val arr = JSONObject(body).optJSONArray("models") ?: return emptyList()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val name = obj.optString("name")
                val methods = obj.optJSONArray("supportedGenerationMethods")
                var supportsGenerate = false
                if (methods != null) {
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            supportsGenerate = true
                            break
                        }
                    }
                }
                if (supportsGenerate && name.contains("gemini", ignoreCase = true)) {
                    list.add(name)
                }
            }
            list.sortedByDescending { m ->
                when {
                    m.contains("2.5-flash") -> 5
                    m.contains("2.0-flash") -> 4
                    m.contains("flash") -> 3
                    m.contains("pro") -> 2
                    else -> 1
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun tryModel(encodedKey: String, modelName: String, payload: String): Result<String> {
        return runCatching {
            val normalized = if (modelName.startsWith("models/")) modelName else "models/$modelName"
            val url = URL("https://generativelanguage.googleapis.com/v1beta/$normalized:generateContent?key=$encodedKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15_000
                readTimeout = 40_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payload)
                writer.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val rawResponse = stream?.let { s ->
                BufferedReader(InputStreamReader(s, Charsets.UTF_8)).use { it.readText() }
            }.orEmpty()
            conn.disconnect()

            if (code !in 200..299) {
                val errMsg = runCatching {
                    JSONObject(rawResponse).optJSONObject("error")?.optString("message")
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "HTTP $code"
                error("$normalized -> $errMsg (HTTP $code)")
            }

            val json = JSONObject(rawResponse)
            val candidates = json.optJSONArray("candidates")
            val first = candidates?.optJSONObject(0)
            val contentObj = first?.optJSONObject("content")
            val parts = contentObj?.optJSONArray("parts")
            val answer = buildString {
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val t = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (t.isNotBlank()) {
                            if (isNotEmpty()) appendLine()
                            append(t)
                        }
                    }
                }
            }.trim()

            if (answer.isBlank()) {
                error("$normalized bo‘sh javob qaytardi")
            }
            answer
        }
    }
}
