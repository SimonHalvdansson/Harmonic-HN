package com.simon.harmonichackernews.ui.content

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simon.harmonichackernews.categorization.ArticleCategories
import com.simon.harmonichackernews.categorization.ArticleCategoryPreferences
import com.simon.harmonichackernews.categorization.ArticleCategoryRuntime
import com.simon.harmonichackernews.categorization.ArticleCategorySettings
import com.simon.harmonichackernews.categorization.ArticleCategoryTraining
import com.simon.harmonichackernews.categorization.ArticleEmbeddingInput
import com.simon.harmonichackernews.categorization.ArticleTrainingStory
import com.simon.harmonichackernews.categorization.InMemoryArticleEmbeddingCache
import com.simon.harmonichackernews.platform.EmbeddingQuotaException
import com.simon.harmonichackernews.platform.NativeArticleEmbeddingEngine
import com.simon.harmonichackernews.platform.NativeEmbeddingModel
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ArticleCategoryLabelStateTest {
    @Test
    fun rateLimitedUncachedStoryRetriesAfterProgressWithoutFlickeringScoredStory() = SwingUtilities.invokeAndWait {
        val scheduler = TestCoroutineScheduler()
        val dispatcher = UnconfinedTestDispatcher(scheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val engine = FakeNativeEngine().apply { quota = 1 }
        val training = createTraining()
        val settings = ArticleCategorySettings(InMemoryKeyValueStore(), emptyFlow(), { training.categories })
        settings.setEnabled(true)
        val runtime = ArticleCategoryRuntime(
            settings = settings,
            models = null,
            engine = null,
            scope = scope,
            training = training,
            scoringDispatcher = dispatcher,
            nativeEngine = engine,
            nativeCache = InMemoryArticleEmbeddingCache(),
        )
        val lifecycleOwner = TestLifecycleOwner()
        val preferences = settings.snapshot()
        var showRateLimitedStory by mutableStateOf(false)
        var story1Labels = emptyList<String>()
        var story2Labels = emptyList<String>()
        val story1History = mutableListOf<List<String>>()
        var story1DescriptionReads = 0

        runtime.start()
        scheduler.runCurrent()
        assertEquals(1, runtime.state.value.native.completed)
        assertTrue(runtime.state.value.native.paused)

        // Allow Story 1 plus one piggybacked prepareOne() call, leaving zero quota for Story 2.
        engine.quota = 2

        val scene = ImageComposeScene(200, 200, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                val runtimeState by runtime.state.collectAsState()
                val story1 = rememberArticleCategoryPresentation(
                    storyId = 1,
                    title = "AI already scored",
                    url = null,
                    description = null,
                    preferences = preferences,
                    runtime = runtime,
                    runtimeState = runtimeState,
                    requestDelayMillis = 0,
                    cachedDescription = {
                        story1DescriptionReads++
                        null
                    },
                )
                story1Labels = story1.labels
                if (showRateLimitedStory) {
                    val story2 = rememberArticleCategoryPresentation(
                        storyId = 2,
                        title = "Space rate limited",
                        url = null,
                        description = null,
                        preferences = preferences,
                        runtime = runtime,
                        runtimeState = runtimeState,
                    )
                    story2Labels = story2.labels
                }
            }
        }

        fun frames(count: Int) = repeat(count) {
            scheduler.advanceTimeBy(16)
            scheduler.runCurrent()
            scene.render(scheduler.currentTime * 1_000_000).close()
            story1History += story1Labels
        }

        try {
            frames(4)
            assertEquals(listOf("AI"), story1Labels)
            assertEquals(2, runtime.state.value.native.completed)
            assertFalse(runtime.state.value.native.paused)
            assertEquals(1, story1DescriptionReads)

            showRateLimitedStory = true
            frames(20) // Includes the feed's scoring delay.
            assertTrue(story2Labels.isEmpty())
            assertTrue(runtime.state.value.native.paused)
            fun waitingStoryAttempts() = engine.calls.count { it == "Space rate limited" }
            assertEquals(1, waitingStoryAttempts())

            val callsWhilePaused = engine.calls.size
            frames(20)
            assertEquals(callsWhilePaused, engine.calls.size, "Paused runtime must not loop retries")

            // Another story advances preparation but uses all available quota before the row retries.
            engine.quota = 2
            scope.launch { runtime.scoresForStory(3, "AI other story", null, null) }
            frames(20)
            assertEquals(3, runtime.state.value.native.completed)
            assertEquals(2, waitingStoryAttempts())
            assertTrue(runtime.state.value.native.paused)
            assertTrue(story2Labels.isEmpty())

            engine.quota = Int.MAX_VALUE
            scope.launch { runtime.scoresForStory(4, "Space other story", null, null) }
            frames(20)

            assertEquals(5, runtime.state.value.native.completed)
            assertTrue(runtime.state.value.native.incomplete)
            assertFalse(runtime.state.value.native.paused)
            assertEquals(3, waitingStoryAttempts())
            assertEquals(listOf("Space"), story2Labels)
            assertEquals(1, story1DescriptionReads, "Scored story effect must not restart on prepareOne() progress")
            assertTrue(story1History.dropWhile { it.isEmpty() }.all { it == listOf("AI") })
        } finally {
            scene.close()
            scope.cancel()
        }
    }

    @Test
    fun nonQuotaFailureDoesNotLoopRetriesAtSameRevision() = SwingUtilities.invokeAndWait {
        val scheduler = TestCoroutineScheduler()
        val dispatcher = UnconfinedTestDispatcher(scheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val engine = FakeNativeEngine().apply {
            quota = 1
            failText = "AI failing story"
        }
        val training = createTraining()
        val settings = ArticleCategorySettings(InMemoryKeyValueStore(), emptyFlow(), { training.categories })
        settings.setEnabled(true)
        val runtime = ArticleCategoryRuntime(
            settings = settings,
            models = null,
            engine = null,
            scope = scope,
            training = training,
            scoringDispatcher = dispatcher,
            nativeEngine = engine,
            nativeCache = InMemoryArticleEmbeddingCache(),
        )
        val lifecycleOwner = TestLifecycleOwner()
        val preferences = settings.snapshot()
        var showFailingStory by mutableStateOf(false)
        var failingLabels = emptyList<String>()

        runtime.start()
        scheduler.runCurrent()
        engine.quota = Int.MAX_VALUE

        val scene = ImageComposeScene(200, 200, Density(1f), coroutineContext = dispatcher) {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner) {
                val runtimeState by runtime.state.collectAsState()
                rememberArticleCategoryPresentation(
                    storyId = 1,
                    title = "AI warmup story",
                    url = null,
                    description = null,
                    preferences = preferences,
                    runtime = runtime,
                    runtimeState = runtimeState,
                    requestDelayMillis = 0,
                )
                if (showFailingStory) {
                    failingLabels = rememberArticleCategoryPresentation(
                        storyId = 2,
                        title = "AI failing story",
                        url = null,
                        description = null,
                        preferences = preferences,
                        runtime = runtime,
                        runtimeState = runtimeState,
                        requestDelayMillis = 0,
                    ).labels
                }
            }
        }

        fun frames(count: Int) = repeat(count) {
            scheduler.advanceTimeBy(16)
            scheduler.runCurrent()
            scene.render(scheduler.currentTime * 1_000_000).close()
        }

        try {
            frames(4)
            assertFalse(runtime.state.value.native.paused)
            assertTrue(runtime.state.value.native.incomplete)

            showFailingStory = true
            frames(10)
            assertTrue(failingLabels.isEmpty())
            assertEquals(1, engine.calls.count { "AI failing story" in it })
        } finally {
            scene.close()
            scope.cancel()
        }
    }

    private class FakeNativeEngine : NativeArticleEmbeddingEngine {
        var quota = Int.MAX_VALUE
        var failText: String? = null
        val calls = mutableListOf<String>()

        override suspend fun model() = NativeEmbeddingModel(
            signature = "system-1",
            name = "System",
            dimensions = 4,
            tokenLimit = 256,
            supportsPartialCategoryMatching = true,
        )

        override suspend fun embed(text: String): FloatArray {
            calls += text
            failText?.let { if (it in text) error("Synthetic failure") }
            if (quota-- <= 0) throw EmbeddingQuotaException()
            return if ("Space" in text) floatArrayOf(0f, 1f, 0f, 0f) else floatArrayOf(1f, 0f, 0f, 0f)
        }
    }

    private class TestLifecycleOwner : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun createTraining(): ArticleCategoryTraining {
        val stories = listOf(
            "AI first", "AI second", "AI third",
            "Space first", "Space second", "Space third",
        ).mapIndexed { index, title ->
            ArticleTrainingStory(index + 1, title)
        }
        val header = Json.encodeToString(
            buildJsonObject {
                put("stories", buildJsonArray {
                    stories.forEach { story ->
                        add(buildJsonObject {
                            put("id", story.id)
                            put("title", story.title)
                        })
                    }
                })
                put("assignments", buildJsonObject {
                    put("ai", buildJsonArray { add(1); add(2); add(3) })
                    put("space", buildJsonArray { add(4); add(5); add(6) })
                })
                put("modelSha256", ArticleCategoryTraining.MODEL_SHA256)
                put("inputVersion", ArticleEmbeddingInput.VERSION)
                put("representationVersion", ArticleCategories.REPRESENTATION_VERSION)
            },
        ).encodeToByteArray()
        val bytes = ArrayList<Byte>()
        fun writeInt(value: Int) { repeat(4) { bytes += ((value ushr (it * 8)) and 255).toByte() } }
        bytes.addAll("HNC2".encodeToByteArray().toList())
        writeInt(header.size)
        bytes.addAll(header.toList())
        stories.forEach { repeat(2) { repeat(ArticleCategories.DIMENSIONS) { index -> writeInt((if (index == 0) 1f else 0f).toBits()) } } }
        val payload = bytes.toByteArray()
        return ArticleCategoryTraining(InMemoryKeyValueStore(), { FloatArray(ArticleCategories.DIMENSIONS) }).apply {
            setDefaultLoader { payload }
            runBlocking { loadDefaults() }
        }
    }
}
