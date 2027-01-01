package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.DomainFilterRule
import com.simon.harmonichackernews.settings.TitleFilterMatchMode
import com.simon.harmonichackernews.settings.TitleFilterRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FilterRulePreviewTest {
    @Test
    fun illustrativeTitleExamplesUseTheSameModeAsActualStoryMatching() {
        val phrase = titleFilterPreviewExamples(TitleFilterRule("AI"))
        val contains = titleFilterPreviewExamples(TitleFilterRule("AI", TitleFilterMatchMode.CONTAINS_TEXT))
        assertEquals(phrase.map { it.text }, contains.map { it.text })
        assertEquals(listOf(true, false, false), phrase.map { it.hidden })
        assertEquals(listOf(true, true, false), titleFilterPreviewExamples(
            TitleFilterRule("AI", TitleFilterMatchMode.CONTAINS_TEXT),
        ).map { it.hidden })
    }

    @Test
    fun arbitraryTitleRulesHaveAnIllustrativeNonmatch() {
        for (text in listOf("A different", "a", "12345", "t", "C++", "研究", "café")) {
            for (mode in TitleFilterMatchMode.entries) {
                val examples = titleFilterPreviewExamples(TitleFilterRule(text, mode))
                assertTrue(examples.any { it.hidden }, "$text / $mode must have a matching example")
                assertTrue(examples.any { !it.hidden }, "$text / $mode must have a nonmatching example")
            }
        }
    }

    @Test
    fun illustrativeDomainsDemonstrateExactLabelBoundariesAndTheSubdomainSwitch() {
        assertEquals(listOf(true, true, false), domainFilterPreviewExamples(DomainFilterRule("example.com")).map { it.hidden })
        assertEquals(listOf(true, false, false), domainFilterPreviewExamples(
            DomainFilterRule("example.com", includeSubdomains = false),
        ).map { it.hidden })
    }

    @Test
    fun wwwAndIpv4HaveMeaningfulExceptions() {
        val samples = domainFilterPreviewExamples(DomainFilterRule("www.example.com"))
        assertEquals(listOf("www.example.com", "example.com", "news.www.example.com"), samples.map { it.text })
        assertEquals(listOf(true, false, true), samples.map { it.hidden })
        for (host in listOf("192.0.2.1", "192.0.2.2", "127.0.0.1")) {
            val rule = DomainFilterRule(host, false)
            val results = domainFilterPreviewExamples(rule)
            assertEquals(listOf(true, false), results.map { it.hidden })
            assertTrue(results.all { com.simon.harmonichackernews.settings.DomainFilterHostPolicy.isIpv4(it.text) })
        }
    }
}
