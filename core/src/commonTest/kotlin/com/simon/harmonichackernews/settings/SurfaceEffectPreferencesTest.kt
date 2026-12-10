package com.simon.harmonichackernews.settings

import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SurfaceEffectPreferencesTest {
    private val store = TestKeyValueStore()
    private val repository = AppSettingsRepository(store, emptyFlow(), defaultSurfaceEffectMode = SurfaceEffectMode.Glass)

    private fun read() = repository.snapshot().surfaceEffects

    @Test fun switchesAndPresetsRoundTripIndependently() {
        val defaults = read()
        for (surface in GlassSurface.entries) {
            val original = defaults.modeFor(surface)
            assertEquals(if (surface.followsAppearance) SurfaceEffectMode.Glass else SurfaceEffectMode.Solid, original)
            repository.setGlassEnabled(surface, true)
            for (preset in GlassPreset.entries) {
                repository.setGlassPreset(surface, preset)
                assertEquals(preset, read().glass.preset(surface))
                for (other in GlassSurface.entries - surface) {
                    assertEquals(defaults.glass.preset(other), read().glass.preset(other))
                }
            }
            assertEquals(SurfaceEffectMode.Glass, read().modeFor(surface))
            repository.setGlassEnabled(surface, false)
            assertEquals(SurfaceEffectMode.Solid, read().modeFor(surface))
            assertEquals(GlassPreset.entries.last(), read().glass.preset(surface))
            for (other in GlassSurface.entries - surface) assertEquals(defaults.modeFor(other), read().modeFor(other))
            repository.resetSurfaceEffects()
            assertEquals(defaults, read())
        }
    }

    @Test fun selectingAMaterialSetsBothBackgroundsAndRetainsSurfacePresets() {
        for (surface in GlassSurface.entries) repository.setGlassPresetAndEnable(surface, GlassPreset.Clear)
        for (mode in listOf(SurfaceEffectMode.Solid, SurfaceEffectMode.Frosted, SurfaceEffectMode.Glass)) {
            repository.setPostBackgroundStyle(PostBackgroundStyle.RepeatImage)
            repository.setHeaderBackgroundStyle(PostBackgroundStyle.RepeatImage)
            repository.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, false)
            repository.setStoryString(StoryStringPreference.DISPLAY_STYLE, DisplayStyle.FLAT.storedValue)
            repository.setSurfaceEffectMode(mode)
            val settings = repository.snapshot()
            for (surface in GlassSurface.entries) {
                val expected = if (mode == SurfaceEffectMode.Frosted && !surface.followsAppearance) SurfaceEffectMode.Solid else mode
                assertEquals(expected, settings.surfaceEffects.modeFor(surface))
                assertEquals(GlassPreset.Clear, settings.appearance.glass.preset(surface))
            }
            assertEquals(mode == SurfaceEffectMode.Glass, settings.story.glassPosts)
            assertEquals(mode == SurfaceEffectMode.Glass, settings.comments.glassHeader)
            val background = when (mode) {
                SurfaceEffectMode.Solid -> PostBackgroundStyle.Solid
                SurfaceEffectMode.Frosted -> PostBackgroundStyle.Gradient
                SurfaceEffectMode.Glass -> PostBackgroundStyle.RepeatImage
            }
            assertEquals(background, settings.story.backgroundStyle)
            assertEquals(background, settings.comments.headerTint.backgroundStyle)
            assertEquals(mode != SurfaceEffectMode.Solid, settings.story.tintCardsFromImages)
            assertEquals(if (mode == SurfaceEffectMode.Solid) DisplayStyle.FLAT else DisplayStyle.STANDARD, settings.story.displayStyle)
        }
    }

    @Test fun glassHostDefaultsToBlurredBackgroundsAndHonorsExplicitChoices() {
        fun assertBackgrounds(settings: AppSettings, expected: PostBackgroundStyle) {
            assertEquals(expected, settings.story.backgroundStyle)
            assertEquals(expected, settings.comments.headerTint.backgroundStyle)
        }
        assertBackgrounds(repository.snapshot(), PostBackgroundStyle.RepeatImage)
        val restored = InMemoryKeyValueStore()
        SettingsTransfer(restored, InMemoryKeyValueStore()).import(SettingsTransfer(store, InMemoryKeyValueStore()).export())
        val restoredSettings = AppSettingsRepository(restored, emptyFlow(), defaultSurfaceEffectMode = SurfaceEffectMode.Glass)
        assertBackgrounds(restoredSettings.snapshot(), PostBackgroundStyle.RepeatImage)
        repository.setPostBackgroundStyle(PostBackgroundStyle.Solid)
        repository.setHeaderBackgroundStyle(PostBackgroundStyle.Solid)
        assertBackgrounds(repository.snapshot(), PostBackgroundStyle.Solid)
        repository.resetSurfaceEffects()
        assertBackgrounds(repository.snapshot(), PostBackgroundStyle.RepeatImage)
    }

    @Test fun resetRestoresTheHostMaterialAndEveryPresetAfterManualOverrides() {
        val defaults = read()
        repository.setSurfaceEffectMode(SurfaceEffectMode.Solid)
        for (surface in GlassSurface.entries) {
            repository.setGlassPresetAndEnable(surface, GlassPreset.Ripple)
            assertEquals(SurfaceEffectMode.Glass, read().modeFor(surface))
            assertEquals(GlassPreset.Ripple, read().glass.preset(surface))
        }
        repository.resetSurfaceEffects()
        assertEquals(defaults, read())
        assertFalse(store.contains(SurfaceEffectMode.STORAGE_KEY))
        for (surface in GlassSurface.entries) {
            assertFalse(store.contains(surface.enabledKey))
            assertFalse(store.contains(surface.presetKey))
            assertEquals(surface.defaultPreset, read().glass.preset(surface))
        }
    }

    @Test fun postsAndHeaderShareSwitchesWithTheirOwnSettings() {
        repository.setStoryBoolean(StoryBooleanPreference.GLASS_POSTS, true)
        repository.setCommentBoolean(CommentBooleanPreference.GLASS_HEADER, true)
        for (surface in listOf(GlassSurface.Posts, GlassSurface.Header)) {
            assertEquals(SurfaceEffectMode.Glass, read().modeFor(surface))
            repository.setGlassEnabled(surface, false)
        }
        assertFalse(repository.snapshot().story.glassPosts)
        assertFalse(repository.snapshot().comments.glassHeader)
    }

    @Test fun resetKeepsGlassAndRestoresItsSwitchesPresetsAndBackgrounds() {
        val repository = AppSettingsRepository(store, emptyFlow())
        repository.setSurfaceEffectMode(SurfaceEffectMode.Glass)
        val defaults = repository.snapshot()
        for (surface in GlassSurface.entries) {
            repository.setGlassPreset(surface, GlassPreset.Ripple)
            repository.setGlassEnabled(surface, false)
        }
        repository.setPostBackgroundStyle(PostBackgroundStyle.Gradient)
        repository.setHeaderBackgroundStyle(PostBackgroundStyle.Solid)
        repository.setPostBlurRadius(8)
        repository.setHeaderBlurRadius(40)

        repository.resetSurfaceEffects()

        val reset = repository.snapshot()
        assertEquals(defaults.surfaceEffects, reset.surfaceEffects)
        assertEquals(defaults.story.backgroundStyle, reset.story.backgroundStyle)
        assertEquals(defaults.comments.headerTint, reset.comments.headerTint)
        assertEquals(24, reset.appearance.glass.postBlurRadius)
        assertEquals(24, reset.appearance.glass.headerBlurRadius)
    }

    @Test fun blurRadiiClampAndSurviveBackupIndependently() {
        repository.setPostBlurRadius(2)
        repository.setHeaderBlurRadius(60)
        assertEquals(8, read().glass.postBlurRadius)
        assertEquals(40, read().glass.headerBlurRadius)

        val destination = InMemoryKeyValueStore()
        SettingsTransfer(destination, InMemoryKeyValueStore()).import(SettingsTransfer(store, InMemoryKeyValueStore()).export())
        val restored = AppSettingsRepository(destination, emptyFlow()).snapshot().appearance.glass
        assertEquals(8, restored.postBlurRadius)
        assertEquals(40, restored.headerBlurRadius)
    }

    @Test fun backgroundChoicesAreExclusivePerSurfaceAndSurviveBackup() {
        repository.setSurfaceEffectMode(SurfaceEffectMode.Solid)
        repository.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, false)
        repository.setStoryString(StoryStringPreference.DISPLAY_STYLE, DisplayStyle.FLAT.storedValue)
        store.putBoolean(UserPreferenceKeys.GRADIENT_POSTS, true)
        store.putBoolean(UserPreferenceKeys.REPEAT_STORY_IMAGE, true)
        assertEquals(PostBackgroundStyle.Gradient, repository.snapshot().story.backgroundStyle)
        for (post in PostBackgroundStyle.entries) for (header in PostBackgroundStyle.entries) {
            repository.setPostBackgroundStyle(post)
            repository.setHeaderBackgroundStyle(header)
            val destination = InMemoryKeyValueStore()
            SettingsTransfer(destination, InMemoryKeyValueStore()).import(SettingsTransfer(store, InMemoryKeyValueStore()).export())
            val settings = AppSettingsRepository(destination, emptyFlow()).snapshot()
            assertEquals(post, settings.story.backgroundStyle)
            assertEquals(header, settings.comments.headerTint.backgroundStyle)
            assertFalse(store.getBoolean(UserPreferenceKeys.GRADIENT_POSTS, false) &&
                store.getBoolean(UserPreferenceKeys.REPEAT_STORY_IMAGE, false))
            if (post == PostBackgroundStyle.Gradient) {
                assertTrue(settings.story.tintCardsFromImages)
                assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
            }
        }
        assertEquals(PostBackgroundStyle.RepeatImage, PostBackgroundStyle.RepeatImage.effective(previewImage = true, tint = false))
        assertEquals(PostBackgroundStyle.Solid, PostBackgroundStyle.RepeatImage.effective(previewImage = false))
        for (reset in listOf({ repository.resetSurfaceEffects() }, { repository.clearPaletteTint() })) {
            repository.setPostBackgroundStyle(PostBackgroundStyle.Gradient)
            repository.setHeaderBackgroundStyle(PostBackgroundStyle.RepeatImage)
            reset()
            assertEquals(PostBackgroundStyle.RepeatImage, repository.snapshot().story.backgroundStyle)
            assertEquals(CommentsHeaderTint.REPEAT_IMAGE, repository.snapshot().comments.headerTint)
            for (tint in listOf(CommentsHeaderTint.THEME, CommentsHeaderTint.OFF)) {
                repository.setCommentsHeaderTint(tint)
                repository.setHeaderBackgroundStyle(PostBackgroundStyle.Solid)
                reset()
                assertEquals(tint, repository.snapshot().comments.headerTint)
            }
        }
    }

    @Test fun defaultClearsOnlyTheSelectedPresetAndRetainsTheSwitch() {
        for (surface in GlassSurface.entries) repository.setGlassPresetAndEnable(surface, GlassPreset.Clear)
        for (enabled in listOf(false, true)) {
            repository.setGlassEnabled(GlassSurface.Posts, enabled)
            repository.setGlassPreset(GlassSurface.Posts, GlassPreset.Clear)
            repository.resetGlassPreset(GlassSurface.Posts)
            assertFalse(store.contains(GlassSurface.Posts.presetKey))
            assertEquals(GlassSurface.Posts.defaultPreset, read().glass.preset(GlassSurface.Posts))
            assertEquals(enabled, read().glass.enabled[GlassSurface.Posts])
            for (other in GlassSurface.entries - GlassSurface.Posts) assertEquals(GlassPreset.Clear, read().glass.preset(other))
        }
    }

    @Test fun unknownPresetsAndModesFallBackToDefaults() {
        for (surface in GlassSurface.entries) store.putString(surface.presetKey, "unknown")
        store.putString(SurfaceEffectMode.STORAGE_KEY, "unknown")
        for (surface in GlassSurface.entries) assertEquals(surface.defaultPreset, read().glass.preset(surface))
        assertEquals(SurfaceEffectMode.Glass, read().mode)
    }
}
