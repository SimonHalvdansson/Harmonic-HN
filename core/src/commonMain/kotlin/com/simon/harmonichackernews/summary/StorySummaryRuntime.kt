package com.simon.harmonichackernews.summary

import com.simon.harmonichackernews.network.CloudSummaryConfig
import com.simon.harmonichackernews.network.CloudSummaryEvent
import com.simon.harmonichackernews.network.SummaryUseCase
import com.simon.harmonichackernews.platform.LocalSummaryEngine
import com.simon.harmonichackernews.platform.SummaryRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

enum class StorySummaryMode {
    CLOUD,
    LOCAL,
}

const val LOCAL_SUMMARY_ARTICLE_TOO_SHORT = "Article is too short for local summarization"
const val SUMMARY_ARTICLE_HTTP_UNAUTHORIZED =
    "Couldn't read this article because it requires signing in."
const val GEMINI_NANO_POLICY_BLOCKED_MESSAGE = "Blocked by Gemini Nano policy check."

data class StorySummaryInput(
    val articleUrl: String,
    val articleText: String? = null,
) {
    val hasArticleText: Boolean
        get() = !articleText.isNullOrBlank()
}

sealed interface StorySummaryEvent {
    data class SourceInput(val text: String) : StorySummaryEvent
    data class DebugInfo(
        val value: String,
        val modelLoadMillis: Long? = null,
    ) : StorySummaryEvent
    data class Progress(val text: String) : StorySummaryEvent
    data class Success(val text: String, val truncated: Boolean = false) : StorySummaryEvent
    data class Failure(val message: String) : StorySummaryEvent
}

fun interface StorySummaryBackend {
    fun summarize(input: StorySummaryInput): Flow<StorySummaryEvent>
}

/** Adapts the platform inference capability to the shared streaming summary runtime. */
class PlatformLocalStorySummaryBackend(
    private val engine: LocalSummaryEngine,
    private val behavior: () -> LocalSummaryBehavior = { LocalSummaryBehavior() },
) : StorySummaryBackend {
    override fun summarize(input: StorySummaryInput): Flow<StorySummaryEvent> = flow {
        emit(StorySummaryEvent.SourceInput(input.articleText.orEmpty()))
        val current = behavior()
        engine.summarizeEvents(
            SummaryRequest(
                text = input.articleText.orEmpty(),
                prompt = current.systemPrompt,
                streamResponses = current.streamResponses,
                useGeminiNanoSummarizationLora = current.useGeminiNanoSummarizationLora,
            ),
        ).collect { event ->
            if (current.streamResponses || event !is StorySummaryEvent.Progress) emit(event)
        }
    }
}

data class LocalSummaryBehavior(
    val systemPrompt: String = LocalSummaryPreparation.SYSTEM_INSTRUCTION,
    val streamResponses: Boolean = true,
    val useGeminiNanoSummarizationLora: Boolean = false,
)

class UnavailableStorySummaryBackend(
    private val reason: String,
) : StorySummaryBackend {
    override fun summarize(input: StorySummaryInput): Flow<StorySummaryEvent> = flow {
        emit(StorySummaryEvent.Failure(reason))
    }
}

data class LocalSummaryAvailability(
    val available: Boolean,
    val downloadableFallbackRequired: Boolean,
    val statusMessage: String? = null,
    val baseModelName: String? = null,
)

/** Adds shared article-text extraction to a platform backend that only performs local inference. */
class ExtractingStorySummaryBackend(
    private val useCase: SummaryUseCase,
    private val textBackend: StorySummaryBackend,
) : StorySummaryBackend {
    override fun summarize(input: StorySummaryInput): Flow<StorySummaryEvent> = flow {
        if (input.hasArticleText) {
            emitAll(textBackend.summarize(input))
            return@flow
        }
        val articleText = try {
            useCase.extractArticleText(input.articleUrl)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            emit(
                StorySummaryEvent.Failure(
                    "Extraction failed: " +
                        (error.message?.takeIf(String::isNotBlank) ?: "Unknown error"),
                ),
            )
            return@flow
        }
        emitAll(
            textBackend.summarize(
                StorySummaryInput(articleUrl = input.articleUrl, articleText = articleText),
            ),
        )
    }
}

sealed interface StorySummaryStatus {
    data object Idle : StorySummaryStatus
    data object Running : StorySummaryStatus
    data object Success : StorySummaryStatus
    data class Failure(val message: String, val canRetryWithBrowser: Boolean = false) : StorySummaryStatus
}

data class StorySummaryState(
    val text: String? = null,
    val sourceInput: String? = null,
    val debugInfo: String? = null,
    val diagnostics: StorySummaryDiagnostics? = null,
    val status: StorySummaryStatus = StorySummaryStatus.Idle,
    val generation: Long = 0,
    val truncated: Boolean = false,
) {
    val complete: Boolean
        get() = status is StorySummaryStatus.Success || status is StorySummaryStatus.Failure
}

data class StorySummaryDiagnostics(
    val mode: StorySummaryMode,
    val backendDetails: String? = null,
    val modelLoadMillis: Long? = null,
    val inputCharacters: Int = 0,
    val timeToFirstOutputMillis: Long? = null,
    val postLoadToFirstOutputMillis: Long? = null,
    val totalTimeMillis: Long? = null,
    val generationTimeMillis: Long? = null,
    val outputCharacters: Int = 0,
    val estimatedOutputTokens: Int = 0,
    val estimatedTokensPerSecond: Double? = null,
)

/**
 * Platform-neutral state machine for story summarization.
 *
 * Platform code supplies the local backend, while the cloud backend is backed directly by the
 * shared Ktor use case. The runtime owns cancellation, progress, failure normalization and the
 * terminal state observed by every UI shell.
 */
class StorySummaryRuntime(
    private val scope: CoroutineScope,
    private val cloudBackend: StorySummaryBackend,
    private val localBackend: StorySummaryBackend,
    private val mockAnswers: () -> Boolean = { false },
    private val cache: RecentSummaryCache? = null,
) {
    private val mutableState = MutableStateFlow(StorySummaryState())
    private var activeJob: Job? = null

    val state: StateFlow<StorySummaryState> = mutableState.asStateFlow()

    private fun cacheKey(url: String) = cache?.let {
        RecentSummaryCache.Key(url, it.configuration(discussion = false, mock = mockAnswers()))
    }

    fun restoreRecent(articleUrl: String): Boolean =
        cache != null && !cache.articles.isEmpty() && restoreRecent(cacheKey(articleUrl))

    private fun restoreRecent(key: RecentSummaryCache.Key?): Boolean {
        val recent = key?.let { cache?.articles?.get(it) } ?: return false
        activeJob?.cancel()
        mutableState.value = recent.copy(generation = state.value.generation + 1)
        return true
    }

    fun start(
        mode: StorySummaryMode,
        input: StorySummaryInput,
        currentText: String? = state.value.text,
    ) {
        val key = cacheKey(input.articleUrl)
        if (restoreRecent(key)) return
        activeJob?.cancel()
        val generation = state.value.generation + 1
        val startedAt = TimeSource.Monotonic.markNow()
        mutableState.value = StorySummaryState(
            text = currentText,
            sourceInput = input.articleText ?: if (mockAnswers()) "Sample article used for mock AI answers." else null,
            diagnostics = StorySummaryDiagnostics(
                mode = mode,
                inputCharacters = input.articleText?.length ?: 0,
            ),
            status = StorySummaryStatus.Running,
            generation = generation,
        )
        activeJob = scope.launch {
            var reachedTerminalState = false
            var modelReadyAtMillis: Long? = null
            try {
                val events = if (mockAnswers()) MockAiResponses.summary() else backend(mode).summarize(input)
                events.collect { event ->
                    if (generation != mutableState.value.generation) return@collect
                    when (event) {
                        is StorySummaryEvent.SourceInput -> mutableState.value = mutableState.value.copy(
                            sourceInput = event.text,
                            diagnostics = mutableState.value.diagnostics?.copy(inputCharacters = event.text.length),
                        )
                        is StorySummaryEvent.DebugInfo -> {
                            if (event.modelLoadMillis != null) {
                                modelReadyAtMillis = startedAt.elapsedNow().inWholeMilliseconds
                            }
                            mutableState.value = mutableState.value.copy(
                                debugInfo = event.value,
                                diagnostics = mutableState.value.diagnostics?.copy(
                                    backendDetails = event.value,
                                    modelLoadMillis = event.modelLoadMillis,
                                ),
                            )
                        }
                        is StorySummaryEvent.Progress -> {
                            val elapsedMillis = startedAt.elapsedNow().inWholeMilliseconds
                            mutableState.value = mutableState.value.copy(
                                text = event.text,
                                diagnostics = outputDiagnostics(
                                    current = mutableState.value.diagnostics,
                                    text = event.text,
                                    elapsedMillis = elapsedMillis,
                                    complete = false,
                                    modelReadyAtMillis = modelReadyAtMillis,
                                ),
                            )
                        }
                        is StorySummaryEvent.Success -> {
                            reachedTerminalState = true
                            val elapsedMillis = startedAt.elapsedNow().inWholeMilliseconds
                            mutableState.value = mutableState.value.copy(
                                text = event.text,
                                diagnostics = outputDiagnostics(
                                    current = mutableState.value.diagnostics,
                                    text = event.text,
                                    elapsedMillis = elapsedMillis,
                                    complete = true,
                                    modelReadyAtMillis = modelReadyAtMillis,
                                ),
                                status = StorySummaryStatus.Success,
                                truncated = event.truncated,
                            )
                            if (key != null && !event.truncated && event.text.isNotBlank()) {
                                cache?.articles?.set(key, mutableState.value)
                            }
                        }
                        is StorySummaryEvent.Failure -> {
                            reachedTerminalState = true
                            fail(mode, event.message, startedAt.elapsedNow().inWholeMilliseconds)
                        }
                    }
                }
                if (!reachedTerminalState && generation == mutableState.value.generation) {
                    fail(
                        mode,
                        "Summary provider completed without a result",
                        startedAt.elapsedNow().inWholeMilliseconds,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (generation == mutableState.value.generation) {
                    fail(
                        mode,
                        error.message?.takeIf(String::isNotBlank) ?: "Unknown error",
                        startedAt.elapsedNow().inWholeMilliseconds,
                    )
                }
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        mutableState.value = mutableState.value.copy(status = StorySummaryStatus.Idle)
    }

    fun dispose() = cancel()

    private fun backend(mode: StorySummaryMode): StorySummaryBackend = when (mode) {
        StorySummaryMode.CLOUD -> cloudBackend
        StorySummaryMode.LOCAL -> localBackend
    }

    private fun fail(mode: StorySummaryMode, detail: String, elapsedMillis: Long) {
        val message = summaryFailureMessage(mode, detail)
        mutableState.value = mutableState.value.copy(
            text = message,
            diagnostics = mutableState.value.diagnostics?.copy(totalTimeMillis = elapsedMillis),
            status = StorySummaryStatus.Failure(message, canRetryWithBrowser =
                strippedSummaryFailure(detail).let { it.startsWith("Extraction failed:", ignoreCase = true) &&
                    !it.contains("HTTP 404") && !it.contains("HTTP 410") }),
        )
    }

    private fun outputDiagnostics(
        current: StorySummaryDiagnostics?,
        text: String,
        elapsedMillis: Long,
        complete: Boolean,
        modelReadyAtMillis: Long?,
    ): StorySummaryDiagnostics? {
        current ?: return null
        val previouslyObservedFirstOutput = current.timeToFirstOutputMillis
        val firstOutputMillis = previouslyObservedFirstOutput
            ?: elapsedMillis.takeIf { text.isNotBlank() }
        val generationMillis = when {
            previouslyObservedFirstOutput != null ->
                (elapsedMillis - previouslyObservedFirstOutput).coerceAtLeast(0L)
            !complete && firstOutputMillis != null -> 0L
            else -> null
        }
        val estimatedTokens = estimateTokenCount(text)
        val estimatedRate = generationMillis
            ?.takeIf { it > 0L && estimatedTokens > 0 }
            ?.let { estimatedTokens * 1_000.0 / it }
        return current.copy(
            timeToFirstOutputMillis = firstOutputMillis,
            postLoadToFirstOutputMillis = current.postLoadToFirstOutputMillis
                ?: if (firstOutputMillis != null && modelReadyAtMillis != null) {
                    (firstOutputMillis - modelReadyAtMillis).coerceAtLeast(0L)
                } else {
                    null
                },
            totalTimeMillis = elapsedMillis,
            generationTimeMillis = generationMillis,
            outputCharacters = text.length,
            estimatedOutputTokens = estimatedTokens,
            estimatedTokensPerSecond = estimatedRate,
        )
    }
}

internal fun summaryFailureMessage(mode: StorySummaryMode, detail: String): String {
    val policyBlocked = mode == StorySummaryMode.LOCAL &&
        (detail.contains("[ErrorCode 4]", ignoreCase = true) ||
            detail.contains("[ErrorCode 11]", ignoreCase = true)) &&
        detail.contains("policy check", ignoreCase = true)
    val reason = strippedSummaryFailure(detail)
    return when {
        policyBlocked -> GEMINI_NANO_POLICY_BLOCKED_MESSAGE
        reason == LOCAL_SUMMARY_ARTICLE_TOO_SHORT || reason == SUMMARY_ARTICLE_HTTP_UNAUTHORIZED ||
            reason == AppleSummaryPromptBudget.CONTEXT_LIMIT_MESSAGE -> reason
        reason.contains("context window", ignoreCase = true) ||
            reason.contains("context limit", ignoreCase = true) ->
            "This article or prompt is too long for the selected model. Try a shorter prompt or another model."
        reason.startsWith("Extraction failed:", ignoreCase = true) -> when {
            reason.contains("browser verification", ignoreCase = true) ->
                "This website requires browser verification${if (reason.contains("HTTP 429")) " (HTTP 429)" else ""}. Open the article to complete the check."
            reason.contains("HTTP 401") -> SUMMARY_ARTICLE_HTTP_UNAUTHORIZED
            reason.contains("HTTP 403") -> "This website doesn't allow Harmonic to read the article for a summary (HTTP 403)."
            reason.contains("HTTP 429") -> "This website requires browser verification or is limiting requests (HTTP 429). Open the article to complete any browser checks."
            reason.contains("HTTP 404") || reason.contains("HTTP 410") -> "This article could not be found on the website."
            reason.contains("no readable text", ignoreCase = true) -> "The page did not provide readable article text. It may need JavaScript to load."
            reason.contains("timeout", ignoreCase = true) || reason.contains("timed out", ignoreCase = true) -> "The website took too long to return the article. Try again."
            reason.contains("App Transport Security", ignoreCase = true) ->
                "Couldn't load the article for a summary because the connection was blocked. Try opening it in your browser."
            else -> "Couldn't read the article for a summary. Check your connection and try again."
        }
        // Native networking diagnostics contain URLs, task IDs and nested NSError dictionaries.
        reason.contains("NSURLErrorDomain") || reason.length > 400 ->
            "Couldn't create a summary. Please try again."
        else -> "${if (mode == StorySummaryMode.LOCAL) "Failed to generate local summary" else "Failed to generate summary"}: $reason"
    }
}

private fun strippedSummaryFailure(detail: String): String {
    var reason = detail.trim()
    val prefixes = listOf("Failed to generate local summary:", "Failed to generate summary:", "Local summarization failed:")
    while (true) {
        val prefix = prefixes.firstOrNull { reason.startsWith(it, ignoreCase = true) } ?: break
        reason = reason.drop(prefix.length).trim()
    }
    return reason
}

private fun estimateTokenCount(text: String): Int =
    if (text.isBlank()) 0 else (text.length + ESTIMATED_CHARACTERS_PER_TOKEN - 1) /
        ESTIMATED_CHARACTERS_PER_TOKEN

private const val ESTIMATED_CHARACTERS_PER_TOKEN = 4

class CloudStorySummaryBackend(
    private val useCase: SummaryUseCase,
    private val config: suspend () -> CloudSummaryConfig,
) : StorySummaryBackend {
    override fun summarize(input: StorySummaryInput): Flow<StorySummaryEvent> = flow {
        val source = if (input.hasArticleText) input.articleText.orEmpty() else {
            try {
                useCase.extractArticleText(input.articleUrl)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                throw com.simon.harmonichackernews.network.SummaryExtractionException(
                    "Extraction failed: ${error.message ?: "Unknown error"}", error,
                )
            }
        }
        // Article extraction may be slow. Check cloud opt-in after it finishes.
        val currentConfig = config()
        // Retain exactly the cloud payload's input, including its configured character limit.
        val prepared = source.trim().take(currentConfig.inputCharacterLimit)
        emit(StorySummaryEvent.SourceInput(prepared))
        useCase.summarizeText(currentConfig, prepared).collect { event ->
            emit(
                when (event) {
                    is CloudSummaryEvent.DebugInfo -> StorySummaryEvent.DebugInfo(event.value)
                    is CloudSummaryEvent.Progress -> StorySummaryEvent.Progress(event.summary)
                    is CloudSummaryEvent.Success -> StorySummaryEvent.Success(event.summary)
                },
            )
        }
    }
}
