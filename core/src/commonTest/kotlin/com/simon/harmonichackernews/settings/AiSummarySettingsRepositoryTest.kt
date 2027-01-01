package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.network.AiSummaryProviders
import com.simon.harmonichackernews.network.CloudSummaryDefaults
import com.simon.harmonichackernews.platform.CredentialIds
import com.simon.harmonichackernews.platform.CredentialStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest

class AiSummarySettingsRepositoryTest {
    @Test
    fun customModelIdsRoundTripThroughPickerAndCloudConfiguration() = runTest {
        for (url in listOf("https://api.groq.com/openai/v1", "https://api.deepseek.com/v1")) {
            val legacyId = "deepseek/deepseek-v4-pro"
            val store = TestKeyValueStore(mapOf(
                AiSummaryPreferenceKeys.BASE_URL to url,
                AiSummaryPreferenceKeys.MODEL to legacyId,
            ))
            val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())
            assertFailsWith<IllegalStateException> { repository.cloudConfig() }
            repository.setEnabled(true)
            assertEquals(legacyId, repository.modelForPicker())
            assertEquals(legacyId, repository.cloudConfig().model)
            for (id in listOf("openai/gpt-oss-120b", "team/private-model:free", " padded ")) {
                repository.setModelForCurrentProvider(id)
                assertEquals(id, store.getString(AiSummaryPreferenceKeys.MODEL))
                assertEquals(id, repository.modelForPicker())
                assertEquals(id, repository.cloudConfig().model)
            }
        }
    }

    @Test
    fun observingModesReadsOnlyModeChangesAndLeavesCredentialsUnloaded() = runTest {
        val store = TestKeyValueStore()
        val changes = flow {
            store.putBoolean(AiSummaryPreferenceKeys.ENABLED, true)
            emit(Unit)
            store.putString(AiSummaryPreferenceKeys.MODE, AiSummaryMode.LOCAL.storedValue)
            emit(Unit)
        }
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), changes)

        assertEquals(listOf(AiSummaryMode.CLOUD, AiSummaryMode.LOCAL), repository.modeUpdates.toList())
        assertFalse(repository.snapshot().credentialsLoaded)
    }

    @Test
    fun localOnlyHostIgnoresSavedCloudConfigurationAndCannotFallBackToCloud() = runTest {
        val store = TestKeyValueStore(mapOf(
            AiSummaryPreferenceKeys.MODE to AiSummaryMode.CLOUD.storedValue,
            AiSummaryPreferenceKeys.MODEL to "saved-cloud-model",
            AiSummaryPreferenceKeys.ENABLED to true,
        ))
        val credentials = TestCredentialStore(mapOf(CredentialIds.AI_SUMMARY_API_KEY to "saved-key"))
        val repository = AiSummarySettingsRepository(
            store, credentials, emptyFlow(), cloudAiSupported = false,
        )

        val settings = repository.awaitSnapshot()
        assertEquals(AiSummaryMode.LOCAL, settings.mode)
        assertEquals("", settings.apiKey)
        assertTrue(settings.credentialsLoaded)
        assertFalse(settings.enabled(localConfigurationReady = false))
        assertTrue(settings.enabled(localConfigurationReady = true))
        repository.forceCloudMode()
        repository.setMode(AiSummaryMode.CLOUD)
        assertEquals(AiSummaryMode.LOCAL, repository.snapshot().mode)
        assertFailsWith<IllegalStateException> { repository.cloudConfig() }

        // Applying a host restriction must not erase saved configuration or an explicit opt-out.
        assertEquals("saved-key", credentials.read(CredentialIds.AI_SUMMARY_API_KEY))
        assertEquals("saved-cloud-model", store.getString(AiSummaryPreferenceKeys.MODEL))
        repository.setEnabled(false)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))
    }

    @Test
    fun localOnlyHostUsesLocalModeBeforeAnySettingsHaveBeenSaved() {
        val repository = AiSummarySettingsRepository(
            TestKeyValueStore(), TestCredentialStore(), emptyFlow(), cloudAiSupported = false,
        )
        assertEquals(AiSummaryMode.LOCAL, repository.snapshot().mode)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = false))
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))
        repository.setEnabled(true)
        assertTrue(repository.snapshot().enabled(localConfigurationReady = true))
    }

    @Test
    fun defaultsAndValidationArePortable() {
        val repository = AiSummarySettingsRepository(
            TestKeyValueStore(),
            TestCredentialStore(),
            emptyFlow(),
        )

        val settings = repository.snapshot()
        assertEquals(AiSummaryMode.CLOUD, settings.mode)
        assertEquals(AiSummaryProviders.defaultBaseUrl, settings.baseUrl)
        assertEquals(CloudSummaryDefaults.SYSTEM_PROMPT, settings.systemPrompt)
        assertEquals(GeminiNanoSummaryMode.SYSTEM_PROMPT, settings.geminiNanoSummaryMode)
        assertFalse(settings.autoSummarizeArticles)
        assertTrue(settings.enableBoldFormatting)
        assertFalse(settings.showAdditionalInfo)
        assertFalse(settings.cloudConfigurationComplete)
        assertFalse(settings.enabled(localConfigurationReady = false))
    }

    @Test
    fun availableBuiltInLocalProviderDoesNotEnableSummaries() {
        val store = TestKeyValueStore()
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())

        repository.preferLocalModeByDefault(localAvailable = true)

        val settings = repository.snapshot()
        assertEquals(AiSummaryMode.LOCAL, settings.mode)
        assertFalse(settings.enabled(localConfigurationReady = true))
        assertFalse(settings.explicitlyEnabled)
        assertFalse(settings.enabled(localConfigurationReady = false))
    }

    @Test
    fun unavailableLocalProviderDoesNotPersistCloudFallback() {
        val store = TestKeyValueStore()
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())

        repository.preferLocalModeByDefault(localAvailable = false)
        repository.forceCloudMode()

        assertEquals(AiSummaryMode.CLOUD, repository.snapshot().mode)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = false))
        assertFalse(store.contains(AiSummaryPreferenceKeys.MODE))

        repository.preferLocalModeByDefault(localAvailable = true)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))
    }

    @Test
    fun localDefaultPreservesExplicitOffAndProviderChoices() {
        val repository = AiSummarySettingsRepository(
            TestKeyValueStore(), TestCredentialStore(), emptyFlow(),
        )
        repository.setEnabled(false)
        repository.preferLocalModeByDefault(localAvailable = true)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))

        repository.setMode(AiSummaryMode.CLOUD)
        repository.preferLocalModeByDefault(localAvailable = true)
        assertEquals(AiSummaryMode.CLOUD, repository.snapshot().mode)

        repository.setMode(AiSummaryMode.LOCAL)
        repository.preferLocalModeByDefault(localAvailable = false)
        assertEquals(AiSummaryMode.LOCAL, repository.snapshot().mode)
        repository.forceCloudMode()
        assertEquals(AiSummaryMode.CLOUD, repository.snapshot().mode)
    }

    @Test
    fun credentialsAndModelsAloneDoNotEnableAiAndCloudSetupCanStayPending() = runTest {
        val repository = AiSummarySettingsRepository(TestKeyValueStore(), TestCredentialStore(), emptyFlow())
        repository.setText(AiSummaryTextSetting.API_KEY, "secret")
        repository.setModel("configured")
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))
        repository.setModel("")
        repository.setEnabled(true)
        assertFalse(repository.disableIfConfigurationIncomplete(localConfigurationReady = false))
        assertTrue(repository.snapshot().cloudEnabled)
        assertFalse(repository.snapshot().enabled(localConfigurationReady = true))
        repository.setModel("configured")
        assertTrue(repository.snapshot().enabled(localConfigurationReady = false))
        repository.preferLocalModeByDefault(localAvailable = true)
        assertTrue(repository.snapshot().cloudEnabled)
        repository.setMode(AiSummaryMode.LOCAL)
        assertFalse(repository.snapshot().explicitlyEnabled)
        repository.setEnabled(true)
        repository.forceCloudMode()
        assertEquals(AiSummaryMode.CLOUD, repository.mode)
        assertFalse(repository.snapshot().cloudEnabled)
    }

    @Test
    fun incompleteExplicitLocalConfigurationIsDisabled() = runTest {
        val store = TestKeyValueStore(mapOf(AiSummaryPreferenceKeys.ENABLED to true, AiSummaryPreferenceKeys.MODE to "local"))
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())

        repository.awaitSnapshot()
        assertTrue(repository.disableIfConfigurationIncomplete(localConfigurationReady = false))
        assertFalse(store.getBoolean(AiSummaryPreferenceKeys.ENABLED, true))
        assertFalse(repository.disableIfConfigurationIncomplete(localConfigurationReady = false))
    }

    @Test
    fun unresolvedConfigurationNeverPersistsDisabledState() = runTest {
        val store = TestKeyValueStore(mapOf(AiSummaryPreferenceKeys.ENABLED to true, AiSummaryPreferenceKeys.MODE to "local"))
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())

        repository.awaitSnapshot()
        assertFalse(
            repository.disableIfConfigurationIncomplete(
                localConfigurationReady = false,
                configurationResolved = false,
            ),
        )
        assertTrue(store.getBoolean(AiSummaryPreferenceKeys.ENABLED, false))
    }

    @Test
    fun providerChangesTranslateCompatibleModelsAndClearIncompatibleModels() {
        val store = TestKeyValueStore(
            mapOf(
                AiSummaryPreferenceKeys.BASE_URL to AiSummaryProviders.defaultBaseUrl,
                AiSummaryPreferenceKeys.MODEL to "openai/gpt-4o",
            ),
        )
        val repository = AiSummarySettingsRepository(store, TestCredentialStore(), emptyFlow())

        val openAiUpdate = repository.setBaseUrl(AiSummaryProviders.OPENAI.baseUrl)
        assertEquals("gpt-4o", repository.snapshot().model)
        assertFalse(openAiUpdate.needsDefaultModel)

        val googleUpdate = repository.setBaseUrl(AiSummaryProviders.GOOGLE.baseUrl)
        assertEquals("", repository.snapshot().model)
        assertTrue(googleUpdate.needsDefaultModel)
        assertEquals(AiSummaryProviders.PROVIDER_GOOGLE, googleUpdate.provider?.id)
    }

    @Test
    fun secureTextUsesCredentialBoundary() = runTest {
        val credentials = TestCredentialStore()
        val repository = AiSummarySettingsRepository(TestKeyValueStore(), credentials, emptyFlow())

        assertEquals("Not set", repository.snapshot().apiKeyPreview)
        for (value in listOf("secret", "example-key-much-longer-than-a-preview")) {
            assertTrue(repository.setText(AiSummaryTextSetting.API_KEY, value))
            assertEquals("Key saved", repository.snapshot().apiKeyPreview)
            assertEquals(value, repository.snapshot().apiKey)
        }
        assertTrue(repository.setText(AiSummaryTextSetting.API_KEY, ""))
        assertEquals("Not set", repository.snapshot().apiKeyPreview)
        assertNull(credentials.read("unrelated"))
    }

    @Test
    fun snapshotDoesNotSynchronouslyReadCredentials() = runTest {
        val credentials = TestCredentialStore(
            mapOf(CredentialIds.AI_SUMMARY_API_KEY to "secret"),
        )
        val repository = AiSummarySettingsRepository(TestKeyValueStore(), credentials, emptyFlow())

        assertFalse(repository.snapshot().credentialsLoaded)
        assertEquals("", repository.snapshot().apiKey)
        assertEquals("secret", repository.awaitSnapshot().apiKey)
    }

    @Test
    fun localBehaviorPreferencesRoundTrip() {
        val repository = AiSummarySettingsRepository(
            TestKeyValueStore(),
            TestCredentialStore(),
            emptyFlow(),
        )

        repository.setAutoSummarizeArticles(true)
        repository.setGeminiNanoSummaryMode(GeminiNanoSummaryMode.THREE_BULLETS)
        repository.setEnableBoldFormatting(false)
        repository.setShowAdditionalInfo(true)

        assertTrue(repository.snapshot().autoSummarizeArticles)
        assertEquals(
            GeminiNanoSummaryMode.THREE_BULLETS,
            repository.snapshot().geminiNanoSummaryMode,
        )
        assertFalse(repository.snapshot().enableBoldFormatting)
        assertTrue(repository.snapshot().showAdditionalInfo)
    }
}

internal class TestCredentialStore(
    initialValues: Map<String, String> = emptyMap(),
) : CredentialStore {
    private val values = initialValues.toMutableMap()

    override fun read(id: String): String? = values[id]

    override fun write(id: String, value: String): Boolean {
        values[id] = value
        return true
    }

    override fun remove(id: String): Boolean {
        values.remove(id)
        return true
    }
}
