package com.simon.harmonichackernews.settings

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class StoryOpeningModeTest {
    private val store = InMemoryKeyValueStore()
    private val repository = AppSettingsRepository(store, store.changes)
    private val transfer = SettingsTransfer(store, InMemoryKeyValueStore())

    @Test
    fun absentAndUnknownChoicesKeepTheOriginalTransition() {
        assertEquals(StoryOpeningMode.Default, repository.snapshot().appearance.storyOpeningMode)
        store.putString(UserPreferenceKeys.STORY_OPENING_MODE, "future-mode")
        assertEquals(StoryOpeningMode.Default, repository.snapshot().appearance.storyOpeningMode)
    }

    @Test
    fun everyModeSurvivesRestartAndBackupRestore() {
        for (mode in StoryOpeningMode.entries) {
            repository.setStoryOpeningMode(mode)
            val reopened = AppSettingsRepository(store, store.changes)
            assertEquals(mode, reopened.snapshot().appearance.storyOpeningMode)

            val backup = transfer.export()
            val restored = InMemoryKeyValueStore()
            val result = SettingsTransfer(restored, InMemoryKeyValueStore()).import(backup)
            assertIs<SettingsImportResult.Imported>(result)
            assertEquals(mode.storedValue, restored.getString(UserPreferenceKeys.STORY_OPENING_MODE))
        }
    }

    @Test
    fun transferRejectsUnknownModesAndSupportsReset() {
        repository.setStoryOpeningMode(StoryOpeningMode.Glide)
        assertFalse(transfer.setValue(UserPreferenceKeys.STORY_OPENING_MODE, JsonPrimitive("future-mode")))
        assertEquals(StoryOpeningMode.Glide, repository.snapshot().appearance.storyOpeningMode)
        assertTrue(transfer.setValue(UserPreferenceKeys.STORY_OPENING_MODE, JsonNull))
        assertEquals(StoryOpeningMode.Default, repository.snapshot().appearance.storyOpeningMode)
    }
}
