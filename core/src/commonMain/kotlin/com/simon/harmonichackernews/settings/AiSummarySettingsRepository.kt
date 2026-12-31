package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.network.AiSummaryProviders
import com.simon.harmonichackernews.network.CloudSummaryConfig
import com.simon.harmonichackernews.network.CloudSummaryDefaults
import com.simon.harmonichackernews.platform.CredentialIds
import com.simon.harmonichackernews.platform.CredentialStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object AiSummaryPreferenceKeys {
    const val ENABLED = "pref_ai_summary_enabled"
    const val MODE = "pref_ai_summary_mode"
    const val BASE_URL = "pref_ai_summary_base_url"
    const val MODEL = "pref_ai_summary_model"
    const val DISCUSSION_SYSTEM_PROMPT = "pref_ai_discussion_system_prompt"
    const val SYSTEM_PROMPT = "pref_ai_summary_system_prompt"
    const val STREAM_RESPONSES = "pref_ai_summary_stream_responses"
    const val AUTO_SUMMARIZE_ARTICLES = "pref_ai_summary_auto_summarize_articles"
    const val GEMINI_NANO_SUMMARY_MODE = "pref_ai_summary_gemini_nano_summary_mode"
    const val ENABLE_BOLD_FORMATTING = "pref_ai_summary_enable_bold_formatting"
    const val SHOW_ADDITIONAL_INFO = "pref_debug_show_llm_summary_info"
}

enum class GeminiNanoSummaryMode(val storedValue: String) {
    SYSTEM_PROMPT("system_prompt"),
    THREE_BULLETS("three_bullets");

    companion object {
        fun fromStored(value: String?): GeminiNanoSummaryMode =
            entries.firstOrNull { it.storedValue == value } ?: SYSTEM_PROMPT
    }
}

enum class AiSummaryMode(val storedValue: String) {
    LOCAL("local"),
    CLOUD("cloud");

    companion object {
        fun fromStored(value: String?): AiSummaryMode =
            entries.firstOrNull { it.storedValue == value } ?: CLOUD
    }
}

enum class AiSummaryTextSetting { API_KEY, SYSTEM_PROMPT, DISCUSSION_SYSTEM_PROMPT }

data class AiSummarySettingsSnapshot(
    val explicitlyEnabled: Boolean,
    val mode: AiSummaryMode,
    val baseUrl: String,
    val apiKey: String,
    val model: String,
    val systemPrompt: String,
    val discussionSystemPrompt: String,
    val streamResponses: Boolean,
    val autoSummarizeArticles: Boolean,
    val geminiNanoSummaryMode: GeminiNanoSummaryMode,
    val enableBoldFormatting: Boolean,
    val showAdditionalInfo: Boolean,
    val credentialsLoaded: Boolean = true,
) {
    val requestModel: String get() = AiSummaryProviders.getModelForRequest(baseUrl, model)

    val cloudConfigurationComplete: Boolean
        get() = baseUrl.isNotBlank() && apiKey.isNotBlank() && model.isNotBlank() &&
            systemPrompt.isNotBlank()

    fun configurationComplete(localConfigurationReady: Boolean): Boolean =
        if (mode == AiSummaryMode.LOCAL) localConfigurationReady else cloudConfigurationComplete

    val cloudEnabled: Boolean get() = explicitlyEnabled && mode == AiSummaryMode.CLOUD

    fun enabled(localConfigurationReady: Boolean): Boolean =
        explicitlyEnabled && configurationComplete(localConfigurationReady)

    val apiKeyPreview: String
        get() = if (apiKey.isBlank()) "Not set" else apiKey.take(8) + "…"
}

data class AiBaseUrlUpdate(
    val provider: AiSummaryProviders.Provider?,
    val needsDefaultModel: Boolean,
)

/** Portable persistence, validation and provider-transition rules for AI summaries. */
class AiSummarySettingsRepository(
    private val store: KeyValueStore,
    private val credentials: CredentialStore,
    changes: Flow<Unit>,
    private val credentialDispatcher: CoroutineDispatcher = Dispatchers.Default,
    val cloudAiSupported: Boolean = true,
) {
    private val credentialMutex = Mutex()
    private val apiKeyState = MutableStateFlow<String?>(if (cloudAiSupported) null else "")

    /** Host restrictions also apply to restored settings, before any UI is opened. */
    val mode: AiSummaryMode
        get() = if (cloudAiSupported) {
            AiSummaryMode.fromStored(store.getString(AiSummaryPreferenceKeys.MODE))
        } else {
            AiSummaryMode.LOCAL
        }

    val modeUpdates: Flow<AiSummaryMode> = changes
        .onStart { emit(Unit) }
        .map { mode }
        .distinctUntilChanged()

    fun snapshot(): AiSummarySettingsSnapshot = AiSummarySettingsSnapshot(
        explicitlyEnabled = store.getBoolean(AiSummaryPreferenceKeys.ENABLED, false),
        mode = mode,
        baseUrl = store.getString(
            AiSummaryPreferenceKeys.BASE_URL,
            AiSummaryProviders.defaultBaseUrl,
        ) ?: AiSummaryProviders.defaultBaseUrl,
        apiKey = apiKeyState.value.orEmpty(),
        model = store.getString(AiSummaryPreferenceKeys.MODEL, "").orEmpty(),
        systemPrompt = store.getString(
            AiSummaryPreferenceKeys.SYSTEM_PROMPT,
            CloudSummaryDefaults.SYSTEM_PROMPT,
        ) ?: CloudSummaryDefaults.SYSTEM_PROMPT,
        discussionSystemPrompt = store.getString(AiSummaryPreferenceKeys.DISCUSSION_SYSTEM_PROMPT)
            ?.takeIf(String::isNotBlank) ?: CloudSummaryDefaults.DISCUSSION_SYSTEM_PROMPT,
        streamResponses = store.getBoolean(AiSummaryPreferenceKeys.STREAM_RESPONSES, true),
        autoSummarizeArticles = store.getBoolean(
            AiSummaryPreferenceKeys.AUTO_SUMMARIZE_ARTICLES,
            false,
        ),
        geminiNanoSummaryMode = GeminiNanoSummaryMode.fromStored(
            store.getString(AiSummaryPreferenceKeys.GEMINI_NANO_SUMMARY_MODE),
        ),
        enableBoldFormatting = store.getBoolean(
            AiSummaryPreferenceKeys.ENABLE_BOLD_FORMATTING,
            true,
        ),
        showAdditionalInfo = store.getBoolean(
            AiSummaryPreferenceKeys.SHOW_ADDITIONAL_INFO,
            false,
        ),
        credentialsLoaded = apiKeyState.value != null,
    )

    val updates: Flow<AiSummarySettingsSnapshot> = merge(
        changes,
        apiKeyState.filterNotNull().map { Unit },
    ).onStart {
        ensureApiKeyLoaded()
    }.map {
        snapshot()
    }.distinctUntilChanged()

    suspend fun awaitSnapshot(): AiSummarySettingsSnapshot {
        ensureApiKeyLoaded()
        return snapshot()
    }

    fun setEnabled(value: Boolean) {
        // Pin the selected mode before granting permission, even if local discovery is still running.
        if (value && !store.contains(AiSummaryPreferenceKeys.MODE)) setMode(mode)
        store.putBoolean(AiSummaryPreferenceKeys.ENABLED, value)
    }

    fun setMode(value: AiSummaryMode) {
        if (value == AiSummaryMode.CLOUD && !cloudAiSupported) return
        // An opt-in applies only to the selected mode. In particular, a fallback when a
        // local model disappears must never silently send content to a cloud service.
        if (mode != value && store.getBoolean(AiSummaryPreferenceKeys.ENABLED, false)) setEnabled(false)
        store.putString(AiSummaryPreferenceKeys.MODE, value.storedValue)
    }

    /** Select a usable built-in local provider without replacing a saved mode or enable choice. */
    fun preferLocalModeByDefault(localAvailable: Boolean) {
        if (localAvailable && !store.contains(AiSummaryPreferenceKeys.MODE) &&
            !store.getBoolean(AiSummaryPreferenceKeys.ENABLED, false)
        ) {
            setMode(AiSummaryMode.LOCAL)
        }
    }

    fun forceCloudMode() {
        // Do not persist the cloud fallback as a user choice before local support is available.
        if (snapshot().mode == AiSummaryMode.LOCAL) setMode(AiSummaryMode.CLOUD)
    }

    fun setStreamResponses(value: Boolean) {
        store.putBoolean(AiSummaryPreferenceKeys.STREAM_RESPONSES, value)
    }

    fun setAutoSummarizeArticles(value: Boolean) {
        store.putBoolean(AiSummaryPreferenceKeys.AUTO_SUMMARIZE_ARTICLES, value)
    }

    fun setGeminiNanoSummaryMode(value: GeminiNanoSummaryMode) {
        store.putString(AiSummaryPreferenceKeys.GEMINI_NANO_SUMMARY_MODE, value.storedValue)
    }

    fun setEnableBoldFormatting(value: Boolean) {
        store.putBoolean(AiSummaryPreferenceKeys.ENABLE_BOLD_FORMATTING, value)
    }

    fun setShowAdditionalInfo(value: Boolean) {
        store.putBoolean(AiSummaryPreferenceKeys.SHOW_ADDITIONAL_INFO, value)
    }

    fun disableIfConfigurationIncomplete(
        localConfigurationReady: Boolean,
        configurationResolved: Boolean = true,
    ): Boolean {
        if (!configurationResolved || mode == AiSummaryMode.CLOUD) return false
        val current = snapshot()
        if (!current.credentialsLoaded) return false
        if (!current.explicitlyEnabled || current.configurationComplete(localConfigurationReady)) {
            return false
        }
        setEnabled(false)
        return true
    }

    suspend fun text(setting: AiSummaryTextSetting): String = when (setting) {
        AiSummaryTextSetting.API_KEY -> ensureApiKeyLoaded()
        AiSummaryTextSetting.DISCUSSION_SYSTEM_PROMPT -> snapshot().discussionSystemPrompt
        AiSummaryTextSetting.SYSTEM_PROMPT -> snapshot().systemPrompt
    }

    suspend fun setText(setting: AiSummaryTextSetting, value: String): Boolean = when (setting) {
        AiSummaryTextSetting.API_KEY -> withContext(credentialDispatcher) {
            credentialMutex.withLock {
                credentials.write(CredentialIds.AI_SUMMARY_API_KEY, value).also { saved ->
                    if (saved) apiKeyState.value = value
                }
            }
        }
        AiSummaryTextSetting.DISCUSSION_SYSTEM_PROMPT -> {
            store.putString(AiSummaryPreferenceKeys.DISCUSSION_SYSTEM_PROMPT, value.takeIf(String::isNotBlank))
            true
        }
        AiSummaryTextSetting.SYSTEM_PROMPT -> {
            store.putString(AiSummaryPreferenceKeys.SYSTEM_PROMPT, value)
            true
        }
    }

    fun setBaseUrl(value: String): AiBaseUrlUpdate {
        val previous = snapshot()
        val oldProvider = AiSummaryProviders.getProviderForBaseUrl(previous.baseUrl)
        val newProvider = AiSummaryProviders.getProviderForBaseUrl(value)
        store.putString(AiSummaryPreferenceKeys.BASE_URL, value)
        if (newProvider != null && newProvider.id != oldProvider?.id) {
            val translated = oldProvider?.let {
                AiSummaryProviders.translateModelId(it, newProvider, previous.model)
            }.orEmpty()
            if (translated.isEmpty()) {
                store.remove(AiSummaryPreferenceKeys.MODEL)
            } else {
                store.putString(AiSummaryPreferenceKeys.MODEL, translated)
            }
        }
        return AiBaseUrlUpdate(
            provider = newProvider,
            needsDefaultModel = newProvider != null && !store.contains(AiSummaryPreferenceKeys.MODEL),
        )
    }

    fun modelForPicker(): String = snapshot().requestModel

    fun setModelForCurrentProvider(openRouterModelId: String) {
        val current = snapshot()
        store.putString(
            AiSummaryPreferenceKeys.MODEL,
            AiSummaryProviders.getModelForRequest(current.baseUrl, openRouterModelId),
        )
    }

    fun setModel(value: String) {
        store.putString(AiSummaryPreferenceKeys.MODEL, value)
    }

    suspend fun clearApiKey(): Boolean = withContext(credentialDispatcher) {
        credentialMutex.withLock {
            credentials.remove(CredentialIds.AI_SUMMARY_API_KEY).also { removed ->
                if (removed) apiKeyState.value = ""
            }
        }
    }

    suspend fun cloudConfig(): CloudSummaryConfig {
        check(cloudAiSupported) { "Cloud AI is unavailable on this platform" }
        val current = awaitSnapshot()
        check(current.cloudEnabled) { "Cloud AI is turned off." }
        return CloudSummaryConfig(
            baseUrl = current.baseUrl,
            apiKey = current.apiKey,
            model = current.model,
            systemPrompt = current.systemPrompt,
            streamResponses = current.streamResponses,
        )
    }

    private suspend fun ensureApiKeyLoaded(): String {
        apiKeyState.value?.let { return it }
        return withContext(credentialDispatcher) {
            credentialMutex.withLock {
                apiKeyState.value ?: runCatching {
                    credentials.read(CredentialIds.AI_SUMMARY_API_KEY)
                }.getOrNull().orEmpty().also { apiKeyState.value = it }
            }
        }
    }
}
