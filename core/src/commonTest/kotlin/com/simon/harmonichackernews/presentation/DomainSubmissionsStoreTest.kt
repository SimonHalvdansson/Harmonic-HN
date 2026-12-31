package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.HackerNewsUserItems
import com.simon.harmonichackernews.network.HackerNewsWebRepository
import com.simon.harmonichackernews.network.LatestCommentsPage
import com.simon.harmonichackernews.network.StoryListingHeader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DomainSubmissionsStoreTest {
    @Test
    fun domainSubmissionsUseTheStoryLinkDomain() {
        val story = Story().apply {
            id = 1
            isLink = true
            url = "https://www.example.com/posts/one"
        }
        assertEquals("example.com", DomainSubmissionsPolicy.domainFor(story))
        assertEquals(
            "https://news.ycombinator.com/from?site=example.com",
            DomainSubmissionsPolicy.pageUrl("example.com"),
        )
        assertNull(DomainSubmissionsPolicy.domainFor(story.apply { isLink = false }))
        assertNull(DomainSubmissionsPolicy.domainFor(story.apply { isLink = true; url = null }))
        assertEquals(
            "example.com",
            DomainSubmissionsPolicy.domainFor(
                story.apply { isLink = true; url = "HTTPS://WWW.Example.COM/x" },
            ),
        )
        assertNull(
            DomainSubmissionsPolicy.domainFor(
                story.apply { isLink = true; url = "https://news.ycombinator.com/item?id=1" },
            ),
        )
    }

    @Test
    fun domainMatchingIncludesSubdomainsButNotLookalikes() {
        assertTrue(DomainSubmissionsPolicy.matches("https://example.com/a", "example.com"))
        assertTrue(DomainSubmissionsPolicy.matches("https://blog.example.com/a", "example.com"))
        assertFalse(DomainSubmissionsPolicy.matches("https://notexample.com/a", "example.com"))
        assertFalse(DomainSubmissionsPolicy.matches("https://example.com.evil.test/a", "example.com"))
        assertFalse(DomainSubmissionsPolicy.matches(null, "example.com"))
    }

    @Test
    fun storeSkipsTheOpenedStoryAndUnrelatedLinksAcrossPages() = runTest {
        val firstUrl = DomainSubmissionsPolicy.pageUrl("example.com")
        val nextUrl = "https://news.ycombinator.com/from?site=example.com&next=4509000&n=30"
        val repository = FakeWebRepository(
            mapOf(
                firstUrl to page(
                    nextPageUrl = nextUrl,
                    rows = listOf(
                        Row(4500001, "The opened story", "https://example.com/opened"),
                        Row(4500002, "Same host", "https://example.com/other"),
                        Row(4500003, "Subdomain", "https://blog.example.com/post"),
                        Row(4500004, "Unrelated", "https://elsewhere.test/post"),
                    ),
                ),
                nextUrl to page(
                    rows = listOf(
                        Row(4500005, "Older submission", "https://www.example.com/older"),
                        Row(4500004, "Unrelated again", "https://elsewhere.test/post"),
                    ),
                ),
            ),
        )
        val store = DomainSubmissionsStore(backgroundScope, repository, excludedStoryId = 4500001)

        store.load("example.com")
        runCurrent()
        assertEquals(listOf(4500002, 4500003), store.state.value.stories.map(Story::id))
        assertTrue(store.state.value.canLoadMore)
        assertNull(store.state.value.failure)

        store.loadMore()
        runCurrent()
        assertEquals(listOf(4500002, 4500003, 4500005), store.state.value.stories.map(Story::id))
        assertFalse(store.state.value.canLoadMore)
    }

    @Test
    fun aPageWithOnlyFilteredRowsAdvancesInsteadOfShowingAnEmptyListing() = runTest {
        val firstUrl = DomainSubmissionsPolicy.pageUrl("example.com")
        val nextUrl = "https://news.ycombinator.com/from?site=example.com&next=4509000&n=30"
        val repository = FakeWebRepository(
            mapOf(
                firstUrl to page(
                    nextPageUrl = nextUrl,
                    rows = listOf(Row(4500001, "Unrelated", "https://elsewhere.test/post")),
                ),
                nextUrl to page(
                    rows = listOf(Row(4500002, "Same host", "https://example.com/other")),
                ),
            ),
        )
        val store = DomainSubmissionsStore(backgroundScope, repository)

        store.load("example.com")
        runCurrent()
        assertEquals(listOf(4500002), store.state.value.stories.map(Story::id))
        assertNull(store.state.value.failure)
    }

    @Test
    fun aFailedLoadMoreKeepsLoadedStoriesAndRetryResumesTheSamePage() = runTest {
        val firstUrl = DomainSubmissionsPolicy.pageUrl("example.com")
        val nextUrl = "https://news.ycombinator.com/from?site=example.com&next=4509000&n=30"
        var failuresLeft = 1
        val repository = object : FakeWebRepository(
            mapOf(
                firstUrl to page(
                    nextPageUrl = nextUrl,
                    rows = listOf(Row(4500001, "Same host", "https://example.com/first")),
                ),
                nextUrl to page(
                    rows = listOf(Row(4500002, "Older", "https://example.com/older")),
                ),
            ),
        ) {
            override suspend fun getStoryListPage(url: String, commentsPage: Boolean): HackerNewsListPage {
                if (url == nextUrl && failuresLeft-- > 0) throw IllegalStateException("offline")
                return super.getStoryListPage(url, commentsPage)
            }
        }
        val store = DomainSubmissionsStore(backgroundScope, repository)

        store.load("example.com")
        runCurrent()
        store.loadMore()
        runCurrent()
        assertEquals(listOf(4500001), store.state.value.stories.map(Story::id))
        assertEquals(StoryLoadFailure.GENERAL, store.state.value.failure)
        assertTrue(store.state.value.canLoadMore)

        store.retry()
        runCurrent()
        assertEquals(listOf(4500001, 4500002), store.state.value.stories.map(Story::id))
        assertNull(store.state.value.failure)
        assertFalse(store.state.value.loadingMore)
    }

    @Test
    fun storeReportsALoadFailure() = runTest {
        val repository = object : FakeWebRepository(emptyMap()) {
            override suspend fun getStoryListPage(url: String, commentsPage: Boolean): HackerNewsListPage =
                throw IllegalStateException("offline")
        }
        val store = DomainSubmissionsStore(backgroundScope, repository)

        store.load("example.com")
        runCurrent()
        assertEquals(StoryLoadFailure.GENERAL, store.state.value.failure)
        assertFalse(store.state.value.loading)
    }

    private data class Row(val id: Int, val title: String, val url: String)

    private fun page(nextPageUrl: String? = null, rows: List<Row>): HackerNewsListPage =
        HackerNewsListPage(
            itemIds = rows.map(Row::id),
            commentIds = emptyList(),
            nextPageUrl = nextPageUrl,
            storyHeaders = rows.associate { row ->
                row.id to StoryListingHeader(
                    title = row.title,
                    url = row.url,
                    author = "alice",
                    score = 10,
                    time = 1_700_000_000,
                    descendants = 4,
                )
            },
        )

    private open class FakeWebRepository(
        private val pages: Map<String, HackerNewsListPage>,
    ) : HackerNewsWebRepository {
        override suspend fun getStoryList(
            path: String,
            commentsPage: Boolean,
            day: String?,
        ): HackerNewsListPage = error("Unused")

        override suspend fun getStoryListPage(url: String, commentsPage: Boolean): HackerNewsListPage =
            pages[url] ?: HackerNewsListPage(emptyList(), emptyList(), null)

        override suspend fun getListDirectory(): List<Story> = error("Unused")
        override suspend fun getLatestComments(storyId: Int, page: Int): LatestCommentsPage = error("Unused")

        override suspend fun getUserItems(path: String, username: String): HackerNewsUserItems =
            error("Unused")
    }
}
