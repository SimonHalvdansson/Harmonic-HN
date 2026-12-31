package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.network.AiModel
import com.simon.harmonichackernews.network.AiModelCatalogRepository
import com.simon.harmonichackernews.network.AiModelCatalogSort
import com.simon.harmonichackernews.network.AiSummaryProviders
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class AiModelDefaultsUseCaseTest {
    @Test
    fun onlyExplicitlyEnabledCloudWithoutAnExistingModelCanFetchRecommendations() = runTest {
        val catalog = DeferredCatalog().also { it.result.complete(emptyList()) }
        val localOnly = AiSummarySettingsRepository(
            TestKeyValueStore(), TestCredentialStore(), emptyFlow(), cloudAiSupported = false,
        )
        localOnly.setEnabled(true)
        assertFalse(AiModelDefaultsUseCase(localOnly, catalog).chooseCloudDefault())
        val settings = settings()
        val defaults = AiModelDefaultsUseCase(settings, catalog)
        assertFalse(defaults.chooseCloudDefault())
        settings.setMode(AiSummaryMode.LOCAL)
        settings.setEnabled(true)
        assertFalse(defaults.chooseCloudDefault())
        settings.setMode(AiSummaryMode.CLOUD)
        assertFalse(defaults.chooseCloudDefault())
        settings.setEnabled(true)
        settings.setEnabled(false)
        assertFalse(defaults.chooseCloudDefault())
        settings.setEnabled(true)
        settings.setBaseUrl("https://example.org/v1")
        assertFalse(defaults.chooseCloudDefault())
        settings.setBaseUrl(AiSummaryProviders.defaultBaseUrl)
        settings.setModel("openai/manual")
        assertFalse(defaults.chooseCloudDefault())
        assertTrue(catalog.requests.isEmpty())
    }

    @Test
    fun initialRecommendationReusesThePickerCatalogAndPrefersRecentOpenAiModels() = runTest {
        val settings = settings()
        settings.setEnabled(true)
        val catalog = DeferredCatalog()
        val defaults = AiModelDefaultsUseCase(settings, catalog) { 100_000_000L }
        val lookup = async { defaults.chooseCloudDefault() }
        runCurrent()
        assertEquals(listOf("openrouter" to AiModelCatalogSort.POPULAR), catalog.requests)
        assertEquals("", settings.snapshot().model)
        catalog.result.complete(listOf(
            model("openai/old"), model("openai/new").copy(created = 99_999_999L, inputPrice = 0.5),
            model("vendor/other").copy(created = 99_999_999L),
        ))
        assertTrue(lookup.await())
        assertEquals("openai/new", settings.snapshot().model)
        assertFalse(defaults.chooseCloudDefault())
        assertEquals(1, catalog.requests.size)
    }

    @Test
    fun slowLookupCannotOverwriteAManualChoiceOrAnotherProviderOrAnOptOut() = runTest {
        val changes = listOf<AiSummarySettingsRepository.() -> Unit>(
            { setBaseUrl(AiSummaryProviders.OPENAI.baseUrl) },
            { setModel("manual-model") },
            { setEnabled(false) },
            { setMode(AiSummaryMode.LOCAL) },
        )
        for (change in changes) {
            val settings = settings()
            settings.setBaseUrl(AiSummaryProviders.GOOGLE.baseUrl)
            settings.setEnabled(true)
            val catalog = DeferredCatalog()
            val lookup = async { AiModelDefaultsUseCase(settings, catalog).chooseCloudDefault() }
            runCurrent()
            assertEquals(1, catalog.requests.size)
            settings.change()
            val expected = settings.snapshot()
            catalog.result.complete(listOf(model("google/gemini-test").copy(requestId = "gemini-test")))
            assertFalse(lookup.await())
            assertEquals(expected, settings.snapshot())
        }
    }

    @Test
    fun cancellationAndAnUnreachableCatalogLeaveTheModelUnsetAndAllowRetry() = runTest {
        val settings = settings()
        settings.setEnabled(true)
        val catalog = DeferredCatalog()
        val defaults = AiModelDefaultsUseCase(settings, catalog)
        val lookup = async { defaults.chooseCloudDefault() }
        runCurrent()
        lookup.cancelAndJoin()
        catalog.result.completeExceptionally(IllegalStateException("offline"))
        assertFalse(defaults.chooseCloudDefault())
        assertEquals("", settings.snapshot().model)
        catalog.result = CompletableDeferred(listOf(model("openai/fallback")))
        assertTrue(defaults.chooseCloudDefault())
        assertEquals("openai/fallback", settings.snapshot().model)
    }

    private fun settings() = AiSummarySettingsRepository(
        TestKeyValueStore(), TestCredentialStore(), emptyFlow(),
    )

    private fun model(id: String) = AiModel(
        openRouterId = id, requestId = id, name = id, created = 0L,
        inputPrice = 0.1, outputPrice = 0.2, contextLength = 10_000,
    )

    private class DeferredCatalog : AiModelCatalogRepository {
        val requests = mutableListOf<Pair<String, AiModelCatalogSort>>()
        var result = CompletableDeferred<List<AiModel>>()
        override suspend fun fetchModels(provider: AiSummaryProviders.Provider?, sort: AiModelCatalogSort): List<AiModel> {
            requests += requireNotNull(provider).id to sort
            return result.await()
        }
        override suspend fun resolveModel(provider: AiSummaryProviders.Provider?, enteredModelId: String?): AiModel =
            error("Not used")
        override suspend fun fetchUptimeLastDay(provider: AiSummaryProviders.Provider?, openRouterModelId: String): Double? =
            error("Not used")
    }
}
