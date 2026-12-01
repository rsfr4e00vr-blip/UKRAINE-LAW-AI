package com.ukrainelaw.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Downloads official law texts from zakon.rada.gov.ua and searches them offline. */
class LawStore(context: Context) {
    private val dir = File(context.filesDir, "laws").apply { mkdirs() }
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    private val cache = HashMap<String, List<Article>>()
    private fun file(law: LawInfo) = File(dir, "${law.key}.txt")
    fun isDownloaded(law: LawInfo) = file(law).exists()
    fun downloadedCount() = LawCatalog.all.count { isDownloaded(it) }
    suspend fun download(law: LawInfo) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(law.url + "/print").header("User-Agent", "Mozilla/5.0 (Android) UkraineLawAI").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Сайт відповів кодом ${response.code}")
            val html = response.body?.string() ?: throw IOException("Порожня відповідь")
            val text = Jsoup.parse(html).body().wholeText().replace('\u00a0', ' ')
                .replace(Regex("[ \\t]+\\n"), "\n").replace(Regex("\\n{3,}"), "\n\n").trim()
            if (text.length < 2000 || !Regex("Стаття\\s+\\d+", RegexOption.IGNORE_CASE).containsMatchIn(text))
                throw IOException("Сайт повернув неповний або нерозпізнаний текст закону")
            val target = file(law)
            val temporary = File(dir, "${law.key}.tmp")
            temporary.writeText(text)
            if (!temporary.renameTo(target)) { temporary.copyTo(target, overwrite = true); temporary.delete() }
            synchronized(cache) { cache.remove(law.key) }
        }
    }
    private fun articles(law: LawInfo): List<Article> = synchronized(cache) {
        cache.getOrPut(law.key) { LawSearch.splitArticles(file(law).readText()) }
    }
    suspend fun search(query: String, limit: Int = 4): List<Hit> = withContext(Dispatchers.Default) {
        val q = query.lowercase() + " "
        val req = LawSearch.requestedArticle(q)
        val keywords = LawSearch.keywords(q)
        val relevantCatalog = LawCatalog.all.filter { law -> law.hints.any { q.contains(it) } }
        // Fetch only the laws relevant to this question, so the first answer is not based on stale or unrelated local files.
        for (law in relevantCatalog) {
            if (!isDownloaded(law)) {
                try { download(law) } catch (_: Exception) { /* Offline fallback below explains missing sources. */ }
            }
        }
        val downloaded = LawCatalog.all.filter { isDownloaded(it) }
        val relevantDownloaded = downloaded.filter { law -> relevantCatalog.any { it.key == law.key } }
        fun run(laws: List<LawInfo>): List<Hit> {
            val scored = ArrayList<Pair<Int, Hit>>()
            for (law in laws) for (a in articles(law)) {
                if (a.number.isEmpty()) continue
                if (req != null) {
                    if (a.number == req) scored += 1000 to Hit(law, a.number, a.body)
                } else {
                    val score = LawSearch.score(a, keywords)
                    if (score > 0) scored += score to Hit(law, a.number, a.body)
                }
            }
            return scored.sortedByDescending { it.first }.take(limit).map { it.second }
        }
        // Never fill a topic-specific legal question with unrelated articles from another code.
        when {
            relevantCatalog.isNotEmpty() && relevantDownloaded.isEmpty() -> emptyList()
            relevantCatalog.isNotEmpty() -> run(relevantDownloaded)
            else -> run(downloaded)
        }
    }
}