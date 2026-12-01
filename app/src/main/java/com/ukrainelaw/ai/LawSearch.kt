package com.ukrainelaw.ai

/** Pure search helpers (no Android dependencies) so they can be unit-tested. */
object LawSearch {
    private val articleSplit = Regex("(?=Стаття\\s+\\d+(?:-\\d+)?\\.\\s)", RegexOption.IGNORE_CASE)
    private val articleNumber = Regex("^Стаття\\s+(\\d+(?:-\\d+)?)\\.", RegexOption.IGNORE_CASE)
    private val requested = Regex("(?<![\\p{L}])(?:ст\\.?|стат(?:тя|тей|тю|ті|ья|ью))\\s*(\\d+(?:-\\d+)?)", RegexOption.IGNORE_CASE)
    private val wordPattern = Regex("[\\p{L}\\d]+")
    fun splitArticles(text: String): List<Article> = text.split(articleSplit).map { it.trim() }.filter { it.isNotEmpty() }
        .map { part -> Article(articleNumber.find(part)?.groupValues?.get(1) ?: "", part) }
    fun keywords(query: String): List<String> = wordPattern.findAll(query.lowercase()).map { it.value }
        .filter { it.length >= 4 || it in setOf("тцк", "пдр", "влк") }.map { it.take(5) }.distinct().toList()
    fun requestedArticle(query: String): String? = requested.find(query.lowercase())?.groupValues?.get(1)
    fun score(article: Article, keywords: List<String>): Int {
        if (keywords.isEmpty()) return 0
        val words = wordPattern.findAll(article.body.lowercase()).map { it.value }.toList()
        return keywords.count { keyword -> words.any { it.startsWith(keyword) } }
    }
}