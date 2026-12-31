package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.CommentStoryLink
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.StoryFeedResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class StoryFeedRuntimeTest {
    @Test
    fun pagedCommentLinksFillInTitlesWithoutReplacingLoadedStoryDetails() {
        val runtime = runtime(StoriesSessionState())
        val store = StoryListStore()
        val type = StoryType.HIGHLIGHTS
        val first = HackerNewsListPage(listOf(11), listOf(11), "next")
        runtime.applyInitial(store, type, StoryFeedResult.Scraped(first))
        runtime.beginNextScrapedPage(store, type)
        val next = HackerNewsListPage(
            listOf(12), listOf(12), null, commentStories = mapOf(12 to CommentStoryLink(4, "Root")),
        )
        runtime.applyNextScrapedPage(store, type, next)
        assertEquals(4, store.state.value.items.last().rootStoryId)
        assertEquals("Root", store.stories.last().rootStoryTitle)
        store.stories.last().updateRootStoryFrom(Story("Loaded", 4, true, false))
        runtime.applyInitial(store, type, StoryFeedResult.Scraped(next))
        assertEquals("Loaded", store.stories.single().rootStoryTitle)
    }

    @Test
    fun duplicateIdsProduceOneRowPerStoryInFirstSeenOrderAcrossRefreshes() {
        val runtime = runtime(StoriesSessionState())
        val store = StoryListStore()
        fun apply(vararg ids: Int) = runtime.applyInitial(
            store, StoryType.TOP_STORIES, StoryFeedResult.ItemIds(ids.toList()),
        )

        val initial = apply(101, 102, 101)
        assertEquals(listOf(101, 102), store.state.value.items.map { it.id })
        assertEquals(listOf(101, 102), initial.loadedStories.map(Story::id))
        val retained = store.stories.first()

        val refreshed = apply(103, 103, 101, 102, 101)
        assertEquals(listOf(103, 101, 102), store.state.value.items.map { it.id })
        assertEquals(listOf(103, 101, 102), refreshed.loadedStories.map(Story::id))
        assertSame(retained, store.stories[1])
    }

    @Test
    fun directoryKeepsOnlyTheFirstRowWithEachKey() {
        val first = Story("First", -1, true, false)
        val second = Story("Second", -2, true, false)
        val store = StoryListStore()
        val result = runtime(StoriesSessionState()).applyInitial(
            store, StoryType.TOP_STORIES,
            StoryFeedResult.LinkDirectory(listOf(first, second, Story("Duplicate", -1, true, false))),
        )

        assertEquals(listOf(first, second), store.stories)
        assertEquals(listOf(first, second), result.loadedStories)
        assertSame(first, store.stories.first())
    }

    @Test
    fun rejectedFeedKeepsCachedLabelUntilAFeedIsApplied() {
        val store = StoryListStore()
        val runtime = runtime(StoriesSessionState())
        store.replace(listOf(Story("Cached", 1, true, false)), showingCached = true)
        store.beginLoad(refreshing = true)
        val failed = runtime.applyInitial(
            store, StoryType.TOP_STORIES, StoryFeedResult.LinkDirectory(emptyList()),
        )
        assertFalse(failed.applied)
        assertTrue(store.state.value.showingCached)
        assertEquals(listOf(1), store.stories.map(Story::id))

        val loaded = runtime.applyInitial(
            store, StoryType.TOP_STORIES, StoryFeedResult.ItemIds(listOf(2, 3)),
        )
        assertTrue(loaded.applied)
        assertFalse(store.state.value.showingCached)
        assertEquals(listOf(2, 3), store.stories.map(Story::id))
    }

    @Test
    fun backgroundPreparedRowsRespectCurrentHistoryFilteringAndRetainLiveRows() {
        val cached = Story("Cached", 1, true, false)
        val hidden = Story("Hidden", 2, true, false)
        val live = Story("Live", 3, true, false)
        val runtime = StoryFeedRuntime(
            StoriesSessionState(),
            readStoryIds = { setOf(1) },
            hiddenStoryIds = { emptySet() },
            hydrateCachedStory = { error("Prepared rows must not read storage during application") },
            shouldHideHydratedStory = { it.id == 2 },
        )
        val store = StoryListStore()
        store.replace(listOf(live))
        runtime.applyInitial(
            store, StoryType.TOP_STORIES, StoryFeedResult.ItemIds(listOf(1, 2, 3)),
            mapOf(1 to cached, 2 to hidden, 3 to Story("Stale", 3, true, false)),
        )
        assertEquals(listOf(1, 3), store.stories.map(Story::id))
        assertTrue(store.stories[0].isRead)
        assertSame(live, store.stories[1])
    }

    @Test
    fun refreshReordersFeedWithoutDiscardingLoadedStoryObjects() {
        val runtime = runtime(StoriesSessionState())
        val store = StoryListStore()
        val retained = Story("Loaded details", 2, true, false)
        store.replace(listOf(Story("Old", 1, true, false), retained))

        val application = runtime.applyInitial(
            store,
            StoryType.TOP_STORIES,
            StoryFeedResult.ItemIds(listOf(3, 2, 4)),
        )

        assertTrue(application.applied)
        assertEquals(listOf(3, 2, 4), store.stories.map(Story::id))
        assertSame(retained, store.stories[1])
        assertEquals("Loaded details", store.stories[1].title)
        assertTrue(store.stories[1].loaded)
    }

    @Test
    fun appliesAndExtendsScrapedFeedWithoutDuplicatingIds() {
        val session = StoriesSessionState()
        val runtime = runtime(session)
        val store = StoryListStore()
        store.setPaginationEnabled(true)

        val initial = runtime.applyInitial(
            store,
            StoryType.BEST_STORIES,
            StoryFeedResult.Scraped(
                HackerNewsListPage(
                    itemIds = listOf(1, 2, 1),
                    commentIds = listOf(2),
                    nextPageUrl = "page-2",
                ),
            ),
        )

        assertTrue(initial.applied)
        assertEquals(listOf(1, 2), store.stories.map(Story::id))
        assertTrue(store.stories[1].isComment)
        assertEquals("page-2", runtime.beginNextScrapedPage(store, StoryType.BEST_STORIES))

        val next = runtime.applyNextScrapedPage(
            store,
            StoryType.BEST_STORIES,
            HackerNewsListPage(
                itemIds = listOf(2, 3, 3),
                commentIds = emptyList(),
                nextPageUrl = null,
            ),
        )

        assertTrue(next.applied)
        assertEquals(listOf(3), next.loadedStories.map(Story::id))
        assertEquals(listOf(1, 2, 3), store.stories.map(Story::id))
        assertFalse(store.state.value.canLoadMore)
        assertEquals(null, session.scrapedFrontpageNextPageUrl)
    }

    private fun runtime(session: StoriesSessionState) = StoryFeedRuntime(
        sessionState = session,
        readStoryIds = { emptySet() },
        hiddenStoryIds = { emptySet() },
        hydrateCachedStory = { false },
        shouldHideHydratedStory = { false },
    )
}
