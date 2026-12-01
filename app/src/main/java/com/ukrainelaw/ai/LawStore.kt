package com.ukrainelaw.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/** Downloads selected official texts and indexes the bundled primary-law corpus for offline search. */
class LawStore(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(context.filesDir, "laws").apply { mkdirs() }
    private val primaryDir = File(context.filesDir, "primary-laws")
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    private val cache = HashMap<String, List<Article>>()
    private val installMutex = Mutex()

    private fun file(law: LawInfo) = File(dir, "${law.key}.txt")
    fun isDownloaded(law: LawInfo) = file(law).exists()
    fun downloadedCount() = LawCatalog.all.count { isDownloaded(it) } + primaryFiles().size
    private fun primaryFiles(): List<File> = primaryDir.listFiles()
        ?.filter { it.isFile && Regex("d\\d+\\.htm").matches(it.name) }
        .orEmpty()

    /**
     * The APK contains the official compressed dataset. Extract to a staging directory,
     * reject path traversal, and publish it only after the archive has been validated.
     */
    suspend fun installBundledPrimaryCorpus(): Int = installMutex.withLock {
        withContext(Dispatchers.IO) {
        val marker = File(primaryDir, ".installed")
        val expectedMd5 = appContext.assets.open("primary-laws.md5").bufferedReader().use { it.readText().trim() }
        if (!Regex("[a-fA-F0-9]{32}").matches(expectedMd5)) throw IOException("Некоректна контрольна сума офлайн-бази")
        val expectedCount = appContext.assets.open("primary-laws-count.txt").bufferedReader().use { it.readText().trim().toIntOrNull() }
            ?: throw IOException("Некоректна кількість документів у маніфесті")
        if (expectedCount < 3000) throw IOException("Маніфест містить підозріло малу кількість документів")
        if (marker.exists() && marker.readText().trim() == expectedMd5 && primaryFiles().size == expectedCount) {
            return@withContext primaryFiles().size
        }
        val staging = File(appContext.filesDir, "primary-laws-staging")
        staging.deleteRecursively()
        if (!staging.mkdirs()) throw IOException("Не вдалося створити каталог офлайн-бази")

        var count = 0
        try {
            appContext.assets.open("primary-laws.zip").use { asset ->
                ZipInputStream(asset.buffered()).use { zip ->
                    var entry = zip.nextEntry
                    val buffer = ByteArray(32 * 1024)
                    while (entry != null) {
                        val name = entry.name.replace('\\', '/')
                        if (!name.startsWith("/") && !name.split('/').any { it == ".." } &&
                            Regex("(?:^|/)d\\d+\\.htm").matches(name)) {
                            val target = File(staging, name.substringAfterLast('/'))
                            target.outputStream().buffered().use { output ->
                                while (true) {
                                    val read = zip.read(buffer)
                                    if (read <= 0) break
                                    output.write(buffer, 0, read)
                                }
                            }
                            if (target.length() > 0L) count++
                        }
                        zip.closeEntry()
                        entry = zip.nextEntry
                    }
                }
            }
            if (count != expectedCount) throw IOException("Архів неповний: очікувалося $expectedCount, знайдено $count первинних актів")
            File(staging, ".installed").writeText(expectedMd5)
            val backup = File(appContext.filesDir, "primary-laws-backup")
            backup.deleteRecursively()
            if (primaryDir.exists() && !primaryDir.renameTo(backup)) {
                throw IOException("Не вдалося безпечно замінити попередню офлайн-бібліотеку")
            }
            if (!staging.renameTo(primaryDir)) {
                if (backup.exists()) backup.renameTo(primaryDir)
                throw IOException("Не вдалося встановити офлайн-бібліотеку")
            }
            backup.deleteRecursively()
            count
        } catch (e: Exception) {
            staging.deleteRecursively()
            throw e
        }
        }
    }

    suspend fun download(law: LawInfo) = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(law.url + "/print").header("User-Agent", "Mozilla/5.0 (Android) UkraineLawAI").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Сайт відповів кодом ${response.code}")
            val html = response.body?.string() ?: throw IOException("Порожня відповідь")
            val text = Jsoup.parse(html).body().wholeText().replace(' ', ' ')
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

    private fun searchPrimaryCorpus(query: String, limit: Int, expectedLawTitles: List<String>): List<Hit> {
        val requestedArticle = LawSearch.requestedArticle(query)
        val keywords = LawSearch.keywords(query)
        if (requestedArticle == null && keywords.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, Hit>>()
        for (file in primaryFiles()) {
            try {
                val document = Jsoup.parse(file, "UTF-8")
                val rawText = document.body()?.wholeText()?.replace(' ', ' ')?.trim().orEmpty()
                if (rawText.length < 120) continue
                val split = LawSearch.splitArticles(rawText)
                val parts = if (split.any { it.number.isNotEmpty() }) split else listOf(Article("Текст", rawText))
                val title = document.title().ifBlank { document.selectFirst("h1")?.text().orEmpty() }
                    .ifBlank { file.nameWithoutExtension }
                val canonical = document.selectFirst("link[rel=canonical]")?.attr("href")
                    ?.takeIf { it.startsWith("https://zakon.rada.gov.ua/") }
                    ?: document.selectFirst("meta[property=og:url]")?.attr("content")
                        ?.takeIf { it.startsWith("https://zakon.rada.gov.ua/") }
                    ?: "https://data.rada.gov.ua/ogd/zak/perv/text/${file.name}"
                val law = LawInfo("primary_${file.nameWithoutExtension}", title, "", emptyList(), canonical)
                val titleKeywords = (keywords.filterNot { it in setOf("статт", "статя", "стать") } +
                    expectedLawTitles.flatMap { LawSearch.keywords(it) }).distinct()
                val titleMatchesQuery = titleKeywords.any { title.lowercase().contains(it) }
                for (article in parts) {
                    if (requestedArticle != null) {
                        if (article.number == requestedArticle && (titleMatchesQuery || titleKeywords.isEmpty())) {
                            scored += 1000 to Hit(law, article.number, article.body)
                        }
                    } else {
                        val score = LawSearch.score(article, keywords)
                        if (score > 0) scored += score to Hit(law, article.number, article.body)
                    }
                }
            } catch (_: Exception) {
                // A single malformed historical file must not break the entire legal search.
            }
        }
        return scored.sortedByDescending { it.first }.take(limit).map { it.second }
    }

    suspend fun search(query: String, limit: Int = 4): List<Hit> = withContext(Dispatchers.Default) {
        if (primaryFiles().isEmpty()) {
            try { installBundledPrimaryCorpus() } catch (_: Exception) { /* Keep curated offline search available. */ }
        }
        val q = query.lowercase() + " "
        val req = LawSearch.requestedArticle(q)
        val keywords = LawSearch.keywords(q)
        val relevantCatalog = LawCatalog.all.filter { law -> law.hints.any { q.contains(it) } }
        for (law in relevantCatalog) {
            if (!isDownloaded(law)) {
                try { download(law) } catch (_: Exception) { /* Offline fallback below explains missing sources. */ }
            }
        }
        val downloaded = LawCatalog.all.filter { isDownloaded(it) }
        val relevantDownloaded = downloaded.filter { law -> relevantCatalog.any { it.key == law.key } }
        fun run(laws: List<LawInfo>): List<Hit> {
            val scored = ArrayList<Pair<Int, Hit>>()
            for (law in laws) for (article in articles(law)) {
                if (article.number.isEmpty()) continue
                if (req != null) {
                    if (article.number == req) scored += 1000 to Hit(law, article.number, article.body)
                } else {
                    val score = LawSearch.score(article, keywords)
                    if (score > 0) scored += score to Hit(law, article.number, article.body)
                }
            }
            return scored.sortedByDescending { it.first }.take(limit).map { it.second }
        }

        val curatedHits = when {
            relevantCatalog.isNotEmpty() && relevantDownloaded.isEmpty() -> emptyList()
            relevantCatalog.isNotEmpty() -> run(relevantDownloaded)
            else -> run(downloaded)
        }
        val corpusHits = searchPrimaryCorpus(q, limit, relevantCatalog.map { it.title })
        (curatedHits + corpusHits).distinctBy { "${it.law.key}:${it.number}" }.take(limit)
    }
}
