package com.ukrainelaw.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One entry point for Anthropic, OpenAI-compatible APIs and Gemini. */
object AiClient {
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    private fun geminiModelId(raw: String): String {
        val model = raw.trim().removePrefix("models/").trim()
        if (model.isBlank()) throw IOException("Вкажіть ID моделі, наприклад gemini-3.8-flash")
        if (model.any { it.isWhitespace() } || model.contains("API", ignoreCase = true) || model.contains("key", ignoreCase = true))
            throw IOException("У полі «Модель» має бути ID моделі, а не назва API-ключа. Для Gemini вкажіть gemini-3.8-flash")
        if (!Regex("^[a-zA-Z0-9][a-zA-Z0-9._-]*$").matches(model))
            throw IOException("Неправильний формат ID моделі Gemini. Приклад: gemini-3.8-flash")
        return model
    }

    suspend fun ask(kind: ApiKind, url: String, apiKey: String, model: String, system: String, user: String): String =
        withContext(Dispatchers.IO) {
            if (url.isBlank()) throw IOException("Не вказано адресу API")
            if (apiKey.isBlank()) throw IOException("Не вказано API-ключ")
            if (model.isBlank()) throw IOException("Не вказано модель")
            val request = when (kind) {
                ApiKind.ANTHROPIC -> Request.Builder().url(url)
                    .header("x-api-key", apiKey).header("anthropic-version", "2023-06-01")
                    .post(JSONObject().put("model", model).put("max_tokens", 1500).put("system", system)
                        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", user)))
                        .toString().toRequestBody(json)).build()
                ApiKind.OPENAI -> Request.Builder().url(url).header("Authorization", "Bearer $apiKey")
                    .post(JSONObject().put("model", model).put("messages", JSONArray()
                        .put(JSONObject().put("role", "system").put("content", system))
                        .put(JSONObject().put("role", "user").put("content", user))).toString().toRequestBody(json)).build()
                ApiKind.GEMINI -> {
                    val modelId = geminiModelId(model)
                    Request.Builder().url("${url.trimEnd('/')}/$modelId:generateContent")
                        .header("x-goog-api-key", apiKey)
                        .post(JSONObject().put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
                            .put("contents", JSONArray().put(JSONObject().put("role", "user")
                                .put("parts", JSONArray().put(JSONObject().put("text", user)))))
                            .toString().toRequestBody(json)).build()
                }
            }
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = try { JSONObject(body).optJSONObject("error")?.optString("message") } catch (_: Exception) { null }
                    throw IOException("API ${response.code}: ${detail?.take(220)?.takeIf { it.isNotBlank() } ?: body.take(160)}")
                }
                val root = JSONObject(body)
                val text = when (kind) {
                    ApiKind.ANTHROPIC -> {
                        val content = root.getJSONArray("content")
                        (0 until content.length()).map { content.getJSONObject(it) }
                            .filter { it.optString("type") == "text" }.joinToString("") { it.getString("text") }
                    }
                    ApiKind.OPENAI -> root.getJSONArray("choices").getJSONObject(0).getJSONObject("message").optString("content")
                    ApiKind.GEMINI -> {
                        val parts = root.getJSONArray("candidates").getJSONObject(0).getJSONObject("content").getJSONArray("parts")
                        (0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") }
                    }
                }.trim()
                if (text.isEmpty()) throw IOException("Порожня відповідь від моделі")
                text
            }
        }
}