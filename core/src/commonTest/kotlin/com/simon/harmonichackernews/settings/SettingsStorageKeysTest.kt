package com.simon.harmonichackernews.settings

import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class SettingsStorageKeysTest {
    @Test
    fun existingHeaderAndGlassKeysRemainReadableWritableAndResettable() {
        val store = InMemoryKeyValueStore()
        val buttons = CommentsHeaderButton.entries.filter { it.configurable }
        buttons.forEach { store.putBoolean("pref_comments_header_button_${it.name.lowercase()}", false) }
        GlassSurface.entries.forEach { store.putString("pref_glass_${it.name.lowercase()}_preset", "Clear") }

        val settings = StoredUserSettings(store, emptyFlow())
        assertEquals(buttons.associateWith { false }, settings.comments.headerButtons.overrides)
        assertEquals(GlassSurface.entries.associateWith { GlassPreset.Clear }, settings.appearance.glass.presets)

        val mutator = StoredSettingsMutator(store)
        buttons.forEach { mutator.setCommentsHeaderButton(it, true) }
        GlassSurface.entries.forEach { mutator.setGlassPreset(it, GlassPreset.Prism) }
        buttons.forEach {
            assertEquals(true, store.getBoolean("pref_comments_header_button_${it.name.lowercase()}", false))
        }
        GlassSurface.entries.forEach {
            assertEquals("Prism", store.getString("pref_glass_${it.name.lowercase()}_preset"))
        }

        mutator.resetCommentsHeaderButtons()
        mutator.resetSurfaceEffects()
        buttons.forEach { assertFalse(store.contains("pref_comments_header_button_${it.name.lowercase()}")) }
        GlassSurface.entries.forEach { assertFalse(store.contains("pref_glass_${it.name.lowercase()}_preset")) }
        assertEquals(emptyMap(), settings.comments.headerButtons.overrides)
        assertEquals(emptyMap(), settings.appearance.glass.presets)
        assertEquals(emptyMap(), settings.appearance.glass.enabled)
    }
}
