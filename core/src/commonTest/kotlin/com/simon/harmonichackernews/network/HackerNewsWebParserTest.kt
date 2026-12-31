package com.simon.harmonichackernews.network

import kotlin.test.Test
import kotlin.test.assertEquals

class HackerNewsWebParserTest {
    @Test
    fun commentStoryLinksRequireAFullTitleAndADifferentHnItemInTheSameHeader() {
        fun header(id: Int, link: String) = """
            <span class="comhead"><span class="age"><a href="item?id=$id">now</a></span>
              <span class="onstory">$link</span></span>
        """
        val html = header(1, """<a href="item?id=10" title="Full title">Full...</a>""") +
            header(2, """<a href="item?id=2" title="Self">Self</a>""") +
            header(3, """<a href="https://other.example/item?id=30" title="External">External</a>""") +
            header(4, """<a href="item?id=40">Truncated...</a>""") +
            header(5, """<a href="item?id=50" title=" ">Empty</a>""")
        val page = HackerNewsWebParser.parseStoryListPage(html, commentsPage = true)
        assertEquals(listOf(1, 2, 3, 4, 5), page.commentIds)
        assertEquals(mapOf(1 to CommentStoryLink(10, "Full title")), page.commentStories)
        val idsOnly = HackerNewsWebParser.parseStoryListPage(html, commentsPage = true, includeHeaders = false)
        assertEquals(page.itemIds, idsOnly.itemIds)
        assertEquals(emptyMap(), idsOnly.commentStories)
    }

    @Test
    fun headerUsesFirstMatchingScoreSpanAndRequiresAuthor() {
        val html = """
            <table>
            <tr class="athing" id="42"><td><span class="titleline">
              <a href="https://article.example/article">Article</a></span></td></tr>
            <tr><td class="subtext"><span class="subline">
              <b id="score_42">900 points</b><span id="SCORE_42">800 points</span>
              <span id="score_42">12 points</span><span id="score_42">100 points</span>
              by <a class="hnuser">reader</a>
              <span class="age" title="2026-11-01T08:00:00 1793516400"></span>
              <a href="item?id=42">3 comments</a></span></td></tr>
            </table>
        """.trimIndent()
        val page = HackerNewsWebParser.parseStoryListPage(html, commentsPage = false)
        assertEquals(12, page.storyHeaders.getValue(42).score)
        val missingAuthor = HackerNewsWebParser.parseStoryListPage(
            html.replace("class=\"hnuser\"", "href=\"user?id=reader\""), commentsPage = false,
        )
        assertEquals(listOf(42), missingAuthor.itemIds)
        assertEquals(emptyMap(), missingAuthor.storyHeaders)
    }

    @Test
    fun itemLinksRespectBaseUrlAndAcceptAlternativeQueryForms() {
        val links = """
            <span class="comhead"><span class="age">
              <a href="item?id=0012"></a>
              <a href="item?id=0"></a>
              <a href="item?id=2147483648"></a>
              <a href="item?tag=new&amp;id=13#comment"></a>
              <a href="item?id=%31%34"></a>
              <a href="https://news.ycombinator.com/item?id=15"></a>
              <a href="https://another.example/item?id=16"></a>
            </span></span>
        """.trimIndent()
        val expected = listOf(12, 13, 14, 15)
        val page = HackerNewsWebParser.parseStoryListPage(links, commentsPage = true)
        assertEquals(expected, page.itemIds)
        assertEquals(expected, page.commentIds)
        for (base in listOf("https://another.example/", "https://news.ycombinator.com/directory/")) {
            val differentBase = HackerNewsWebParser.parseStoryListPage(
                "<head><base href=\"$base\"></head><body>$links</body>", commentsPage = true,
            )
            assertEquals(listOf(15), differentBase.itemIds)
        }
    }
}
