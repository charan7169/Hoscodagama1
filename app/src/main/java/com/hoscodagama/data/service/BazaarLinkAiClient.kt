package com.hoscodagama.data.service

import com.hoscodagama.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

data class BazaarLinkChatMessage(
    val role: String,
    val content: String
)

class BazaarLinkAiClient(
    private val apiKeyProvider: () -> String = { BuildConfig.BAZAARLINK_API_KEY },
    private val endpointUrl: String = BAZAARLINK_ENDPOINT,
    private val modelName: String = BAZAARLINK_MODEL
) {
    companion object {
        const val BAZAARLINK_ENDPOINT = "https://api.bazaarlink.ai/v1/chat/completions"
        const val BAZAARLINK_MODEL = "qwen/qwen3.7-flash:free"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun requireApiKey(): String {
        val key = apiKeyProvider().trim()
        if (key.isBlank() || key == "YOUR_BAZAARLINK_API_KEY") {
            throw IllegalStateException(
                "BazaarLink API key is not configured. Add BAZAARLINK_API_KEY in the AI Studio Secrets panel."
            )
        }
        return key
    }

    suspend fun completeChat(
        messages: List<BazaarLinkChatMessage>,
        temperature: Double = 0.25,
        maxTokens: Int = 1024
    ): String = withContext(Dispatchers.IO) {
        val apiKey = requireApiKey()
        val payload = buildRequestPayload(
            messages = messages,
            stream = false,
            temperature = temperature,
            maxTokens = maxTokens
        )
        val request = Request.Builder()
            .url(endpointUrl)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        client.newCall(request).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IllegalStateException(parseApiError(response.code, rawBody))
            }
            val parsed = extractChoiceContent(rawBody)
            val cleaned = cleanModelText(parsed)
            if (cleaned.isBlank()) {
                throw IllegalStateException("BazaarLink AI returned an empty response.")
            }
            cleaned
        }
    }

    fun streamChat(
        messages: List<BazaarLinkChatMessage>,
        temperature: Double = 0.35,
        maxTokens: Int = 1200
    ): Flow<String> = flow {
        val apiKey = requireApiKey()
        val payload = buildRequestPayload(
            messages = messages,
            stream = true,
            temperature = temperature,
            maxTokens = maxTokens
        )
        val request = Request.Builder()
            .url(endpointUrl)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .addHeader("Accept", "text/event-stream")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val accumulatedRaw = StringBuilder()
        var lastEmitted = ""

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                val errBody = response.body?.string().orEmpty()
                throw IllegalStateException(parseApiError(response.code, errBody))
            }

            val contentType = response.header("Content-Type").orEmpty().lowercase()
            val body = response.body
                ?: throw IllegalStateException("Empty response body from BazaarLink AI.")

            if (!contentType.contains("text/event-stream")) {
                val rawBody = body.string()
                val text = cleanModelText(extractChoiceContent(rawBody))
                if (text.isNotBlank()) {
                    emit(text)
                    return@flow
                }
                throw IllegalStateException("BazaarLink AI returned an empty completion.")
            }

            BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    val trimmed = line.trim()
                    if (trimmed.isEmpty() || trimmed.startsWith(":")) continue
                    if (trimmed.startsWith("data:")) {
                        val data = trimmed.removePrefix("data:").trim()
                        if (data == "[DONE]") break
                        val piece = extractStreamDelta(data)
                        if (piece.isNotEmpty()) {
                            accumulatedRaw.append(piece)
                            val cleaned = cleanModelText(accumulatedRaw.toString())
                            if (cleaned.isNotBlank() && cleaned != lastEmitted) {
                                lastEmitted = cleaned
                                emit(cleaned)
                            }
                        }
                    } else if (trimmed.startsWith("{")) {
                        // Some providers return plain JSON instead of SSE even when stream=true
                        val fallbackText = cleanModelText(extractChoiceContent(trimmed))
                        if (fallbackText.isNotBlank()) {
                            lastEmitted = fallbackText
                            emit(fallbackText)
                            break
                        }
                    }
                }
            }
        }

        if (lastEmitted.isBlank()) {
            // Fallback once to non-streaming completion
            val fallback = completeChat(messages, temperature = temperature, maxTokens = maxTokens)
            emit(fallback)
        }
    }.flowOn(Dispatchers.IO)

    private fun buildRequestPayload(
        messages: List<BazaarLinkChatMessage>,
        stream: Boolean,
        temperature: Double,
        maxTokens: Int
    ): JSONObject {
        val msgArray = JSONArray()
        messages.forEach { msg ->
            msgArray.put(
                JSONObject().apply {
                    put("role", msg.role)
                    put("content", msg.content)
                }
            )
        }
        return JSONObject().apply {
            put("model", modelName)
            put("messages", msgArray)
            put("stream", stream)
            put("temperature", temperature)
            put("max_tokens", maxTokens)
        }
    }

    private fun extractChoiceContent(rawJson: String): String {
        val root = JSONObject(rawJson)
        val choices = root.optJSONArray("choices") ?: return ""
        if (choices.length() == 0) return ""
        val first = choices.optJSONObject(0) ?: return ""
        val message = first.optJSONObject("message")
        if (message != null) {
            return message.optString("content", "").ifBlank {
                first.optString("text", "")
            }
        }
        val delta = first.optJSONObject("delta")
        return delta?.optString("content", "") ?: first.optString("text", "")
    }

    private fun extractStreamDelta(dataJson: String): String {
        return try {
            val root = JSONObject(dataJson)
            val choices = root.optJSONArray("choices") ?: return ""
            if (choices.length() == 0) return ""
            val first = choices.optJSONObject(0) ?: return ""
            val delta = first.optJSONObject("delta")
            if (delta != null) {
                delta.optString("content", "")
            } else {
                first.optJSONObject("message")?.optString("content", "")
                    ?: first.optString("text", "")
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun parseApiError(code: Int, rawBody: String): String {
        val detail = runCatching {
            val obj = JSONObject(rawBody)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }

        return when (code) {
            401, 403 -> "BazaarLink AI authorization failed (HTTP $code). Verify BAZAARLINK_API_KEY in AI Studio Secrets."
            429 -> "BazaarLink AI rate limit reached (HTTP 429). Please retry in a moment."
            else -> detail ?: "BazaarLink AI request failed (HTTP $code)."
        }
    }
}

internal fun cleanModelText(raw: String): String {
    if (raw.isBlank()) return ""
    // Remove complete <think>...</think> reasoning blocks or unclosed <think> prefix while streaming
    val withoutClosedThink = raw.replace(Regex("<think>[\\s\\S]*?</think>", RegexOption.IGNORE_CASE), "")
    val openIdx = withoutClosedThink.indexOf("<think>", ignoreCase = true)
    val withoutThink = if (openIdx >= 0) withoutClosedThink.substring(0, openIdx) else withoutClosedThink
    return withoutThink.trim()
}

internal fun extractJsonObjectString(raw: String): String {
    val cleaned = cleanModelText(raw)
        .replace(Regex("^```json\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^```\\s*"), "")
        .replace(Regex("\\s*```$"), "")
        .trim()
    val start = cleaned.indexOf('{')
    val end = cleaned.lastIndexOf('}')
    return if (start >= 0 && end > start) {
        cleaned.substring(start, end + 1)
    } else {
        cleaned
    }
}
