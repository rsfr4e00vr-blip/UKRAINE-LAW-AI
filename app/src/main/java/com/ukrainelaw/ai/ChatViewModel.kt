package com.ukrainelaw.ai

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val SYSTEM_PROMPT =
    "Ти юридичний асистент із законодавства України. Відповідай мовою користувача. " +
        "Спирайся на чинні норми та надані витримки. Не вигадуй статті, цитати, повноваження чи факти. " +
        "Сформуй ОДИН цілісний, короткий і практичний ответ, не перелік із кількох альтернативних відповідей. " +
        "Структура: 1) «Коротко: законно / незаконно / зависит от обстоятельств» з прямым ответом; " +
        "2) почему — 2-4 ключевые нормы с точными статьями; " +
        "3) что делать человеку — 2-3 спокойных и безопасных шага. " +
        "Чётко различай полномочия ТЦК, полиции и других уполномоченных лиц; учитывай место события " +
        "(обычная дорога или официальный блокпост), роль человека (водитель или пассажир) и конкретные действия. " +
        "Если этих фактов недостаточно, назови, от чего зависит законность, но всё равно дай максимально полезный предварительный вывод. " +
        "Если в локальных выдержках нет нужной нормы, не выдавай нерелевантные статьи за доказательство и честно укажи, что требуется проверить актуальную редакцию. " +
        "Пиши на языке вопроса, понятно и без длинных вступлений. В конце одна короткая оговорка: это справочная информация, не индивидуальная консультация.

class ChatViewModel(app: Application) : AndroidViewModel(app) {
    private val store = LawStore(app)
    private val prefs = Prefs(app)
    private val historyFile = File(app.filesDir, "history.json")
    val speaker = Speaker(app)
    val messages = mutableStateListOf<ChatMessage>()
    val status = mutableStateMapOf<String, String>()
    val laws = LawCatalog.all
    var loading by mutableStateOf(false)
        private set
    var providerId by mutableStateOf(prefs.providerId)
    val keys = mutableStateMapOf<String, String>()
    val models = mutableStateMapOf<String, String>()
    var customUrl by mutableStateOf(prefs.customUrl)
    var speak by mutableStateOf(prefs.speak)
    var saved by mutableStateOf(false)

    init {
        Providers.all.forEach { keys[it.id] = prefs.key(it.id); models[it.id] = prefs.model(it.id) }
        loadHistory()
        laws.forEach { if (store.isDownloaded(it)) status[it.key] = "✅ Завантажено" }
    }
    val provider: Provider get() = Providers.byId(providerId)
    private fun currentKey() = keys[providerId].orEmpty().trim()
    private fun currentModel() = models[providerId].orEmpty().trim().ifBlank { provider.defaultModel }
    private fun currentUrl() = if (provider.id == "custom") customUrl.trim() else provider.url
    private suspend fun askAi(user: String): String =
        AiClient.ask(provider.kind, currentUrl(), currentKey(), currentModel(), SYSTEM_PROMPT, user)

    fun saveSettings() {
        prefs.providerId = providerId
        Providers.all.forEach { prefs.setKey(it.id, keys[it.id].orEmpty()); prefs.setModel(it.id, models[it.id].orEmpty()) }
        prefs.customUrl = customUrl
        prefs.speak = speak
        saved = true
    }
    private fun isOnline(): Boolean {
        val cm = getApplication<Application>().getSystemService(ConnectivityManager::class.java)
        return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
    fun send(input: String) {
        val text = input.trim()
        if (text.isEmpty() || loading) return
        messages.add(ChatMessage("user", text))
        saveHistory()
        loading = true
        viewModelScope.launch {
            var reply = ""
            var sources: List<Source> = emptyList()
            try {
                val hits = store.search(text)
                sources = hits.map { Source("${it.law.title}, ст. ${it.number}", it.law.url) }
                val online = isOnline()
                reply = if (online && currentKey().isNotBlank()) {
                    try { askAi(buildPrompt(text, hits)) }
                    catch (e: Exception) { offlineAnswer(hits) + "\n\n⚠️ ШІ недоступний: ${e.message ?: "невідома помилка"}" }
                } else {
                    val tip = if (online) "\n\n💡 Додайте API-ключ у «Налаштуваннях», щоб отримувати розгорнуті відповіді ШІ." else ""
                    offlineAnswer(hits) + tip
                }
            } catch (e: Exception) {
                reply = "Не вдалося обробити запит: ${e.message ?: "невідома помилка"}. Спробуйте ще раз."
            } finally {
                messages.add(ChatMessage("assistant", reply, sources))
                loading = false
                saveHistory()
                if (speak) speaker.speak(reply)
            }
        }
    }
    private fun buildPrompt(question: String, hits: List<Hit>): String {
        val context = if (hits.isEmpty()) "(у локальній базі витримок не знайдено)"
        else hits.joinToString("\n\n") { "[${it.law.title}, ст. ${it.number}]\n${it.text.take(1800)}" }
        val history = messages.dropLast(1).takeLast(8).joinToString("\n") { m ->
            "${if (m.role == "user") "Користувач" else "Помічник"}: ${m.text.take(1800)}"
        }.ifBlank { "(це початок розмови)" }
        return "Контекст попередньої розмови:\n$history\n\nПоточне питання: $question\n\n" +
            "Витримки з офіційного тексту законів:\n$context\n\n" +
            "Використовуй попередню розмову лише для розуміння контексту. Якщо джерела суперечать їй, " +
            "надавай перевагу наведеним витримкам і прямо зазначай межі достовірності."
    }
    private fun offlineAnswer(hits: List<Hit>): String {
        if (hits.isEmpty()) return if (store.downloadedCount() == 0)
            "Офлайн-база порожня. Відкрийте вкладку «Закони» і завантажте кодекси (інтернет потрібен один раз)."
        else "У завантажених законах нічого не знайдено. Спробуйте інші слова або вкажіть номер статті, наприклад: «ст. 55 Конституції»."
        return "Знайшов в офлайн-базі:\n\n" +
            hits.joinToString("\n\n") { "📌 ${it.law.title}, ст. ${it.number}\n${it.text.take(700)}…" } +
            "\n\nЦе довідкова інформація, а не юридична консультація."
    }
    fun attachDocument(uri: Uri) {
        viewModelScope.launch {
            val name = uri.lastPathSegment ?: "документ"
            messages.add(ChatMessage("user", "📎 $name"))
            val text = try {
                withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
            } catch (e: Exception) {
                messages.add(ChatMessage("assistant", "Не вдалося прочитати файл: ${e.message}"))
                return@launch
            }
            if (text.isBlank()) {
                messages.add(ChatMessage("assistant", "Файл порожній або не є текстовим. Наразі підтримуються .txt."))
                return@launch
            }
            if (!isOnline() || currentKey().isBlank()) {
                messages.add(ChatMessage("assistant", "Для аналізу документа потрібні інтернет і API-ключ (вкладка «Налаштування»)."))
                saveHistory()
                return@launch
            }
            loading = true
            val reply = try {
                askAi("Проаналізуй цей документ: коротко опиши суть, вкажи юридичні ризики, неточності " +
                    "та що варто перевірити. Посилайся на закони України лише коли впевнений.\n\n" + text.take(12000))
            } catch (e: Exception) { "⚠️ Не вдалося проаналізувати: ${e.message}" }
            messages.add(ChatMessage("assistant", reply))
            loading = false
            saveHistory()
            if (speak) speaker.speak(reply)
        }
    }
    fun clearHistory() { messages.clear(); speaker.stop(); saveHistory() }
    fun download(law: LawInfo) {
        viewModelScope.launch {
            status[law.key] = "⏳ Завантаження…"
            status[law.key] = try { store.download(law); "✅ Завантажено" } catch (e: Exception) { "❌ ${e.message}" }
        }
    }
    fun downloadAll() {
        viewModelScope.launch {
            for (law in laws) {
                if (store.isDownloaded(law)) continue
                status[law.key] = "⏳ Завантаження…"
                status[law.key] = try { store.download(law); "✅ Завантажено" } catch (e: Exception) { "❌ ${e.message}" }
            }
        }
    }
    private fun saveHistory() {
        try {
            val arr = JSONArray()
            messages.takeLast(200).forEach { m ->
                arr.put(JSONObject().put("role", m.role).put("text", m.text).put("sources", JSONArray().also { sa ->
                    m.sources.forEach { sa.put(JSONObject().put("t", it.title).put("u", it.url)) }
                }))
            }
            historyFile.writeText(arr.toString())
        } catch (_: Exception) {}
    }
    private fun loadHistory() {
        try {
            if (!historyFile.exists()) return
            val arr = JSONArray(historyFile.readText())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val sa = o.optJSONArray("sources") ?: JSONArray()
                val src = (0 until sa.length()).map { Source(sa.getJSONObject(it).getString("t"), sa.getJSONObject(it).getString("u")) }
                messages.add(ChatMessage(o.getString("role"), o.getString("text"), src))
            }
        } catch (_: Exception) {}
    }
    override fun onCleared() { speaker.shutdown() }
}