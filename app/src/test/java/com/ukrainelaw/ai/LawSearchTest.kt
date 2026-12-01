package com.ukrainelaw.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LawSearchTest {
    @Test fun splitsArticlesAndReadsNumbers() {
        val text = "Преамбула Стаття 1. Перша. Стаття 2-1. Друга."
        val numbers = LawSearch.splitArticles(text).map { it.number }
        assertEquals(listOf("", "1", "2-1"), numbers)
    }
    @Test fun articleMatchingIsCaseInsensitive() {
        assertEquals("55", LawSearch.requestedArticle("Що каже СТ. 55 Конституції"))
        assertEquals("124", LawSearch.requestedArticle("СТАТТЯ 124"))
        assertNull(LawSearch.requestedArticle("підстави звільнення"))
    }
    @Test fun keywordsAreStemmed() { assertTrue("звіль" in LawSearch.keywords("Звільнення працівника")) }
    @Test fun scoresByWholeWordPrefixMatches() {
        val a = Article("1", "Стаття 1. Звільнення працівника за власним бажанням")
        assertEquals(2, LawSearch.score(a, listOf("звіль", "праці")))
    }
    @Test fun doesNotMatchKeywordInsideUnrelatedWord() {
        val a = Article("1", "Стаття 1. Підзаконний акт України")
        assertEquals(0, LawSearch.score(a, listOf("закон")))
    }
    @Test fun shortLegalAbbreviationsAreSearchable() {
        assertTrue("тцк" in LawSearch.keywords("Повноваження ТЦК на дорозі"))
        assertTrue("пдр" in LawSearch.keywords("Порушення ПДР"))
    }
    @Test fun emptyKeywordsDoNotMatchEverything() {
        val a = Article("1", "Стаття 1. Будь-який текст")
        assertEquals(0, LawSearch.score(a, emptyList()))
    }
}