package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.network.AiModelCatalogRepository
import com.simon.harmonichackernews.network.AiModelCatalogSelection
import com.simon.harmonichackernews.network.AiModelCatalogSort
import com.simon.harmonichackernews.network.AiSummaryProviders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Clock

/** Select a recommendation only in response to the user's cloud setup action. */
class AiModelDefaultsUseCase(
    private val settings: AiSummarySettingsRepository,
    private val catalog: AiModelCatalogRepository,
    private val nowEpochSeconds: () -> Long = {
        Clock.System.now().toEpochMilliseconds() / 1_000L
    },
) {
    suspend fun chooseCloudDefault(): Boolean {
        val initial = settings.snapshot()
        if (!initial.cloudEnabled || initial.model.isNotBlank()) return false
        val provider = AiSummaryProviders.getProviderForBaseUrl(initial.baseUrl) ?: return false
        // Share the first page with the picker. Opening the picker after setup reuses this cache.
        val models = try {
            catalog.fetchModels(provider, AiModelCatalogSort.POPULAR)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return false
        }
        val selected = if (provider == AiSummaryProviders.defaultProvider) {
            val openAi = models.filter { it.openRouterId.startsWith("openai/") }
            AiModelCatalogSelection.cheapestModel(openAi, nowEpochSeconds() - TWELVE_MONTHS_SECONDS)
                ?: AiModelCatalogSelection.cheapestModel(openAi, Long.MIN_VALUE)
        } else {
            AiModelCatalogSelection.cheapestModel(models, Long.MIN_VALUE)
        } ?: return false

        currentCoroutineContext().ensureActive()
        val current = settings.snapshot()
        if (!current.cloudEnabled || current.model.isNotBlank() || current.baseUrl != initial.baseUrl) return false
        settings.setModel(selected.requestId)
        return true
    }

    private companion object {
        const val TWELVE_MONTHS_SECONDS = 365L * 24L * 60L * 60L
    }
}
