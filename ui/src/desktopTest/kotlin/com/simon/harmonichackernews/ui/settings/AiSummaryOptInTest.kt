@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simon.harmonichackernews.network.AiModel
import com.simon.harmonichackernews.network.AiModelCatalogRepository
import com.simon.harmonichackernews.network.AiModelCatalogSort
import com.simon.harmonichackernews.network.AiSummaryProviders
import com.simon.harmonichackernews.platform.CredentialStore
import com.simon.harmonichackernews.settings.AiModelDefaultsUseCase
import com.simon.harmonichackernews.settings.AiSummarySettingsRepository
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiSummaryOptInTest {
    @Test
    fun cloudOnlySettingsLoadModelsOnEnableAndNeverOnEntryOrReentry() = SwingUtilities.invokeAndWait {
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        val store = InMemoryKeyValueStore()
        val settings = AiSummarySettingsRepository(store, NoKeys, store.changes, Dispatchers.Unconfined)
        val catalog = TestCatalog()
        val defaults = AiModelDefaultsUseCase(settings, catalog)
        var visible by mutableStateOf(true)
        val scene = ImageComposeScene(440, 920) {
            val palette = HarmonicThemeCatalog.resolve("light", false)
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                HarmonicTheme(palette.colorScheme, palette.dark) {
                    if (visible) AiSummarySettingsRoute(
                        repository = settings,
                        modelDefaults = defaults,
                        localSummarizationSupported = false,
                        localAvailabilityResolved = true,
                        localConfigurationReady = false,
                        localModeAvailable = false,
                        showNavigation = true,
                        contentVersion = 0,
                        onBack = {},
                        onLocalModeUnavailable = { error("Local mode unavailable") },
                        localModelsContent = {},
                        onTextSettingSaved = {},
                    )
                }
            }
        }
        var time = 0L
        fun frames() { repeat(16) { scene.render(time.also { time += 16_666_667L }).close() } }
        fun SemanticsNode.nodes(): List<SemanticsNode> = listOf(this) + children.flatMap { it.nodes() }
        fun nodes() = scene.semanticsOwners.flatMap { it.rootSemanticsNode.nodes() }
        fun hasText(text: String) = nodes().any { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { text in it.text } == true
        }
        fun toggle() {
            val switch = nodes().first { it.config.getOrNull(SemanticsProperties.ToggleableState) != null }
            switch.config[SemanticsActions.OnClick].action!!.invoke()
            frames()
        }
        try {
            frames()
            assertTrue(hasText("Cloud AI uses OpenRouter"))
            assertTrue(hasText("Enable cloud AI to load models"))
            assertFalse(settings.snapshot().explicitlyEnabled)
            assertEquals(0, catalog.calls)

            toggle()
            assertTrue(settings.snapshot().cloudEnabled)
            assertTrue(hasText("Loading models from OpenRouter"))
            assertTrue(hasText("Add your API key"))
            assertEquals(1, catalog.calls)
            toggle()
            assertFalse(settings.snapshot().explicitlyEnabled)
            assertEquals(0, catalog.active)

            toggle()
            catalog.response.completeExceptionally(IllegalStateException("offline"))
            frames()
            assertTrue(hasText("Couldn’t load models"))
            assertEquals(2, catalog.calls)
            visible = false
            frames()
            visible = true
            frames()
            assertTrue(settings.snapshot().cloudEnabled)
            assertTrue(hasText("Choose a model or enter a model ID"))
            assertEquals(2, catalog.calls, "Returning to an unfinished setup must not retry automatically")
        } finally {
            scene.close()
        }
    }

    private object NoKeys : CredentialStore {
        override fun read(id: String): String? = null
        override fun write(id: String, value: String): Boolean = error("Unexpected credential write")
        override fun remove(id: String): Boolean = error("Unexpected credential removal")
    }

    private class TestCatalog : AiModelCatalogRepository {
        var calls = 0
        var active = 0
        val response = CompletableDeferred<List<AiModel>>()

        override suspend fun fetchModels(provider: AiSummaryProviders.Provider?, sort: AiModelCatalogSort): List<AiModel> {
            calls++
            active++
            return try { response.await() } finally { active-- }
        }

        override suspend fun resolveModel(provider: AiSummaryProviders.Provider?, enteredModelId: String?): AiModel =
            error("Unexpected model resolution")

        override suspend fun fetchUptimeLastDay(provider: AiSummaryProviders.Provider?, openRouterModelId: String): Double? =
            error("Unexpected uptime request")
    }
}
