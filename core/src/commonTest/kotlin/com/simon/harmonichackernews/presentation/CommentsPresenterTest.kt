package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.network.AlgoliaSearchPage
import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.InMemoryStoryCacheFileStore
import com.simon.harmonichackernews.data.InMemoryStoryCacheMetadataStore
import com.simon.harmonichackernews.data.StoryCacheRepository
import kotlin.test.assertNotNull
import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.PollOption
import com.simon.harmonichackernews.data.SavedItemsRepository
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.AlgoliaRepository
import com.simon.harmonichackernews.network.AlgoliaSubmissionType
import com.simon.harmonichackernews.network.AlgoliaSubmissionsCursor
import com.simon.harmonichackernews.network.AlgoliaSubmissionsPage
import com.simon.harmonichackernews.network.AlgoliaCommentsParser
import com.simon.harmonichackernews.network.CommentThreadRepository
import com.simon.harmonichackernews.network.CommentsPreloadRepository
import com.simon.harmonichackernews.network.HackerNewsRepository
import com.simon.harmonichackernews.network.HackerNewsActionResult
import com.simon.harmonichackernews.network.HackerNewsModerationAction
import com.simon.harmonichackernews.network.HackerNewsVotingService
import com.simon.harmonichackernews.network.HttpStatusException
import com.simon.harmonichackernews.network.JSONParser
import com.simon.harmonichackernews.network.OfficialCommentThreadLoader
import com.simon.harmonichackernews.network.PollOptionsLoader
import com.simon.harmonichackernews.platform.CredentialBackedHackerNewsAccountRepository
import com.simon.harmonichackernews.platform.HackerNewsAccount
import com.simon.harmonichackernews.settings.KeyValueStore
import com.simon.harmonichackernews.settings.AiSummaryMode
import com.simon.harmonichackernews.settings.AiSummaryPreferenceKeys
import com.simon.harmonichackernews.settings.AiSummarySettingsRepository
import com.simon.harmonichackernews.settings.TestCredentialStore
import com.simon.harmonichackernews.settings.TestKeyValueStore
import com.simon.harmonichackernews.summary.LOCAL_SUMMARY_ARTICLE_TOO_SHORT
import com.simon.harmonichackernews.summary.SUMMARY_ARTICLE_HTTP_UNAUTHORIZED
import com.simon.harmonichackernews.summary.StorySummaryBackend
import com.simon.harmonichackernews.summary.StorySummaryEvent
import com.simon.harmonichackernews.summary.StorySummaryRuntime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertSame
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CommentsPresenterTest {
    @Test
    fun algoliaCacheRemainsReadableWhileOfficialCommentsLoad() = runTest {
        val response = """{"id":42,"title":"Cached","children":[{"id":7,"parent_id":42,"author":"alice","text":"Saved reply"}]}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
        val prepared = parser.prepare(response, listOf(7))
        for (offline in listOf(false, true)) {
            val liveStory = CompletableDeferred<Story?>()
            val official = object : HackerNewsRepository by UnusedHackerNewsRepository {
                override suspend fun getStory(id: Int): Story? = liveStory.await()
                override suspend fun getComment(id: Int) = Comment().also {
                    it.id = id
                    it.parent = 42
                    it.by = "alice"
                    it.text = "Live reply"
                }
            }
            val presenter = CommentsPresenter(
                backgroundScope, CommentsSessionState(),
                CommentThreadRepository(FakeAlgoliaRepository("{}"), official, parser),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
            )
            presenter.dispatch(CommentsAction.LoadThread(
                story = Story("Cached", 42, true, false), useAlgolia = false, filteredUsers = emptySet(),
                sorting = "Default", collapseTopLevel = false, previousResponse = response,
                restoreScrollFromCache = true, loadPreparedThread = { if (offline) null else prepared },
            ))
            runCurrent()
            assertEquals(listOf(7), presenter.state.value.thread.visibleComments.map { it.comment.id })
            assertEquals(CommentThreadCacheStatus.PROVISIONAL, presenter.state.value.cacheStatus)
            assertTrue(presenter.state.value.loadingOfficialBranches)

            if (offline) liveStory.completeExceptionally(IllegalStateException("Offline"))
            else liveStory.complete(Story("Live", 42, true, false).apply { kids = intArrayOf(7, 8) })
            runCurrent()
            assertFalse(presenter.state.value.loadingOfficialBranches)
            assertNull(presenter.state.value.failure)
            assertEquals(if (offline) CommentThreadCacheStatus.FALLBACK else CommentThreadCacheStatus.NONE,
                presenter.state.value.cacheStatus)
            assertEquals(if (offline) listOf(7) else listOf(7, 8),
                presenter.state.value.thread.visibleComments.map { it.comment.id })
        }
    }

    @Test
    fun officialProgressAndTargetedRetryPreserveReaderExpansionAndClearOnNavigation() = runTest {
        val releaseSecond = CompletableDeferred<Unit>()
        var recovered = false
        var includeThird = false
        val requested = mutableListOf<Int>()
        val official = object : HackerNewsRepository by UnusedHackerNewsRepository {
            override suspend fun getStory(id: Int) = Story("Thread", id, false, false).apply {
                kids = if (includeThird) intArrayOf(1, 2, 3) else intArrayOf(1, 2)
            }
            override suspend fun getComment(id: Int): Comment {
                requested += id
                if (id == 2) {
                    releaseSecond.await()
                    if (!recovered) error("unavailable")
                }
                return Comment().also {
                    it.id = id
                    it.by = "reader$id"
                    it.parent = if (id == 11) 1 else 42
                    if (id == 1) it.kidsIds = intArrayOf(11)
                }
            }
        }
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository("{}"), official),
            UnusedPollOptions, savedItemActions(), UnusedVotingService)
        val story = Story("Thread", 42, false, false)
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 42L }
        runtime.initialize(story, false, 2, "Default", false)
        presenter.dispatch(CommentsAction.LoadThread(story, false, emptySet(), "Default", true, null, false))
        runCurrent()
        assertEquals(listOf(1, 11), presenter.thread.state.value.allComments.drop(1).map { it.id })
        assertTrue(presenter.state.value.loadingOfficialBranches)
        assertEquals(CommentTargetResolution.None, runtime.consumeCommentTarget())
        presenter.dispatch(CommentsAction.ToggleExpanded(1))
        releaseSecond.complete(Unit)
        runCurrent()
        assertEquals(1, presenter.state.value.failedOfficialBranches)
        assertEquals(CommentTargetResolution.None, runtime.consumeCommentTarget())
        assertFalse(presenter.state.value.loadingOfficialBranches)
        assertTrue(presenter.thread.state.value.allComments.first { it.id == 1 }.expanded)
        recovered = true
        presenter.dispatch(CommentsAction.RetryOfficialBranches)
        presenter.dispatch(CommentsAction.RetryOfficialBranches)
        runCurrent()
        assertEquals(listOf(1, 11, 2), presenter.thread.state.value.allComments.drop(1).map { it.id })
        assertTrue(presenter.thread.state.value.allComments.first { it.id == 1 }.expanded)
        assertEquals(0, presenter.state.value.failedOfficialBranches)
        assertEquals(CommentTargetResolution.Found(2), runtime.consumeCommentTarget())
        assertEquals(2, requested.count { it == 2 })
        assertEquals(1, requested.count { it == 11 })
        recovered = false
        includeThird = true
        presenter.dispatch(CommentsAction.LoadThread(story, false, emptySet(), "Default", true, null, false))
        runCurrent()
        assertEquals(1, presenter.state.value.failedOfficialBranches)
        assertEquals(listOf(1, 11, 2, 3), presenter.thread.state.value.allComments.drop(1).map { it.id })
        presenter.dispatch(CommentsAction.LoadThread(story, false, setOf("reader2"), "Default", true, null, false))
        runCurrent()
        assertEquals(listOf(1, 11, 3), presenter.thread.state.value.allComments.drop(1).map { it.id })
        presenter.dispatch(CommentsAction.CancelThreadLoad)
        assertEquals(0, presenter.state.value.failedOfficialBranches)
        assertFalse(session.commentsLoaded)
        val before = requested.size
        presenter.dispatch(CommentsAction.RetryOfficialBranches)
        runCurrent()
        assertEquals(before, requested.size)
    }

    @Test
    fun unsuccessfulRecoveryCompletesAnUnchangedEmptyCacheWithoutStayingLoading() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val response = """{"id":42,"title":"Discussion","type":"story","children":[]}"""
        val official = object : HackerNewsRepository {
            override suspend fun getStory(id: Int): Story? = error("Unused")
            override suspend fun getStoryIds(type: StoryType): List<Int> = error("Unused")
            override suspend fun getComment(id: Int): Comment? = null
        }
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
            CommentThreadRepository(FakeAlgoliaRepository(response), official,
                AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher),
            UnusedPollOptions, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher)
        val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(7); descendants = 1 }
        presenter.thread.reset(story)
        presenter.dispatch(CommentsAction.LoadThread(story, true, emptySet(), "Default", false, response, false))
        runCurrent()
        assertTrue(presenter.state.value.loaded)
        assertNull(presenter.state.value.failure)
        assertEquals(0, story.descendants)
        assertNull(presenter.thread.findComment(7))
    }

    @Test
    fun missingRootRecoveryHandlesFreshReadyAndPendingPreloadsAndEmptyCaches() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        for (path in listOf("fresh", "ready", "pending", "raw-cache", "prepared-cache")) {
            val response = """{"id":42,"title":"Discussion","type":"story","children":[]}"""
            val network = CompletableDeferred<String>()
            val recovered = CompletableDeferred<Comment>()
            var requests = 0
            val source = object : AlgoliaRepository {
                override suspend fun getItemJson(id: Int) = network.await()
                override suspend fun search(url: String): AlgoliaSearchPage = error("Unused")
                override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage = error("Unused")
            }
            val official = object : HackerNewsRepository {
                override suspend fun getStory(id: Int): Story? = error("Known kids need no story fetch")
                override suspend fun getStoryIds(type: StoryType): List<Int> = error("Unused")
                override suspend fun getComment(id: Int): Comment {
                    requests++
                    assertEquals(7, id)
                    return recovered.await()
                }
            }
            val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
            val preloads = CommentsPreloadRepository(source, parser = parser, nowMillis = { 0L }, requestDispatcher = dispatcher)
            if (path != "pending") network.complete(response)
            if (path == "ready" || path == "pending") {
                backgroundScope.launch(dispatcher) { preloads.preload(42, listOf(7)) }
            }
            val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
                CommentThreadRepository(source, official, parser, preloads, requestDispatcher = dispatcher),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = dispatcher)
            val effects = mutableListOf<CommentsPresenterEffect.ThreadApplied>()
            backgroundScope.launch(dispatcher) {
                presenter.effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().collect { effects += it }
            }
            val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(7); descendants = 1 }
            presenter.thread.reset(story)
            presenter.dispatch(CommentsAction.LoadThread(story, true, emptySet(), "Default", false,
                previousResponse = response.takeIf { path == "raw-cache" }, restoreScrollFromCache = true,
                loadPreparedThread = { if (path == "prepared-cache") parser.prepare(response, listOf(7)) else null }))
            runCurrent()
            network.complete(response)
            runCurrent()
            assertEquals(1, requests, path)
            assertFalse(presenter.state.value.loaded, "Empty discussion must remain loading: $path")
            assertTrue(effects.none { it.networkCompleted }, path)
            assertEquals(1, story.descendants, "Do not broadcast a premature zero: $path")
            recovered.complete(Comment().apply { id = 7; parent = 42; by = "reader"; text = "Recovered" })
            runCurrent()
            assertTrue(presenter.state.value.loaded, path)
            assertEquals("Recovered", presenter.thread.findComment(7)?.text, path)
            assertEquals(1, story.descendants, path)
            val saved = assertNotNull(effects.last().responseToCache, path)
            assertEquals(listOf(7), parser.prepare(saved, listOf(7)).restore().comments.map { it.id }, path)
        }
    }

    @Test
    fun existingAlgoliaCommentsAppearWhileMissingRootIsLoading() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        for (preloaded in listOf(false, true)) {
            val recovered = CompletableDeferred<Comment>()
            val source = FakeAlgoliaRepository(sortingResponse)
            val official = object : HackerNewsRepository {
                override suspend fun getStory(id: Int): Story? = error("Unused")
                override suspend fun getStoryIds(type: StoryType): List<Int> = error("Unused")
                override suspend fun getComment(id: Int) = recovered.await()
            }
            val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
            val preloads = CommentsPreloadRepository(source, parser = parser, nowMillis = { 0L }, requestDispatcher = dispatcher)
            if (preloaded) preloads.preload(42, listOf(3, 1, 2))
            val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
                CommentThreadRepository(source, official, parser, preloads, requestDispatcher = dispatcher),
                UnusedPollOptions, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher)
            val effects = mutableListOf<CommentsPresenterEffect.ThreadApplied>()
            backgroundScope.launch(dispatcher) {
                presenter.effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().collect { effects += it }
            }
            val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(3, 1, 2) }
            presenter.thread.reset(story)
            presenter.dispatch(CommentsAction.LoadThread(story, true, emptySet(), "Default", false, null, true))
            runCurrent()
            assertTrue(presenter.state.value.loaded)
            assertNotNull(presenter.thread.findComment(1))
            assertNull(presenter.thread.findComment(3))
            presenter.dispatch(CommentsAction.ToggleExpanded(1))
            recovered.complete(Comment().apply { id = 3; parent = 42; by = "reader"; text = "Recovered" })
            runCurrent()
            assertEquals(listOf(0, 3, 1, 2), presenter.thread.allComments.map { it.id })
            assertTrue(presenter.thread.state.value.allComments.none { it.isNew }, "Initial recovery, preloaded=$preloaded")
            assertFalse(presenter.thread.findComment(1)!!.expanded)
            assertEquals(listOf(true, false), effects.map { it.restoreScroll }, "Recovery must not restore scroll twice")
        }
    }

    @Test
    fun cacheOnlyCreatesNewMarkersAfterCommentsWereViewedAndRefreshStillMarksArrivals() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        for (preparedCache in listOf(false, true)) {
            for (previouslyViewed in listOf(false, true)) {
                val cached = """{"id":42,"title":"Discussion","children":[{"id":1,"author":"alice","text":"Old"}]}"""
                val source = FakeAlgoliaRepository(sortingResponse)
                val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
                val cache = StoryCacheRepository(InMemoryStoryCacheFileStore(), InMemoryStoryCacheMetadataStore())
                cache.storeStory(42, cached, 1_000)
                if (previouslyViewed) cache.markCommentsViewed(42)
                val session = CommentsSessionState()
                val presenter = CommentsPresenter(backgroundScope, session,
                    CommentThreadRepository(source, UnusedHackerNewsRepository, parser, requestDispatcher = dispatcher),
                    UnusedPollOptions, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher)
                val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter,
                    nowMillis = { 2_000L },
                    hasViewedComments = cache::hasViewedComments,
                    markCommentsViewed = cache::markCommentsViewed,
                    loadCachedThread = { cache.loadStoryPayload(it) },
                    loadPreparedThread = { if (preparedCache) parser.prepare(cached, listOf(1, 2)) else null },
                    storeCachedThread = { id, response, summary -> cache.storeStory(id, response, 2_000, summary) })
                val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(1, 2) }
                runtime.initialize(story, false, -1, "Default", false)
                runtime.loadInitial(false)
                runCurrent()
                fun newIds() = presenter.thread.state.value.allComments.filter { it.isNew }.map { it.id }.toSet()
                assertEquals(if (previouslyViewed) setOf(2) else emptySet(), newIds(),
                    "prepared=$preparedCache, previouslyViewed=$previouslyViewed")
                assertTrue(cache.hasViewedComments(42), "Displaying comments records a visit")
                source.response = sortingResponse.replace("\"id\":2", "\"id\":3")
                story.kids = intArrayOf(1, 3)
                runtime.retry()
                runCurrent()
                assertTrue(3 in newIds(), "A later refresh must still mark arrivals")
            }
        }
    }

    @Test
    fun initialContentIsPreparedBeforePublicationButNotAgainOnRefresh() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val response = sortingResponse.replace("\"author\":", "\"parent_id\":42,\"author\":")
        val repository = CommentThreadRepository(FakeAlgoliaRepository(response),
            UnusedHackerNewsRepository, AlgoliaCommentsParser(parsingDispatcher = dispatcher),
            requestDispatcher = dispatcher)
        val ready = CompletableDeferred<Unit>()
        var preparations = 0
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(), repository,
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = dispatcher,
            prepareInitialContent = { thread ->
                preparations++
                assertTrue(thread.visibleComments.isNotEmpty())
                ready.await()
            })
        val story = Story("Discussion", 42, true, false)
        presenter.thread.reset(story)
        val action = CommentsAction.LoadThread(story, true, emptySet(), "Default", false, null, false)
        presenter.dispatch(action)
        runCurrent()
        assertEquals(1, preparations)
        assertFalse(presenter.state.value.loaded)
        assertNull(presenter.thread.findComment(1))
        assertNull(presenter.thread.findComment(2))
        ready.complete(Unit)
        runCurrent()
        assertTrue(presenter.state.value.loaded)
        assertTrue(presenter.thread.allComments.isNotEmpty())
        presenter.dispatch(action)
        runCurrent()
        assertEquals(1, preparations)
    }

    @Test
    fun refreshPreparationRebasesWhenExpansionAndSortChangeOnTheOwner() = runTest {
        val pending = ArrayDeque<Runnable>()
        val worker = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) { pending.addLast(block) }
        }
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val repository = CommentThreadRepository(FakeAlgoliaRepository(sortingResponse),
            UnusedHackerNewsRepository, AlgoliaCommentsParser(parsingDispatcher = dispatcher),
            requestDispatcher = dispatcher)
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(), repository,
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = worker)
        val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(1, 2) }
        presenter.thread.reset(story)
        presenter.thread.appendLoadedComments(story, listOf(Comment().apply {
            id = 1; by = "author"; text = "Before"; expanded = true
        }), "Default", false)
        presenter.dispatch(CommentsAction.LoadThread(story, true, emptySet(), "Default", false, null, false))
        runCurrent()
        assertEquals(1, pending.size)
        presenter.dispatch(CommentsAction.ToggleExpanded(1))
        presenter.dispatch(CommentsAction.SetSorting("Newest first"))
        pending.removeFirst().run()
        runCurrent()
        assertEquals("Before", presenter.thread.findComment(1)?.text)
        assertEquals(1, pending.size, "Stale preparation should rebase, not overwrite an interaction")
        pending.removeFirst().run()
        runCurrent()
        assertTrue(pending.isEmpty())
        assertFalse(presenter.thread.findComment(1)!!.expanded)
        assertEquals("Newest first", presenter.thread.state.value.sorting)
        assertEquals(listOf(0, 2, 1), presenter.thread.state.value.allComments.map { it.id })
        assertEquals(listOf(2), presenter.thread.state.value.allComments.filter { it.isNew }.map { it.id })
    }

    @Test
    fun httpCompletesBeforeCacheReadAndPublicationWithoutPublishingFreshCommentsEarly() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val source = FakeAlgoliaRepository(sortingResponse.replace("Discussion", "Fresh"))
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
        val repository = CommentThreadRepository(source, UnusedHackerNewsRepository, parser,
            requestDispatcher = dispatcher)
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(), repository,
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = dispatcher)
        val cacheRead = CompletableDeferred<Unit>()
        val cachePublication = CompletableDeferred<Unit>()
        val effects = mutableListOf<CommentsPresenterEffect.ThreadApplied>()
        backgroundScope.launch { presenter.effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().collect { effects += it } }
        val story = Story("Feed", 42, true, false).apply { kids = intArrayOf(2, 1) }
        presenter.dispatch(CommentsAction.LoadThread(
            story, true, emptySet(), "Default", false, null, true,
            loadPreviousResponse = { cacheRead.await(); sortingResponse },
            beforeApplyCachedResponse = { cachePublication.await() },
        ))
        runCurrent()
        assertEquals(1, source.itemRequests)
        assertTrue(effects.isEmpty())
        cacheRead.complete(Unit)
        runCurrent()
        assertTrue(effects.isEmpty())
        cachePublication.complete(Unit)
        runCurrent()
        assertEquals(listOf(false, true), effects.map { it.networkCompleted })
        assertTrue(effects.first().restoreScroll)
        assertEquals(listOf(0, 2, 1), presenter.thread.allComments.map { it.id })
        assertEquals("Fresh", story.title)
        assertEquals(1, source.itemRequests)
    }

    @Test
    fun releasingOpeningAfterHttpCompletesCancelsPendingCachePublication() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val source = FakeAlgoliaRepository(sortingResponse)
        val repository = CommentThreadRepository(source, UnusedHackerNewsRepository,
            AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher)
        val opening = repository.acquireAlgoliaRequest(42)
        assertEquals(sortingResponse, opening.await())
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(), repository,
            UnusedPollOptions, savedItemActions(), UnusedVotingService)
        val publication = CompletableDeferred<Unit>()
        val effects = mutableListOf<CommentsPresenterEffect>()
        backgroundScope.launch { presenter.effects.collect { effects += it } }
        val story = Story("Feed", 42, true, false).apply { kids = intArrayOf(1, 2) }
        presenter.dispatch(CommentsAction.LoadThread(
            story, true, emptySet(), "Default", false, sortingResponse, true,
            beforeApplyCachedResponse = { publication.await() }, openingRequest = opening,
        ))
        runCurrent()
        opening.close()
        publication.complete(Unit)
        runCurrent()
        assertTrue(effects.isEmpty())
        assertFalse(presenter.thread.hasLoadedComments)
        assertEquals(1, source.itemRequests)
        // A delayed destination callback cannot resurrect a navigation request already released.
        presenter.dispatch(CommentsAction.LoadThread(
            story, true, emptySet(), "Default", false, null, false, openingRequest = opening,
        ))
        runCurrent()
        assertEquals(1, source.itemRequests)
    }

    @Test
    fun pollsWithoutATitleHintLoadOnceAcrossLiveCachedAndPreloadedThreads() = runTest {
        val response = """{"id":42,"title":"Choose","type":"poll","options":[9,8],
            "children":[{"id":7,"text":"Reply"}]}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
        for (source in listOf("live", "raw", "prepared", "empty", "header", "preload")) {
            val network = CompletableDeferred<String>()
            var requests = 0
            val algolia = object : AlgoliaRepository by FakeAlgoliaRepository(response) {
                override suspend fun getItemJson(id: Int): String {
                    requests++
                    return network.await()
                }
            }
            val preloads = CommentsPreloadRepository(algolia, parser = parser, nowMillis = { 0L }, requestDispatcher = dispatcher)
            if (source == "preload") {
                network.complete(response)
                preloads.preload(42, listOf(7))
            }
            val session = CommentsSessionState()
            val options = RecordingPollOptions()
            val presenter = CommentsPresenter(
                backgroundScope, session,
                CommentThreadRepository(algolia, RecordingHackerNewsRepository(), parser, preloads, dispatcher),
                options, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher,
            )
            val runtime = CommentsFeatureRuntime(
                backgroundScope, session, presenter,
                loadCachedThread = {
                    when (source) {
                        "empty" -> """{"id":42,"title":"Choose","options":[9,8],"children":[]}"""
                        "raw" -> response
                        else -> null
                    }
                },
                loadPreparedThread = { if (source == "prepared") parser.prepare(response, listOf(7)) else null },
                loadCachedStoryHeader = {
                    if (source == "header") JSONParser.prepareCachedStoryHeader(parser.prepare(response).summaryJson, 42)
                    else null
                },
                nowMillis = { 0L },
            )
            val title = if (source == "preload" || source == "header") "Poll: Choose" else "Choose"
            val story = Story(title, 42, true, false)
            if (source != "header") story.kids = intArrayOf(7)
            runtime.initialize(story, false, -1, "Default", false)
            runtime.loadInitial(false)
            runCurrent()
            if (source == "live") assertTrue(options.loads.isEmpty())
            else assertEquals(listOf(listOf(9, 8)), options.loads, source)
            network.complete(response)
            runCurrent()
            assertEquals(1, requests, source)
            assertEquals(0, options.lookups, source)
            assertEquals(listOf(listOf(9, 8)), options.loads, source)
            assertEquals(listOf(9, 8), story.pollOptions?.map { it.id }, source)
            assertEquals(listOf(90, 80), story.pollOptions?.map { it.points }, source)
            runtime.dispose()
        }
    }

    @Test
    fun firstPollIdsWinEvenWhenDiscoveryAndThreadCompleteInOppositeOrders() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        for (discoveryFirst in listOf(true, false)) {
            val network = CompletableDeferred<String>()
            val discovery = CompletableDeferred<IntArray>()
            var lookupFinished = false
            val options = RecordingPollOptions {
                try {
                    discovery.await()
                } catch (_: kotlinx.coroutines.CancellationException) {
                    // Model a transport completing even after the competing source won.
                    intArrayOf(11)
                } finally {
                    lookupFinished = true
                }
            }
            val algolia = object : AlgoliaRepository by FakeAlgoliaRepository("") {
                override suspend fun getItemJson(id: Int) = network.await()
            }
            val session = CommentsSessionState()
            val presenter = CommentsPresenter(
                backgroundScope, session, CommentThreadRepository(algolia, RecordingHackerNewsRepository(),
                    AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher),
                options, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher,
            )
            val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 0L }
            val story = Story("Poll: Choose", 42, true, false)
            runtime.initialize(story, false, -1, "Default", false)
            runtime.loadInitial(false)
            runCurrent()
            assertEquals(1, options.lookups)
            if (discoveryFirst) {
                discovery.complete(intArrayOf(9, 8))
                runCurrent()
                assertEquals(listOf(listOf(9, 8)), options.loads)
            }
            network.complete("""{"id":42,"title":"Choose","type":"poll","options":[8,9],"children":[{"id":7,"text":"Reply"}]}""")
            runCurrent()
            assertTrue(lookupFinished)
            val expected = if (discoveryFirst) listOf(9, 8) else listOf(8, 9)
            assertEquals(expected, story.pollOptionIds?.toList())
            assertEquals(listOf(expected), options.loads)
            runtime.retry()
            runCurrent()
            assertEquals(listOf(expected, expected), options.loads)
            assertEquals(1, options.lookups)
            runtime.dispose()
        }
    }

    @Test
    fun typedPollWithInvalidOptionsFallsBackButOrdinaryStoryDoesNotProbe() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        for (type in listOf("poll", "story")) {
            val algolia = FakeAlgoliaRepository("""{"id":42,"title":"Choose","type":"$type","options":[8,0]}""")
            val options = RecordingPollOptions { intArrayOf(9, 8) }
            val session = CommentsSessionState()
            val presenter = CommentsPresenter(
                backgroundScope, session, CommentThreadRepository(algolia, UnusedHackerNewsRepository,
                    AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher),
                options, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher,
            )
            val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 0L }
            runtime.initialize(Story("Choose", 42, true, false), false, -1, "Default", false)
            runtime.loadInitial(false)
            runCurrent()
            assertEquals(if (type == "poll") 1 else 0, options.lookups)
            assertEquals(if (type == "poll") listOf(listOf(9, 8)) else emptyList(), options.loads)
            runtime.dispose()
        }
    }

    @Test
    fun pollRefreshRetriesFailedOptionsAndUpdatesPreviouslyLoadedCounts() = runTest {
        var loads = 0
        val options = object : PollOptionsLoader {
            override suspend fun findOptionIds(storyId: Int) = intArrayOf(7)
            override fun placeholders(optionIds: IntArray) = listOf(PollOption().apply { id = 7 })
            override fun loadOptions(optionIds: IntArray) = flow {
                loads++
                emit(PollOption().apply {
                    id = 7
                    loaded = loads > 1
                    loadFailed = loads == 1
                    text = "Option"
                    points = loads * 10
                })
            }
        }
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
            CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
            options, savedItemActions(), UnusedVotingService)
        val story = Story("Poll: choose", 42, true, false).apply { pollOptionIds = intArrayOf(7) }
        presenter.dispatch(CommentsAction.LoadPollOptions(story))
        runCurrent()
        assertTrue(story.pollOptions!!.single().loadFailed)
        presenter.dispatch(CommentsAction.LoadPollOptions(story))
        runCurrent()
        assertEquals(1, loads)
        for (expected in listOf(20, 30)) {
            presenter.dispatch(CommentsAction.LoadPollOptions(story, forceRefresh = true))
            runCurrent()
            val option = story.pollOptions!!.single()
            assertTrue(option.loaded)
            assertFalse(option.loadFailed)
            assertEquals(expected, option.points)
        }
    }

    @Test
    fun selectedSortSurvivesBothNetworkProvidersCompleting() = runTest {
        for (useAlgolia in listOf(false, true)) {
            val release = CompletableDeferred<Unit>()
            val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(1, 2) }
            val official = object : HackerNewsRepository {
                override suspend fun getStory(id: Int): Story { release.await(); return story }
                override suspend fun getComment(id: Int) = Comment().apply {
                    this.id = id; by = "author"; text = "Comment $id"; time = id
                }
                override suspend fun getStoryIds(type: StoryType) = emptyList<Int>()
            }
            val algolia = object : AlgoliaRepository by FakeAlgoliaRepository("{}") {
                override suspend fun getItemJson(id: Int): String { release.await(); return sortingResponse }
            }
            val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
                CommentThreadRepository(algolia, official,
                    AlgoliaCommentsParser(parsingDispatcher = UnconfinedTestDispatcher(testScheduler)), requestDispatcher = UnconfinedTestDispatcher(testScheduler)), UnusedPollOptions,
                savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = UnconfinedTestDispatcher(testScheduler))
            presenter.dispatch(CommentsAction.ResetThread(story, Comment(), "Default"))
            presenter.dispatch(CommentsAction.LoadThread(story, useAlgolia, emptySet(), "Default", false, null, false))
            runCurrent()
            presenter.dispatch(CommentsAction.SetSorting("Newest first"))
            release.complete(Unit)
            runCurrent()
            assertEquals("Newest first", presenter.thread.state.value.sorting)
            assertEquals(listOf(0, 2, 1), presenter.thread.allComments.map { it.id })
            presenter.dispatch(CommentsAction.CancelThreadLoad)
        }
    }

    @Test
    fun sortChangedAfterCachedPreparationIsAppliedWhenTheSnapshotCommits() = runTest {
        val prepared = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val algolia = object : AlgoliaRepository by FakeAlgoliaRepository("{}") {
            override suspend fun getItemJson(id: Int): String = kotlinx.coroutines.awaitCancellation()
        }
        val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(1, 2) }
        val presenter = CommentsPresenter(backgroundScope, CommentsSessionState(),
            CommentThreadRepository(algolia, UnusedHackerNewsRepository,
                AlgoliaCommentsParser(parsingDispatcher = UnconfinedTestDispatcher(testScheduler)), requestDispatcher = UnconfinedTestDispatcher(testScheduler)), UnusedPollOptions,
            savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = UnconfinedTestDispatcher(testScheduler))
        presenter.dispatch(CommentsAction.ResetThread(story, Comment(), "Default"))
        presenter.dispatch(CommentsAction.LoadThread(story, true, emptySet(), "Default", false,
            sortingResponse, false, beforeApplyCachedResponse = { prepared.complete(Unit); release.await() }))
        runCurrent()
        assertTrue(prepared.isCompleted)
        presenter.dispatch(CommentsAction.SetSorting("Newest first"))
        release.complete(Unit)
        runCurrent()
        assertEquals("Newest first", presenter.thread.state.value.sorting)
        assertEquals(listOf(0, 2, 1), presenter.thread.allComments.map { it.id })
        presenter.dispatch(CommentsAction.CancelThreadLoad)
    }

    private val sortingResponse = """{"id":42,"title":"Discussion","children":[{"id":1,"author":"alice","text":"First","created_at_i":1},{"id":2,"author":"bob","text":"Second","created_at_i":2}]}"""

    @Test
    fun firstThreadIsReadyWhileCachePersistenceIsStillSuspended() = runTest {
        val response = """{"id":42,"title":"Fresh","children":[{"id":7,"author":"alice","text":"Hello"}]}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher,
            sourceDigest = { error("No cache comparison exists on first display") })
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository(response), UnusedHackerNewsRepository, parser, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = dispatcher,
        )
        val cacheStarted = CompletableDeferred<Unit>()
        val allowCacheWrite = CompletableDeferred<Unit>()
        val cacheFinished = CompletableDeferred<Unit>()
        val repository = StoryCacheRepository(
            InMemoryStoryCacheFileStore(),
            InMemoryStoryCacheMetadataStore(),
        )
        val runtime = CommentsFeatureRuntime(
            backgroundScope, session, presenter,
            storeCachedThread = { id, payload, summary ->
                assertEquals("", assertNotNull(summary?.preparedThread).sourceDigest)
                cacheStarted.complete(Unit)
                allowCacheWrite.await()
                assertTrue(repository.storeStory(id, payload, 1_000, summary))
                cacheFinished.complete(Unit)
            },
            nowMillis = { 0L },
        )
        val effects = mutableListOf<CommentsFeatureEffect.ThreadReady>()
        backgroundScope.launch {
            runtime.effects.filterIsInstance<CommentsFeatureEffect.ThreadReady>().collect { effects += it }
        }
        val story = Story("Fresh", 42, true, false).apply { kids = intArrayOf(7) }
        runtime.initialize(story, false, -1, "Default", restoring = false)
        runCurrent()
        presenter.dispatch(CommentsAction.LoadThread(
            story = story, useAlgolia = true, filteredUsers = emptySet(), sorting = "Default",
            collapseTopLevel = false, previousResponse = null, restoreScrollFromCache = false,
        ))
        runCurrent()
        assertTrue(cacheStarted.isCompleted)
        assertFalse(cacheFinished.isCompleted)
        assertEquals(1, effects.size)
        assertEquals("Hello", runtime.allComments.last().text)
        assertTrue(presenter.state.value.loaded)
        assertNull(repository.loadPreparedThread(42))
        allowCacheWrite.complete(Unit)
        runCurrent()
        assertTrue(cacheFinished.isCompleted)
        assertEquals(64, assertNotNull(repository.loadPreparedThread(42)).sourceDigest.length)
    }

    @Test
    fun cachedOpeningStaysQuietOfflineButManualRefreshReportsFailureUntilRecovery() = runTest {
        for (preparedCache in listOf(false, true)) {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
            val response = """{"id":42,"title":"Cached","children":[{"id":7,"text":"Saved comment"}]}"""
            var network = CompletableDeferred<String>()
            val algolia = object : AlgoliaRepository {
                override suspend fun getItemJson(id: Int): String = network.await()
                override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage = error("Unused")
                override suspend fun search(url: String): AlgoliaSearchPage = error("Unused")
            }
            val session = CommentsSessionState()
            val repository = CommentThreadRepository(algolia, RecordingHackerNewsRepository(), parser, requestDispatcher = dispatcher)
            val presenter = CommentsPresenter(
                backgroundScope, session, repository, UnusedPollOptions, savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = dispatcher,
            )
            val runtime = CommentsFeatureRuntime(
                backgroundScope, session, presenter,
                loadCachedThread = { response },
                loadPreparedThread = { if (preparedCache) parser.prepare(response, listOf(7)) else null },
                nowMillis = { 100L },
            )
            runtime.initialize(Story("Cached", 42, true, false), false, -1, "Default", false)
            runtime.loadInitial(restoreScrollFromCache = false)
            runCurrent()
            assertEquals(CommentThreadCacheStatus.PROVISIONAL, presenter.state.value.cacheStatus)
            network.completeExceptionally(IllegalStateException("Offline"))
            runCurrent()
            assertNull(presenter.state.value.failure)
            assertTrue(presenter.state.value.showingCached)
            assertEquals(CommentThreadCacheStatus.FALLBACK, session.cacheStatus)
            assertEquals(listOf(7), presenter.thread.state.value.allComments.drop(1).map { it.id })

            network = CompletableDeferred()
            runtime.retry()
            runCurrent()
            assertTrue(presenter.state.value.refreshing)
            assertEquals(CommentThreadCacheStatus.FALLBACK, presenter.state.value.cacheStatus)
            network.completeExceptionally(IllegalStateException("Still offline"))
            runCurrent()
            assertEquals(StoryLoadFailure.GENERAL, presenter.state.value.failure)
            assertTrue(presenter.state.value.showingCached)
            assertFalse(presenter.state.value.refreshing)

            network = CompletableDeferred()
            runtime.retry()
            runCurrent()
            network.complete(response)
            runCurrent()
            assertNull(presenter.state.value.failure)
            assertFalse(presenter.state.value.showingCached)
            assertEquals(CommentThreadCacheStatus.NONE, session.cacheStatus)
            runtime.dispose()
        }
    }

    @Test
    fun offlineOpeningWithoutUsableCacheStillReportsFailure() = runTest {
        for (cachedResponse in listOf(null, "invalid cache")) {
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val algolia = object : AlgoliaRepository {
                override suspend fun getItemJson(id: Int): String = error("Offline")
                override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage = error("Unused")
                override suspend fun search(url: String): AlgoliaSearchPage = error("Unused")
            }
            val presenter = CommentsPresenter(
                backgroundScope, CommentsSessionState(),
                CommentThreadRepository(algolia, UnusedHackerNewsRepository, AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = dispatcher,
            )
            presenter.dispatch(CommentsAction.LoadThread(
                Story("Uncached", 42, true, false), true, emptySet(), "Default", false, cachedResponse, false,
            ))
            runCurrent()
            assertEquals(StoryLoadFailure.GENERAL, presenter.state.value.failure)
            assertFalse(presenter.state.value.showingCached)
        }
    }

    @Test
    fun preparedCacheDisplaysOfflineWithCurrentFiltersWithoutReadingRawJson() = runTest {
        val response = """{"id":42,"title":"Cached","children":[
            {"id":7,"author":"blocked","text":"One","extra_field":true},{"id":8,"text":"Two"}
        ]}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val prepared = AlgoliaCommentsParser(parsingDispatcher = dispatcher).prepare(response, listOf(8, 7))
        // A fresh decode would reject extra_field. An unchanged network response must reuse the
        // already prepared content before reaching the decoder, including through the presenter.
        val parser = AlgoliaCommentsParser(Json { ignoreUnknownKeys = false }, dispatcher)
        val network = CompletableDeferred<String>()
        val algolia = object : AlgoliaRepository {
            override suspend fun getItemJson(id: Int): String = network.await()
            override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage = error("Unused")
            override suspend fun search(url: String): AlgoliaSearchPage = error("Unused")
        }
        val source = RecordingHackerNewsRepository()
        val presenter = CommentsPresenter(
            backgroundScope, CommentsSessionState(), CommentThreadRepository(algolia, source, parser, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = dispatcher,
        )
        val effects = mutableListOf<CommentsPresenterEffect.ThreadApplied>()
        backgroundScope.launch { presenter.effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().collect { effects += it } }
        presenter.dispatch(CommentsAction.LoadThread(
            story = Story("Cached", 42, true, false), useAlgolia = true,
            filteredUsers = setOf("blocked"), sorting = "Default", collapseTopLevel = false,
            previousResponse = null, restoreScrollFromCache = true,
            loadPreviousResponse = { error("A valid prepared cache must not read raw JSON") },
            loadPreparedThread = { prepared },
        ))
        runCurrent()
        assertTrue(presenter.state.value.loaded)
        assertEquals(listOf(8), presenter.thread.state.value.allComments.drop(1).map { it.id })
        assertTrue(presenter.state.value.showingCached)
        assertFalse(network.isCompleted)
        assertEquals(0, source.storyRequests)
        assertTrue(effects.single().restoreScroll)
        network.complete(response)
        runCurrent()
        assertNull(presenter.state.value.failure)
        assertFalse(effects.last().contentApplied)
        assertFalse(presenter.state.value.showingCached)
        assertTrue(effects.last().networkCompleted)
        assertEquals(0, source.storyRequests)
    }

    @Test
    fun loadedAlgoliaStoryRestoresCachedRankingBeforeLoadingComments() = runTest {
        val response = """{"id":42,"title":"Old cached title","points":1,"children":[
            {"id":7,"text":"One"},{"id":8,"text":"Two"}
        ]}"""
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
        val summary = assertNotNull(parser.parse(response, listOf(8, 7)).cacheSummary).encode(42)
        for (initialKids in listOf(null, intArrayOf())) {
            val session = CommentsSessionState()
            val source = RecordingHackerNewsRepository()
            val presenter = CommentsPresenter(
                backgroundScope, session,
                CommentThreadRepository(FakeAlgoliaRepository(response), source, parser, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = dispatcher,
            )
            val headerReady = CompletableDeferred<Unit>()
            val presentationReady = CompletableDeferred<Unit>()
            val runtime = CommentsFeatureRuntime(
                backgroundScope, session, presenter,
                loadCachedStoryHeader = { headerReady.await(); JSONParser.prepareCachedStoryHeader(summary, it) },
                awaitInitialPresentation = { presentationReady.await() },
                loadCachedThread = { presentationReady.await(); response },
                nowMillis = { 0L },
            )
            val story = Story("Fresh Algolia title", 42, true, false).apply {
                kids = initialKids
                score = 100
                descendants = 3
            }
            val appliedOrders = mutableListOf<List<Int>>()
            backgroundScope.launch {
                presenter.effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().collect {
                    appliedOrders += presenter.thread.state.value.allComments.drop(1).map { it.id }
                }
            }
            runCurrent()
            runtime.initialize(story, false, -1, "Default", restoring = false)
            assertEquals(initialKids?.toList(), story.kids?.toList())
            runtime.loadInitial(restoreScrollFromCache = false)
            runCurrent()
            assertFalse(presenter.state.value.loaded)
            headerReady.complete(Unit)
            runCurrent()
            assertEquals(listOf(8, 7), story.kids?.toList())
            assertEquals("Fresh Algolia title", story.title)
            assertEquals(100, story.score)
            assertEquals(3, story.descendants)
            presentationReady.complete(Unit)
            runCurrent()
            assertTrue(presenter.state.value.loaded)
            assertTrue(appliedOrders.isNotEmpty())
            assertTrue(appliedOrders.all { it == listOf(8, 7) })
            assertEquals(0, source.storyRequests)
        }
    }

    @Test
    fun delayedHeaderRestoresOfflineLinkControlsWithoutBlockingInitialization() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository),
            UnusedPollOptions, savedItemActions(), UnusedVotingService)
        val ready = CompletableDeferred<Unit>()
        var reads = 0
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter,
            userSettings = com.simon.harmonichackernews.settings.StoredUserSettings(TestKeyValueStore(), flowOf()),
            loadCachedStoryHeader = { id ->
                reads++
                ready.await()
                JSONParser.prepareCachedStoryHeader(
                    """{"id":42,"title":"Offline header","url":"https://example.com/article","kids":[8,7]}""", id)
            }, nowMillis = { 0L })
        runtime.updatePresentationCapabilities(CommentsPresentationCapabilities(false, false))
        val story = Story().apply { id = 42 }
        runtime.initialize(story, false, -1, "Default", restoring = false)
        assertEquals(0, reads)
        assertFalse(story.loaded)
        assertFalse(runtime.canSwitchStoryView(42))
        runCurrent()
        assertEquals(1, reads)
        assertFalse(story.loaded)
        ready.complete(Unit)
        runCurrent()
        assertEquals("Offline header", story.title)
        assertEquals("https://example.com/article", story.url)
        assertTrue(story.loaded)
        assertTrue(runtime.canSwitchStoryView(42))
        assertEquals(listOf(8, 7), story.kids?.toList())
    }

    @Test
    fun abandonedHeaderCannotOverwriteReopenedOrRefreshedStories() = runTest {
        for (action in listOf("reopen", "refresh", "dispose")) {
            val session = CommentsSessionState()
            val dispatcher = UnconfinedTestDispatcher(testScheduler)
            val presenter = CommentsPresenter(backgroundScope, session,
                CommentThreadRepository(FakeAlgoliaRepository(sortingResponse), UnusedHackerNewsRepository,
                    AlgoliaCommentsParser(parsingDispatcher = dispatcher), requestDispatcher = dispatcher),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
                threadPreparationDispatcher = dispatcher)
            val ready = CompletableDeferred<Unit>()
            var cancelled = false
            val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter,
                loadCachedStoryHeader = { id ->
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { ready.await() }
                        JSONParser.prepareCachedStoryHeader("""{"id":42,"title":"Obsolete","kids":[9]}""", id)
                    } finally {
                        cancelled = !kotlinx.coroutines.currentCoroutineContext().isActive
                    }
                }, nowMillis = { 0L })
            val old = Story("Initial", 42, false, false).apply { kids = intArrayOf(2, 1) }
            runtime.initialize(old, false, -1, "Default", restoring = false)
            runtime.loadInitial(false)
            runCurrent()
            val current = Story("Reopened", 42, true, false).apply { kids = intArrayOf(1, 2) }
            when (action) {
                "reopen" -> runtime.initialize(current, false, -1, "Default", restoring = false)
                "refresh" -> runtime.retry()
                else -> runtime.dispose()
            }
            runCurrent()
            ready.complete(Unit)
            runCurrent()
            assertTrue(cancelled)
            assertEquals(if (action == "refresh") "Discussion" else "Initial", old.title)
            assertEquals("Reopened", current.title)
            assertEquals(listOf(1, 2), current.kids?.toList())
            assertFalse(runtime.story?.title == "Obsolete")
            runtime.dispose()
        }
    }

    @Test
    fun cachedOrderingRestorationPreservesLiveOrderAndHandlesUnavailableSummaries() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
        )
        var summary: String? = """{"id":42,"title":"Cached","kids":[8,7]}"""
        var cacheReads = 0
        val runtime = CommentsFeatureRuntime(
            backgroundScope, session, presenter,
            loadCachedStoryHeader = {
                cacheReads++
                JSONParser.prepareCachedStoryHeader(summary, it)
            },
            nowMillis = { 0L },
        )
        val live = Story("Live", 42, true, false).apply { kids = intArrayOf(7, 8, 9) }
        runtime.initialize(live, false, -1, "Default", restoring = false)
        assertEquals(0, cacheReads)
        assertEquals(listOf(7, 8, 9), live.kids?.toList())

        val placeholder = Story().apply { id = 42 }
        runtime.initialize(placeholder, false, -1, "Default", restoring = false)
        assertFalse(placeholder.loaded)
        runCurrent()
        assertTrue(placeholder.loaded)
        assertEquals("Cached", placeholder.title)
        assertEquals(listOf(8, 7), placeholder.kids?.toList())

        for (unavailable in listOf(null, "broken json", """{"id":42,"title":"Legacy"}""")) {
            summary = unavailable
            val story = Story("Live", 42, true, false)
            runtime.initialize(story, false, -1, "Default", restoring = false)
            runCurrent()
            assertEquals(null, story.kids)
            assertEquals("Live", story.title)
            assertTrue(story.loaded)
        }
    }

    @Test
    fun manualRefreshUsesLiveRankingAndKeepsLoadingAlgoliaWhenRankingIsUnavailable() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val algolia = FakeAlgoliaRepository(sortingResponse)
        val parser = AlgoliaCommentsParser(parsingDispatcher = dispatcher)
        val preloads = CommentsPreloadRepository(algolia, parser = parser, nowMillis = { 0L }, requestDispatcher = dispatcher)
        var rankingRequests = 0
        val official = object : HackerNewsRepository by UnusedHackerNewsRepository {
            override suspend fun getTopLevelCommentIds(id: Int): List<Int> {
                assertEquals(42, id)
                rankingRequests++
                if (rankingRequests > 1) error("Ranking unavailable")
                return listOf(2, 1)
            }
        }
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope, session, CommentThreadRepository(algolia, official, parser, preloads, dispatcher),
            UnusedPollOptions, savedItemActions(), UnusedVotingService, threadPreparationDispatcher = dispatcher,
        )
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter, nowMillis = { 0L })
        val story = Story("Discussion", 42, true, false).apply { kids = intArrayOf(1, 2) }
        runtime.initialize(story, false, -1, "Default", false)
        runtime.loadInitial(false)
        runCurrent()
        fun displayedIds() = runtime.allComments.drop(1).map { it.id }
        assertEquals(listOf(1, 2), displayedIds())
        assertEquals(0, rankingRequests)

        preloads.preload(42, listOf(1, 2))
        val requestsBeforeRefresh = algolia.itemRequests
        runtime.handleHeaderAction(CommentsHeaderAction.REFRESH)
        runCurrent()
        assertEquals(requestsBeforeRefresh + 1, algolia.itemRequests)
        assertEquals(1, rankingRequests)
        assertEquals(listOf(2, 1), displayedIds())
        assertEquals(listOf(2, 1), story.kids?.toList())

        algolia.response = sortingResponse.replace("Second", "Updated")
        runtime.handleHeaderAction(CommentsHeaderAction.REFRESH)
        runCurrent()
        assertEquals(2, rankingRequests)
        assertEquals(listOf(2, 1), displayedIds())
        assertEquals("Updated", presenter.thread.findComment(2)?.text)
        assertNull(runtime.state.failure)
    }

    @Test
    fun cachedThreadDisplaysBeforeRankingAndIdenticalNetworkJsonStillReordersIt() = runTest {
        val response = """{"id":42,"title":"Cached","children":[
            {"id":7,"text":"One"},{"id":8,"text":"Two"}
        ]}"""
        val ranking = CompletableDeferred<Story?>()
        val source = object : HackerNewsRepository {
            override suspend fun getStory(id: Int): Story? = ranking.await()
            override suspend fun getComment(id: Int): Comment? = error("Not used")
            override suspend fun getStoryIds(type: StoryType): List<Int> = error("Not used")
        }
        val presenter = CommentsPresenter(
            backgroundScope, CommentsSessionState(),
            CommentThreadRepository(
                FakeAlgoliaRepository(response), source,
                AlgoliaCommentsParser(parsingDispatcher = UnconfinedTestDispatcher(testScheduler)), requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
            threadPreparationDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val effects = mutableListOf<CommentsPresenterEffect>()
        backgroundScope.launch { presenter.effects.collect { effects += it } }
        val story = Story("Loading", 42, false, false)
        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story, useAlgolia = true, filteredUsers = emptySet(), sorting = "default",
                collapseTopLevel = false, previousResponse = response, restoreScrollFromCache = true,
            ),
        )
        runCurrent()
        assertEquals(listOf(7, 8), presenter.thread.state.value.allComments.drop(1).map { it.id })
        assertTrue(presenter.state.value.loaded)
        assertFalse(ranking.isCompleted)
        assertFalse(effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().single().networkCompleted)

        ranking.complete(Story().apply { id = 42; kids = intArrayOf(8, 7) })
        runCurrent()
        assertEquals(listOf(8, 7), presenter.thread.state.value.allComments.drop(1).map { it.id })
        assertEquals(listOf(8, 7), story.kids?.toList())
        val applied = effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().last()
        assertTrue(applied.networkCompleted)
        assertTrue(applied.contentApplied)
        assertEquals(response, applied.responseToCache)
        assertEquals(listOf(8, 7), applied.cacheSummary?.topLevelCommentIds)
    }

    @Test
    fun localTooShortFailureRequestsPageTextOnlyOnce() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val settings = AiSummarySettingsRepository(
            TestKeyValueStore(
                mapOf(
                    AiSummaryPreferenceKeys.ENABLED to true,
                    AiSummaryPreferenceKeys.MODE to AiSummaryMode.LOCAL.storedValue,
                ),
            ),
            TestCredentialStore(),
            flowOf(),
        )
        var attempts = 0
        val tooShortBackend = StorySummaryBackend {
            flow {
                attempts++
                emit(StorySummaryEvent.Failure(LOCAL_SUMMARY_ARTICLE_TOO_SHORT))
            }
        }
        val runtime = CommentsFeatureRuntime(
            scope = backgroundScope,
            sessionState = session,
            presenter = presenter,
            summarySettings = settings,
            localSummaryAvailable = { true },
            summaryRuntime = StorySummaryRuntime(backgroundScope, tooShortBackend, tooShortBackend),
            canLoadArticleTextOnDemand = true,
            nowMillis = { 0L },
        )
        val story = Story().apply {
            id = 1
            url = "https://example.com/article"
            isLink = true
        }
        runtime.initialize(story, false, -1, "Default", restoring = false)
        val effects = mutableListOf<CommentsFeatureEffect>()
        backgroundScope.launch { runtime.effects.collect(effects::add) }
        runCurrent()

        runtime.startSummary(null)
        runCurrent()

        assertTrue(runtime.summaryLoading)
        assertEquals(null, story.aiSummaryText)
        assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })

        runtime.startSummary("text extracted from the loaded WebView")
        runCurrent()

        assertFalse(runtime.summaryLoading)
        assertEquals(2, attempts)
        assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })
    }

    @Test
    fun extractionFailuresRecoverThroughBrowserOnceWithoutRetryingProviderFailures() = runTest {
        val optedOut = "Article returned after disabling AI"
        for (mode in AiSummaryMode.entries) for (recovered in listOf("Article loaded after browser verification.", optedOut, null,
            "Vercel Security Checkpoint: We're verifying your browser")) for (isExtraction in listOf(true, false)) {
            val session = CommentsSessionState()
            val presenter = CommentsPresenter(backgroundScope, session,
                CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository,
                    requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
                UnusedPollOptions, savedItemActions(), UnusedVotingService)
            val settings = AiSummarySettingsRepository(TestKeyValueStore(mapOf(
                AiSummaryPreferenceKeys.ENABLED to true, AiSummaryPreferenceKeys.MODE to mode.storedValue)),
                TestCredentialStore(), flowOf())
            val inputs = mutableListOf<com.simon.harmonichackernews.summary.StorySummaryInput>()
            val backend = StorySummaryBackend { input -> flow {
                inputs += input
                if (input.hasArticleText) {
                    emit(StorySummaryEvent.SourceInput(input.articleText!!))
                    emit(StorySummaryEvent.Success("Recovered summary"))
                } else emit(StorySummaryEvent.Failure(if (isExtraction)
                    "Extraction failed: Article returned HTTP 429" else "Provider returned HTTP 429"))
            } }
            val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter,
                summarySettings = settings, localSummaryAvailable = { true },
                summaryRuntime = StorySummaryRuntime(backgroundScope, backend, backend),
                canLoadArticleTextOnDemand = true, nowMillis = { 0L })
            val story = Story().apply { id = 1; url = "https://example.com/verification"; isLink = true }
            runtime.initialize(story, false, -1, "Default", restoring = false)
            val effects = mutableListOf<CommentsFeatureEffect>()
            backgroundScope.launch { runtime.effects.collect(effects::add) }
            runCurrent()
            runtime.startSummary(null)
            runCurrent()
            if (!isExtraction) {
                assertFalse(runtime.summaryLoading)
                assertEquals(0, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })
                assertEquals(1, inputs.size)
            } else {
                assertTrue(runtime.summaryLoading)
                assertEquals(null, story.aiSummaryText)
                assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })
                val generation = assertNotNull(runtime.summaryPageTextRetryGeneration)
                if (recovered == optedOut) settings.setEnabled(false)
                runtime.completeSummaryPageTextRetry(generation, recovered)
                runCurrent()
                assertFalse(runtime.summaryLoading)
                if (WebContentPageText.isReady(recovered) && recovered != optedOut) {
                    assertEquals(2, inputs.size)
                    assertEquals(recovered, inputs.last().articleText)
                    assertEquals("Recovered summary", story.aiSummaryText)
                } else {
                    assertEquals(1, inputs.size, "A failed or interstitial browser read must not repeat HTTP extraction or AI submission")
                    assertTrue(story.aiSummaryText.orEmpty().contains("HTTP 429"))
                }
                val attempts = inputs.size
                runtime.completeSummaryPageTextRetry(generation, "Late duplicate browser response")
                runCurrent()
                assertEquals(attempts, inputs.size)
                assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })
            }
            runtime.dispose()
        }
    }

    @Test
    fun localHttp401ExtractionFailureRequestsPageTextOnlyOnce() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val settings = AiSummarySettingsRepository(
            TestKeyValueStore(
                mapOf(
                    AiSummaryPreferenceKeys.ENABLED to true,
                    AiSummaryPreferenceKeys.MODE to AiSummaryMode.LOCAL.storedValue,
                ),
            ),
            TestCredentialStore(),
            flowOf(),
        )
        var attempts = 0
        val unauthorizedBackend = StorySummaryBackend {
            flow {
                attempts++
                emit(StorySummaryEvent.Failure(SUMMARY_ARTICLE_HTTP_UNAUTHORIZED))
            }
        }
        val runtime = CommentsFeatureRuntime(
            scope = backgroundScope,
            sessionState = session,
            presenter = presenter,
            summarySettings = settings,
            localSummaryAvailable = { true },
            summaryRuntime = StorySummaryRuntime(
                backgroundScope,
                unauthorizedBackend,
                unauthorizedBackend,
            ),
            canLoadArticleTextOnDemand = true,
            nowMillis = { 0L },
        )
        val story = Story().apply {
            id = 1
            url = "https://example.com/requires-browser"
            isLink = true
        }
        runtime.initialize(story, false, -1, "Default", restoring = false)
        val effects = mutableListOf<CommentsFeatureEffect>()
        backgroundScope.launch { runtime.effects.collect(effects::add) }
        runCurrent()

        runtime.startSummary(null)
        runCurrent()

        assertTrue(runtime.summaryLoading)
        assertEquals(null, story.aiSummaryText)
        assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })

        runtime.startSummary("text extracted from the loaded WebView")
        runCurrent()

        assertFalse(runtime.summaryLoading)
        assertEquals(2, attempts)
        assertEquals(1, effects.count { it == CommentsFeatureEffect.RequestSummaryPageTextRetry })
    }

    @Test
    fun bookmarkTogglePublishesSavedItemStateChange() = runTest {
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val initialState = presenter.state.value

        presenter.dispatch(CommentsAction.ToggleBookmark(42))

        assertTrue(presenter.savedItemState.isBookmarked(42))
        assertEquals(initialState.savedItemRevision + 1L, presenter.state.value.savedItemRevision)

        presenter.dispatch(CommentsAction.ToggleBookmark(42))

        assertFalse(presenter.savedItemState.isBookmarked(42))
        assertEquals(initialState.savedItemRevision + 2L, presenter.state.value.savedItemRevision)
    }

    @Test
    fun scrollPositionIntentUpdatesSessionWithoutPublishingCommentsState() = runTest {
        val session = CommentsSessionState()
        val story = Story("Shared", 42, true, false)
        session.story = story
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 123L }
        val store = CommentsFeatureStore(backgroundScope, runtime)
        val initialState = store.state.value
        val emissions = mutableListOf<CommentsState>()
        val collection = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            store.state.collect(emissions::add)
        }
        runCurrent()

        // Make a rebuilt snapshot observably different so this test catches an accidental publish,
        // rather than relying on StateFlow to conflate equal state values.
        story.title = "Changed behind the published snapshot"
        store.accept(CommentsIntent.RecordScrollPosition(commentId = 7, offset = 24))
        runCurrent()

        assertSame(initialState, store.state.value)
        assertEquals(1, emissions.size)
        assertTrue(session.scrollProgress.initialized)
        assertEquals(story.id, session.scrollProgress.storyId)
        assertEquals(7, session.scrollProgress.topCommentId)
        assertEquals(-24, session.scrollProgress.topCommentOffset)
        collection.cancel()
    }

    @Test
    fun commentsStartWarmsOnlyOpeningAuthorsAndRowsShareTheirRequests() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository),
            UnusedPollOptions, savedItemActions(), UnusedVotingService,
        )
        val requests = mutableListOf<String>()
        val gate = CompletableDeferred<Unit>()
        val tracker = NewAccountTracker(
            loader = { name ->
                requests += name
                gate.await()
                UserProfileData(name, 1_000L, 0, "")
            },
            nowMillis = { 2_000_000L },
        )
        val runtime = CommentsFeatureRuntime(
            backgroundScope, session, presenter,
            userSettings = com.simon.harmonichackernews.settings.StoredUserSettings(TestKeyValueStore(), flowOf()),
        ) { 2_000_000L }
        runtime.updatePresentationCapabilities(CommentsPresentationCapabilities(false, false))
        val store = CommentsFeatureStore(backgroundScope, runtime, newAccounts = tracker)
        val story = Story("Shared", 42, true, false)
        store.start(story, showWebsite = false, scrollToCommentId = -1, restoring = false, restoredSorting = null)
        runCurrent()
        assertTrue(requests.isEmpty())
        val comments = listOf("a", "b", "c", "d", "e", "f").mapIndexed { index, author ->
            Comment().apply { id = index + 1; parent = story.id; by = author; text = "comment" }
        }
        runtime.thread.appendLoadedComments(story, comments, "Default", false)
        runCurrent()
        assertEquals(listOf("a", "b", "c", "d", "e"), requests)
        val visible = async { tracker.resolve("a") }
        val scrolled = async { tracker.resolve("f") }
        runCurrent()
        assertEquals(5, requests.size, "the sixth author waits for a permit")
        gate.complete(Unit)
        assertEquals(true, visible.await())
        assertEquals(true, scrolled.await())
        assertEquals(listOf("a", "b", "c", "d", "e", "f"), requests)
        assertEquals(true, tracker.cached("e"))
        comments.first().by = "changed"
        runtime.thread.appendLoadedComments(story, comments, "Default", false)
        runCurrent()
        assertEquals(6, requests.size, "later thread updates do not trigger another prefetch")
    }

    @Test
    fun openingAuthorsRespectBadgePreferenceAndCommentAgeBeforeDeduplication() = runTest {
        val nowSeconds = 1_800_000_000
        val cutoff = nowSeconds - NewAccountPolicy.WINDOW_SECONDS.toInt()
        for (enabled in listOf(false, true)) {
            val session = CommentsSessionState()
            val presenter = CommentsPresenter(
                backgroundScope, session,
                CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
            )
            val settings = TestKeyValueStore(mapOf(
                com.simon.harmonichackernews.settings.UserPreferenceKeys.SHOW_NEW_ACCOUNT_BADGES to enabled,
            ))
            val runtime = CommentsFeatureRuntime(
                backgroundScope, session, presenter,
                userSettings = com.simon.harmonichackernews.settings.StoredUserSettings(settings, flowOf()),
            ) { nowSeconds * 1_000L }
            runtime.updatePresentationCapabilities(CommentsPresentationCapabilities(false, false))
            val requests = mutableListOf<String>()
            val tracker = NewAccountTracker(
                loader = { name -> requests += name; null },
                nowMillis = { nowSeconds * 1_000L },
            )
            val store = CommentsFeatureStore(backgroundScope, runtime, newAccounts = tracker)
            val story = Story("Shared", 42, true, false)
            store.start(story, false, -1, false, null)
            val comments = listOf("old" to cutoff - 1, "boundary" to cutoff, "both" to cutoff,
                "both" to cutoff + 1, "recent" to nowSeconds).mapIndexed { index, (author, timestamp) ->
                Comment().apply { id = index + 1; parent = story.id; by = author; time = timestamp; text = "comment" }
            }
            runtime.thread.appendLoadedComments(story, comments, "Default", false)
            runCurrent()
            assertEquals(if (enabled) listOf("both", "recent") else emptyList(), requests)
        }
    }

    @Test
    fun firstStorySnapshotContainsRestoredCardAndRefreshPublishesNewDetails() = runTest {
        val session = CommentsSessionState()
        val story = Story("Shared", 42, true, false)
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val store = CommentsFeatureStore(
            backgroundScope,
            CommentsFeatureRuntime(backgroundScope, session, presenter, restoreRichPreview = {
                it.arxivInfo = com.simon.harmonichackernews.data.ArxivInfo(arxivAbstract = "Cached")
            }) { 123L },
        )

        store.start(story, showWebsite = false, scrollToCommentId = -1, restoring = false, restoredSorting = null)
        assertEquals("Cached", store.state.value.story?.arxivInfo?.arxivAbstract)
        assertFalse(store.state.value.story!!.linkPreviewLoading)

        story.arxivInfo = story.arxivInfo!!.copy(arxivAbstract = "Updated")
        store.refreshStoryPresentation()

        assertEquals("Updated", store.state.value.story?.arxivInfo?.arxivAbstract)
    }

    @Test
    fun featureRuntimeOwnsInitializationSearchAndPlatformDecisionRouting() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 123L }
        val story = Story("Shared", 42, true, false)
        runtime.initialize(story, showWebsite = true, scrollToCommentId = 7, "new", false)

        assertEquals(story, runtime.story)
        assertEquals("new", runtime.thread.state.value.sorting)
        assertTrue(session.showWebsite)
        assertEquals(7, session.scrollToCommentId)

        runtime.setSearchQuery("kotlin")
        assertEquals("kotlin", runtime.thread.state.value.searchQuery)

        val effect = async {
            runtime.effects.filterIsInstance<CommentsFeatureEffect.Platform>().first()
        }
        runCurrent()
        runtime.handleHeaderAction(CommentsHeaderAction.REPLY)
        assertIs<CommentsPlatformEffect.RequestLogin>(effect.await().effect)
    }

    @Test
    fun featureRuntimeConsumesRouteTargetAndRestoresPortableThreadProgress() = runTest {
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 123L }
        val story = Story("Shared", 42, true, false)
        val parent = Comment().also {
            it.id = 7
            it.parent = story.id
            it.expanded = false
        }
        val child = Comment().also {
            it.id = 8
            it.parent = parent.id
        }
        runtime.initialize(story, false, child.id, "new", false)
        runtime.thread.appendLoadedComments(story, listOf(parent, child), "new", false)

        assertEquals(CommentTargetResolution.Found(child.id), runtime.consumeCommentTarget())
        assertTrue(parent.expanded)
        assertEquals(-1, session.scrollToCommentId)

        session.scrollProgress.apply {
            initialized = true
            storyId = story.id
            topCommentId = child.id
            topCommentOffset = -24
            collapsedIDs += parent.id
        }
        val restoration = runtime.restoreScrollProgress()

        assertEquals(CommentsScrollRestoration(child.id, -24), restoration)
        assertFalse(parent.expanded)
    }

    @Test
    fun algoliaLoadAppliesThreadStateBeforeEmittingPlatformWork() = runTest {
        val response = """
            {
              "id": 42,
              "title": "Shared comments",
              "points": 10,
              "author": "simon",
              "type": "story",
              "children": [
                {"id": 7, "parent_id": 42, "author": "alice", "text": "Hello"}
              ]
            }
        """.trimIndent()
        val repository = CommentThreadRepository(
            algoliaRepository = FakeAlgoliaRepository(response),
            hackerNewsRepository = UnusedHackerNewsRepository,
            algoliaCommentsParser = AlgoliaCommentsParser(
                parsingDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            requestDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val session = CommentsSessionState()
        val story = Story("Loading", 42, false, false)
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            repository,
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val effect = async { presenter.effects.first() }
        runCurrent()

        presenter.dispatch(CommentsAction.BeginThreadLoad(nowMillis = 100))
        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = true,
                filteredUsers = emptySet(),
                sorting = "default",
                collapseTopLevel = false,
                previousResponse = null,
                restoreScrollFromCache = false,
            ),
        )
        val applied = assertIs<CommentsPresenterEffect.ThreadApplied>(effect.await())

        assertEquals("Shared comments", story.title)
        assertEquals(listOf(7), presenter.thread.state.value.allComments.drop(1).map { it.comment.id })
        assertTrue(presenter.state.value.loaded)
        assertEquals(null, presenter.state.value.failure)
        assertTrue(applied.contentApplied)
        assertTrue(applied.networkCompleted)
        assertEquals(response, applied.responseToCache)
        assertNotNull(applied.cacheSummary)
        assertTrue(applied.broadcastStoryUpdate)
    }

    @Test
    fun cachedResponseLookupRunsInsideTheCancellableThreadLoadJob() = runTest {
        val response = """
            {
              "id": 42,
              "title": "Cached comments",
              "points": 10,
              "author": "simon",
              "type": "story",
              "children": [
                {"id": 7, "parent_id": 42, "author": "alice", "text": "Ready"}
              ]
            }
        """.trimIndent()
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository(response),
                hackerNewsRepository = UnusedHackerNewsRepository,
                algoliaCommentsParser = AlgoliaCommentsParser(
                    parsingDispatcher = UnconfinedTestDispatcher(testScheduler),
                ),
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val story = Story("Loading", 42, false, false)
        var cacheReads = 0
        val effect = async { presenter.effects.first() }
        runCurrent()

        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = true,
                filteredUsers = emptySet(),
                sorting = "default",
                collapseTopLevel = false,
                previousResponse = null,
                restoreScrollFromCache = true,
                loadPreviousResponse = {
                    cacheReads++
                    response
                },
            ),
        )
        assertEquals(0, cacheReads)

        val applied = assertIs<CommentsPresenterEffect.ThreadApplied>(effect.await())

        assertEquals(1, cacheReads)
        assertFalse(applied.networkCompleted)
        assertTrue(applied.restoreScroll)
        assertEquals("Cached comments", story.title)
    }

    @Test
    fun algoliaFallbackStateIsPublishedBeforeOfficialApiCompletes() = runTest {
        val officialStory = CompletableDeferred<Story?>()
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = object : AlgoliaRepository {
                    override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage =
                        error("Not used")

                    override suspend fun search(url: String): AlgoliaSearchPage = error("Not used")

                    override suspend fun getItemJson(id: Int): String =
                        throw HttpStatusException(503, "Unavailable", "https://hn.algolia.com")
                },
                hackerNewsRepository = object : HackerNewsRepository {
                    override suspend fun getStory(id: Int): Story? = officialStory.await()
                    override suspend fun getComment(id: Int): Comment? = error("Not used")
                    override suspend fun getStoryIds(type: StoryType): List<Int> = error("Not used")
                },
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val story = Story("Loading", 42, false, false)

        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = true,
                filteredUsers = emptySet(),
                sorting = "default",
                collapseTopLevel = false,
                previousResponse = null,
                restoreScrollFromCache = false,
            ),
        )
        runCurrent()

        assertTrue(presenter.state.value.usingOfficialApiFallback)
        assertFalse(presenter.state.value.loaded)

        officialStory.complete(Story("Official", 42, false, false))
        runCurrent()

        assertTrue(presenter.state.value.usingOfficialApiFallback)
        assertTrue(presenter.state.value.loaded)
    }

    @Test
    fun cachedThreadAppearsWhileItsPreloadIsStillDownloading() = runTest {
        for ((usePreparedCache, changedResponse) in listOf(false, true).flatMap { prepared ->
            listOf(false, true).map { changed -> prepared to changed }
        }) {
            val response = """{"id":42,"title":"Cached","type":"story","children":[{"id":7,"author":"alice","text":"Ready"}]}"""
            val liveResponse = if (changedResponse) {
                """{"id":42,"title":"Updated","points":25,"type":"story","children":[{"id":7,"author":"alice","text":"Ready"},{"id":8,"author":"bob","text":"New reply"}]}"""
            } else response
            val networkResponse = CompletableDeferred<String>()
            var networkRequests = 0
            val source = object : AlgoliaRepository {
                override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage = error("Unused")
                override suspend fun search(url: String): AlgoliaSearchPage = error("Unused")
                override suspend fun getItemJson(id: Int): String {
                    networkRequests++
                    return networkResponse.await()
                }
            }
            val parser = AlgoliaCommentsParser(parsingDispatcher = UnconfinedTestDispatcher(testScheduler))
            val preloads = CommentsPreloadRepository(algolia = source, parser = parser, nowMillis = { 0L }, requestDispatcher = UnconfinedTestDispatcher(testScheduler))
            backgroundScope.launch { preloads.preload(42, listOf(7)) }
            runCurrent()
            val presenter = CommentsPresenter(
                backgroundScope, CommentsSessionState(),
                CommentThreadRepository(source, UnusedHackerNewsRepository, parser, preloads, requestDispatcher = UnconfinedTestDispatcher(testScheduler)),
                UnusedPollOptions, savedItemActions(), UnusedVotingService,
            )
            val effects = mutableListOf<CommentsPresenterEffect>()
            backgroundScope.launch { presenter.effects.collect { effects += it } }
            val story = Story("Feed title", 42, true, false).also { it.kids = intArrayOf(7) }
            presenter.dispatch(
                CommentsAction.LoadThread(
                    story = story, useAlgolia = true, filteredUsers = emptySet(), sorting = "default",
                    collapseTopLevel = false, previousResponse = if (usePreparedCache) null else response,
                    loadPreparedThread = { if (usePreparedCache) parser.prepare(response, listOf(7)) else null },
                    restoreScrollFromCache = true,
                ),
            )
            runCurrent()
            assertEquals("Cached", story.title)
            assertEquals(listOf(7), presenter.thread.state.value.allComments.drop(1).map { it.id })
            assertTrue(effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().single().restoreScroll)
            assertFalse(effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().single().broadcastStoryUpdate)
            assertFalse(networkResponse.isCompleted)

            networkResponse.complete(liveResponse)
            runCurrent()
            assertEquals(1, networkRequests)
            val completed = effects.filterIsInstance<CommentsPresenterEffect.ThreadApplied>().last()
            assertTrue(completed.networkCompleted)
            assertEquals(changedResponse, completed.contentApplied)
            assertTrue(completed.broadcastStoryUpdate)
            assertEquals(if (changedResponse) "Updated" else "Cached", story.title)
            assertEquals(if (changedResponse) 25 else 0, story.score)
            assertEquals(if (changedResponse) 2 else 1, story.descendants)
        }
    }

    @Test
    fun preparedAlgoliaThreadOpensWithoutASecondNetworkRequest() = runTest {
        val response = """
            {
              "id": 42,
              "title": "Prepared comments",
              "points": 10,
              "author": "simon",
              "type": "story",
              "children": [
                {"id": 7, "parent_id": 42, "author": "alice", "text": "Ready"}
              ]
            }
        """.trimIndent()
        val source = FakeAlgoliaRepository(response)
        val parser = AlgoliaCommentsParser(
            parsingDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val preloads = CommentsPreloadRepository(
            algolia = source,
            parser = parser,
            nowMillis = { 100L },
            requestDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        preloads.preload(42, listOf(7))
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = source,
                hackerNewsRepository = UnusedHackerNewsRepository,
                algoliaCommentsParser = parser,
                preloads = preloads,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val story = Story("Loading", 42, false, false).also { it.kids = intArrayOf(7) }
        val effect = async { presenter.effects.first() }
        runCurrent()

        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = true,
                filteredUsers = emptySet(),
                sorting = "default",
                collapseTopLevel = false,
                previousResponse = null,
                restoreScrollFromCache = false,
            ),
        )
        val applied = assertIs<CommentsPresenterEffect.ThreadApplied>(effect.await())

        assertEquals(1, source.itemRequests)
        assertEquals("Prepared comments", story.title)
        assertEquals(listOf(7), presenter.thread.state.value.allComments.drop(1).map { it.comment.id })
        assertTrue(applied.networkCompleted)
        assertEquals(null, applied.responseToCache)
        assertTrue(applied.broadcastStoryUpdate)
    }

    @Test
    fun preparedOfficialThreadOpensWithoutASecondNetworkRequest() = runTest {
        val official = RecordingHackerNewsRepository()
        val source = FakeAlgoliaRepository("{}")
        val preloads = CommentsPreloadRepository(
            algolia = source,
            official = OfficialCommentThreadLoader(official),
            nowMillis = { 100L },
            requestDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        preloads.preloadOfficial(42, listOf(7))
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = source,
                hackerNewsRepository = official,
                preloads = preloads,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val story = Story("Loading", 42, false, false).also { it.kids = intArrayOf(7) }
        val effect = async { presenter.effects.first() }
        runCurrent()

        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = false,
                filteredUsers = emptySet(),
                sorting = "default",
                collapseTopLevel = false,
                previousResponse = null,
                restoreScrollFromCache = false,
            ),
        )
        val applied = assertIs<CommentsPresenterEffect.ThreadApplied>(effect.await())

        assertEquals(1, official.storyRequests)
        assertEquals(listOf(7), official.commentRequests)
        assertEquals("Official discussion", story.title)
        assertEquals(listOf(7), presenter.thread.state.value.allComments.drop(1).map { it.comment.id })
        assertTrue(applied.networkCompleted)
        assertFalse(applied.usedOfficialFallback)
        assertTrue(applied.broadcastStoryUpdate)
    }

    @Test
    fun knownPollOptionsAreLoadedAndAppliedInCommonPresentation() = runTest {
        val repository = CommentThreadRepository(
            algoliaRepository = FakeAlgoliaRepository("{}"),
            hackerNewsRepository = UnusedHackerNewsRepository,
            requestDispatcher = UnconfinedTestDispatcher(testScheduler),
        )
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            repository,
            FakePollOptions,
            savedItemActions(),
            UnusedVotingService,
        )
        val story = Story("Poll: choose", 42, true, false).also {
            it.pollOptionIds = intArrayOf(7)
        }
        val effect = async { presenter.effects.first() }
        runCurrent()

        presenter.dispatch(CommentsAction.LoadPollOptions(story))
        val changed = assertIs<CommentsPresenterEffect.PollOptionsChanged>(effect.await())

        assertEquals(42, changed.storyId)
        val option = story.pollOptions?.single()
        assertEquals(7, option?.id)
        assertEquals("Kotlin", option?.text)
        assertEquals(12, option?.points)
        assertTrue(option?.loaded == true)
    }

    @Test
    fun storyVoteTransactionAndLoadingStateAreOwnedByPresenter() = runTest {
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(HackerNewsActionResult.Success()),
            UnusedVotingService,
        )
        val effects = async { presenter.effects.take(2).toList() }
        runCurrent()

        presenter.dispatch(CommentsAction.ToggleStoryVote(itemId = 42, isComment = false))
        assertTrue(presenter.state.value.storyVoteLoading)
        runCurrent()

        assertIs<CommentsPresenterEffect.SavedItemActionStarted>(effects.await()[0])
        assertIs<CommentsPresenterEffect.SavedItemActionCompleted>(effects.await()[1])
        assertTrue(presenter.savedItemState.isUpvoted(42, false))
        assertEquals(false, presenter.state.value.storyVoteLoading)
    }

    @Test
    fun moderationReportsTheOutcomeWithoutTouchingSavedItems() = runTest {
        var requests = 0
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(HackerNewsActionResult.Success()),
            UnusedVotingService,
            itemModeration = ItemModerationUseCase { itemId, _ ->
                requests++
                HackerNewsActionResult.Success(itemId)
            },
        )
        val effects = async { presenter.effects.take(1).toList() }
        runCurrent()

        presenter.dispatch(CommentsAction.ModerateItem(42, HackerNewsModerationAction.FLAG))
        runCurrent()

        val completed = assertIs<CommentsPresenterEffect.ModerationCompleted>(effects.await().single())
        assertEquals(42, completed.itemId)
        assertEquals(HackerNewsModerationAction.FLAG, completed.moderationAction)
        assertIs<HackerNewsActionResult.Success>(completed.result)
        assertEquals(1, requests)
        assertEquals(0L, presenter.state.value.savedItemRevision)
    }

    @Test
    fun moderationFailuresAreReportedToTheHost() = runTest {
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(HackerNewsActionResult.Success()),
            UnusedVotingService,
            itemModeration = ItemModerationUseCase { _, _ ->
                HackerNewsActionResult.Failure("Vouch unavailable")
            },
        )
        val effects = async { presenter.effects.take(1).toList() }
        runCurrent()

        presenter.dispatch(CommentsAction.ModerateItem(7, HackerNewsModerationAction.VOUCH))
        runCurrent()

        val completed = assertIs<CommentsPresenterEffect.ModerationCompleted>(effects.await().single())
        assertEquals("Vouch unavailable", assertIs<HackerNewsActionResult.Failure>(completed.result).summary)
    }

    @Test
    fun hostsWithoutModerationWiringIgnoreTheIntent() = runTest {
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(HackerNewsActionResult.Success()),
            UnusedVotingService,
        )
        val emitted = mutableListOf<CommentsPresenterEffect>()
        backgroundScope.launch { presenter.effects.toList(emitted) }
        runCurrent()

        presenter.dispatch(CommentsAction.ModerateItem(42, HackerNewsModerationAction.FLAG))
        runCurrent()

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun failedOptimisticStartClearsLoadingAndAllowsRetry() = runTest {
        val store = MemoryKeyValueStore(failWrites = true)
        val actions = SavedItemActionUseCase(
            repository = SavedItemsRepository(store),
            nowMillis = { 0L },
            voteRequest = { _, _ -> HackerNewsActionResult.Success() },
            favoriteRequest = { _, _ -> HackerNewsActionResult.Success() },
        )
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            actions,
            UnusedVotingService,
        )
        val effects = async { presenter.effects.take(4).toList() }
        runCurrent()

        presenter.dispatch(CommentsAction.ToggleStoryVote(itemId = 42, isComment = false))
        runCurrent()
        assertFalse(presenter.state.value.storyVoteLoading)
        store.failWrites = false

        presenter.dispatch(CommentsAction.ToggleStoryVote(itemId = 42, isComment = false))
        runCurrent()

        val emitted = effects.await()
        assertIs<CommentsPresenterEffect.SavedItemActionStartFailed>(emitted[1])
        assertIs<CommentsPresenterEffect.SavedItemActionCompleted>(emitted[3])
        assertTrue(actions.isUpvoted(42, false))
        assertFalse(presenter.state.value.storyVoteLoading)
    }

    @Test
    fun directReplyVotesCheckTheParentForHeadersAndThreadRows() = runTest {
        val accounts = CredentialBackedHackerNewsAccountRepository(TestCredentialStore(), UnconfinedTestDispatcher(testScheduler))
        val session = CommentsSessionState()
        val votes = mutableListOf<Pair<Int, String>>()
        val actions = SavedItemActionUseCase(
            repository = SavedItemsRepository(MemoryKeyValueStore()),
            nowMillis = { 0L },
            voteRequest = { id, direction ->
                votes += id to direction
                HackerNewsActionResult.Success()
            },
            favoriteRequest = { _, _ -> error("unexpected favorite") },
        )
        val presenter = CommentsPresenter(backgroundScope, session,
            CommentThreadRepository(FakeAlgoliaRepository("{}"), UnusedHackerNewsRepository),
            UnusedPollOptions, actions, UnusedVotingService)
        val requests = mutableListOf<Int>()
        val parentResponse = CompletableDeferred<Story>()
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter, accounts = accounts,
            loadCachedStoryHeader = { id ->
                if (id == 99) JSONParser.prepareCachedStoryHeader(
                    """{"id":99,"type":"comment","author":"other"}""", id,
                ) else null
            },
            loadCommentParent = {
                requests += it
                if (it == 98) error("Offline")
                parentResponse.await()
            }, nowMillis = { 0L })
        val reply = Story("Comment", 102, true, false).apply {
            isComment = true
            by = "alex"
            parentId = 101
            rootStoryId = 42
        }
        runtime.initialize(reply, false, 0, "Default", false)
        runCurrent()
        assertTrue(requests.isEmpty())
        accounts.saveAccount(HackerNewsAccount("reader", "test"))
        runtime.configure(true, true, emptySet(), false)
        runCurrent()
        assertFalse(runtime.canDownvoteHeader)
        runtime.handleHeaderAction(CommentsHeaderAction.DOWNVOTE)
        parentResponse.complete(Story("Parent", 101, true, false).apply {
            by = "reader"
            isComment = true
        })
        runCurrent()
        assertFalse(runtime.canDownvoteHeader)
        runtime.handleHeaderAction(CommentsHeaderAction.DOWNVOTE)
        runtime.handleHeaderAction(CommentsHeaderAction.UPVOTE)
        runCurrent()
        assertEquals(listOf(102 to "up"), votes)
        accounts.saveAccount(HackerNewsAccount("other", "test"))
        runCurrent()
        assertTrue(runtime.canDownvoteHeader)

        reply.parentId = 99
        runtime.reconcileSettings()
        runCurrent()
        assertFalse(runtime.canDownvoteHeader)
        assertEquals(listOf(101), requests)
        reply.parentId = 98
        runtime.reconcileSettings()
        runCurrent()
        assertFalse(runtime.canDownvoteHeader)

        reply.parentId = reply.rootStoryId
        runtime.reconcileSettings()
        assertTrue(runtime.canDownvoteHeader)
        runtime.thread.replaceParsedComments(reply, listOf(
            Comment().apply { id = 103; by = "other"; parent = 102 },
            Comment().apply { id = 104; by = "alex"; parent = 103; depth = 1 },
            Comment().apply { id = 105; by = "pat"; parent = 104; depth = 2 },
        ), "Default", false)
        for (id in listOf(104, 105)) {
            runtime.commentAction(CommentMenuAction.DOWNVOTE, checkNotNull(runtime.comment(id)), false, false)
        }
        runCurrent()
        assertEquals(listOf(102 to "up", 105 to "down"), votes)
        assertEquals(listOf(101, 98), requests)
        runtime.dispose()
        accounts.close()
    }

    @Test
    fun commentVotesForDifferentItemsAreNotSilentlyDropped() = runTest {
        val firstResult = CompletableDeferred<HackerNewsActionResult>()
        val secondResult = CompletableDeferred<HackerNewsActionResult>()
        val actions = SavedItemActionUseCase(
            repository = SavedItemsRepository(MemoryKeyValueStore()),
            nowMillis = { 0L },
            voteRequest = { itemId, _ ->
                if (itemId == 1) firstResult.await() else secondResult.await()
            },
            favoriteRequest = { _, _ -> HackerNewsActionResult.Success() },
        )
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            actions,
            UnusedVotingService,
        )

        presenter.dispatch(CommentsAction.VoteComment(1, "up", previousDownvoted = false))
        runCurrent()
        presenter.dispatch(CommentsAction.VoteComment(2, "up", previousDownvoted = false))
        runCurrent()

        assertEquals(2, presenter.state.value.commentVoteLoadingId)
        assertTrue(actions.isUpvoted(1, true))
        assertTrue(actions.isUpvoted(2, true))
        secondResult.complete(HackerNewsActionResult.Success())
        runCurrent()
        assertEquals(1, presenter.state.value.commentVoteLoadingId)
        firstResult.complete(HackerNewsActionResult.Success())
        runCurrent()
        assertEquals(-1, presenter.state.value.commentVoteLoadingId)
    }

    @Test
    fun pollVoteRuntimeOwnsInFlightStateDuplicateSuppressionAndFailureOutcome() = runTest {
        val voting = RecordingVotingService()
        val session = CommentsSessionState()
        val presenter = CommentsPresenter(
            backgroundScope,
            session,
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            voting,
        )
        val runtime = CommentsFeatureRuntime(backgroundScope, session, presenter) { 0L }
        val effects = async { presenter.effects.take(2).toList() }
        runCurrent()

        runtime.votePollOption(7)
        assertEquals(7, presenter.state.value.pollVoteInFlightOptionId)
        runCurrent()
        runtime.votePollOption(8)
        runCurrent()
        assertEquals(listOf("7" to "up"), voting.requests)

        voting.result.complete(HackerNewsActionResult.Failure("Vote failed", "Try again"))
        runCurrent()

        val emitted = effects.await()
        assertEquals(7, assertIs<CommentsPresenterEffect.PollVoteStarted>(emitted[0]).optionId)
        val completed = assertIs<CommentsPresenterEffect.PollVoteCompleted>(emitted[1])
        val failure = assertIs<PollVoteOutcome.Failure>(completed.outcome)
        assertEquals("Vote failed", assertIs<HackerNewsActionResult.Failure>(failure.result).summary)
        assertEquals(null, presenter.state.value.pollVoteInFlightOptionId)
    }

    @Test
    fun successfulPollVoteHasAnExplicitPortableOutcome() = runTest {
        val voting = RecordingVotingService().also {
            it.result.complete(HackerNewsActionResult.Success())
        }
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            voting,
        )
        val completed = async {
            presenter.effects.filterIsInstance<CommentsPresenterEffect.PollVoteCompleted>().first()
        }
        runCurrent()

        presenter.dispatch(CommentsAction.VotePollOption(9))
        runCurrent()

        assertIs<PollVoteOutcome.Success>(completed.await().outcome)
        assertEquals(listOf("9" to "up"), voting.requests)
        assertEquals(null, presenter.state.value.pollVoteInFlightOptionId)
    }

    @Test
    fun cancelledPollVoteCannotClearANewerVoteSpinner() = runTest {
        val voting = RecordingVotingService()
        val presenter = CommentsPresenter(
            backgroundScope,
            CommentsSessionState(),
            CommentThreadRepository(
                algoliaRepository = FakeAlgoliaRepository("{}"),
                hackerNewsRepository = UnusedHackerNewsRepository,
                requestDispatcher = UnconfinedTestDispatcher(testScheduler),
            ),
            UnusedPollOptions,
            savedItemActions(),
            voting,
        )

        presenter.dispatch(CommentsAction.VotePollOption(7))
        runCurrent()
        presenter.dispatch(CommentsAction.CancelPollVote)
        presenter.dispatch(CommentsAction.VotePollOption(8))
        assertEquals(8, presenter.state.value.pollVoteInFlightOptionId)

        runCurrent()

        assertEquals(8, presenter.state.value.pollVoteInFlightOptionId)
        assertEquals(listOf("7" to "up", "8" to "up"), voting.requests)
        voting.result.complete(HackerNewsActionResult.Success())
        runCurrent()
        assertEquals(null, presenter.state.value.pollVoteInFlightOptionId)
    }

    private class FakeAlgoliaRepository(
        var response: String,
    ) : AlgoliaRepository {
        var itemRequests = 0

        override suspend fun getSubmissions(userName: String, pageSize: Int, type: AlgoliaSubmissionType, cursor: AlgoliaSubmissionsCursor): AlgoliaSubmissionsPage =
            error("Not used")

        override suspend fun search(url: String): AlgoliaSearchPage = error("Not used")

        override suspend fun getItemJson(id: Int): String {
            itemRequests++
            return response
        }
    }

    private object UnusedHackerNewsRepository : HackerNewsRepository {
        override suspend fun getStory(id: Int): Story? = error("Not used")
        override suspend fun getComment(id: Int): Comment? = error("Not used")
        override suspend fun getStoryIds(type: StoryType): List<Int> = error("Not used")
    }

    private class RecordingHackerNewsRepository : HackerNewsRepository {
        var storyRequests = 0
        val commentRequests = mutableListOf<Int>()

        override suspend fun getStory(id: Int): Story {
            storyRequests++
            return Story("Official discussion", id, true, false).also {
                it.kids = intArrayOf(7)
            }
        }

        override suspend fun getComment(id: Int): Comment {
            commentRequests += id
            return Comment().also {
                it.id = id
                it.by = "alice"
                it.text = "Ready"
            }
        }

        override suspend fun getStoryIds(type: StoryType): List<Int> = emptyList()
    }

    private object UnusedPollOptions : PollOptionsLoader {
        override suspend fun findOptionIds(storyId: Int): IntArray = error("Not used")
        override fun placeholders(optionIds: IntArray) = error("Not used")
        override fun loadOptions(optionIds: IntArray) = error("Not used")
    }

    private object UnusedVotingService : HackerNewsVotingService {
        override suspend fun vote(itemId: String, direction: String): HackerNewsActionResult =
            error("Not used")
    }

    private class RecordingVotingService : HackerNewsVotingService {
        val requests = mutableListOf<Pair<String, String>>()
        val result = CompletableDeferred<HackerNewsActionResult>()

        override suspend fun vote(itemId: String, direction: String): HackerNewsActionResult {
            requests += itemId to direction
            return result.await()
        }
    }

    private class RecordingPollOptions(
        private val discover: suspend () -> IntArray = { intArrayOf() },
    ) : PollOptionsLoader by FakePollOptions {
        var lookups = 0
        val loads = mutableListOf<List<Int>>()
        override suspend fun findOptionIds(storyId: Int): IntArray {
            lookups++
            return discover()
        }

        override fun loadOptions(optionIds: IntArray) = flow {
            loads += optionIds.toList()
            for (id in optionIds.reversed()) emit(PollOption().also {
                it.id = id
                it.points = id * 10
                it.loaded = true
            })
        }
    }

    private object FakePollOptions : PollOptionsLoader {
        override suspend fun findOptionIds(storyId: Int): IntArray = error("Not used")
        override fun placeholders(optionIds: IntArray): List<PollOption> = optionIds.map { id ->
            PollOption().also { it.id = id }
        }
        override fun loadOptions(optionIds: IntArray) = flowOf(
            PollOption().also {
                it.id = optionIds.single()
                it.text = "Kotlin"
                it.points = 12
                it.loaded = true
            },
        )
    }

    private fun savedItemActions(
        result: HackerNewsActionResult? = null,
    ) = SavedItemActionUseCase(
        repository = SavedItemsRepository(MemoryKeyValueStore()),
        nowMillis = { 0L },
        voteRequest = { _, _ -> result ?: error("Not used") },
        favoriteRequest = { _, _ -> result ?: error("Not used") },
    )

    private class MemoryKeyValueStore(
        var failWrites: Boolean = false,
    ) : KeyValueStore {
        private val values = mutableMapOf<String, Any?>()
        override fun contains(key: String) = key in values
        override fun remove(key: String) { values.remove(key) }
        override fun getString(key: String, default: String?) = values[key] as? String ?: default
        override fun putString(key: String, value: String?) {
            if (failWrites) error("Write failed")
            values[key] = value
        }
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
