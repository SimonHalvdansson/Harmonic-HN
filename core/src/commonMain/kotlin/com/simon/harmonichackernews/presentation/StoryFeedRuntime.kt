package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.StoryFeedResult

data class StoryFeedApplication(
    val applied: Boolean,
    val loadVisibleStories: Boolean,
    val loadedStories: List<Story> = emptyList(),
)

/**
 * Lifecycle-independent owner for applying feed pages to a story list.
 *
 * Network transport belongs to [StoryRequests], while this runtime owns placeholder creation,
 * structural list changes, scraped-page state and pagination visibility. A platform shell only
 * hydrates cached rows and starts the platform image/cache work for newly visible items.
 */
class StoryFeedRuntime(
    private val sessionState: StoriesSessionState,
    private val readStoryIds: () -> Set<Int>,
    private val hiddenStoryIds: () -> Set<Int>,
    private val hydrateCachedStory: (Story) -> Boolean,
    private val shouldHideHydratedStory: (Story) -> Boolean,
) {
    private var scrapedStoryType: StoryType = StoryType.UNKNOWN
    private var nextPageLoading = false

    fun applyInitial(
        store: StoryListStore,
        storyType: StoryType,
        result: StoryFeedResult,
        cachedStories: Map<Int, Story> = emptyMap(),
    ): StoryFeedApplication {
        return when (result) {
            is StoryFeedResult.ItemIds -> {
                val stories = reconciledPlaceholders(store.stories, result.ids, cachedStories = cachedStories)
                store.replace(stories)
                StoryFeedApplication(true, loadVisibleStories = true, stories)
            }

            is StoryFeedResult.Scraped -> {
                scrapedStoryType = storyType
                nextPageLoading = false
                sessionState.scrapedFrontpageNextPageUrl = result.page.nextPageUrl
                if (result.page.itemIds.isEmpty()) {
                    store.fail(StoryLoadFailure.GENERAL)
                    StoryFeedApplication(false, loadVisibleStories = false)
                } else {
                    val page = result.page
                    val current = store.stories.associateBy(Story::id)
                    val stories = reconciledPlaceholders(
                        existingStories = store.stories.filterNot { it.id in page.storyHeaders },
                        itemIds = page.itemIds,
                        commentIds = page.commentIds.toSet(),
                        cachedStories = cachedStories + page.hydrateHeaders(current),
                    )
                    page.applyCommentStories(stories)
                    store.replace(
                        stories,
                        canLoadMore = !result.page.nextPageUrl.isNullOrEmpty(),
                    )
                    StoryFeedApplication(true, loadVisibleStories = true, stories)
                }
            }

            is StoryFeedResult.LinkDirectory -> {
                if (result.stories.isEmpty()) {
                    store.fail(StoryLoadFailure.GENERAL)
                    StoryFeedApplication(false, loadVisibleStories = false)
                } else {
                    val stories = result.stories.distinctBy(Story::id)
                    store.replace(stories)
                    store.markLoadedThrough(store.stories.lastIndex)
                    StoryFeedApplication(true, loadVisibleStories = false, stories)
                }
            }
        }
    }

    fun beginNextScrapedPage(store: StoryListStore, storyType: StoryType): String? {
        val nextPageUrl = sessionState.scrapedFrontpageNextPageUrl
        if (nextPageLoading || storyType != scrapedStoryType || nextPageUrl.isNullOrEmpty()) {
            return null
        }
        nextPageLoading = true
        store.beginLoadMore()
        return nextPageUrl
    }

    fun restoreScrapedPagination(storyType: StoryType?) {
        nextPageLoading = false
        scrapedStoryType = storyType ?: StoryType.UNKNOWN
    }

    fun applyNextScrapedPage(
        store: StoryListStore,
        storyType: StoryType,
        page: HackerNewsListPage,
        cachedStories: Map<Int, Story> = emptyMap(),
    ): StoryFeedApplication {
        if (storyType != scrapedStoryType) return StoryFeedApplication(false, false)
        nextPageLoading = false
        sessionState.scrapedFrontpageNextPageUrl = page.nextPageUrl
        val newStories = StoryPlaceholderFactory.createNew(
            existingStories = store.stories,
            itemIds = page.itemIds.distinct(),
            commentIds = page.commentIds.toSet(),
            readIds = readStoryIds(),
            hiddenIds = hiddenStoryIds(),
            hydrateCachedStory = hydrateCachedStory,
            shouldHideHydratedStory = shouldHideHydratedStory,
            cachedStories = cachedStories + page.hydrateHeaders(emptyMap()),
        )
        page.applyCommentStories(newStories)
        store.mutateStories { addAll(newStories) }
        val canLoadMore = !page.nextPageUrl.isNullOrEmpty()
        store.setCanLoadMore(canLoadMore)
        store.finishLoadMore(canLoadMore)
        if (store.state.value.paginationEnabled && newStories.isNotEmpty()) {
            store.setVisibleStoryCount(
                (store.state.value.visibleStoryCount + newStories.size).coerceAtMost(
                    store.stories.size,
                ),
            )
        }
        return StoryFeedApplication(true, loadVisibleStories = true, newStories)
    }

    fun failNextScrapedPage(store: StoryListStore, storyType: StoryType): Boolean {
        if (storyType != scrapedStoryType) return false
        nextPageLoading = false
        store.finishLoadMore(canLoadMore = true)
        return true
    }

    private fun HackerNewsListPage.applyCommentStories(rows: List<Story>) {
        if (commentStories.isEmpty()) return
        for (row in rows) {
            val link = commentStories[row.id] ?: continue
            if (!row.isComment || row.rootStoryLoaded || (row.rootStoryId > 0 && row.rootStoryId != link.id)) continue
            // The list can display the title now. Opening the story still loads full metadata by ID.
            row.rootStoryId = link.id
            row.rootStoryTitle = link.title
        }
    }

    private fun HackerNewsListPage.hydrateHeaders(existing: Map<Int, Story>): Map<Int, Story> =
        storyHeaders.mapValues { (id, header) ->
            (existing[id] ?: Story().also { it.id = id }).also(header::applyTo)
        }

    fun resetScrapedPagination(store: StoryListStore, retainCursor: Boolean = false) {
        if (!retainCursor) {
            sessionState.scrapedFrontpageNextPageUrl = null
            scrapedStoryType = StoryType.UNKNOWN
        }
        nextPageLoading = false
        store.finishLoadMore(store.state.value.canLoadMore)
    }

    private fun reconciledPlaceholders(
        existingStories: List<Story>,
        itemIds: List<Int>,
        commentIds: Set<Int> = emptySet(),
        cachedStories: Map<Int, Story> = emptyMap(),
    ): MutableList<Story> = StoryPlaceholderFactory.reconcile(
        existingStories = existingStories,
        // The list uses the story ID as its row key. Keep the first occurrence in feed order.
        itemIds = itemIds.distinct(),
        commentIds = commentIds,
        readIds = readStoryIds(),
        hiddenIds = hiddenStoryIds(),
        hydrateCachedStory = hydrateCachedStory,
        shouldHideHydratedStory = shouldHideHydratedStory,
        cachedStories = cachedStories,
    )
}
