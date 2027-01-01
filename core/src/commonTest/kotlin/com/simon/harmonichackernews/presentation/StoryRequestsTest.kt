package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.settings.ScrollPastAction
import com.simon.harmonichackernews.settings.StoryReadBehavior
import com.simon.harmonichackernews.settings.OpenPostAction
import com.simon.harmonichackernews.data.ReadSource
import com.simon.harmonichackernews.StorySearchSource
import com.simon.harmonichackernews.cache.StoryCacheRequest
import com.simon.harmonichackernews.network.AlgoliaSearchPage
import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.SavedItemSnapshot
import com.simon.harmonichackernews.data.SavedItemsRepository
import com.simon.harmonichackernews.data.SavedItemSource
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.History
import com.simon.harmonichackernews.data.InMemoryStoryCacheFileStore
import com.simon.harmonichackernews.data.SavedStorySearchCache
import com.simon.harmonichackernews.data.SavedStorySearchMetadata
import com.simon.harmonichackernews.data.TimestampedItem
import com.simon.harmonichackernews.network.HackerNewsWebParser
import com.simon.harmonichackernews.platform.HistoryStoreSnapshot
import com.simon.harmonichackernews.platform.HackerNewsAccount
import com.simon.harmonichackernews.platform.HackerNewsAccountState
import com.simon.harmonichackernews.platform.ConnectivityService
import com.simon.harmonichackernews.platform.ObservableHistoryStore
import com.simon.harmonichackernews.platform.ObservableHackerNewsAccountRepository
import com.simon.harmonichackernews.network.CachedStoryHeader
import com.simon.harmonichackernews.network.JSONParser
import com.simon.harmonichackernews.network.AlgoliaRepository
import com.simon.harmonichackernews.network.AlgoliaSubmissionType
import com.simon.harmonichackernews.network.AlgoliaSubmissionsCursor
import com.simon.harmonichackernews.network.AlgoliaSubmissionsPage
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.HackerNewsApi
import com.simon.harmonichackernews.network.HackerNewsActionFailureReason
import com.simon.harmonichackernews.network.HackerNewsActionResult
import com.simon.harmonichackernews.network.HackerNewsCaptchaChallenge
import com.simon.harmonichackernews.network.HackerNewsRepository
import com.simon.harmonichackernews.network.HackerNewsUserItemsLoader
import com.simon.harmonichackernews.network.HackerNewsUserItemsResult
import com.simon.harmonichackernews.network.HackerNewsUserItems
import com.simon.harmonichackernews.network.StoryFeedLoader
import com.simon.harmonichackernews.network.StoryFeedResult
import com.simon.harmonichackernews.network.dto.HackerNewsItemDto
import com.simon.harmonichackernews.network.dto.HackerNewsUserDto
import com.simon.harmonichackernews.settings.ContentFilters
import com.simon.harmonichackernews.settings.KeyValueStore
import com.simon.harmonichackernews.settings.StoredUserSettings
import com.simon.harmonichackernews.settings.StoryPreferences
import com.simon.harmonichackernews.settings.UserSettings
import com.simon.harmonichackernews.settings.UserPreferenceKeys
import kotlinx.io.IOException
import com.simon.harmonichackernews.network.HttpStatusException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StoryRequestsTest {
    @Test
    fun savedListsShowPersistedTitlesOfflineAndRefreshThemOnline() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        saved.saveItems(SavedItemSource.BOOKMARKS, listOf(TimestampedItem(7, 1_000L)))
        val history = MemoryHistoryStore().apply { record(7, 8_000L) }
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = SavedStorySearchCache(InMemoryStoryCacheFileStore(), dispatcher)
        val original = Story("Saved title", 7, true, true).apply { createdAtEpochSeconds = 5 }
        cache.store(listOf(SavedStorySearchMetadata.from(original)))
        val requests = mutableListOf<Int>()
        val response = CompletableDeferred<HackerNewsItemDto>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                requests += id
                return response.await()
            }
        }
        var connected = false
        val connection = object : ConnectivityService {
            override fun isOnline() = connected
            override fun isUnmetered() = connected
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, api = api, savedSearchCache = cache),
            dispatcher, history = history, connectivity = connection)
        for (type in listOf(StoryType.BOOKMARKS, StoryType.HISTORY)) {
            runtime.selectType(StoryListTarget.MAIN, type)
            runtime.refresh(false)
            runCurrent()
            val row = runtime.mainStories.single()
            assertEquals("Saved title", row.title)
            assertTrue(row.isRead)
            assertEquals(if (type.isHistory) 8 else 5, row.createdAtEpochSeconds)
        }
        assertTrue(requests.isEmpty())
        connected = true
        runtime.selectType(StoryListTarget.MAIN, StoryType.BOOKMARKS)
        runtime.refresh(false)
        runCurrent()
        assertEquals("Saved title", runtime.mainStories.single().title)
        assertEquals(listOf(7), requests)
        response.complete(HackerNewsItemDto(id = 7, by = "author", title = "Updated title", time = 3))
        runCurrent()
        assertEquals("Updated title", runtime.mainStories.single().title)
        runtime.selectType(StoryListTarget.MAIN, StoryType.HISTORY)
        runtime.refresh(false)
        runCurrent()
        assertEquals(8, runtime.mainStories.single().createdAtEpochSeconds)
        connected = false
        runtime.selectType(StoryListTarget.MAIN, StoryType.BOOKMARKS)
        runtime.refresh(false)
        runCurrent()
        assertEquals(3, runtime.mainStories.single().createdAtEpochSeconds)
    }

    @Test
    fun commentListingSkipsParentWalkUntilOpeningTheStoryAndFallsBackForMissingLinks() = runTest {
        val page = HackerNewsWebParser.parseStoryListPage(
            """<span class="comhead"><span class="age"><a href="item?id=42">now</a></span>
                <a href="item?id=30">parent</a>
                <span class="onstory"><a href="item?id=10" title="Full &amp; uncut">Full...</a></span></span>
                <span class="comhead"><span class="age"><a href="item?id=43">now</a></span></span>""",
            commentsPage = true,
        )
        val parents = mutableListOf<Int>()
        val repository = object : HackerNewsRepository by UnusedHackerNewsRepository {
            override suspend fun getStory(id: Int): Story {
                parents += id
                return Story("Story $id", id, true, false).apply { by = "author" }
            }
        }
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int) = HackerNewsItemDto(
                id = id, type = "comment", by = "reader", text = "Reply", parent = if (id == 42) 30 else 20,
            )
        }
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(
            backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, RecordingFeedLoader(StoryFeedResult.Scraped(page)), api),
            StandardTestDispatcher(testScheduler), rootRepository = repository,
        )
        runtime.selectType(StoryListTarget.MAIN, StoryType.BEST_COMMENTS)
        runtime.refresh(false)
        runCurrent()

        val comment = runtime.mainStories.first()
        assertEquals(30, comment.parentId)
        assertEquals(10, comment.rootStoryId)
        assertEquals("Full & uncut", comment.rootStoryTitle)
        assertFalse(comment.rootStoryLoaded)
        assertEquals("Story 20", runtime.mainStories.last().rootStoryTitle)
        assertEquals(listOf(20), parents)
        runtime.selectCommentStory(comment)
        runCurrent()
        assertEquals(listOf(20, 10), parents)
        assertTrue(comment.rootStoryLoaded)
    }

    @Test
    fun scrapedListingHydratesArticleRowsAndFetchesOnlyMissingDetails() = runTest {
        val html = """<table><tr class="athing" id="42"><td><span class="titleline">
            <a href="https://example.org/file.pdf">Paper &amp; notes [pdf]</a></span></td></tr>
            <tr><td class="subtext"><span class="score" id="score_42">12 points</span>
            by <a class="hnuser">hnreader</a> <span class="age" title="2026-11-01T08:00:00 1793516400"></span>
            <a href="item?id=42">3&nbsp;comments</a></td></tr>
            <tr class="athing" id="43"><td><span class="titleline"><a href="item?id=43">Ask HN</a></span></td></tr>
            </table>"""
        val page = HackerNewsWebParser.parseStoryListPage(html, false)
        assertEquals(setOf(42), page.storyHeaders.keys)
        assertEquals(0, HackerNewsWebParser.parseStoryListPage(html.replace("3&nbsp;comments", "discuss"), false)
            .storyHeaders.getValue(42).descendants)
        val requested = mutableListOf<Int>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                requested += id
                return HackerNewsItemDto(id = id, by = "author", title = "Ask HN", text = "Full body")
            }
        }
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, RecordingFeedLoader(StoryFeedResult.Scraped(page)), api),
            StandardTestDispatcher(testScheduler))
        runtime.selectType(StoryListTarget.MAIN, StoryType.CLASSIC)
        runtime.refresh(false)
        runCurrent()
        val first = runtime.mainStories.first()
        assertEquals("Paper & notes [pdf]", first.title)
        assertEquals("Paper & notes", first.pdfTitle)
        assertEquals("hnreader", first.by)
        assertEquals(12, first.score)
        assertEquals(3, first.descendants)
        assertEquals(1793516400, first.createdAtEpochSeconds)
        assertEquals("Full body", runtime.mainStories.last().text)
        assertEquals(listOf(43), requested)
    }

    @Test
    fun removingTheLastBookmarkUpdatesAnActiveSearchFromTopStories() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val dispatcher = StandardTestDispatcher(testScheduler)
        val cache = SavedStorySearchCache(InMemoryStoryCacheFileStore(), dispatcher)
        cache.store(listOf(SavedStorySearchMetadata.from(Story("Kotlin", 7, true, false))))
        saved.saveItems(SavedItemSource.BOOKMARKS, listOf(TimestampedItem(7, 1_000L)))
        val runtime = cacheRuntime(
            backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, savedSearchCache = cache), dispatcher,
        )
        backgroundScope.launch { saved.changes.collect { runtime.notifySavedItemsChanged(it.source) } }
        runtime.mainStore.replace(listOf(Story("Retained", 42, true, false)))
        runtime.openSearch()
        runtime.selectSearchOption(StorySearchOption.SOURCE, StorySearchSource.BOOKMARKS.ordinal)
        runtime.submitSearch("")
        runCurrent()
        assertEquals(7, runtime.searchStories.single().id)
        runtime.handlePreviewAction(runtime.searchStories.single(), StoryPreviewActionKind.Bookmark)
        runCurrent()
        assertTrue(runtime.searchStories.isEmpty())
        assertEquals(StorySearchMode.QUERY, runtime.searchOptions.state.value.mode)
        assertEquals(42, runtime.mainStories.single().id)
    }

    @Test
    fun openingSearchDefaultsToTheCurrentTabAndResetsPreviousSource() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(),
        )
        runtime.mainStore.replace(listOf(Story("Retained", 42, true, false)))
        for ((tab, source) in listOf(
            StoryType.HISTORY to StorySearchSource.HISTORY,
            StoryType.BOOKMARKS to StorySearchSource.BOOKMARKS,
            StoryType.TOP_STORIES to StorySearchSource.ALL,
        )) {
            runtime.selectType(StoryListTarget.MAIN, tab)
            runtime.openSearch()
            assertEquals(source, session.searchOptions.source)
            assertEquals(source, runtime.searchOptions.state.value.options.source)
            runtime.selectSearchOption(StorySearchOption.SOURCE, StorySearchSource.ALL.ordinal)
            runtime.closeSearch()
            runtime.openSearch()
            assertEquals(source, runtime.searchOptions.state.value.options.source)
            runtime.closeSearch()
        }
    }

    @Test
    fun previewActionsPreserveOutcomeMessagesAndClearLoading() = runTest {
        val rejected = HackerNewsActionResult.Failure("Rejected")
        val captcha = HackerNewsActionResult.Captcha(HackerNewsCaptchaChallenge(
            actionUrl = "https://news.ycombinator.com/favorite",
            siteKey = "test", formFields = emptyList(), useCookies = false,
        ))
        val indeterminate = HackerNewsActionResult.Failure(
            "Unknown", reason = HackerNewsActionFailureReason.INDETERMINATE,
        )
        val results = listOf(
            HackerNewsActionResult.Success() to null,
            rejected to "Action unsuccessful, see dialog for response",
            captcha to "Action unsuccessful, see dialog for response",
            indeterminate to "Action sent, but HN confirmation was interrupted",
        )
        for (action in listOf(StoryPreviewActionKind.Vote, StoryPreviewActionKind.Favorite)) {
            for ((result, message) in results) {
                val session = StoriesSessionState()
                val saved = SavedItemsRepository(MemoryKeyValueStore())
                val response = CompletableDeferred<HackerNewsActionResult>()
                val actions = SavedItemActionUseCase(saved, { 0L },
                    voteRequest = { _, _ -> response.await() },
                    favoriteRequest = { _, _ -> response.await() })
                val runtime = cacheRuntime(backgroundScope, session, saved,
                    storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(),
                    actions = actions)
                val story = Story("Story", 42, true, false)
                runtime.mainStore.replace(listOf(story))
                val failures = mutableListOf<StoriesFeatureEffect.SavedActionFailed>()
                backgroundScope.launch {
                    runtime.effects.collect { if (it is StoriesFeatureEffect.SavedActionFailed) failures += it }
                }
                runCurrent()

                runtime.handlePreviewAction(story, action)
                runCurrent()
                val loading = runtime.previewActionState.value
                assertEquals(setOf(42), if (action == StoryPreviewActionKind.Vote) {
                    loading.voteLoadingIds
                } else loading.favoriteLoadingIds)
                assertTrue(failures.isEmpty())

                response.complete(result)
                runCurrent()
                assertEquals(StoriesPreviewActionState(), runtime.previewActionState.value)
                assertEquals(
                    if (message == null) emptyList() else listOf(ActionFailurePresentation(result, message, true)),
                    failures.map { it.presentation },
                )
                assertEquals(0, saved.pendingMutationCount)
            }
        }
    }

    @Test
    fun failedFavoriteRemovalRestoresItsPositionBeforePresentingTheFailure() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        saved.setMembership(SavedItemSource.FAVORITES, 42, true, 0L)
        val response = CompletableDeferred<HackerNewsActionResult>()
        val actions = SavedItemActionUseCase(saved, { 0L },
            voteRequest = { _, _ -> error("Not used") },
            favoriteRequest = { _, _ -> response.await() })
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), actions = actions)
        runtime.selectType(StoryListTarget.MAIN, StoryType.FAVORITES)
        val stories = listOf(1, 42, 3).map { Story("Story $it", it, true, false) }
        runtime.mainStore.replace(stories)
        val rowsAtFailure = mutableListOf<List<Int>>()
        backgroundScope.launch {
            runtime.effects.collect {
                if (it is StoriesFeatureEffect.SavedActionFailed) rowsAtFailure += runtime.mainStories.map(Story::id)
            }
        }
        runCurrent()

        runtime.handlePreviewAction(stories[1], StoryPreviewActionKind.Favorite)
        runCurrent()
        assertEquals(listOf(1, 3), runtime.mainStories.map(Story::id))
        assertFalse(actions.isFavorited(42))

        response.complete(HackerNewsActionResult.Failure("Rejected"))
        runCurrent()
        assertEquals(listOf(1, 42, 3), runtime.mainStories.map(Story::id))
        assertEquals(listOf(listOf(1, 42, 3)), rowsAtFailure)
        assertTrue(actions.isFavorited(42))
        assertEquals(StoriesPreviewActionState(), runtime.previewActionState.value)
    }

    @Test
    fun openingUnreadStoryPublishesEachListOnceAndPreservesNavigationAndHistory() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), history = history)
        val story = Story("Main", 42, true, false)
        val searchStory = Story("Search", 42, true, false)
        runtime.mainStore.replace(listOf(story))
        runtime.searchStore.replace(listOf(searchStory))
        val mainRevision = runtime.mainStore.state.value.revision
        val searchRevision = runtime.searchStore.state.value.revision
        val effects = mutableListOf<StoriesFeatureEffect>()
        backgroundScope.launch { runtime.effects.collect { effects += it } }
        runCurrent()
        effects.clear()

        runtime.selectStoryComments(story)
        runCurrent()

        assertEquals(mainRevision + 1, runtime.mainStore.state.value.revision)
        assertEquals(searchRevision + 1, runtime.searchStore.state.value.revision)
        assertTrue(runtime.mainStore.state.value.items.single().presentation.isRead)
        assertTrue(runtime.searchStore.state.value.items.single().presentation.isRead)
        assertTrue(story.isRead && searchStory.isRead)
        assertTrue(history.contains(42))
        assertEquals(2, effects.size)
        assertEquals(StoriesFeatureEffect.StoryChanged(42), effects.first())
        val destination = assertIs<StoriesFeatureEffect.OpenStory>(effects.last()).destination
        assertEquals(42, destination.storyId)
        assertFalse(destination.showWebsite)
    }

    @Test
    fun openingOnlyReadSearchPreservesStylingAndDoesNotRepublishUnchangedRows() = runTest {
        val session = StoriesSessionState().apply { searching = true }
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val history = MemoryHistoryStore()
        val requests = storyRequests(session, saved, backgroundScope)
        requests.searchStore.restoreOptions(StorySearchOptions(source = StorySearchSource.HISTORY))
        val runtime = cacheRuntime(backgroundScope, session, saved, requests,
            QueuedCacheDispatcher(), history = history)
        val story = Story("Search", 42, true, false)
        runtime.searchStore.replace(listOf(story))
        val before = runtime.searchStore.state.value
        val effect = backgroundScope.async { runtime.effects.first { it is StoriesFeatureEffect.OpenStory } }
        runCurrent()

        runtime.selectStoryComments(story)
        runCurrent()

        assertEquals(before, runtime.searchStore.state.value)
        assertFalse(story.isRead)
        assertTrue(history.contains(42))
        assertEquals(42, assertIs<StoriesFeatureEffect.OpenStory>(effect.await()).destination.storyId)
    }

    @Test
    fun openingExternalFrontpagePublishesReadStateOnceWithoutRecordingHistory() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), history = history)
        val story = Story("Frontpage", 42, true, false).apply {
            isFrontpageLink = true
            url = "https://example.com/frontpage"
        }
        runtime.mainStore.replace(listOf(story))
        val before = runtime.mainStore.state.value.revision
        val effect = backgroundScope.async { runtime.effects.first { it is StoriesFeatureEffect.OpenExternalLink } }
        runCurrent()

        runtime.selectStoryLink(story)
        runCurrent()

        assertEquals(before + 1, runtime.mainStore.state.value.revision)
        assertTrue(runtime.mainStore.state.value.items.single().presentation.isRead)
        assertFalse(history.contains(42))
        assertEquals(story.url, assertIs<StoriesFeatureEffect.OpenExternalLink>(effect.await()).url)
    }

    @Test
    fun historySelectionAndRefreshShowLatestVisitsFirstWithoutRestarting() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), history = history)
        runtime.initialize(restoring = false)
        runtime.initializeHistory()
        history.recordHistory(1, 100L)
        history.recordHistory(2, 300L)
        history.recordHistory(3, 200L)

        runtime.selectTypeAndRefresh(StoryType.HISTORY)
        assertEquals(listOf(2, 3, 1), runtime.mainStories.map(Story::id))

        history.recordHistory(4, 400L)
        assertEquals(StoryHistorySyncResult.REFRESH_REQUIRED, runtime.syncHistoryIfChanged())
        assertEquals(listOf(4, 2, 3, 1), runtime.mainStories.map(Story::id))

        history.recordHistory(5, 500L)
        runtime.refresh(showSwipeRefreshIndicator = true)
        assertEquals(listOf(5, 4, 2, 3, 1), runtime.mainStories.map(Story::id))

        runtime.selectType(StoryListTarget.MAIN, StoryType.TOP_STORIES)
        history.recordHistory(6, 600L)
        runtime.syncHistoryIfChanged()
        runtime.selectTypeAndRefresh(StoryType.HISTORY)
        assertEquals(listOf(6, 5, 4, 2, 3, 1), runtime.mainStories.map(Story::id))
    }

    @Test
    fun historyReconciliationUsesPublishedMembershipAndSkipsAnUnchangedVersion() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), history = history)
        runtime.mainStore.replace(listOf(Story("Read", 42, true, false), Story("Unread", 43, true, false)))
        runtime.initializeHistory()
        history.recordHistory(42, 1_000L)
        val loads = history.loadCalls

        assertEquals(StoryHistorySyncResult.CONTENT_CHANGED, runtime.syncHistoryIfChanged())
        assertTrue(runtime.mainStore.state.value.items[0].presentation.isRead)
        assertFalse(runtime.mainStore.state.value.items[1].presentation.isRead)
        val reconciled = runtime.mainStore.state.value
        assertEquals(StoryHistorySyncResult.UNCHANGED, runtime.syncHistoryIfChanged())
        assertEquals(reconciled, runtime.mainStore.state.value)
        assertEquals(loads, history.loadCalls, "Membership is already in the published history snapshot")
    }

    @Test
    fun foregroundRecoveryPreservesRowsAndPaginationAndDoesNotDuplicateActiveLoads() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val feed = RecoveringFeedLoader()
        val preferences = MemoryKeyValueStore().apply {
            putBoolean(UserPreferenceKeys.PAGINATION_MODE, true)
        }
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed), worker,
            settings = StoredUserSettings(preferences, emptyFlow()),
        )
        val stories = (1..90).map { Story("Existing $it", it, true, false) }
        runtime.mainStore.replace(stories)
        runtime.mainStore.setVisibleStoryCount(60)
        runtime.refresh(false)
        runCurrent()
        assertEquals(StoryLoadFailure.GENERAL, runtime.failure)
        feed.error = null
        feed.result = StoryFeedResult.ItemIds((1..90).toList())
        feed.gate = CompletableDeferred()
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
        assertEquals(stories, runtime.mainStories)
        assertEquals(60, runtime.mainStore.state.value.visibleStoryCount)
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
        feed.gate!!.complete(Unit)
        runCurrent()
        worker.runAll()
        runCurrent()
        assertEquals(null, runtime.failure)
        assertEquals(60, runtime.mainStore.state.value.visibleStoryCount)
        assertEquals(stories, runtime.mainStories)
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
    }

    @Test
    fun failedForegroundRecoveryHasRetainedCooldownAndManualRetryStillWorks() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val feed = RecoveringFeedLoader()
        var now = 1_000L
        fun createRuntime() = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
            QueuedCacheDispatcher(), nowMillis = { now },
        )
        var runtime = createRuntime()
        runtime.refresh(false)
        runCurrent()
        // A retained failure also recovers after the platform recreates the runtime.
        runtime.dispose()
        runtime = createRuntime()
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
        runtime.dispose()
        runtime = createRuntime()
        now += 29_999L
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
        now++
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(3, feed.attempts)
        runtime.refresh(true)
        runCurrent()
        assertEquals(4, feed.attempts)
    }

    @Test
    fun foregroundRecoveryWaitsForOnlineActiveFeedAndLeavesCachedContentAlone() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val feed = RecoveringFeedLoader()
        var online = false
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
            QueuedCacheDispatcher(), connectivity = object : ConnectivityService {
                override fun isOnline() = online
                override fun isUnmetered() = online
            },
        )
        runtime.refresh(false)
        runCurrent()
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(1, feed.attempts)
        online = true
        runtime.resume(hostStarted = false)
        runCurrent()
        assertEquals(1, feed.attempts)
        runtime.openSearch()
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(1, feed.attempts)
        runtime.closeSearch()
        runtime.mainStore.setShowingCached(true)
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(1, feed.attempts)
        runtime.mainStore.setShowingCached(false)
        runtime.resume(hostStarted = true)
        runCurrent()
        assertEquals(2, feed.attempts)
    }

    @Test
    fun foregroundRecoveryOnlyRetriesTransientFeedFailures() = runTest {
        for (error in listOf(
            HttpStatusException(503, "Unavailable", "feed"),
            HttpStatusException(404, "Missing", "feed"),
            HttpStatusException(429, "Rate limited", "feed"),
            IllegalArgumentException("Invalid feed"),
        )) {
            val session = StoriesSessionState()
            val saved = SavedItemsRepository(MemoryKeyValueStore())
            val feed = RecoveringFeedLoader().apply { this.error = error }
            val runtime = cacheRuntime(
                backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
                QueuedCacheDispatcher(),
            )
            runtime.refresh(false)
            runCurrent()
            runtime.resume(hostStarted = true)
            runCurrent()
            assertEquals(if (error is HttpStatusException && error.statusCode == 503) 2 else 1,
                feed.attempts, error.message)
            runtime.dispose()
        }
    }

    private class RecoveringFeedLoader : StoryFeedLoader {
        var error: Throwable? = IOException("Connection lost")
        var result: StoryFeedResult = StoryFeedResult.ItemIds(emptyList())
        var gate: CompletableDeferred<Unit>? = null
        var attempts = 0
        override suspend fun load(storyType: StoryType, frontDay: String?): StoryFeedResult {
            attempts++
            gate?.await()
            error?.let { throw it }
            return result
        }
        override suspend fun loadNextScrapedPage(storyType: StoryType, nextPageUrl: String): HackerNewsListPage =
            error("Not used")
    }

    @Test
    fun logoutDuringSearchDiscardsRetainedPersonalFeedAndLoadsTopStoriesOnReturn() = runTest {
        val accounts = MemoryAccounts()
        accounts.saveAccount(HackerNewsAccount("reader", "password"))
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val feed = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList()))
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
            QueuedCacheDispatcher(), accounts = accounts,
        )
        runtime.initialize("Favorites", emptySet(), hasAccount = true, restoring = false)
        runtime.mainStore.replace(listOf(Story("Saved favorite", 42, true, false)))
        runtime.openSearch()
        runCurrent()
        accounts.clearAccount()
        runCurrent()
        assertTrue(runtime.searching)
        assertTrue(runtime.mainStories.isEmpty())
        assertEquals(StoryType.TOP_STORIES, session.mainStoryType)
        assertEquals(StoryType.TOP_STORIES, session.searchStoryType)
        assertFalse(runtime.closeSearch())
        runCurrent()
        assertEquals(listOf(Pair<StoryType, String?>(StoryType.TOP_STORIES, null)), feed.requests)
    }

    @Test
    fun logoutReplacesSelectedAccountFeedAndLoginRestoresItsMenuPosition() = runTest {
        for (type in listOf(StoryType.FAVORITES, StoryType.UPVOTED)) {
            val preferences = MemoryKeyValueStore().apply {
                putString(UserPreferenceKeys.DEFAULT_STORY_TYPE, type.label)
                putString(UserPreferenceKeys.FRONTPAGE_ORDER, "UPVOTED,HISTORY,FAVORITES,TOP_STORIES")
            }
            val accounts = MemoryAccounts()
            accounts.saveAccount(HackerNewsAccount("reader", "password"))
            val session = StoriesSessionState()
            val saved = SavedItemsRepository(MemoryKeyValueStore())
            val runtime = cacheRuntime(
                backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
                QueuedCacheDispatcher(), accounts = accounts,
                settings = StoredUserSettings(preferences, emptyFlow()),
            )
            runtime.initialize(restoring = false)
            runCurrent()
            val originalMenu = runtime.availableStoryTypes
            assertEquals(type, runtime.currentType)
            accounts.clearAccount()
            runCurrent()
            assertEquals(StoryType.TOP_STORIES, runtime.currentType)
            assertFalse(runtime.availableStoryTypes.any { it.isUserItemList })
            accounts.saveAccount(HackerNewsAccount("another-reader", "password"))
            runCurrent()
            assertEquals(originalMenu, runtime.availableStoryTypes)
            assertEquals(StoryType.TOP_STORIES, runtime.currentType)
            assertEquals(type.label, preferences.getString(UserPreferenceKeys.DEFAULT_STORY_TYPE))
        }
    }

    @Test
    fun disablingBookmarksReplacesSelectedFeedAndRestoringCannotSelectHiddenPages() = runTest {
        val preferences = MemoryKeyValueStore().apply {
            putString(UserPreferenceKeys.DEFAULT_STORY_TYPE, "Bookmarks")
            putString(UserPreferenceKeys.FRONTPAGE_ORDER, "BOOKMARKS,HISTORY")
        }
        val settings = StoredUserSettings(preferences, emptyFlow())
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(), settings = settings,
        )
        runtime.initialize(restoring = false)
        assertEquals(StoryType.BOOKMARKS, runtime.currentType)
        preferences.putBoolean(UserPreferenceKeys.BOOKMARKS_ENABLED, false)
        runtime.reconcileSettings()
        assertEquals(StoryType.TOP_STORIES, runtime.currentType)
        assertFalse(StoryType.BOOKMARKS in runtime.availableStoryTypes)
        preferences.putBoolean(UserPreferenceKeys.BOOKMARKS_ENABLED, true)
        runtime.reconcileSettings()
        assertEquals(StoryType.BOOKMARKS, runtime.availableStoryTypes.first())

        for (hidden in listOf(StoryType.BOOKMARKS, StoryType.FAVORITES, StoryType.UPVOTED)) {
            preferences.putBoolean(UserPreferenceKeys.BOOKMARKS_ENABLED, false)
            session.initialized = true
            session.mainStoryType = hidden
            runtime.mainStore.replace(listOf(Story("Unavailable saved item", 42, true, false)))
            runtime.initialize(restoring = true)
            assertEquals(StoryType.TOP_STORIES, runtime.currentType)
            assertTrue(runtime.mainStories.isEmpty())
        }
    }

    @Test
    fun pullRefreshUpdatesRetainedMetadataWithoutDiscardingVisibleContent() = runTest {
        val reply = CompletableDeferred<HackerNewsItemDto>()
        val requested = mutableListOf<Int>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                requested += id
                return if (id == 1) reply.await() else HackerNewsItemDto(id = id, by = "author", title = "New row")
            }
        }
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(2, 1))), api)
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker)
        val retained = Story("Old title", 1, true, true).apply {
            score = 10
            descendants = 5
            previewImageUrl = "https://example.com/image.png"
        }
        runtime.mainStore.replace(listOf(retained))

        runtime.refresh(true)
        runCurrent()
        worker.runAll()
        runCurrent()
        assertEquals(listOf(2, 1), requested)
        assertEquals("Old title", runtime.mainStore.state.value.items.last().title)
        assertTrue(retained.loaded)
        reply.complete(HackerNewsItemDto(id = 1, by = "author", title = "Fresh title", score = 99, descendants = 77))
        runCurrent()

        val row = runtime.mainStore.state.value.items.last()
        assertEquals("Fresh title", row.title)
        assertEquals(99, row.score)
        assertEquals(77, row.descendants)
        assertTrue(row.isRead)
        assertEquals("https://example.com/image.png", row.previewImageUrl)
        assertTrue(runtime.mainStories.last() === retained)
        runtime.loadVisibleStories()
        runCurrent()
        assertEquals(listOf(2, 1), requested)
    }

    @Test
    fun clearSearchFiltersRestartsOnceAndKeepsScopeSortAndQuery() = runTest {
        val urls = mutableListOf<io.ktor.http.Url>()
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val repository = object : AlgoliaRepository by UnusedAlgoliaRepository {
            override suspend fun search(url: String): AlgoliaSearchPage {
                urls += io.ktor.http.Url(url)
                return AlgoliaSearchPage(listOf(Story("Result", 42, true, false)), 0, 2)
            }
        }
        val runtime = cacheRuntime(
            backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, algolia = repository),
            QueuedCacheDispatcher(),
        )
        runtime.openSearch()
        runtime.selectSearchOption(StorySearchOption.SORT, 1)
        runtime.selectSearchOption(StorySearchOption.SOURCE, StorySearchSource.BOOKMARKS.ordinal)
        runtime.selectSearchOption(StorySearchOption.DATE, 1)
        runtime.selectSearchOption(StorySearchOption.CLEAR_FILTERS, 0)
        runCurrent()
        assertEquals(StorySearchSource.BOOKMARKS, session.searchOptions.source)
        assertEquals(1, session.searchOptions.sortIndex)
        assertTrue(urls.isEmpty())
        runtime.selectSearchOption(StorySearchOption.SOURCE, StorySearchSource.ALL.ordinal)
        runtime.selectSearchOption(StorySearchOption.DATE, 2)
        runtime.selectSearchOption(StorySearchOption.POINTS, 3)
        runtime.selectSearchOption(StorySearchOption.COMMENTS, 1)
        runtime.submitSearch("harmonic news")
        runCurrent()
        assertTrue(urls.single().parameters["numericFilters"].orEmpty().contains("points>=100"))
        runtime.selectSearchOption(StorySearchOption.CLEAR_FILTERS, 0)
        runCurrent()
        assertEquals(2, urls.size)
        assertEquals("/api/v1/search_by_date", urls.last().encodedPath)
        assertEquals("harmonic news", urls.last().parameters["query"])
        assertEquals(null, urls.last().parameters["numericFilters"])
        assertEquals(StorySearchOptions(sortIndex = 1), session.searchOptions)
        runtime.selectSearchOption(StorySearchOption.CLEAR_FILTERS, 0)
        runCurrent()
        assertEquals(2, urls.size)
        runtime.applySearchFilters(2, 3, 2)
        runCurrent()
        assertEquals(3, urls.size)
        assertEquals(1, session.searchOptions.sortIndex)
        assertEquals("harmonic news", urls.last().parameters["query"])
        val applied = urls.last().parameters["numericFilters"].orEmpty()
        assertTrue("points>=100" in applied && "num_comments>=25" in applied && "created_at_i>=" in applied)
        runtime.applySearchFilters(2, 3, 2)
        runCurrent()
        assertEquals(3, urls.size)
    }

    @Test
    fun optionChangesRestartASubmittedEmptyQueryButDoNotStartAnUnsubmittedSearch() = runTest {
        val urls = mutableListOf<io.ktor.http.Url>()
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val repository = object : AlgoliaRepository by UnusedAlgoliaRepository {
            override suspend fun search(url: String): AlgoliaSearchPage {
                urls += io.ktor.http.Url(url)
                return AlgoliaSearchPage(listOf(Story("Result", 42, true, false)), 0, 2)
            }
        }
        val runtime = cacheRuntime(
            backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, algolia = repository),
            QueuedCacheDispatcher(),
        )
        runtime.openSearch()
        runtime.selectSearchOption(StorySearchOption.SORT, 1)
        runCurrent()
        assertTrue(urls.isEmpty())
        runtime.submitSearch("")
        runCurrent()
        assertEquals("/api/v1/search_by_date", urls.single().encodedPath)
        runtime.selectSearchOption(StorySearchOption.SORT, 0)
        runCurrent()
        assertEquals(2, urls.size)
        assertEquals("/api/v1/search", urls.last().encodedPath)
        assertEquals("", urls.last().parameters["query"])
        assertEquals("0", urls.last().parameters["page"])
        assertEquals(1, runtime.searchOptions.state.value.nextPage)
    }

    @Test
    fun searchKeyboardRequestIsConsumedOnceAcrossHostRecreation() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        fun recreate() = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(),
        )
        val runtime = recreate()
        assertFalse(session.consumeSearchFocusRequest())
        runtime.openSearch()
        assertTrue(session.consumeSearchFocusRequest())
        runtime.submitSearch("Waymo")

        val restored = recreate()
        assertTrue(restored.searching)
        assertFalse(session.consumeSearchFocusRequest(), "Restoring results must not reopen the keyboard")
        restored.openSearch()
        assertFalse(session.consumeSearchFocusRequest(), "An already open search is not a new request")
        restored.closeSearch()
        restored.openSearch()
        assertTrue(session.consumeSearchFocusRequest(), "Explicitly reopening search must focus it")
        assertFalse(session.consumeSearchFocusRequest())
    }

    @Test
    fun searchOptionsSurviveRuntimeRecreationWithoutWaitingForCollectors() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(),
        )
        runtime.mainStore.replace(listOf(Story("Retained", 42, true, false)))
        runtime.openSearch()
        runtime.selectSearchOption(StorySearchOption.SORT, 1)
        runtime.selectSearchOption(StorySearchOption.DATE, 2)
        runtime.selectSearchOption(StorySearchOption.POINTS, 3)
        runtime.selectSearchOption(StorySearchOption.COMMENTS, 2)
        runtime.selectSearchOption(StorySearchOption.SOURCE, StorySearchSource.HISTORY.ordinal)

        val restored = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(),
        )
        assertTrue(restored.searching)
        assertEquals(
            StorySearchOptions(1, 2, 3, 2, source = StorySearchSource.HISTORY),
            restored.searchOptions.state.value.options,
        )
        assertEquals(listOf(42), restored.mainStore.state.value.items.map { it.id })

        runtime.closeSearch()
        assertFalse(runtime.searching)
        assertEquals(StorySearchOptions(), session.searchOptions)
        assertEquals(StorySearchOptions(), runtime.searchOptions.state.value.options)
    }

    @Test
    fun feedAndSearchSelectionsUseTheRetainedSessionImmediately() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(
            backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(),
        )
        runtime.mainStore.replace(listOf(Story("Retained", 42, true, false)))
        runtime.selectType(StoryListTarget.MAIN, StoryType.NEW_STORIES)
        runtime.openSearch()
        assertEquals(StoryType.NEW_STORIES, runtime.currentType)
        runtime.selectType(StoryListTarget.SEARCH, StoryType.TOP_STORIES)
        assertEquals(StoryType.TOP_STORIES, runtime.currentType)
        assertEquals(StoryType.NEW_STORIES, session.mainStoryType)

        runtime.closeSearch()
        assertEquals(StoryType.NEW_STORIES, runtime.currentType)
        assertEquals(listOf(42), runtime.mainStore.state.value.items.map { it.id })
        runtime.evaluateUpdate(alwaysShow = true)
        assertTrue(session.showRefreshPrompt)
        runtime.openSearch()
        runtime.evaluateUpdate(alwaysShow = false)
        assertFalse(session.showRefreshPrompt)
    }

    @Test
    fun commentsUpdatesRefreshFeedAndSearchSnapshotsWhilePreservingRowState() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val requests = storyRequests(session, saved, backgroundScope)
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, QueuedCacheDispatcher())
        val feedStory = Story("Feed title", 42, true, true).apply {
            score = 1
            descendants = 2
            previewImageUrl = "https://example.com/preview.png"
        }
        val searchStory = Story("Search title", 42, true, false)
        val otherStory = Story("Unrelated", 43, true, false)
        runtime.mainStore.replace(listOf(feedStory, otherStory))
        runtime.openSearch()
        runtime.searchStore.replace(listOf(searchStory))
        val previousFeed = runtime.mainStore.state.value
        val previousSearch = runtime.searchStore.state.value
        val update = Story("Updated title", 42, true, false).apply {
            score = 25
            descendants = 8
            createdAtEpochSeconds = 123
            url = "https://example.com/updated"
        }

        assertTrue(runtime.mergeExternalStoryUpdate(update))

        for (store in listOf(runtime.mainStore, runtime.searchStore)) {
            val row = store.state.value.items.first()
            assertEquals("Updated title", row.title)
            assertEquals(25, row.score)
            assertEquals(8, row.descendants)
            assertEquals(123, row.createdAtEpochSeconds)
            assertEquals(update.url, row.url)
        }
        assertEquals("Feed title", previousFeed.items.first().title)
        assertEquals("Search title", previousSearch.items.first().title)
        assertTrue(runtime.mainStore.state.value.items.first().isRead)
        assertEquals(feedStory.previewImageUrl, runtime.mainStore.state.value.items.first().previewImageUrl)
        assertTrue(runtime.mainStories.first() === feedStory)
        assertEquals(previousFeed.items.last(), runtime.mainStore.state.value.items.last())
        assertFalse(runtime.mergeExternalStoryUpdate(Story("Absent", 99, true, false)))
    }

    @Test
    fun feedCacheIsPreparedOnWorkerBeforeApplyingRows() = runTest {
        val worker = QueuedCacheDispatcher()
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(2, 1))))
        val hydrated = mutableListOf<Int>()
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker,
            hydrate = { story ->
                assertTrue(worker.executing)
                hydrated += story.id
                story.title = "Cached ${story.id}"
                story.loaded = true
                true
            },
        )
        runtime.refresh(false)
        runCurrent()
        assertTrue(hydrated.isEmpty())
        assertTrue(runtime.mainStories.isEmpty())
        worker.runAll()
        runCurrent()
        assertEquals(listOf(2, 1), hydrated)
        assertEquals(listOf("Cached 2", "Cached 1"), runtime.mainStories.map { it.title })
    }

    @Test
    fun completedCacheReadCannotReplaceANewerFeedGeneration() = runTest {
        val worker = QueuedCacheDispatcher()
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val requests = storyRequests(session, saved, backgroundScope)
        var reads = 0
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker,
            cached = {
                assertTrue(worker.executing)
                reads++
                listOf(Story("Old cached feed", 1, true, false))
            },
        )
        runtime.showCachedStories()
        runCurrent()
        worker.runAll() // The old read is complete; its continuation has not reached the UI yet.
        runtime.clearActiveStories()
        runCurrent()
        assertEquals(1, reads)
        assertTrue(runtime.mainStories.isEmpty())
        assertFalse(runtime.mainStore.state.value.loading)
    }

    @Test
    fun refreshingCancelsThePreviousFeedRequestAndAppliesOnlyTheReplacement() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val cancelled = CompletableDeferred<Unit>()
        var loads = 0
        val feedLoader = object : StoryFeedLoader {
            override suspend fun load(storyType: StoryType, frontDay: String?): StoryFeedResult {
                loads++
                if (loads == 1) {
                    try {
                        awaitCancellation()
                    } finally {
                        cancelled.complete(Unit)
                    }
                }
                return StoryFeedResult.LinkDirectory(listOf(Story("Replacement", 2, true, false)))
            }
            override suspend fun loadNextScrapedPage(
                storyType: StoryType,
                nextPageUrl: String,
            ): HackerNewsListPage = error("Not used")
        }
        val worker = QueuedCacheDispatcher()
        val runtime = cacheRuntime(
            backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feedLoader), worker,
        )
        runtime.refresh(false)
        runCurrent()
        runtime.refresh(false)
        runCurrent()
        worker.runAll()
        runCurrent()

        assertTrue(cancelled.isCompleted)
        assertEquals(listOf(2), runtime.mainStore.state.value.items.map { it.id })
        assertFalse(runtime.mainStore.state.value.loading)
        assertEquals(null, runtime.failure)
    }

    @Test
    fun visibleSummariesStartRequestsBeforeOffscreenReadsAndScrollChangesPriority() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        val requested = mutableListOf<Int>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                requested += id
                awaitCancellation()
            }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope,
                RecordingFeedLoader(StoryFeedResult.ItemIds((1..200).toList())), api), worker,
            header = { id, rebuild ->
                assertTrue(worker.executing)
                assertFalse(rebuild)
                reads += id
                cachedHeader(id)
            },
        )
        runtime.refresh(false)
        runCurrent()
        assertTrue(reads.isEmpty())
        worker.runAll(); runCurrent()
        assertEquals((1..12).toList(), reads)
        assertEquals((1..12).toList(), requested)
        assertEquals((1..200).toList(), runtime.mainStories.map { it.id })
        assertTrue(runtime.mainStories.take(12).all { it.loaded })
        assertFalse(runtime.mainStories[12].loaded)

        // One old batch is already queued; subsequent batches must follow the new viewport.
        runtime.loadVisibleStories(lastVisibleIndex = 60, firstVisibleIndex = 50)
        repeat(5) { worker.runAll(); runCurrent() }
        assertTrue((51..78).all { it in reads })
        assertFalse(40 in reads)
        assertFalse(100 in reads)
        assertEquals(reads.size, reads.toSet().size)
        assertEquals(requested.size, requested.toSet().size)
        runtime.loadVisibleStories(lastVisibleIndex = 60, firstVisibleIndex = 50)
        repeat(2) { worker.runAll(); runCurrent() }
        assertEquals(reads.size, reads.toSet().size)
        assertEquals(requested.size, requested.toSet().size)
    }

    @Test
    fun filtersBackfillTheScreenBeforePublishingAndSkipReadRowsWithoutIo() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        val history = MemoryHistoryStore().apply { (1..5).forEach { record(it, 0) } }
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds((1..100).toList())))
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker,
            header = { id, _ -> reads += id; cachedHeader(id, if (id <= 30) "Blocked" else "Cached $id") },
            history = history,
        )
        requests.configureVisibility(ContentFilters(words = listOf("Blocked")), hideJobs = false, hideDeadPosts = false)
        runtime.configure(pagination = false, readBehavior = StoryReadBehavior(opening = OpenPostAction.Hide, legacyOpening = OpenPostAction.Hide), alwaysOpenComments = false, useIntegratedWebView = false)
        runtime.refresh(false); runCurrent()
        repeat(4) { worker.runAll(); runCurrent() }
        assertTrue(runtime.mainStories.take(12).all { it.loaded })
        assertEquals((31..42).toList(), runtime.mainStories.take(12).map { it.id })
        assertFalse(reads.any { it <= 5 })
        assertEquals(reads.size, reads.toSet().size)
    }

    @Test
    fun failedDetailsRecoverLegacyHeadersOnceAndKeepImagesAndTint() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Pair<Int, Boolean>>()
        var attempts = 0
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                attempts++
                error("Offline")
            }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(1))), api), worker,
            header = { id, rebuild ->
                reads += id to rebuild
                if (rebuild) cachedHeader(id, extra = """,
                    "preview_image_url":"https://example.com/image.jpg",
                    "preview_image_url_loaded":true,
                    "preview_image_tint_color_loaded":true,"preview_image_tint_color":123,
                    "preview_image_tint_source_url":"https://example.com/image.jpg",
                    "preview_image_tint_base_color":456,"preview_image_tint_mode":"light",
                    "favicon_tint_color_loaded":true,"favicon_tint_color":789,
                    "favicon_tint_source_url":"https://example.com/favicon.ico",
                    "favicon_tint_base_color":456,"favicon_tint_mode":"light",
                    "kids":[9,7,8]
                """) else null
            },
        )
        runtime.refresh(false); runCurrent()
        worker.runAll(); runCurrent()
        assertEquals(listOf(1 to false), reads)
        assertEquals(1, attempts)
        worker.runAll(); runCurrent()
        val story = runtime.mainStories.single()
        assertTrue(story.loaded)
        assertFalse(story.loadingFailed)
        assertEquals("https://example.com/image.jpg", story.previewImageUrl)
        assertEquals(123, story.previewImageTintColor)
        assertEquals(789, story.faviconTintColor)
        assertEquals(listOf(9, 7, 8), story.kids?.toList())
        runtime.loadVisibleStories()
        worker.runAll(); runCurrent()
        assertEquals(listOf(1 to false, 1 to true), reads)
        assertEquals(1, attempts)
    }

    @Test
    fun onlineSummaryMissesNeverReadFullDiscussions() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Pair<Int, Boolean>>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int) = HackerNewsItemDto(id = id, title = "Fresh", by = "author")
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(1))), api), worker,
            header = { id, rebuild -> reads += id to rebuild; null },
        )
        runtime.refresh(false); runCurrent()
        repeat(3) { worker.runAll(); runCurrent() }
        assertEquals(listOf(1 to false), reads)
        assertEquals("Fresh", runtime.mainStories.single().title)
    }

    @Test
    fun lateRecoveryCannotOverwriteFreshResponseOrSurviveFeedChange() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        var attempts = 0
        val fresh = CompletableDeferred<HackerNewsItemDto>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                if (++attempts == 1) error("Offline")
                return fresh.await()
            }
        }
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(1))), api)
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker,
            header = { id, rebuild -> if (rebuild) cachedHeader(id, "Old cache") else null },
        )
        runtime.refresh(false); runCurrent()
        worker.runAll(); runCurrent() // Failed HTTP queues recovery.
        val story = runtime.mainStories.single()
        requests.loadStoryRow(story, false, requests.storyLoadGeneration)
        runCurrent()
        fresh.complete(HackerNewsItemDto(id = 1, title = "Fresh", by = "author"))
        runCurrent()
        worker.runAll(); runCurrent() // An already queued cache read must not overwrite HTTP.
        assertEquals("Fresh", story.title)

        runtime.refresh(false, true); runCurrent()
        worker.runAll()
        runtime.selectType(StoryListTarget.MAIN, StoryType.NEW_STORIES)
        runtime.clearActiveStories()
        runCurrent()
        assertTrue(runtime.mainStories.isEmpty())
    }

    @Test
    fun externalUpdateWinsOverAnApproachingCacheResultAndRetainedRowsKeepIdentity() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val pending = CompletableDeferred<HackerNewsItemDto>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto = pending.await()
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope,
                RecordingFeedLoader(StoryFeedResult.ItemIds((1..40).toList())), api), worker,
            header = { id, _ -> cachedHeader(id) },
        )
        val retained = Story("Live", 1, true, true).apply { previewImageUrl = "live.jpg" }
        runtime.mainStore.replace(listOf(retained))
        runtime.refresh(true); runCurrent()
        worker.runAll(); runCurrent()
        assertTrue(runtime.mainStories.first() === retained)
        assertEquals("Live", retained.title)
        assertEquals("live.jpg", retained.previewImageUrl)
        worker.runAll() // Header for row 13 is detached and waiting for publication.
        runtime.mergeExternalStoryUpdate(Story("New external", 13, true, false))
        runCurrent()
        assertEquals("New external", runtime.mainStories[12].title)
        assertFalse(runtime.mainStories[12].loaded)
    }

    @Test
    fun refreshHydratesRetainedPlaceholdersBeforeStartingTheirRequests() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        val requested = mutableListOf<Int>()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto {
                requested += id
                awaitCancellation()
            }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope,
                RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(1))), api), worker,
            header = { id, rebuild ->
                assertFalse(rebuild)
                reads += id
                cachedHeader(id)
            },
        )
        val retained = Story("Loading...", 1, false, false)
        runtime.mainStore.replace(listOf(retained))
        runtime.refresh(true); runCurrent()
        worker.runAll(); runCurrent()
        assertTrue(requested.isEmpty())
        worker.runAll(); runCurrent()
        assertTrue(runtime.mainStories.single() === retained)
        assertEquals("Cached 1", retained.title)
        assertEquals(listOf(1), reads)
        assertEquals(listOf(1), requested)
    }

    @Test
    fun returningFromSearchStillHydratesPreviouslyOffscreenFeedRows() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope,
                RecordingFeedLoader(StoryFeedResult.ItemIds((1..100).toList()))), worker,
            header = { id, _ -> reads += id; cachedHeader(id) },
        )
        runtime.refresh(false); runCurrent()
        worker.runAll(); runCurrent()
        runtime.openSearch(); runCurrent()
        assertTrue(runtime.closeSearch())
        runtime.loadVisibleStories(lastVisibleIndex = 50, firstVisibleIndex = 40)
        repeat(5) { runCurrent(); worker.runAll() }
        runCurrent()
        assertTrue(runtime.mainStories[40].loaded)
        assertTrue(41 in reads)
        assertFalse(90 in reads)
    }

    @Test
    fun searchingFromClassicUsesIndependentPagesAndRetainsTheFeedCursor() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val pages = mutableListOf<String>()
        val feed = object : StoryFeedLoader {
            override suspend fun load(storyType: StoryType, frontDay: String?) =
                StoryFeedResult.Scraped(HackerNewsListPage(listOf(1), emptyList(), "classic-next"))

            override suspend fun loadNextScrapedPage(storyType: StoryType, nextPageUrl: String): HackerNewsListPage {
                pages += nextPageUrl
                return HackerNewsListPage(listOf(2), emptyList(), null)
            }
        }
        val algolia = object : AlgoliaRepository by UnusedAlgoliaRepository {
            override suspend fun search(url: String): AlgoliaSearchPage {
                val page = io.ktor.http.Url(url).parameters["page"]!!.toInt()
                return AlgoliaSearchPage(listOf(Story("Result", 10 + page, true, false)), page, 2)
            }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed, algolia = algolia),
            StandardTestDispatcher(testScheduler), header = { id, _ -> cachedHeader(id) })
        runtime.selectType(StoryListTarget.MAIN, StoryType.CLASSIC)
        runtime.refresh(false)
        runCurrent()
        runtime.openSearch()
        runtime.submitSearch("test")
        runCurrent()
        runtime.loadMore()
        runCurrent()
        assertEquals(listOf(10, 11), runtime.searchStories.map(Story::id))
        assertTrue(pages.isEmpty())
        assertTrue(runtime.closeSearch())
        runtime.loadMore()
        runCurrent()
        assertEquals(listOf("classic-next"), pages)
        assertEquals(listOf(1, 2), runtime.mainStories.map(Story::id))
        assertFalse(runtime.mainStore.hasLoadMore)
    }

    @Test
    fun scrapedPagesPrepareTheirLeadingRowsAndKeepCommentClassification() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        val feed = object : StoryFeedLoader {
            override suspend fun load(storyType: StoryType, frontDay: String?) =
                StoryFeedResult.Scraped(HackerNewsListPage((1..30).toList(), listOf(13), "next"))
            override suspend fun loadNextScrapedPage(storyType: StoryType, nextPageUrl: String) =
                HackerNewsListPage((25..60).toList(), listOf(43), null)
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed), worker,
            header = { id, _ -> reads += id; cachedHeader(id) },
        )
        runtime.selectType(StoryListTarget.MAIN, StoryType.CLASSIC)
        runtime.refresh(false); runCurrent()
        repeat(4) { worker.runAll(); runCurrent() }
        assertTrue(runtime.mainStories[12].isComment)
        runtime.loadVisibleStories(lastVisibleIndex = 29, firstVisibleIndex = 20)
        repeat(3) { worker.runAll(); runCurrent() }
        val beforeNextPage = reads.size
        runtime.loadMore(); runCurrent()
        worker.runAll(); runCurrent()
        assertEquals((31..42).toList(), reads.drop(beforeNextPage))
        assertEquals((1..60).toList(), runtime.mainStories.map { it.id })
        repeat(4) { worker.runAll(); runCurrent() }
        assertTrue(runtime.mainStories[42].isComment)
        assertEquals(reads.size, reads.toSet().size)
    }

    @Test
    fun shorterRefreshPreparesTheClampedViewportWithoutWaitingForAnotherScroll() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val reads = mutableListOf<Int>()
        var ids = (1..100).toList()
        val feed = object : StoryFeedLoader {
            override suspend fun load(storyType: StoryType, frontDay: String?) = StoryFeedResult.ItemIds(ids)
            override suspend fun loadNextScrapedPage(storyType: StoryType, nextPageUrl: String): HackerNewsListPage = error("Unused")
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed), worker,
            header = { id, _ -> reads += id; cachedHeader(id) },
        )
        runtime.refresh(false); runCurrent()
        worker.runAll(); runCurrent()
        runtime.loadVisibleStories(lastVisibleIndex = 60, firstVisibleIndex = 50)
        repeat(4) { worker.runAll(); runCurrent() }
        ids = (101..105).toList()
        runtime.refresh(true); runCurrent()
        worker.runAll(); runCurrent()
        assertEquals(ids, runtime.mainStories.map { it.id })
        assertTrue(runtime.mainStories.all { it.loaded })
    }

    @Test
    fun uncachedFilteredResponsesLoadReplacementsUntilTheViewportIsFilled() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int) = HackerNewsItemDto(
                id = id, title = if (id <= 25) "Blocked" else "Fresh $id", by = "author",
            )
        }
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds((1..80).toList())), api)
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker)
        requests.configureVisibility(ContentFilters(words = listOf("Blocked")), hideJobs = false, hideDeadPosts = false)
        runtime.refresh(false); runCurrent()
        repeat(10) { worker.runAll(); runCurrent() }
        assertEquals((26..37).toList(), runtime.mainStories.take(12).map { it.id })
        assertTrue(runtime.mainStories.take(12).all { it.loaded })
    }

    @Test
    fun newStoryThresholdsFillTheViewportAndClearingRestoresExcludedRows() = runTest {
        val session = StoriesSessionState().apply { mainStoryType = StoryType.NEW_STORIES }
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int) = HackerNewsItemDto(
                id = id, title = "Story $id", by = "author",
                score = if (id <= 25) 1 else 5, descendants = 2,
            )
        }
        val requests = storyRequests(session, saved, backgroundScope,
            RecordingFeedLoader(StoryFeedResult.ItemIds((1..80).toList())), api)
        val runtime = cacheRuntime(backgroundScope, session, saved, requests, worker)
        runtime.setNewStoriesFilter(NewStoriesFilter(5, 2))
        runCurrent()
        repeat(10) { worker.runAll(); runCurrent() }
        assertEquals((26..37).toList(), runtime.mainStories.take(12).map { it.id })
        assertTrue(runtime.mainStories.take(12).all { it.loaded })
        runtime.setNewStoriesFilter(NewStoriesFilter())
        runCurrent()
        repeat(10) { worker.runAll(); runCurrent() }
        assertEquals((1..12).toList(), runtime.mainStories.take(12).map { it.id })
        assertTrue(runtime.mainStories.take(12).all { it.loaded })
    }

    @Test
    fun newStoryThresholdsAlsoFilterCachedStoriesAndClearWithoutNetwork() = runTest {
        val session = StoriesSessionState().apply {
            mainStoryType = StoryType.NEW_STORIES
            newStoriesFilter = NewStoriesFilter(5, 2)
        }
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val cached = listOf(
            Story("Below minimum", 1, true, false).apply { score = 1; descendants = 2 },
            Story("Matching", 2, true, false).apply { score = 5; descendants = 2 },
        )
        val feed = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList()))
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed), worker, cached = { cached })
        runtime.showCachedStories(cached)
        assertEquals(listOf(2), runtime.mainStories.map { it.id })
        runtime.setNewStoriesFilter(NewStoriesFilter())
        runCurrent(); worker.runAll(); runCurrent()
        assertEquals(listOf(1, 2), runtime.mainStories.map { it.id })
        assertTrue(runtime.mainStore.state.value.showingCached)
        assertTrue(feed.requests.isEmpty())
    }

    @Test
    fun hiddenPostsToggleAndClearRestoreCachedRowsWithoutNetworkOrHistoryChanges() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val preferences = MemoryKeyValueStore()
        val settings = StoredUserSettings(preferences, emptyFlow())
        assertFalse(settings.story.swipeToHide)
        preferences.putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, true)
        val history = MemoryHistoryStore()
        val hidden = com.simon.harmonichackernews.data.HiddenPostsStore(
            MemoryKeyValueStore(), kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        val feed = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList()))
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed), worker,
            settings = settings, history = history, hiddenPosts = hidden)
        val messages = mutableListOf<StoriesFeatureEffect.UserMessage>()
        backgroundScope.launch { runtime.effects.collect { if (it is StoriesFeatureEffect.UserMessage) messages += it } }
        runCurrent()
        val original = (1..3).map { Story("Story $it", it, true, false) }
        runtime.showCachedStories(original)
        runtime.hidePost(original[1])
        assertEquals(listOf(1, 3), runtime.mainStories.map(Story::id))
        runCurrent()
        assertEquals(setOf(2), hidden.ids.value)
        assertTrue(history.load().isEmpty())
        preferences.putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, false)
        runtime.reconcileSettings()
        assertEquals(listOf(1, 2, 3), runtime.mainStories.map(Story::id))
        assertEquals(setOf(2), hidden.ids.value)
        preferences.putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, true)
        runtime.reconcileSettings()
        assertEquals(listOf(1, 3), runtime.mainStories.map(Story::id))
        messages.single { it.actionLabel == "Undo" }.onAction!!.invoke()
        runCurrent()
        assertEquals(listOf(1, 2, 3), runtime.mainStories.map(Story::id))
        runtime.hidePost(original[0]); runtime.hidePost(original[1]); runCurrent()
        hidden.clear(); runtime.syncHiddenPosts()
        assertEquals(listOf(1, 2, 3), runtime.mainStories.map(Story::id))
        assertTrue(feed.requests.isEmpty())
        assertTrue(runtime.mainStore.state.value.showingCached)
    }

    @Test
    fun storyLifecycleReadsFreshPreferencesOncePerOperation() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val preferences = MemoryKeyValueStore()
        val delegate = StoredUserSettings(preferences, emptyFlow())
        var reads = 0
        val settings = object : UserSettings by delegate {
            override val story: StoryPreferences
                get() = delegate.story.also { reads++ }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(), settings = settings)
        assertEquals(1, reads)

        preferences.putString(UserPreferenceKeys.DEFAULT_STORY_TYPE, StoryType.NEW_STORIES.label)
        runtime.initialize(restoring = false)
        assertEquals(2, reads)
        assertEquals(StoryType.NEW_STORIES, runtime.currentType)

        preferences.putBoolean(UserPreferenceKeys.SHOW_POINTS, false)
        preferences.putString(UserPreferenceKeys.FRONTPAGE_ORDER, StoryType.ASK_HN.name)
        runtime.reconcileSettings()
        assertEquals(3, reads)
        assertFalse(runtime.settingsState.value.displaySettings.showPoints)
        assertEquals(StoryType.ASK_HN, runtime.availableStoryTypes.first())
    }

    @Test
    fun feedPublicationReusesSettingsAndRechecksChangedRowEligibility() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val preferences = MemoryKeyValueStore().apply { putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, true) }
        val delegate = StoredUserSettings(preferences, emptyFlow())
        var settingsReads = 0
        val settings = object : UserSettings by delegate {
            override val story: com.simon.harmonichackernews.settings.StoryPreferences
                get() { settingsReads++; return delegate.story }
        }
        val hidden = com.simon.harmonichackernews.data.HiddenPostsStore(
            MemoryKeyValueStore(), kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        hidden.hide(2)
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(),
            settings = settings, hiddenPosts = hidden)
        runCurrent()
        runtime.showCachedStories(listOf(
            Story("Story", 1, true, false),
            Story("Comment", 2, true, false).apply { isComment = true },
        ))
        runtime.syncHiddenPosts()
        val readsBefore = settingsReads
        repeat(100) { runtime.syncHiddenPosts(); assertTrue(runtime.canHidePosts) }
        assertEquals(readsBefore, settingsReads)
        runtime.mainStore.updateStory(2) { isComment = false }
        runtime.syncHiddenPosts()
        assertEquals(listOf(1), runtime.mainStories.map(Story::id))
        hidden.clear()
        runtime.syncHiddenPosts()
        assertEquals(listOf(1, 2), runtime.mainStories.map(Story::id))
    }

    @Test
    fun hiddenRowsStayOutOfRefreshedFeedAndUndoAfterSwitchDoesNotInsertThem() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val preferences = MemoryKeyValueStore().apply { putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, true) }
        val hidden = com.simon.harmonichackernews.data.HiddenPostsStore(
            MemoryKeyValueStore(), kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        (1..35).forEach { hidden.hide(it) }
        val feed = RecordingFeedLoader(StoryFeedResult.ItemIds((1..80).toList()))
        val api = object : HackerNewsApi by UnusedHackerNewsApi {
            override suspend fun getItem(id: Int) = HackerNewsItemDto(id = id, title = "Story $id", by = "author")
        }
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope, feed, api), worker,
            settings = StoredUserSettings(preferences, emptyFlow()), hiddenPosts = hidden)
        runtime.configure(pagination = true, readBehavior = StoryReadBehavior(), alwaysOpenComments = false, useIntegratedWebView = false)
        runtime.refresh(false); runCurrent()
        repeat(10) { worker.runAll(); runCurrent() }
        assertEquals((36..80).toList(), runtime.mainStories.map(Story::id))
        assertTrue(runtime.mainStories.take(30).all { it.loaded })
        val messages = mutableListOf<StoriesFeatureEffect.UserMessage>()
        backgroundScope.launch { runtime.effects.collect { if (it is StoriesFeatureEffect.UserMessage) messages += it } }
        runCurrent()
        runtime.hidePost(runtime.mainStories.first()); runCurrent()
        runtime.selectType(StoryListTarget.MAIN, StoryType.NEW_STORIES)
        runtime.showCachedStories(listOf(Story("Other feed", 99, true, false)))
        messages.single { it.actionLabel == "Undo" }.onAction!!.invoke(); runCurrent()
        assertEquals(listOf(99), runtime.mainStories.map(Story::id))
        assertFalse(36 in hidden.ids.value)
        runtime.openSearch(); runCurrent()
        runtime.searchStore.replace(listOf(Story("Search result", 1, true, false)))
        runtime.syncHiddenPosts()
        assertEquals(listOf(1), runtime.searchStories.map(Story::id))
        assertFalse(runtime.canHidePosts)
    }

    @Test
    fun hiddenPostUndoSurvivesFeatureScopeRecreation() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val worker = QueuedCacheDispatcher()
        val settings = StoredUserSettings(MemoryKeyValueStore().apply {
            putBoolean(UserPreferenceKeys.SWIPE_TO_HIDE, true)
        }, emptyFlow())
        val hidden = com.simon.harmonichackernews.data.HiddenPostsStore(
            MemoryKeyValueStore(), kotlinx.coroutines.test.StandardTestDispatcher(testScheduler),
        )
        val featureJob = kotlinx.coroutines.Job(backgroundScope.coroutineContext[kotlinx.coroutines.Job])
        val featureScope = CoroutineScope(backgroundScope.coroutineContext + featureJob)
        val runtime = cacheRuntime(featureScope, session, saved,
            storyRequests(session, saved, featureScope), worker, settings = settings, hiddenPosts = hidden)
        val messages = mutableListOf<StoriesFeatureEffect.UserMessage>()
        backgroundScope.launch { runtime.effects.collect { if (it is StoriesFeatureEffect.UserMessage) messages += it } }
        runCurrent()
        val story = Story("Keep me", 42, true, false)
        runtime.showCachedStories(listOf(story))
        runtime.hidePost(story); runCurrent()
        assertEquals(setOf(42), hidden.ids.value)
        featureJob.cancel()
        val recreated = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), worker, settings = settings, hiddenPosts = hidden)
        messages.single { it.actionLabel == "Undo" }.onAction!!.invoke()
        recreated.syncHiddenPosts()
        assertTrue(hidden.ids.value.isEmpty())
        assertEquals(listOf(42), recreated.mainStories.map(Story::id))
    }

    @Test
    fun scrollingMarksOnlyLoadedUnreadPostsAndRespectsSettings() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val preferences = MemoryKeyValueStore()
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(),
            settings = StoredUserSettings(preferences, emptyFlow()), history = history)
        val unread = Story("Unread", 1, true, false)
        val placeholder = Story("Loading...", 2, false, false)
        val comment = Story("Comment", 3, true, false).apply { isComment = true }
        val alreadyRead = Story("Read", 4, true, false).apply { isRead = true }
        runtime.mainStore.replace(listOf(unread, placeholder, comment, alreadyRead))
        runtime.markScrolledPostsRead(listOf(1))
        runCurrent()
        assertFalse(unread.isRead)
        preferences.putBoolean(UserPreferenceKeys.MARK_SCROLLED_POSTS_READ, true)
        runtime.markScrolledPostsRead(listOf(1, 2, 3, 4, 999))
        runCurrent()
        assertTrue(unread.isRead)
        assertFalse(placeholder.isRead)
        assertFalse(comment.isRead)
        assertEquals(listOf(1), history.load().map { it.id })
        runtime.markScrolledPostsRead(listOf(1))
        runCurrent()
        assertEquals(listOf(1), history.load().map { it.id })
        preferences.putBoolean(UserPreferenceKeys.HIDE_CLICKED, true)
        val blocked = Story("Blocked", 5, true, false)
        runtime.mainStore.replace(listOf(blocked))
        runtime.markScrolledPostsRead(listOf(5))
        runCurrent()
        assertFalse(blocked.isRead)
        assertFalse(history.contains(5))
    }

    @Test
    fun mixedModeKeepsScrolledStoryUntilOpenedAndHonorsHistoryOnlyScrolling() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val preferences = MemoryKeyValueStore().apply {
            putString(UserPreferenceKeys.OPEN_POST_ACTION, OpenPostAction.Hide.name)
            putString(UserPreferenceKeys.SCROLL_PAST_ACTION, ScrollPastAction.MarkRead.name)
        }
        val history = MemoryHistoryStore()
        val runtime = cacheRuntime(backgroundScope, session, saved,
            storyRequests(session, saved, backgroundScope), QueuedCacheDispatcher(),
            settings = StoredUserSettings(preferences, emptyFlow()), history = history)
        val story = Story("Scrolled past", 42, true, false)
        runtime.showCachedStories(listOf(story))
        runtime.markScrolledPostsRead(listOf(42))
        runCurrent()
        runtime.syncHistoryIfChanged()
        assertEquals(listOf(story), runtime.mainStories)
        assertEquals(ReadSource.ScrolledPast, history.load().single().source)
        runtime.openSearch()
        runCurrent()
        val searchResult = Story("Same post in search", 42, true, true)
        runtime.searchStore.replace(listOf(searchResult))
        runtime.openStory(searchResult, showWebsite = false)
        runCurrent()
        runtime.syncHistoryIfChanged()
        assertTrue(runtime.searchStories.isEmpty())
        runtime.closeSearch()
        assertTrue(runtime.mainStories.isEmpty())
        assertEquals(ReadSource.Opened, history.load().single().source)
        runtime.showCachedStories(listOf(story))
        assertTrue(runtime.mainStories.isEmpty())
    }

    private fun cachedHeader(id: Int, title: String = "Cached $id", extra: String = "") =
        JSONParser.prepareCachedStoryHeader(
            """{"id":$id,"title":"$title","author":"fixture"$extra}""", id,
        )

    @Test
    fun commentOnlyFeedCannotOpenTheCacheDialog() = runTest {
        val session = StoriesSessionState().apply { mainStoryType = StoryType.BEST_COMMENTS }
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val runtime = cacheRuntime(backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher())
        val effects = mutableListOf<StoriesFeatureEffect>()
        backgroundScope.launch { runtime.effects.collect { effects += it } }
        runtime.mainStore.replace(listOf(Story("Comment", 22, true, false).apply { isComment = true }))
        runCurrent()

        assertFalse(runtime.hasEligibleCacheStories())
        runtime.handleMenuAction(StoriesMenuAction.CACHE)
        runCurrent()

        assertFalse(StoriesFeatureEffect.Platform(StoriesPlatformEffect.ShowCacheDialog) in effects)
    }

    @Test
    fun cacheConfirmationUsesTheCapturedEligibleRankingEvenAfterTheFeedChanges() = runTest {
        val session = StoriesSessionState().apply { mainStoryType = StoryType.ASK_HN }
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val downloads = mutableListOf<StoryCacheRequest>()
        val runtime = cacheRuntime(backgroundScope, session, saved, storyRequests(session, saved, backgroundScope),
            QueuedCacheDispatcher(), startStoryCache = { downloads += it })
        runtime.mainStore.replace(listOf(
            Story("Ask HN", 21, true, false),
            Story("Comment", 22, true, false).apply { isComment = true },
            Story("Another Ask", 15, true, false),
        ))
        assertTrue(runtime.hasEligibleCacheStories())
        runtime.handleMenuAction(StoriesMenuAction.CACHE)
        assertEquals(2, runtime.availableStoriesToCache())
        runtime.mainStore.replace(listOf(Story("New ranking", 17, true, false)))
        runtime.requestStoryCache(5, true)
        assertEquals(StoryCacheRequest(2, true, listOf(21, 15)), downloads.single())
    }

    @Test
    fun downloadsApplyCurrentHistoryAndContentFiltersWithoutRequestingANetworkFeed() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val feed = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList()))
        val history = MemoryHistoryStore().apply { record(2, 1_000L) }
        val prefs = MemoryKeyValueStore()
        val settings = StoredUserSettings(prefs, emptyFlow())
        val filters = ContentFilters(words = listOf("blocked"))
        val stories = listOf(Story("Allowed", 2, true, false), Story("Blocked", 1, true, false),
            Story("Unread", 3, true, false))
        val runtime = cacheRuntime(backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
            StandardTestDispatcher(testScheduler), cached = { stories }, history = history, settings = settings)
        runtime.updateAvailableStoryTypes(emptySet(), hasAccount = false)
        runtime.configure(settings, filters)
        runtime.selectTypeAndRefresh(StoryType.DOWNLOADS)
        runCurrent()
        assertTrue(runtime.mainStore.state.value.showingCached)
        assertEquals(listOf(2, 3), runtime.mainStories.map(Story::id))
        assertTrue(runtime.mainStories.first().isRead)
        prefs.putBoolean(UserPreferenceKeys.HIDE_CLICKED, true)
        runtime.configure(settings, filters)
        runtime.refresh(false)
        runCurrent()
        assertEquals(listOf(3), runtime.mainStories.map(Story::id))
        assertTrue(feed.requests.isEmpty())
    }

    @Test
    fun freshnessTracksOnlySuccessfulLoadsOfTheSelectedFeed() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        val feed = RecoveringFeedLoader()
        var now = 5_000L
        val runtime = cacheRuntime(backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, feed),
            StandardTestDispatcher(testScheduler), nowMillis = { now })
        runtime.updateAvailableStoryTypes(emptySet(), hasAccount = false)
        runtime.refresh(false)
        runCurrent()
        assertEquals(0L, session.lastLoaded)
        feed.error = null
        runtime.refresh(false)
        runCurrent()
        assertEquals(5_000L, session.lastLoaded)
        now += StoryFeedRefreshPolicy.STALE_AFTER_MILLIS + 1L
        feed.error = IOException("Offline")
        runtime.refresh(false)
        runCurrent()
        assertEquals(5_000L, runtime.lastUpdatedMillisForHeader())
        runtime.selectTypeAndRefresh(StoryType.NEW_STORIES)
        runCurrent()
        assertEquals(0L, session.lastLoaded)
    }

    @Test
    fun algoliaFirstPageSuccessAdvancesFreshnessButPaginationAndFailuresDoNot() = runTest {
        val session = StoriesSessionState()
        val saved = SavedItemsRepository(MemoryKeyValueStore())
        var now = 100L
        var fail = false
        val algolia = object : AlgoliaRepository by UnusedAlgoliaRepository {
            override suspend fun search(url: String): AlgoliaSearchPage {
                if (fail) error("Offline")
                val page = io.ktor.http.Url(url).parameters["page"]!!.toInt()
                return AlgoliaSearchPage(listOf(Story("Item", page + 1, true, false)), page, 3)
            }
        }
        val runtime = cacheRuntime(backgroundScope, session, saved, storyRequests(session, saved, backgroundScope, algolia = algolia),
            StandardTestDispatcher(testScheduler), nowMillis = { now })
        runtime.updateAvailableStoryTypes(emptySet(), hasAccount = false)
        runtime.selectTypeAndRefresh(StoryType.LAST_24_HOURS)
        runCurrent()
        assertEquals(now, session.lastLoaded)
        now += 500L
        runtime.searchOptions.loadMore()
        runCurrent()
        assertEquals(100L, session.lastLoaded)
        fail = true
        runtime.refresh(false)
        runCurrent()
        assertEquals(100L, session.lastLoaded)
    }

    private fun cacheRuntime(
        scope: CoroutineScope,
        session: StoriesSessionState,
        saved: SavedItemsRepository,
        requests: StoryRequests,
        worker: CoroutineDispatcher,
        hydrate: (Story) -> Boolean = { false },
        cached: () -> List<Story> = { emptyList() },
        header: (suspend (Int, Boolean) -> CachedStoryHeader?)? = null,
        history: ObservableHistoryStore = MemoryHistoryStore(),
        accounts: ObservableHackerNewsAccountRepository = MemoryAccounts(),
        settings: UserSettings = StoredUserSettings(MemoryKeyValueStore(), emptyFlow()),
        connectivity: ConnectivityService = AlwaysOnline,
        nowMillis: () -> Long = { 1_000L },
        hiddenPosts: com.simon.harmonichackernews.data.HiddenPostsStore? = null,
        rootRepository: HackerNewsRepository = UnusedHackerNewsRepository,
        actions: SavedItemActionUseCase = SavedItemActionUseCase(saved, { 0L },
            voteRequest = { _, _ -> error("Not used") },
            favoriteRequest = { _, _ -> error("Not used") }),
        startStoryCache: (StoryCacheRequest) -> Unit = {},
    ) = StoriesFeatureRuntime(
        scope = scope,
        sessionState = session,
        requests = requests,
        savedItems = saved,
        savedItemActions = actions,
        historyStore = history,
        accounts = accounts,
        connectivity = connectivity,
        userSettings = settings,
        loadContentFilters = { ContentFilters() },
        rootStoryResolver = CommentMasterResolver(rootRepository),
        nowMillis = nowMillis,
        loadCachedStoryHeader = header ?: { id, _ ->
            val story = Story("Loading...", id, false, false)
            if (hydrate(story)) JSONParser.prepareCachedStoryHeader(
                """{"id":$id,"title":"${story.title}"}""", id,
            ) else null
        },
        loadCachedStories = cached,
        startStoryCache = startStoryCache,
        cacheDispatcher = worker,
        hiddenPosts = hiddenPosts,
    )

    private class QueuedCacheDispatcher : CoroutineDispatcher() {
        private val tasks = ArrayDeque<Runnable>()
        var executing = false
            private set
        override fun dispatch(context: CoroutineContext, block: Runnable) { tasks.addLast(block) }
        fun runAll() {
            executing = true
            try { while (tasks.isNotEmpty()) tasks.removeFirst().run() }
            finally { executing = false }
        }
    }

    @Test
    fun featureRuntimeRetainsMainFeedAcrossSearchAndKeepsSearchResultsIsolated() = runTest {
        val session = StoriesSessionState()
        val savedItems = SavedItemsRepository(MemoryKeyValueStore())
        val requests = storyRequests(session, savedItems, backgroundScope)
        val runtime = StoriesFeatureRuntime(
            scope = backgroundScope,
            sessionState = session,
            requests = requests,
            savedItems = savedItems,
            savedItemActions = SavedItemActionUseCase(
                repository = savedItems,
                nowMillis = { 0L },
                voteRequest = { _, _ -> error("Not used") },
                favoriteRequest = { _, _ -> error("Not used") },
            ),
            historyStore = MemoryHistoryStore(),
            accounts = MemoryAccounts(),
            connectivity = AlwaysOnline,
            userSettings = StoredUserSettings(MemoryKeyValueStore(), emptyFlow()),
            loadContentFilters = { ContentFilters() },
            rootStoryResolver = CommentMasterResolver(UnusedHackerNewsRepository),
            nowMillis = { 1_000L },
            loadCachedStoryHeader = { _, _ -> null },
        )
        runtime.initialize(
            preferredTypeLabel = StoryType.TOP_STORIES.label,
            enabledAdditionalFrontpages = emptySet(),
            hasAccount = false,
            restoring = false,
        )
        runtime.mainStore.replace(listOf(Story("Retained", 42, true, false)))

        runtime.openSearch()
        runCurrent()
        assertTrue(runtime.searching)
        assertEquals(listOf(42), runtime.mainStories.map(Story::id))

        val retained = runtime.closeSearch()
        runCurrent()

        assertTrue(retained)
        assertFalse(runtime.searching)
        assertEquals(listOf(42), runtime.mainStories.map(Story::id))
        assertTrue(runtime.searchStories.isEmpty())
    }

    @Test
    fun feedRequestsReturnTheirResultDirectly() = runTest {
        val feedLoader = RecordingFeedLoader(StoryFeedResult.ItemIds(listOf(1, 2, 3)))
        val requests = StoryRequests(
            scope = backgroundScope,
            sessionState = StoriesSessionState(),
            algoliaRepository = UnusedAlgoliaRepository,
            hackerNewsRepository = UnusedHackerNewsRepository,
            hackerNewsApi = UnusedHackerNewsApi,
            userItemsLoader = UnusedUserItemsLoader,
            savedItemsRepository = SavedItemsRepository(MemoryKeyValueStore()),
            storyFeedLoader = feedLoader,
            readStoryIds = { emptyList() },
            isStoryRead = { false },
            hiddenStoryIds = { emptySet() },
        )
        val result = requests.loadFeed(StoryType.TOP_STORIES, frontDay = null)
        assertEquals(listOf(1, 2, 3), assertIs<StoryFeedResult.ItemIds>(result).ids)
        assertEquals(
            listOf(Pair<StoryType, String?>(StoryType.TOP_STORIES, null)),
            feedLoader.requests,
        )
    }

    @Test
    fun userItemSyncNormalizesAndPersistsItsSnapshotInCommonPresentation() = runTest {
        val keyValueStore = MemoryKeyValueStore()
        val savedItems = SavedItemsRepository(keyValueStore)
        val userItemsLoader = RecordingUserItemsLoader()
        val requests = StoryRequests(
            scope = backgroundScope,
            sessionState = StoriesSessionState(),
            algoliaRepository = UnusedAlgoliaRepository,
            hackerNewsRepository = UnusedHackerNewsRepository,
            hackerNewsApi = UnusedHackerNewsApi,
            userItemsLoader = userItemsLoader,
            savedItemsRepository = savedItems,
            storyFeedLoader = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList())),
            readStoryIds = { emptyList() },
            isStoryRead = { false },
            hiddenStoryIds = { emptySet() },
        )
        val effect = async { requests.effects.first() }
        runCurrent()

        requests.syncUserItems(
                source = SavedItemSource.UPVOTED,
                generation = 11,
                savedAtMillis = 123,
            )
        runCurrent()

        val synced = assertIs<StoryRequestEvent.UserItemsSynced>(effect.await())
        assertEquals(listOf(5, 3), synced.snapshot.itemIds)
        assertEquals(setOf(3), synced.snapshot.commentIds)
        assertEquals(synced.snapshot, savedItems.loadSnapshot(SavedItemSource.UPVOTED))
        assertEquals(listOf("upvoted" to true), userItemsLoader.requests)
    }

    @Test
    fun syncResponseFromAnEarlierAccountSessionCannotReplaceItsNewSnapshot() = runTest {
        for (switchBack in listOf(false, true)) {
            var account = "alice"
            val savedItems = SavedItemsRepository(MemoryKeyValueStore()).also { it.bindAccountScope { account } }
            val response = CompletableDeferred<HackerNewsUserItemsResult>()
            val requests = storyRequests(StoriesSessionState(), savedItems, backgroundScope,
                userItemsLoader = object : HackerNewsUserItemsLoader {
                    override suspend fun getUserItems(path: String, loginRequired: Boolean) = response.await()
                },
            )
            val effects = mutableListOf<StoryRequestEvent>()
            backgroundScope.launch { requests.effects.collect { effects += it } }
            requests.syncUserItems(SavedItemSource.FAVORITES, 1, 10)
            runCurrent()
            account = "bob"
            savedItems.refreshAccountScope()
            if (switchBack) account = "alice"
            savedItems.saveSnapshotAtomic(SavedItemSource.FAVORITES,
                SavedItemSnapshot(listOf(9), emptySet()), 20)
            response.complete(HackerNewsUserItemsResult.Success(HackerNewsUserItems(listOf(1), emptyList())))
            runCurrent()
            assertEquals(listOf(9), savedItems.loadSnapshot(SavedItemSource.FAVORITES).itemIds)
            assertEquals(emptyList(), effects)
        }
    }

    private class RecordingFeedLoader(
        private val result: StoryFeedResult,
    ) : StoryFeedLoader {
        val requests = mutableListOf<Pair<StoryType, String?>>()

        override suspend fun load(storyType: StoryType, frontDay: String?): StoryFeedResult {
            requests += storyType to frontDay
            return result
        }

        override suspend fun loadNextScrapedPage(
            storyType: StoryType,
            nextPageUrl: String,
        ): HackerNewsListPage = error("Not used")
    }

    private fun storyRequests(
        session: StoriesSessionState,
        savedItems: SavedItemsRepository,
        scope: CoroutineScope,
        feedLoader: StoryFeedLoader = RecordingFeedLoader(StoryFeedResult.ItemIds(emptyList())),
        api: HackerNewsApi = UnusedHackerNewsApi,
        userItemsLoader: HackerNewsUserItemsLoader = UnusedUserItemsLoader,
        algolia: AlgoliaRepository = UnusedAlgoliaRepository,
        savedSearchCache: SavedStorySearchCache? = null,
    ) = StoryRequests(
        scope = scope,
        sessionState = session,
        algoliaRepository = algolia,
        savedSearchCache = savedSearchCache,
        hackerNewsRepository = UnusedHackerNewsRepository,
        hackerNewsApi = api,
        userItemsLoader = userItemsLoader,
        savedItemsRepository = savedItems,
        storyFeedLoader = feedLoader,
        readStoryIds = { emptyList() },
        isStoryRead = { false },
        hiddenStoryIds = { emptySet() },
    )

    private class MemoryHistoryStore : ObservableHistoryStore {
        var loadCalls = 0
        private val items = mutableListOf<History>()
        private val mutableHistoryState = MutableStateFlow(HistoryStoreSnapshot())
        override val historyState: StateFlow<HistoryStoreSnapshot> = mutableHistoryState
        override fun initialize() = Unit
        override fun load(): List<History> = items.toList().also { loadCalls++ }
        override fun record(id: Int, createdAtMillis: Long) {
            items.removeAll { it.id == id }
            items += History(id, createdAtMillis, ReadSource.Opened)
            publish()
        }
        override fun remove(id: Int) {
            items.removeAll { it.id == id }
            publish()
        }
        override fun clear() {
            items.clear()
            publish()
        }
        override fun contains(id: Int) = items.any { it.id == id }
        override val size: Int get() = items.size
        override val changeVersion: Long get() = items.hashCode().toLong()
        override suspend fun recordScrolledPosts(ids: List<Int>, createdAtMillis: Long) {
            for (id in ids) if (!contains(id)) items += History(id, createdAtMillis, ReadSource.ScrolledPast)
            publish()
        }
        override suspend fun recordHistory(id: Int, createdAtMillis: Long): Boolean {
            val previousVersion = changeVersion
            record(id, createdAtMillis)
            return changeVersion != previousVersion
        }
        override suspend fun removeHistory(id: Int): Boolean {
            val previousVersion = changeVersion
            remove(id)
            return changeVersion != previousVersion
        }
        override suspend fun clearHistory() = clear()

        private fun publish() {
            mutableHistoryState.value = HistoryStoreSnapshot(load(), changeVersion)
        }
    }

    private class MemoryAccounts : ObservableHackerNewsAccountRepository {
        private val mutableAccount = MutableStateFlow<HackerNewsAccountState>(
            HackerNewsAccountState.LoggedOut,
        )
        override val accountState: StateFlow<HackerNewsAccountState> = mutableAccount
        override suspend fun saveAccount(account: HackerNewsAccount): Boolean {
            mutableAccount.value = HackerNewsAccountState.LoggedIn(account)
            return true
        }
        override suspend fun clearAccount(): Boolean {
            mutableAccount.value = HackerNewsAccountState.LoggedOut
            return true
        }
    }

    private object AlwaysOnline : ConnectivityService {
        override fun isOnline(): Boolean = true
        override fun isUnmetered(): Boolean = true
    }

    private object UnusedAlgoliaRepository : AlgoliaRepository {
        override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage =
            error("Not used")
        override suspend fun search(url: String): AlgoliaSearchPage = error("Not used")
        override suspend fun getItemJson(id: Int): String = error("Not used")
    }

    private object UnusedHackerNewsRepository : HackerNewsRepository {
        override suspend fun getStory(id: Int): Story? = error("Not used")
        override suspend fun getComment(id: Int): Comment? = error("Not used")
        override suspend fun getStoryIds(type: StoryType): List<Int> = error("Not used")
    }

    private object UnusedHackerNewsApi : HackerNewsApi {
        override suspend fun getItem(id: Int): HackerNewsItemDto? = error("Not used")
        override suspend fun getUser(username: String): HackerNewsUserDto? = error("Not used")
        override suspend fun getMaxItemId(): Int = error("Not used")
        override suspend fun getStoryIds(type: StoryType): List<Int> = error("Not used")
    }

    private object UnusedUserItemsLoader : HackerNewsUserItemsLoader {
        override suspend fun getUserItems(
            path: String,
            loginRequired: Boolean,
        ): HackerNewsUserItemsResult = error("Not used")
    }

    private class RecordingUserItemsLoader : HackerNewsUserItemsLoader {
        val requests = mutableListOf<Pair<String, Boolean>>()
        override suspend fun getUserItems(
            path: String,
            loginRequired: Boolean,
        ): HackerNewsUserItemsResult {
            requests += path to loginRequired
            return HackerNewsUserItemsResult.Success(
                HackerNewsUserItems(
                    itemIds = listOf(3, 5, 3),
                    commentIds = listOf(3, 3),
                ),
            )
        }
    }

    private class MemoryKeyValueStore : KeyValueStore {
        private val values = mutableMapOf<String, Any?>()
        override fun contains(key: String) = key in values
        override fun remove(key: String) { values.remove(key) }
        override fun getString(key: String, default: String?) = values[key] as? String ?: default
        override fun putString(key: String, value: String?) { values[key] = value }
        override fun getBoolean(key: String, default: Boolean) = values[key] as? Boolean ?: default
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun getInt(key: String, default: Int) = values[key] as? Int ?: default
        override fun putInt(key: String, value: Int) { values[key] = value }
        override fun getFloat(key: String, default: Float) = values[key] as? Float ?: default
        override fun putFloat(key: String, value: Float) { values[key] = value }
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String) = values[key] as? Set<String> ?: emptySet()
        override fun putStringSet(key: String, value: Set<String>?) { values[key] = value }
    }
}
