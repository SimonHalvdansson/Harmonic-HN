package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.data.ArxivInfo
import com.simon.harmonichackernews.data.HuggingFaceModelInfo
import com.simon.harmonichackernews.data.LinkPreviewInfo
import com.simon.harmonichackernews.data.LinkPreviewType
import com.simon.harmonichackernews.data.NitterInfo
import com.simon.harmonichackernews.data.OpenRouterModelInfo
import com.simon.harmonichackernews.data.RepoInfo
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.loadedLinkPreviewType
import com.simon.harmonichackernews.settings.StoredUserSettings
import com.simon.harmonichackernews.settings.TestKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalCoroutinesApi::class)
class LinkPreviewRuntimeTest {
    @Test
    fun reopenedPaperKeepsItsAbstractDuringRefreshAndAfterFailure() = runTest {
        val url = "https://arxiv.org/abs/2401.12345v2"
        val refreshed = CompletableDeferred<String>()
        var requests = 0
        val providers = LinkPreviewUseCase(object : RecordingRepository() {
            override suspend fun load(type: LinkPreviewType, url: String): LinkPreviewData {
                val abstract = when (++requests) {
                    1 -> "First abstract"
                    2 -> refreshed.await()
                    else -> error("Offline")
                }
                return LinkPreviewData.Arxiv(ArxivInfo(arxivAbstract = abstract))
            }
        })
        val reading = StoredUserSettings(TestKeyValueStore(), emptyFlow()).reading
        fun openPaper(): Pair<Story, StoryLinkPreviewSession> {
            val story = Story().also { it.url = url }
            providers.restore(story, reading)
            return story to StoryLinkPreviewSession(backgroundScope, story, providers, reading) {}
        }

        val (first, firstSession) = openPaper()
        assertTrue(firstSession.loadNetworkPreviews())
        runCurrent()
        assertEquals("First abstract", first.arxivInfo?.arxivAbstract)
        firstSession.dispose()

        val (second, secondSession) = openPaper()
        assertEquals("First abstract", second.arxivInfo?.arxivAbstract)
        assertTrue(secondSession.loadNetworkPreviews())
        runCurrent()
        assertFalse(second.linkPreviewLoading)
        assertEquals("First abstract", second.arxivInfo?.arxivAbstract)
        refreshed.complete("Updated abstract")
        runCurrent()
        assertEquals("Updated abstract", second.arxivInfo?.arxivAbstract)
        assertFalse(secondSession.loadNetworkPreviews())
        secondSession.dispose()

        val (offline, offlineSession) = openPaper()
        assertTrue(offlineSession.loadNetworkPreviews())
        runCurrent()
        assertEquals("Updated abstract", offline.arxivInfo?.arxivAbstract)
        assertFalse(offline.linkPreviewLoading)
        assertFalse(offlineSession.loadNetworkPreviews())
        assertEquals(3, requests)
        assertFalse(providers.restore(Story().also { it.url = url }, reading.copy(linkPreviewsEnabled = false)))
    }

    @Test
    fun nitterReopenUsesConfiguredInstanceAndRefreshesFromPage() = runTest {
        val providers = LinkPreviewUseCase(RecordingRepository())
        val reading = StoredUserSettings(TestKeyValueStore(), emptyFlow()).reading.copy(
            enabledLinkPreviews = setOf(LinkPreviewType.TWITTER_X),
            redirectNitter = true,
            nitterInstanceUrl = "https://nitter.example",
        )
        val url = "https://x.com/example/status/123"
        val page = NitterPreview.convertUrl(url, reading.nitterInstanceUrl)
        var likes = "12"
        val extractor = object : WebPageExtractor<NitterInfo> {
            override val currentUrl = page
            override suspend fun extract() = NitterInfo(likes = likes)
        }
        val first = Story().also { it.url = url }
        val session = StoryLinkPreviewSession(backgroundScope, first, providers, reading) {}
        session.onPageFinished(page, extractor)
        runCurrent()
        assertEquals("12", first.nitterInfo?.likes)
        session.dispose()

        val second = Story().also { it.url = url }
        assertFalse(providers.restore(second, reading.copy(nitterInstanceUrl = "https://other.example")))
        assertTrue(providers.restore(second, reading))
        assertEquals("12", second.nitterInfo?.likes)
        val reopened = StoryLinkPreviewSession(backgroundScope, second, providers, reading) {}
        likes = "14"
        reopened.onPageFinished(page, extractor)
        runCurrent()
        assertEquals("14", second.nitterInfo?.likes)
    }

    @Test
    fun recentCardsRespectPaperVersionsEvictionAndOverlappingRefreshes() {
        val cache = RecentLinkPreviews(capacity = 2)
        val url = "https://arxiv.org/abs/2401.12345v1"
        val pdf = "https://arxiv.org/pdf/2401.12345v1.pdf"
        val original = LinkPreviewData.Arxiv(ArxivInfo(arxivAbstract = "Old"))
        val revised = LinkPreviewData.Arxiv(ArxivInfo(arxivAbstract = "New"))
        val slow = cache.begin(url)
        cache.begin(pdf).complete(revised)
        slow.complete(original)
        assertEquals(revised, cache.get(url))
        assertEquals(null, cache.get("https://arxiv.org/abs/2401.12345v2"))
        cache.begin(GITHUB_URL).complete(LinkPreviewData.GitHub(RepoInfo()))
        val pending = cache.begin("https://arxiv.org/abs/2401.54321")
        assertEquals(null, cache.get(pdf))
        cache.clear()
        pending.complete(original)
        assertEquals(null, cache.get("https://arxiv.org/abs/2401.54321"))
    }

    @Test
    fun selectsProviderAndPublishesPreview() = runTest {
        val repository = RecordingRepository()
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(repository))

        assertTrue(runtime.load(
            "https://github.com/example/project",
            preferences(github = true),
        ))
        advanceUntilIdle()

        assertEquals("https://github.com/example/project", repository.loadedUrl)
        assertIs<LinkPreviewData.GitHub>(runtime.state.value.preview)
        assertFalse(runtime.state.value.loading)
    }

    @Test
    fun skipsDisabledProviders() = runTest {
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(RecordingRepository()))

        assertFalse(runtime.load(
            "https://github.com/example/project",
            preferences(github = false),
        ))
    }

    @Test
    fun wikipediaTalkPageNeverEntersLoadingStateOrRequestsAPreview() = runTest {
        val repository = RecordingRepository()
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(repository))

        assertFalse(runtime.load(
            "https://en.wikipedia.org/wiki/User_talk:Jimbo_Wales#Request_for_Comment:_SOPA_and_a_strike",
            LinkPreviewPreferences(setOf(LinkPreviewType.WIKIPEDIA)),
        ))
        assertEquals(LinkPreviewRuntimeState(), runtime.state.value)
        advanceUntilIdle()
        assertEquals(null, repository.loadedUrl)
        assertEquals(LinkPreviewRuntimeState(), runtime.state.value)
    }

    @Test
    fun selectsHuggingFaceModelProvider() = runTest {
        val repository = RecordingRepository()
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(repository))

        assertTrue(runtime.load(
            "https://huggingface.co/moonshotai/Kimi-K3",
            preferences(github = false, huggingFace = true),
        ))
        advanceUntilIdle()

        assertEquals("https://huggingface.co/moonshotai/Kimi-K3", repository.loadedUrl)
        assertIs<LinkPreviewData.HuggingFace>(runtime.state.value.preview)
    }

    @Test
    fun selectsOpenRouterModelProvider() = runTest {
        val repository = RecordingRepository()
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(repository))

        assertTrue(runtime.load(
            "https://openrouter.ai/openai/gpt-5.6-sol",
            preferences(github = false, openRouter = true),
        ))
        advanceUntilIdle()

        assertEquals("https://openrouter.ai/openai/gpt-5.6-sol", repository.loadedUrl)
        assertIs<LinkPreviewData.OpenRouter>(runtime.state.value.preview)
    }

    @Test
    fun previewPayloadCarriesItsTypeAndAppliesToAStory() {
        val story = Story()
        val preview = LinkPreviewData.Rich(
            LinkPreviewInfo(
                type = LinkPreviewType.CROSSREF_ARTICLE,
                title = "Article",
                url = "https://doi.org/10.1000/example",
            ),
        )

        preview.applyTo(story)

        assertEquals(LinkPreviewType.CROSSREF_ARTICLE, preview.type)
        assertEquals(LinkPreviewType.CROSSREF_ARTICLE, story.loadedLinkPreviewType())
    }

    @Test
    fun timeoutClearsLoadingState() = runTest {
        val repository = object : RecordingRepository() {
            override suspend fun load(type: LinkPreviewType, url: String): LinkPreviewData =
                withTimeout(1) {
                    delay(10)
                    LinkPreviewData.Rich(
                        LinkPreviewInfo(type = type, title = "Too late", url = url),
                    )
                }
        }
        val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(repository))

        assertTrue(runtime.load(
            "https://doi.org/10.1000/example",
            LinkPreviewPreferences(setOf(LinkPreviewType.CROSSREF_ARTICLE)),
        ))
        advanceUntilIdle()

        assertFalse(runtime.state.value.loading)
        assertEquals("Preview timed out", runtime.state.value.failure)
        assertFalse(runtime.load(
            "https://doi.org/10.1000/example",
            LinkPreviewPreferences(setOf(LinkPreviewType.CROSSREF_ARTICLE)),
        ))
    }

    @Test
    fun transientRetriesKeepPreviewLoadingUntilSuccess() = runTest {
        val loadingStates = mutableListOf<Boolean>()
        var attempts = 0
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler {
                    if (++attempts < 3) respond("unavailable", HttpStatusCode.ServiceUnavailable)
                    else respond("""{"name":"project"}""")
                }
            }
        }
        try {
            val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(
                KtorLinkPreviewRepository(client, StandardTestDispatcher(testScheduler)),
            ))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                runtime.state.collect { loadingStates += it.loading }
            }

            assertTrue(runtime.load(GITHUB_URL, preferences(github = true)))
            // Comment updates while a request is in flight must not start another request.
            assertFalse(runtime.load(GITHUB_URL, preferences(github = true)))
            advanceUntilIdle()

            assertEquals(3, attempts)
            assertEquals(listOf(false, true, false), loadingStates)
            assertIs<LinkPreviewData.GitHub>(runtime.state.value.preview)
        } finally { client.close() }
    }

    @Test
    fun rateLimitsAreNotRetriedByTransportOrLaterThreadUpdates() = runTest {
        for (status in listOf(HttpStatusCode.Forbidden, HttpStatusCode.TooManyRequests)) {
            var attempts = 0
            val client = HttpClient(MockEngine) {
                engine {
                    dispatcher = StandardTestDispatcher(testScheduler)
                    addHandler { request ->
                        if (request.url.host == "api.github.com") {
                            attempts++
                            respond("rate limited", status)
                        } else {
                            respond("page unavailable", HttpStatusCode.NotFound)
                        }
                    }
                }
            }
            try {
                val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(
                    KtorLinkPreviewRepository(client, StandardTestDispatcher(testScheduler)),
                ))
                assertTrue(runtime.load(GITHUB_URL, preferences(github = true)))
                advanceUntilIdle()
                val failedState = runtime.state.value

                repeat(3) {
                    assertFalse(runtime.load(GITHUB_URL, preferences(github = true)))
                    advanceUntilIdle()
                }

                assertEquals(1, attempts, "HTTP ${status.value}")
                assertFalse(failedState.loading)
                assertTrue(failedState.failure != null)
                assertEquals(failedState, runtime.state.value)
            } finally { client.close() }
        }
    }

    @Test
    fun exhaustedTransientRetriesStayHiddenButDoNotBlockAnotherUrl() = runTest {
        val loadingStates = mutableListOf<Boolean>()
        var attempts = 0
        val client = HttpClient(MockEngine) {
            engine {
                dispatcher = StandardTestDispatcher(testScheduler)
                addHandler { request ->
                    attempts++
                    if (request.url.encodedPath.endsWith("/other")) respond("""{"name":"other"}""")
                    else respond("unavailable", HttpStatusCode.ServiceUnavailable)
                }
            }
        }
        try {
            val runtime = LinkPreviewRuntime(this, LinkPreviewUseCase(
                KtorLinkPreviewRepository(client, StandardTestDispatcher(testScheduler)),
            ))
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                runtime.state.collect { loadingStates += it.loading }
            }
            assertTrue(runtime.load(GITHUB_URL, preferences(github = true)))
            advanceUntilIdle()

            assertEquals(3, attempts)
            assertEquals(listOf(false, true, false), loadingStates)
            assertTrue(runtime.state.value.failure != null)
            assertFalse(runtime.load(GITHUB_URL, preferences(github = true)))
            assertTrue(runtime.load("https://github.com/example/other", preferences(github = true)))
            advanceUntilIdle()

            assertEquals(4, attempts)
            assertIs<LinkPreviewData.GitHub>(runtime.state.value.preview)
            assertFalse(runtime.load(GITHUB_URL, preferences(github = true)))
        } finally { client.close() }
    }

    private fun preferences(
        github: Boolean,
        huggingFace: Boolean = false,
        openRouter: Boolean = false,
    ) = LinkPreviewPreferences(buildSet {
        if (github) add(LinkPreviewType.GITHUB_REPOSITORY)
        if (huggingFace) add(LinkPreviewType.HUGGING_FACE_MODEL)
        if (openRouter) add(LinkPreviewType.OPENROUTER_MODEL)
    })

    private open class RecordingRepository : LinkPreviewRepository {
        var loadedUrl: String? = null

        override suspend fun load(type: LinkPreviewType, url: String): LinkPreviewData {
            loadedUrl = url
            return when (type) {
                LinkPreviewType.GITHUB_REPOSITORY -> LinkPreviewData.GitHub(RepoInfo())
                LinkPreviewType.HUGGING_FACE_MODEL ->
                    LinkPreviewData.HuggingFace(HuggingFaceModelInfo())
                LinkPreviewType.OPENROUTER_MODEL ->
                    LinkPreviewData.OpenRouter(OpenRouterModelInfo())
                else -> error("Unexpected provider")
            }
        }

        override suspend fun getArchiveUrl(url: String) = error("Unexpected provider")
    }

    private companion object {
        const val GITHUB_URL = "https://github.com/example/project"
    }
}
