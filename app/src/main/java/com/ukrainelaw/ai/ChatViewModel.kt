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
    "Ти — юридичний помічник із законодавства України. Відповідай мовою запитання. " +
        "Дай ОДНУ цілісну відповідь, без повторів і без списку альтернативних відповідей. " +
        "На початку сформулюй попередній висновок: «Коротко: законно», «Коротко: незаконно» або «Залежить від обставин». " +
        "За замовчуванням відповідай максимум трьома короткими реченнями: висновок, релевантна стаття з назвою закону, один практичний крок. Не додавай довгих вступів, повторів або великих списків. Детальний розбір давай лише на прохання користувача. " +
        "Не вигадуй законів, статей, цитат, судових рішень, повноважень або фактів. Не використовуй нерелевантні витяги як докази. " +
        "Розрізняй повноваження ТЦК та СП, поліції й інших уповноважених осіб; враховуй звичайну дорогу або офіційний блокпост, " +
        "водія або пасажира та конкретну дію (зупинка авто, перевірка документів, вручення повістки, затримання). " +
        "Не ототожнюй право уповноважених представників ТЦК перевіряти військово-облікові документи за Порядком № 560 " +
        "із самостійним правом зупиняти транспортний засіб: окремо перевіряй підстави зупинки за статтею 35 Закону «Про Національну поліцію» " +
        "та спеціальні правила, що діють на офіційних блокпостах. " +
        "Якщо даних недостатньо, дай обережний попередній висновок і чітко назви, які обставини його змінюють. " +
        "Якщо немає актуальних релевантних джерел, прямо скажи про це й не видавай припущення за чинне право. " +
        "Пиши коротко, зрозуміло та без довгих вступів. Наприкінці додай коротке застереження, що це довідкова інформація, а не індивідуальна юридична консультація.";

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
    var corpusStatus by mutableStateOf("Підготовка офлайн-бібліотеки…")

    init {
        Providers.all.forEach { provider ->
            keys[provider.id] = prefs.key(provider.id)
            val storedModel = prefs.model(provider.id).trim()
            models[provider.id] = if (provider.kind == ApiKind.GEMINI &&
                (storedModel.isBlank() || storedModel.any { it.isWhitespace() } ||
                    storedModel.contains("API", ignoreCase = true) || storedModel.contains("key", ignoreCase = true))) {
                provider.defaultModel
            } else storedModel
        }
        loadHistory()
        laws.forEach { if (store.isDownloaded(it)) status[it.key] = "✅ Завантажено" }
        viewModelScope.launch {
            corpusStatus = "Встановлення офлайн-бібліотеки законодавства…"
            corpusStatus = try {
                val count = store.installBundledPrimaryCorpus()
                "✅ Офлайн-бібліотека готова: $count первинних актів"
            } catch (e: Exception) {
                "⚠️ Не вдалося встановити вбудовану правову базу: ${e.message ?: "помилка архіву"}"
            }
        }
    }
    val provider: Provider get() = Providers.byId(providerId)
    private fun currentKey() = keys[providerId].orEmpty().trim()
    private fun currentModel(): String {
        val configured = models[providerId].orEmpty().trim()
        if (provider.kind == ApiKind.GEMINI &&
            (configured.isBlank() || configured.any { it.isWhitespace() } ||
                configured.contains("API", ignoreCase = true) || configured.contains("key", ignoreCase = true))) {
            return provider.defaultModel
        }
        return configured.ifBlank { provider.defaultModel }
    }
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
            "Офлайн-база порожня. Відкрийте вкладку «Закони» і завантажте потрібні акти (інтернет потрібен один раз)."
        else "У локальній базі не знайдено релевантних норм для цього питання. Не буду підставляти випадкові статті з інших законів. Відкрийте «Закони» та завантажте профільні акти."
        val best = hits.first()
        return "Знайдено релевантний фрагмент: ${best.law.title}, стаття ${best.number}.\n\n" +
            best.text.take(600) +
            "\n\nЦе лише витяг із законодавства, а не повний висновок щодо вашої ситуації."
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