package com.simon.harmonichackernews.network

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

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
        val profileLink = html.replace("class=\"hnuser\"", "href=\"user?id=reader\"")
        val domainPage = HackerNewsWebParser.parseStoryListPage(profileLink, commentsPage = false)
        assertEquals(page.storyHeaders, domainPage.storyHeaders)
        val olderPage = HackerNewsWebParser.parseStoryListPage(
            profileLink.replace("""<a href="item?id=42">3 comments</a>""", """<a class="hnpast" href="past">past</a>"""),
            commentsPage = false,
        )
        assertEquals(0, olderPage.storyHeaders.getValue(42).descendants)
        val missingAuthor = HackerNewsWebParser.parseStoryListPage(
            html.replace("class=\"hnuser\"", "href=\"item?id=123\""), commentsPage = false,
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

    @Test
    fun latestPageParsesFlatRepliesAndMoreLink() {
        val html = """
            <table class="itemlist">
            ${latestRow(11003, "JMiao", "2026-12-20T22:59:13", 9247, 8863, "Dropbox", "Thanks for sharing")}
            <tr class="spacer" style="height:15px"></tr>
            ${latestRow(10403, "danw", "2026-12-20T10:32:05", 8863, 8863, "Dropbox", "Looks wonderful &amp; fast")}
            <tr class="spacer" style="height:15px"></tr>
            <tr class="athing" id="99999"><td class="comhead"></td></tr>
            <tr class="morespace" style="height:10px"></tr>
            <tr><td class='title'><a href='latest?id=8863&amp;p=2' class='morelink' rel='next'>More</a></td></tr>
            </table>
        """.trimIndent()
        val page = HackerNewsWebParser.parseLatestCommentsPage(html, expectedStoryId = 8863)
        assertEquals(listOf(11003, 10403), page.replies.map { it.id })
        assertEquals(2, page.nextPage)
        val first = page.replies.first()
        assertEquals("JMiao", first.author)
        assertEquals(9247, first.parentId)
        assertEquals(8863, first.storyId)
        assertEquals("Dropbox", first.storyTitle)
        assertTrue(first.html.contains("Thanks for sharing"))
        assertTrue(first.createdAtEpochSeconds > 0)
        assertTrue(page.replies[1].html.contains("&amp; fast"))
    }

    @Test
    fun latestPageFallsBackToExpectedStoryAndStopsWithoutMoreLink() {
        val html = """
            <table class="itemlist">
            ${latestRow(1234, "reader", "2026-12-20T10:32:05", 0, 0, null, "No context links")}
            </table>
        """.trimIndent()
        val page = HackerNewsWebParser.parseLatestCommentsPage(html, expectedStoryId = 42)
        assertEquals(1234, page.replies.single().id)
        assertEquals(42, page.replies.single().storyId)
        assertEquals(0, page.replies.single().parentId)
        assertNull(page.nextPage)
        assertEquals(emptyList(), HackerNewsWebParser.parseLatestCommentsPage("<html></html>", 42).replies)
    }

    private fun latestRow(
        id: Int,
        author: String,
        timestamp: String,
        parentId: Int,
        storyId: Int,
        storyTitle: String?,
        text: String,
    ): String {
        val parent = if (parentId > 0) " | <a href=\"item?id=$parentId\">parent</a>" else ""
        val onStory = storyTitle?.let {
            "<span class=\"onstory\"> | on: <a href=\"item?id=$storyId\" title=\"$it\">$it</a></span>"
        }.orEmpty()
        return """
            <tr class="athing" id="$id"><td class="ind"></td><td class="default">
              <div><span class="comhead"><a href="user?id=$author">$author</a>
                <span class="age" title="$timestamp"><a href="item?id=$id">on that day</a></span>
                <span class="navs">$parent | <a href="item?id=$storyId#$id" rel="nofollow">context</a>$onStory</span>
              </span></div>
              <div class="comment"><div class="commtext c00">$text</div></div>
            </td></tr>
        """.trimIndent()
    }
}
