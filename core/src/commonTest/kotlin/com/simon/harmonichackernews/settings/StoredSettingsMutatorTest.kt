package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.StoryTypeMenuPolicy
import com.simon.harmonichackernews.StoryTypeSettingsPolicy
import com.simon.harmonichackernews.data.LinkPreviewType
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoredSettingsMutatorTest {
    @Test
    fun automaticPreviewsRequireLocalConsentOnlyOnHostsThatRequestIt() {
        val store = TestKeyValueStore()
        fun restricted() = StoredUserSettings(store, emptyFlow(), requireStoryPreviewOptIn = true)
        val writer = StoredSettingsMutator(store)
        val unrestricted = StoredUserSettings(store, emptyFlow())
        assertTrue(unrestricted.story.showFavicons)
        assertEquals(StoryPreviewMode.MEDIUM, unrestricted.story.previewImageMode)
        assertEquals(null, unrestricted.story.automaticStoryPreviews)

        fun assertPrivate() {
            val settings = restricted()
            assertEquals(false, settings.story.automaticStoryPreviews)
            assertEquals(StoryPreviewMode.OFF, settings.story.previewImageMode)
            assertFalse(settings.story.showFavicons)
            assertFalse(settings.story.showPreviewText)
            assertFalse(settings.comments.showHeaderPreviewImage)
            assertFalse(settings.comments.showHeaderSummary)
            assertFalse(settings.comments.showFavicons)
        }
        assertPrivate()
        writer.setStoryBoolean(StoryBooleanPreference.SHOW_SUMMARY, true)
        writer.setCommentBoolean(CommentBooleanPreference.HEADER_SUMMARY, true)
        writer.applyWelcomePreset(WelcomePreset.Glass, automaticStoryPreviews = false)
        assertPrivate()
        writer.applyWelcomePreset(WelcomePreset.Expressive)
        assertPrivate()
        assertTrue(unrestricted.story.showPreviewText)
        assertTrue(unrestricted.story.showFavicons)

        writer.applyWelcomePreset(WelcomePreset.Glass, automaticStoryPreviews = true)
        assertEquals(true, restricted().story.automaticStoryPreviews)
        assertTrue(restricted().story.showFavicons)
        assertTrue(restricted().story.showPreviewText)
        assertTrue(restricted().comments.showHeaderSummary)
        assertEquals(StoryPreviewMode.MEDIUM, restricted().story.previewImageMode)
        writer.applyWelcomePreset(WelcomePreset.Simple)
        assertEquals(StoryPreviewMode.OFF, restricted().story.previewImageMode)
        assertTrue(restricted().story.showFavicons)
        writer.setStoryBoolean(StoryBooleanPreference.AUTOMATIC_STORY_PREVIEWS, false)
        writer.resetStoryLayout()
        assertPrivate()
    }

    @Test
    fun clickedAppearancePreservesDefaultsAndPersistsClampedAdjustments() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(0, repository.snapshot().story.clickedOpacity)
        assertTrue(repository.snapshot().story.dimClickedBackground)
        repository.setClickedOpacity(150)
        repository.setDimClickedBackground(false)
        assertEquals(100, repository.snapshot().story.clickedOpacity)
        assertFalse(repository.snapshot().story.dimClickedBackground)
        repository.setClickedOpacity(-150)
        assertEquals(-100, repository.snapshot().story.clickedOpacity)
        assertEquals(-100, com.simon.harmonichackernews.presentation.StoryDisplaySettings.from(repository.snapshot().story).clickedOpacity)
        assertFalse(com.simon.harmonichackernews.presentation.StoryDisplaySettings.from(repository.snapshot().story).dimClickedBackground)
    }

    @Test
    fun legacyReadSettingsMapIndependentlyAndAllowMixedMode() {
        for (hide in listOf(false, true)) for (gray in listOf(false, true)) for (scroll in listOf(false, true)) {
            val store = TestKeyValueStore(mapOf(
                UserPreferenceKeys.HIDE_CLICKED to hide, UserPreferenceKeys.GRAY_OUT_CLICKED to gray,
                UserPreferenceKeys.MARK_SCROLLED_POSTS_READ to scroll,
            ))
            val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
            val opening = when {
                hide -> OpenPostAction.Hide
                gray -> OpenPostAction.GrayOut
                else -> OpenPostAction.KeepAppearance
            }
            val scrolling = when {
                hide || !scroll -> ScrollPastAction.DoNothing
                gray -> ScrollPastAction.GrayOut
                else -> ScrollPastAction.MarkRead
            }
            assertEquals(StoryReadBehavior(opening, scrolling, opening), repository.snapshot().story.readBehavior)
            repository.setStoryString(StoryStringPreference.OPEN_POST_ACTION, OpenPostAction.Hide.name)
            repository.setStoryString(StoryStringPreference.SCROLL_PAST_ACTION, ScrollPastAction.GrayOut.name)
            assertEquals(StoryReadBehavior(OpenPostAction.Hide, ScrollPastAction.GrayOut, opening),
                repository.snapshot().story.readBehavior)
        }
    }

    @Test
    fun unslopCanBeEnabledAndUsedAsStartingPageThenDisabled() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        val label = StoryType.UNSLOP.label
        repository.setAdditionalFrontpages(setOf(label))
        repository.setPreferredStoryType(label)
        val reopened = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(setOf(label), reopened.snapshot().story.additionalFrontpages)
        assertEquals(label, reopened.snapshot().story.preferredStoryType)
        assertTrue(label in StoryTypeSettingsPolicy.startingPageLabels(setOf(label)))
        assertTrue(StoryType.UNSLOP in
            StoryTypeMenuPolicy.availableTypes(setOf(label), false))
        repository.setAdditionalFrontpages(emptySet())
        assertEquals("Top Stories", reopened.snapshot().story.preferredStoryType)
        assertFalse(StoryType.UNSLOP in
            StoryTypeMenuPolicy.availableTypes(emptySet(), false))
    }

    @Test
    fun outlinedStylesPersistIndependently() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        repository.setStoryString(StoryStringPreference.DISPLAY_STYLE, "outlined")
        val reopened = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(DisplayStyle.OUTLINED, reopened.snapshot().story.displayStyle)
        assertEquals(DisplayStyle.STANDARD, reopened.snapshot().comments.displayStyle)
        repository.setCommentDisplayStyle(DisplayStyle.OUTLINED)
        repository.setStoryString(StoryStringPreference.DISPLAY_STYLE, "raised")
        assertEquals(DisplayStyle.OUTLINED, reopened.snapshot().comments.displayStyle)
        assertEquals(DisplayStyle.RAISED, reopened.snapshot().story.displayStyle)
    }

    @Test
    fun legacyDisplayStylesResolveWithoutChangingOtherPreferences() {
        val store = TestKeyValueStore()
        val settings = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
        assertEquals(DisplayStyle.STANDARD, settings.comments.displayStyle)
        for ((stored, expected) in listOf(
            "card" to DisplayStyle.RAISED,
            "standard" to DisplayStyle.STANDARD,
            "unknown" to DisplayStyle.STANDARD,
            "raised" to DisplayStyle.RAISED,
        )) {
            store.putString(UserPreferenceKeys.STORY_DISPLAY_STYLE, stored)
            store.putString(UserPreferenceKeys.COMMENT_DISPLAY_STYLE, stored)
            assertEquals(expected, settings.story.displayStyle)
            assertEquals(expected, settings.comments.displayStyle)
        }
    }

    @Test
    fun tintPromotesFlatStoriesAndLeavesCommentsIndependent() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)
        val settings = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow())
        mutator.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, false)
        mutator.setStoryString(StoryStringPreference.DISPLAY_STYLE, "flat")
        mutator.setCommentDisplayStyle(DisplayStyle.FLAT)
        assertEquals(DisplayStyle.FLAT, settings.story.displayStyle)
        mutator.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, true)
        assertEquals("standard", store.getString(UserPreferenceKeys.STORY_DISPLAY_STYLE))
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
        assertEquals(DisplayStyle.FLAT, settings.comments.displayStyle)
        mutator.setStoryString(StoryStringPreference.DISPLAY_STYLE, "flat")
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
        mutator.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, false)
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
        mutator.setStoryString(StoryStringPreference.DISPLAY_STYLE, "raised")
        mutator.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, true)
        assertEquals(DisplayStyle.RAISED, settings.story.displayStyle)
        // Imported preferences must obey the same rule before another write occurs.
        store.putString(UserPreferenceKeys.STORY_DISPLAY_STYLE, "flat")
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
    }

    @Test
    fun welcomePresetsSetBothStylesTintAndAvatarsTogether() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)
        val settings = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow())
        mutator.setStoryString(StoryStringPreference.DISPLAY_STYLE, "card")
        mutator.setCommentDisplayStyle("card")
        mutator.setUserAvatarsEnabled(true)
        mutator.setGlassPreset(GlassSurface.Comments, GlassPreset.Prism)
        mutator.setPostBackgroundStyle(PostBackgroundStyle.Gradient)
        mutator.setHeaderBackgroundStyle(PostBackgroundStyle.Gradient)
        mutator.applyWelcomePreset(WelcomePreset.Glass)
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        val glass = repository.snapshot()
        assertEquals(WelcomePreset.Glass, WelcomePreset.current(glass))
        for (surface in GlassSurface.entries) {
            assertEquals(SurfaceEffectMode.Glass, glass.surfaceEffects.modeFor(surface))
            assertEquals(surface.defaultPreset, glass.surfaceEffects.glass.preset(surface))
        }
        assertEquals(PostBackgroundStyle.RepeatImage, glass.story.backgroundStyle)
        assertEquals(PostBackgroundStyle.RepeatImage, glass.comments.headerTint.backgroundStyle)
        mutator.applyWelcomePreset(WelcomePreset.Simple)
        assertEquals(WelcomePreset.Simple, WelcomePreset.current(repository.snapshot()))
        assertEquals(PostBackgroundStyle.Solid, settings.story.backgroundStyle)
        assertTrue(GlassSurface.entries.all { repository.snapshot().surfaceEffects.modeFor(it) == SurfaceEffectMode.Solid })
        assertFalse(settings.comments.userAvatarsEnabled)
        assertEquals(StoryPreviewMode.OFF, settings.story.previewImageMode)
        assertEquals(DisplayStyle.FLAT, settings.story.displayStyle)
        assertEquals(DisplayStyle.FLAT, settings.comments.displayStyle)
        assertFalse(settings.story.tintCardsFromImages)
        mutator.applyWelcomePreset(WelcomePreset.Expressive)
        assertTrue(settings.comments.userAvatarsEnabled)
        assertEquals(StoryPreviewMode.MEDIUM, settings.story.previewImageMode)
        assertEquals(DisplayStyle.STANDARD, settings.story.displayStyle)
        assertEquals(DisplayStyle.STANDARD, settings.comments.displayStyle)
        assertTrue(settings.story.tintCardsFromImages)
    }

    @Test
    fun nitterInstancePersistsAndInvalidEditsPreserveThePreviousValue() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals("https://nitter.net", repository.snapshot().reading.nitterInstanceUrl)
        assertTrue(repository.setNitterInstanceUrl(" https://NITTER.EXAMPLE.ORG/ "))
        val reopened = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals("https://nitter.example.org", reopened.snapshot().reading.nitterInstanceUrl)
        assertFalse(repository.setNitterInstanceUrl("invalid"))
        assertEquals("https://nitter.example.org", reopened.snapshot().reading.nitterInstanceUrl)
        assertFalse(reopened.snapshot().reading.redirectNitter)
        repository.setLinkPreviewEnabled(LinkPreviewType.TWITTER_X, true)
        assertEquals("https://nitter.example.org", reopened.snapshot().reading.nitterInstanceUrl)
        assertTrue(repository.setNitterInstanceUrl("https://nitter.net"))
        assertEquals("https://nitter.net", reopened.snapshot().reading.nitterInstanceUrl)
        store.putString(UserPreferenceKeys.NITTER_INSTANCE_URL, "invalid")
        assertEquals("https://nitter.net", reopened.snapshot().reading.nitterInstanceUrl)
    }

    @Test
    fun storyLayoutResetRestoresLayoutDefaultsAndPreservesBehavior() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setStoryPreviewMode(StoryPreviewMode.MEDIUM)
        mutator.setStoryBoolean(StoryBooleanPreference.BORDERLESS_LARGE_IMAGE, true)
        mutator.setStoryTextSize(TextPreferences.MAX_STORY_TEXT_SIZE)
        mutator.setStoryString(
            StoryStringPreference.DISPLAY_STYLE,
            DisplayStylePreferences.CARD,
        )
        mutator.setStoryBoolean(StoryBooleanPreference.TINT_CARD_USING_PREVIEW, false)
        mutator.setStoryBoolean(StoryBooleanPreference.COMPACT_VIEW, true)
        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_SUMMARY, true)
        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_THUMBNAILS, false)
        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_POINTS, false)
        mutator.setStoryBoolean(StoryBooleanPreference.COMPACT_POINTS, true)
        mutator.setStoryBoolean(StoryBooleanPreference.INCLUDE_TOP_LEVEL_DOMAIN, false)
        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_COMMENTS_COUNT, false)
        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_INDEX, false)
        mutator.setStoryBoolean(StoryBooleanPreference.LEFT_ALIGN, true)
        mutator.setHotness(300)

        mutator.setStoryBoolean(StoryBooleanPreference.ALWAYS_OPEN_COMMENTS, true)
        mutator.setStoryBoolean(StoryBooleanPreference.PAGINATION, true)
        mutator.setStoryString(StoryStringPreference.OPEN_POST_ACTION, OpenPostAction.Hide.name)
        mutator.setPreferredStoryType("best")
        mutator.setAdditionalFrontpages(setOf(AdditionalFrontpagePreferences.FRONT))
        mutator.setFaviconProvider(FaviconPreferences.DUCK_DUCK_GO)

        mutator.resetStoryLayout()

        val story = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow()).story
        assertEquals(StoryPreviewMode.MEDIUM, story.previewImageMode)
        assertFalse(story.borderlessLargePreviewImage)
        assertEquals(TextPreferences.DEFAULT_STORY_TEXT_SIZE, story.storyTextSize)
        assertFalse(story.cardStyle)
        assertTrue(story.tintCardsFromImages)
        assertFalse(story.compactView)
        assertFalse(story.showPreviewText)
        assertTrue(story.showFavicons)
        assertTrue(story.showPoints)
        assertFalse(story.compactPoints)
        assertTrue(story.includeTopLevelDomain)
        assertTrue(story.showCommentsCount)
        assertTrue(story.showIndex)
        assertFalse(story.commentsButtonOnLeft)
        assertEquals(-1, story.hotnessThreshold)

        assertTrue(story.alwaysOpenComments)
        assertTrue(story.pagination)
        assertEquals(OpenPostAction.Hide, story.readBehavior.opening)
        assertEquals("best", story.preferredStoryType)
        assertEquals(setOf(AdditionalFrontpagePreferences.FRONT), story.additionalFrontpages)
        assertEquals(FaviconPreferences.DUCK_DUCK_GO, story.faviconProvider)
    }

    @Test
    fun allLinkPreviewTypesUseOneEditWithTheSameKeysAsIndividualChanges() {
        val original = TestKeyValueStore()
        val batch = object : KeyValueStore by TestKeyValueStore() {
            var edits = 0

            override fun update(block: KeyValueStore.Editor.() -> Unit) {
                edits++
                super<KeyValueStore>.update(block)
            }
        }
        val single = StoredSettingsMutator(original)
        val mutator = StoredSettingsMutator(batch)
        listOf(false, true, false).forEachIndexed { index, enabled ->
            LinkPreviewType.entries.forEach { single.setLinkPreviewEnabled(it, enabled) }
            mutator.setAllLinkPreviewTypes(enabled)
            assertEquals(index + 1, batch.edits)
            for (type in LinkPreviewType.entries) {
                assertTrue(batch.contains(type.preferenceKey))
                assertEquals(original.getBoolean(type.preferenceKey, !enabled), batch.getBoolean(type.preferenceKey, !enabled))
            }
            assertEquals(original.contains(UserPreferenceKeys.REDIRECT_NITTER), batch.contains(UserPreferenceKeys.REDIRECT_NITTER))
            assertEquals(index > 0, batch.getBoolean(UserPreferenceKeys.REDIRECT_NITTER, false))
            assertFalse(batch.contains(UserPreferenceKeys.LINK_PREVIEWS_ENABLED))
        }
    }

    @Test
    fun linkPreviewUpdatesUseIndependentKeysAndEnableNitterRedirectForX() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setLinkPreviewEnabled(LinkPreviewType.GITHUB_ISSUE, false)
        mutator.setLinkPreviewEnabled(LinkPreviewType.TWITTER_X, true)

        assertFalse(
            store.getBoolean(LinkPreviewType.GITHUB_ISSUE.preferenceKey, true),
        )
        assertTrue(
            store.getBoolean(LinkPreviewType.TWITTER_X.preferenceKey, false),
        )
        assertTrue(store.getBoolean(UserPreferenceKeys.REDIRECT_NITTER, false))
    }

    @Test
    fun typedStoryAndReadingUpdatesPreserveExistingKeysAndSanitizeValues() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setStoryBoolean(StoryBooleanPreference.SHOW_POINTS, false)
        mutator.setStoryPreviewMode(StoryPreviewMode.MEDIUM)
        assertEquals(
            StoryPreviewMode.MEDIUM.storedValue,
            store.getString(UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE),
        )
        mutator.setStoryTextSize(999f)
        mutator.setAdditionalFrontpages(setOf("Front", "unsupported"))
        mutator.setReadingBoolean(ReadingBooleanPreference.READER_MODE_DEFAULT, true)
        mutator.setReaderModeFontSize(999)

        assertFalse(store.getBoolean(UserPreferenceKeys.SHOW_POINTS, true))
        assertEquals(StoryPreviewMode.MEDIUM.storedValue, store.getString(UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE))
        assertEquals("20.5", store.getString(UserPreferenceKeys.STORY_TEXT_SIZE))
        assertEquals(setOf(AdditionalFrontpagePreferences.FRONT), store.getStringSet(UserPreferenceKeys.ADDITIONAL_FRONTPAGES))
        assertTrue(store.getBoolean(UserPreferenceKeys.READER_MODE_DEFAULT, false))
        assertEquals(24, store.getInt(UserPreferenceKeys.READER_MODE_FONT_SIZE, -1))
    }

    @Test
    fun typedAppearanceAndCommentUpdatesExposeRawChoices() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setCommentBoolean(CommentBooleanPreference.HEADER_TINT, false)
        mutator.setCommentBoolean(CommentBooleanPreference.SHOW_UP_BUTTON, true)
        mutator.setAppearanceBoolean(AppearanceBooleanPreference.SPECIAL_NIGHTTIME, true)
        mutator.setColorScheme("gray")
        mutator.setNighttimeColorScheme("unknown")
        mutator.setCommentSorting(CommentSortingPreference.NEWEST_FIRST)
        mutator.setCommentsProvider(CommentsProvider.OFFICIAL)
        mutator.setCommentsVolumeNavigation(CommentVolumeNavigationMode.ALL)
        mutator.setReaderModeFont(AppFont.GEORGIA)
        mutator.setWebViewPreload(WebViewPreloadMode.WIFI_ONLY, 45)
        mutator.setCommentsPreload(WebViewPreloadMode.ALWAYS, 30)

        val settings = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow())
        assertFalse(settings.comments.headerTintEnabled)
        assertTrue(settings.comments.showUpButton)
        assertTrue(settings.general.specialNighttimeTheme)
        assertEquals("gray", settings.appearance.colorSchemes.dark)
        assertEquals("dynamic", settings.appearance.colorSchemes.nighttime)
        assertEquals(CommentSortingPreference.NEWEST_FIRST, settings.comments.sorting)
        assertEquals(CommentsProvider.OFFICIAL, settings.reading.commentsProvider)
        assertEquals(CommentVolumeNavigationMode.ALL, settings.comments.volumeNavigationMode)
        assertEquals(AppFont.GEORGIA, settings.reading.readerModeFont)
        assertEquals(WebViewPreloadMode.WIFI_ONLY, settings.reading.preloadWebViewMode)
        assertEquals(WebViewPreloadMode.ALWAYS, settings.comments.preloadCommentsMode)
        assertEquals(30, settings.comments.preloadCommentsMinimumBattery)
    }

    @Test
    fun structuredThemeChoicesRoundTripAndSanitize() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setColorScheme("pure")
        mutator.setManualDark(true)

        val settings = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow()).appearance
        assertTrue(settings.followSystem)
        assertTrue(settings.manualDark)
        assertEquals(ColorSchemeSelection("pure"), settings.colorSchemes)
    }

    @Test
    fun coupledSchemesPreserveManualAppearanceMode() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)
        mutator.setFollowSystem(false)
        mutator.setManualDark(true)

        mutator.setColorScheme("pure")

        val appearance = StoredUserSettings(store, kotlinx.coroutines.flow.emptyFlow()).appearance
        assertFalse(appearance.followSystem)
        assertTrue(appearance.manualDark)
        assertEquals(ColorSchemeSelection("pure"), appearance.colorSchemes)
    }

    @Test
    fun compoundUpdatesAreNormalizedInCommonCode() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setWebViewPreload("unsupported", 500)
        mutator.setArchiveRedirectDomains(listOf("https://Example.com/path", "example.com"))
        mutator.setCommentsProvider("unsupported")
        mutator.setCommentsVolumeNavigation("unsupported")
        mutator.applyWelcomePreset(WelcomePreset.Simple)

        assertEquals(WebViewPreferences.PRELOAD_NEVER, store.getString(UserPreferenceKeys.PRELOAD_WEBVIEW))
        assertEquals(100, store.getInt(UserPreferenceKeys.PRELOAD_WEBVIEW_MINIMUM_BATTERY, -1))
        assertEquals("example.com", store.getString(UserPreferenceKeys.ARCHIVE_REDIRECT_DOMAINS))
        assertEquals("algolia", store.getString(UserPreferenceKeys.COMMENTS_PROVIDER))
        assertEquals("disabled", store.getString(UserPreferenceKeys.COMMENTS_VOLUME_NAVIGATION))
        assertEquals("productsans", store.getString(UserPreferenceKeys.FONT))
        assertEquals(StoryPreviewMode.OFF.storedValue, store.getString(UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE))
    }

    @Test
    fun commentDepthModeKeepsLegacyBooleanInSync() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        mutator.setCommentDepthIndicatorMode(CommentDepthPreferences.MONOCHROME)
        assertEquals(
            CommentDepthPreferences.MONOCHROME,
            store.getString(UserPreferenceKeys.COMMENT_DEPTH_INDICATORS),
        )
        assertTrue(store.getBoolean(UserPreferenceKeys.MONOCHROME_COMMENT_DEPTH, false))

        mutator.setCommentDepthIndicatorMode(CommentDepthPreferences.AUTHOR)
        assertEquals(
            CommentDepthPreferences.AUTHOR,
            store.getString(UserPreferenceKeys.COMMENT_DEPTH_INDICATORS),
        )
        assertEquals("Author", CommentDepthPreferences.modeLabel(CommentDepthPreferences.AUTHOR))
        assertTrue(CommentDepthPreferences.shouldShowIndicators(CommentDepthPreferences.AUTHOR))
        assertFalse(store.getBoolean(UserPreferenceKeys.MONOCHROME_COMMENT_DEPTH, true))

        mutator.setCommentDepthIndicatorMode("unsupported")
        assertEquals(
            CommentDepthPreferences.THEME_DEFAULT,
            store.getString(UserPreferenceKeys.COMMENT_DEPTH_INDICATORS),
        )
        assertFalse(store.getBoolean(UserPreferenceKeys.MONOCHROME_COMMENT_DEPTH, true))
    }

    @Test
    fun paletteWritesAreSanitizedAndReportCacheInvalidation() {
        val store = TestKeyValueStore()
        val mutator = StoredSettingsMutator(store)

        assertTrue(mutator.setPaletteTint("unknown", 400, -1, 80))
        assertEquals(PaletteTintPreferences.DEFAULT, store.getString(UserPreferenceKeys.PALETTE_TINT_MODE))
        assertEquals(200, store.getInt(UserPreferenceKeys.PALETTE_TINT_STRENGTH, -1))
        assertEquals(0, store.getInt(UserPreferenceKeys.PALETTE_TINT_COLORFULNESS, -1))
        assertEquals(20, store.getInt(UserPreferenceKeys.PALETTE_TINT_TONE, -1))
        assertFalse(mutator.setPaletteTint("unknown", 400, -1, 80))
        assertTrue(mutator.clearPaletteTint())
        assertFalse(mutator.clearPaletteTint())
    }

    @Test
    fun backgroundAvoidancePersistsAcrossReopeningAndResetRestoresDefault() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertTrue(PaletteTintPreferences.avoidBackgroundColor(repository.snapshot().story.paletteTintConfigKey))
        assertTrue(repository.setPaletteTint("dominant", 100, 110, 0, false))
        assertFalse(repository.setPaletteTint("dominant", 100, 110, 0, false))
        val reopened = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertFalse(PaletteTintPreferences.avoidBackgroundColor(reopened.snapshot().story.paletteTintConfigKey))
        assertTrue(reopened.clearPaletteTint())
        assertTrue(PaletteTintPreferences.avoidBackgroundColor(repository.snapshot().story.paletteTintConfigKey))
        assertFalse(reopened.clearPaletteTint())
    }
}
