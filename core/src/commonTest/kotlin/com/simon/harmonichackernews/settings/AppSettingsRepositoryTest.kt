package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.data.LinkPreviewType
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch

class AppSettingsRepositoryTest {
    @Test fun pullToOpenBrowserDefaultsOffAndPersistsIndependentlyOfBrowserChoice() {
        val store = InMemoryKeyValueStore()
        fun restored() = AppSettingsRepository(store, store.changes)
        assertFalse(restored().snapshot().reading.pullToOpenBrowser)
        restored().setReadingBoolean(ReadingBooleanPreference.PULL_TO_OPEN_BROWSER, true)
        assertTrue(restored().snapshot().reading.pullToOpenBrowser)
        for (integrated in listOf(false, true)) {
            restored().setReadingBoolean(ReadingBooleanPreference.INTEGRATED_WEB_VIEW, integrated)
            assertTrue(restored().snapshot().reading.pullToOpenBrowser)
            assertFalse(restored().snapshot().reading.externalBrowser)
        }
        restored().setReadingBoolean(ReadingBooleanPreference.PULL_TO_OPEN_BROWSER, false)
        assertFalse(restored().snapshot().reading.pullToOpenBrowser)
    }

    @Test fun peekStoryHeaderDefaultsOnAndRetainsTheSavedChoice() {
        val store = InMemoryKeyValueStore()
        fun restored() = AppSettingsRepository(store, store.changes)
        assertTrue(restored().snapshot().comments.peekStoryHeader)
        for (enabled in listOf(false, true)) {
            restored().setCommentBoolean(CommentBooleanPreference.PEEK_STORY_HEADER, enabled)
            val preferences = restored().snapshot().comments
            assertEquals(enabled, preferences.peekStoryHeader)
            assertEquals(enabled, CommentDisplaySettings.from(preferences, false, false, false, false).peekStoryHeader)
        }
    }

    @Test fun commentsSwipeBackPreservesReleasedChoicesAndDefaultsOff() {
        for (legacyDisabled in listOf(null, false, true)) {
            val store = InMemoryKeyValueStore()
            val key = "pref_comments_disable_swipeback"
            legacyDisabled?.let { store.putBoolean(key, it) }
            fun restored() = AppSettingsRepository(store, store.changes)
            assertEquals(legacyDisabled == false, restored().snapshot().comments.swipeBack)
            assertEquals(legacyDisabled != null, store.contains(key), "Reading must not rewrite the saved choice")
            for (enabled in listOf(true, false, true)) {
                restored().setCommentBoolean(CommentBooleanPreference.SWIPE_BACK, enabled)
                assertEquals(!enabled, store.getBoolean(key, enabled))
                assertEquals(enabled, restored().snapshot().comments.swipeBack)
            }
        }
    }

    @Test fun headerCategoriesDefaultOnAndPersistIndependentlyOfGlobalCategorization() {
        val store = InMemoryKeyValueStore()
        val categories = com.simon.harmonichackernews.categorization.ArticleCategorySettings(store, store.changes)
        fun restored() = AppSettingsRepository(store, store.changes).snapshot().comments
        fun display() = CommentDisplaySettings.from(restored(), false, false, false, false)
        val repository = AppSettingsRepository(store, store.changes)
        assertTrue(restored().showHeaderCategories)
        assertTrue(display().showHeaderCategories)
        assertFalse(categories.snapshot().enabled)
        categories.setEnabled(true)
        repository.setCommentBoolean(CommentBooleanPreference.HEADER_CATEGORIES, false)
        assertTrue(categories.snapshot().enabled)
        assertFalse(restored().showHeaderCategories)
        assertFalse(display().showHeaderCategories)
        categories.setEnabled(false)
        categories.setEnabled(true)
        assertFalse(restored().showHeaderCategories)
        repository.setCommentBoolean(CommentBooleanPreference.HEADER_CATEGORIES, true)
        assertTrue(display().showHeaderCategories)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun scopedObserversShareSnapshotsAndResumeWithFreshSettings() = runTest {
        val store = InMemoryKeyValueStore()
        val delegate = StoredUserSettings(store, store.changes, { null }, false, false)
        var projections = 0
        val reader = object : UserSettings by delegate {
            override val story: StoryPreferences get() = delegate.story.also { projections++ }
        }
        val repository = AppSettingsRepository(reader, StoredSettingsMutator(store), backgroundScope)
        assertEquals(0, projections)
        val first = mutableListOf<AppSettings>()
        val second = mutableListOf<AppSettings>()
        val a = backgroundScope.launch { repository.updates.toList(first) }
        val b = backgroundScope.launch { repository.updates.toList(second) }
        runCurrent()
        assertEquals(1, projections)
        repository.setStoryBoolean(StoryBooleanPreference.SHOW_POINTS, false)
        runCurrent()
        assertEquals(2, projections)
        assertEquals(first, second)
        assertFalse(first.last().story.showPoints)
        a.cancel()
        b.cancel()
        runCurrent()
        repository.setStoryBoolean(StoryBooleanPreference.SHOW_POINTS, true)
        runCurrent()
        assertEquals(2, projections)
        val resumed = mutableListOf<AppSettings>()
        backgroundScope.launch { repository.updates.toList(resumed) }
        runCurrent()
        assertEquals(3, projections)
        assertEquals(1, resumed.size)
        assertTrue(resumed.single().story.showPoints)
    }

    @Test
    fun flagAndVouchRequiresOptInAndASignedInAccount() {
        val store = TestKeyValueStore()
        fun repository() = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        fun canModerate(signedIn: Boolean) = CommentDisplaySettings.from(
            repository().snapshot().comments, false, false, signedIn, false,
        ).canModerate

        assertFalse(canModerate(true))
        repository().setCommentBoolean(CommentBooleanPreference.FLAG_AND_VOUCH, true)
        assertTrue(canModerate(true))
        assertFalse(canModerate(false))
        repository().setCommentBoolean(CommentBooleanPreference.FLAG_AND_VOUCH, false)
        assertFalse(canModerate(true))
    }

    @Test
    fun hideDeadCommentsDefaultsOnAndPersistsIndependentlyOfDelayedComments() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertTrue(repository.snapshot().comments.hideDeadComments)
        assertFalse(repository.snapshot().comments.hideDelayedComments)

        repository.setCommentBoolean(CommentBooleanPreference.HIDE_DEAD_COMMENTS, false)
        repository.setCommentBoolean(CommentBooleanPreference.HIDE_DELAYED_COMMENTS, true)
        val restored = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertFalse(restored.snapshot().comments.hideDeadComments)
        assertTrue(restored.snapshot().comments.hideDelayedComments)

        restored.setCommentBoolean(CommentBooleanPreference.HIDE_DEAD_COMMENTS, true)
        assertTrue(AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow()).snapshot().comments.hideDeadComments)
    }

    @Test
    fun hideFlaggedCommentsDefaultsOffAndPersistsIndependentlyOfOtherFilters() {
        val store = TestKeyValueStore()
        fun restored() = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        val repository = restored()
        assertFalse(repository.snapshot().comments.hideFlaggedComments)

        repository.setCommentBoolean(CommentBooleanPreference.HIDE_FLAGGED_COMMENTS, true)
        val enabled = restored().snapshot().comments
        assertTrue(enabled.hideFlaggedComments)
        assertTrue(enabled.hideDeadComments)
        assertFalse(enabled.hideDelayedComments)

        repository.setCommentBoolean(CommentBooleanPreference.HIDE_DEAD_COMMENTS, false)
        repository.setCommentBoolean(CommentBooleanPreference.HIDE_DELAYED_COMMENTS, true)
        assertTrue(restored().snapshot().comments.hideFlaggedComments)
        repository.setCommentBoolean(CommentBooleanPreference.HIDE_FLAGGED_COMMENTS, false)
        val disabled = restored().snapshot().comments
        assertFalse(disabled.hideFlaggedComments)
        assertFalse(disabled.hideDeadComments)
        assertTrue(disabled.hideDelayedComments)
    }

    @Test
    fun unknownQuoteAppearanceFallsBackToMaterialAndBoth() {
        val repository = AppSettingsRepository(
            TestKeyValueStore(mapOf(
                UserPreferenceKeys.QUOTE_HIGHLIGHT_COLOR to "unknown",
                UserPreferenceKeys.QUOTE_HIGHLIGHT_STYLE to "unknown",
            )),
            kotlinx.coroutines.flow.emptyFlow(),
        )
        assertEquals(QuoteHighlightColor.MATERIAL, repository.snapshot().comments.quoteHighlightColor)
        assertEquals(QuoteHighlightStyle.BOTH, repository.snapshot().comments.quoteHighlightStyle)
    }

    @Test
    fun monoBlockTintDefaultsOffAndSurvivesDisablingHorizontalScroll() {
        val store = InMemoryKeyValueStore()
        val repository = AppSettingsRepository(store, store.changes)
        fun restored() = CommentDisplaySettings.from(
            AppSettingsRepository(store, store.changes).snapshot().comments, false, false, false, false,
        )
        assertTrue(restored().scrollMonoBlocks)
        assertFalse(restored().tintMonoBlocks)
        repository.setCommentBoolean(CommentBooleanPreference.TINT_MONO_BLOCKS, true)
        for (scroll in listOf(false, true)) {
            repository.setCommentBoolean(CommentBooleanPreference.SCROLL_MONO_BLOCKS, scroll)
            assertEquals(scroll, restored().scrollMonoBlocks)
            assertTrue(restored().tintMonoBlocks)
        }
        repository.setCommentBoolean(CommentBooleanPreference.TINT_MONO_BLOCKS, false)
        assertFalse(restored().tintMonoBlocks)
        assertTrue(restored().scrollMonoBlocks)
    }

    @Test
    fun quoteHighlightingDefaultsOffAndPersistsInDisplaySettings() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertFalse(repository.snapshot().comments.highlightQuotes)
        assertEquals(QuoteHighlightColor.MATERIAL, repository.snapshot().comments.quoteHighlightColor)
        assertEquals(QuoteSpacing.COMFORTABLE, repository.snapshot().comments.quoteSpacing)
        assertTrue(repository.snapshot().comments.quotePadding)
        repository.setCommentBoolean(CommentBooleanPreference.QUOTE_PADDING, false)
        repository.setQuoteSpacing(QuoteSpacing.COMPACT)
        repository.setQuoteHighlightColor(QuoteHighlightColor.NEUTRAL)
        repository.setQuoteHighlightStyle(QuoteHighlightStyle.SIDE_LINE)
        repository.setCommentBoolean(CommentBooleanPreference.HIGHLIGHT_QUOTES, false)
        val restored = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow()).snapshot().comments
        assertFalse(restored.highlightQuotes)
        assertEquals(QuoteSpacing.COMPACT, restored.quoteSpacing)
        assertEquals(QuoteHighlightColor.NEUTRAL, restored.quoteHighlightColor)
        assertEquals(QuoteHighlightStyle.SIDE_LINE, restored.quoteHighlightStyle)
        assertFalse(restored.quotePadding)
        assertFalse(CommentDisplaySettings.from(
            restored, showInvert = false, isTablet = false,
            hasAccountDetails = false, canProvideSummary = false,
        ).quotePadding)
        assertFalse(CommentDisplaySettings.from(
            restored, showInvert = false, isTablet = false,
            hasAccountDetails = false, canProvideSummary = false,
        ).highlightQuotes)
        repository.setCommentBoolean(CommentBooleanPreference.HIGHLIGHT_QUOTES, true)
        assertTrue(repository.snapshot().comments.highlightQuotes)
    }

    @Test
    fun depthIndicatorSwitchRestoresColorsAcrossRepositoryRecreation() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        repository.setCommentDepthIndicatorMode(CommentDepthPreferences.AUTHOR)
        repository.setCommentBoolean(CommentBooleanPreference.CONTINUOUS_DEPTH_INDICATORS, true)
        repository.setCommentDepthIndicatorsEnabled(false)
        repository.setCommentDepthIndicatorsEnabled(false)
        assertEquals(CommentDepthPreferences.NONE, repository.snapshot().comments.depthIndicatorMode)

        val restored = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        restored.setCommentDepthIndicatorsEnabled(true)
        assertEquals(CommentDepthPreferences.AUTHOR, restored.snapshot().comments.depthIndicatorMode)
        assertTrue(restored.snapshot().comments.continuousDepthIndicators)
    }

    @Test
    fun depthIndicatorSwitchSupportsLegacyPreferences() {
        val disabledStore = TestKeyValueStore(
            mapOf(UserPreferenceKeys.COMMENT_DEPTH_INDICATORS to CommentDepthPreferences.NONE),
        )
        val disabled = AppSettingsRepository(disabledStore, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(CommentDepthPreferences.NONE, disabled.snapshot().comments.depthIndicatorMode)
        disabled.setCommentDepthIndicatorsEnabled(true)
        assertEquals(CommentDepthPreferences.THEME_DEFAULT, disabled.snapshot().comments.depthIndicatorMode)

        val monochromeStore = TestKeyValueStore(mapOf(UserPreferenceKeys.MONOCHROME_COMMENT_DEPTH to true))
        val monochrome = AppSettingsRepository(monochromeStore, kotlinx.coroutines.flow.emptyFlow())
        monochrome.setCommentDepthIndicatorsEnabled(false)
        monochrome.setCommentDepthIndicatorsEnabled(true)
        assertEquals(CommentDepthPreferences.MONOCHROME, monochrome.snapshot().comments.depthIndicatorMode)
    }

    @Test
    fun storyListSelectorDefaultsToDropdownAndPersistsAcrossReaders() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(StoryListSelector.DROPDOWN, repository.snapshot().story.listSelector)

        repository.setStoryListSelector(StoryListSelector.CHIPS)
        val restored = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow()).snapshot().story
        assertEquals(StoryListSelector.CHIPS, restored.listSelector)
        assertEquals(
            StoryListSelector.CHIPS,
            StoryDisplaySettings.from(restored).listSelector,
        )
        assertFalse(restored.compactHeader)

        repository.setStoryListSelector(StoryListSelector.DROPDOWN)
        assertEquals(StoryListSelector.DROPDOWN, repository.snapshot().story.listSelector)
    }

    @Test
    fun unknownStoryListSelectorFallsBackToDropdown() {
        val store = TestKeyValueStore(mapOf(UserPreferenceKeys.STORY_LIST_SELECTOR to "future-mode"))
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(StoryListSelector.DROPDOWN, repository.snapshot().story.listSelector)
    }

    @Test
    fun commentAppearanceDefaultsAndPersistedChoices() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        assertEquals(true, repository.snapshot().comments.userAvatarsEnabled)
        assertTrue(repository.snapshot().comments.roundedDepthIndicators)
        assertEquals(setOf(UserAvatarStyle.MOSAIC), repository.snapshot().comments.userAvatarOptions.styles)
        assertEquals(CommentIndicatorThickness.STANDARD, repository.snapshot().comments.indicatorThickness)
        repository.setUserAvatarsEnabled(true)
        repository.setCommentIndicatorThickness(CommentIndicatorThickness.WIDE)
        repository.setCommentBoolean(CommentBooleanPreference.ROUNDED_DEPTH_INDICATORS, true)
        repository.setCommentBoolean(CommentBooleanPreference.CONTINUOUS_DEPTH_INDICATORS, true)
        repository.setCommentDepthIndicatorMode(CommentDepthPreferences.AUTHOR)
        val restored = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow()).snapshot().comments
        assertEquals(true, restored.userAvatarsEnabled)
        assertEquals(CommentIndicatorThickness.WIDE, restored.indicatorThickness)
        assertTrue(restored.roundedDepthIndicators)
        assertTrue(restored.continuousDepthIndicators)
        val display = CommentDisplaySettings.from(
            restored, showInvert = false, isTablet = false, hasAccountDetails = false, canProvideSummary = false,
        )
        assertFalse(display.continuousDepthIndicators)
        repository.setUserAvatarsEnabled(false)
        store.putString(UserPreferenceKeys.COMMENT_INDICATOR_THICKNESS, "invalid")
        assertEquals(false, repository.snapshot().comments.userAvatarsEnabled)
        assertEquals(CommentIndicatorThickness.STANDARD, repository.snapshot().comments.indicatorThickness)
    }

    @Test
    fun updatesEmitInitialAndChangedTypedSnapshots() = runTest {
        val store = TestKeyValueStore()
        val changes = flow {
            emit(Unit)
            store.putBoolean(UserPreferenceKeys.SHOW_POINTS, false)
            emit(Unit)
        }
        val repository = AppSettingsRepository(store, changes)

        val snapshots = repository.updates.take(2).toList()

        assertTrue(snapshots.first().story.showPoints)
        assertFalse(snapshots.last().story.showPoints)
    }

    @Test
    fun linkPreviewMasterSwitchPreservesProviderChoicesAcrossRestarts() {
        val store = TestKeyValueStore()
        fun restored() = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())
        val repository = restored()
        repository.setLinkPreviewEnabled(LinkPreviewType.GITHUB_REPOSITORY, false)
        repository.setLinkPreviewEnabled(LinkPreviewType.WIKIPEDIA, true)
        val selected = repository.snapshot().reading.enabledLinkPreviews
        assertEquals(selected, repository.snapshot().reading.activeLinkPreviews)
        repository.setReadingBoolean(ReadingBooleanPreference.LINK_PREVIEWS_ENABLED, false)
        val disabled = restored().snapshot().reading
        assertFalse(disabled.linkPreviewsEnabled)
        assertTrue(disabled.activeLinkPreviews.isEmpty())
        assertEquals(selected, disabled.enabledLinkPreviews)
        restored().setReadingBoolean(ReadingBooleanPreference.LINK_PREVIEWS_ENABLED, true)
        assertEquals(selected, restored().snapshot().reading.activeLinkPreviews)
    }

    @Test
    fun editorAndReaderShareTheExistingPreferenceSchema() {
        val store = TestKeyValueStore()
        val repository = AppSettingsRepository(store, kotlinx.coroutines.flow.emptyFlow())

        repository.setStoryBoolean(StoryBooleanPreference.COMPACT_VIEW, true)
        repository.setLinkPreviewEnabled(LinkPreviewType.TWITTER_X, true)
        repository.setAppearanceBoolean(AppearanceBooleanPreference.COMPACT_HEADER, true)
        repository.setStoryBoolean(StoryBooleanPreference.HIDE_JOBS, true)
        repository.setCommentBoolean(CommentBooleanPreference.HIDE_DELAYED_COMMENTS, true)

        val snapshot = repository.snapshot()
        assertTrue(snapshot.story.compactView)
        assertTrue(LinkPreviewType.TWITTER_X in snapshot.reading.enabledLinkPreviews)
        assertTrue(snapshot.story.compactHeader)
        assertTrue(snapshot.story.hideJobs)
        assertTrue(snapshot.comments.hideDelayedComments)
        assertEquals(true, store.getBoolean(UserPreferenceKeys.COMPACT_VIEW, false))
    }

    @Test
    fun hideDeadPostsDefaultsOffAndPersists() {
        val store = InMemoryKeyValueStore()
        fun restored() = AppSettingsRepository(store, store.changes)
        assertFalse(restored().snapshot().story.hideDeadPosts)
        restored().setStoryBoolean(StoryBooleanPreference.HIDE_DEAD_POSTS, true)
        assertTrue(restored().snapshot().story.hideDeadPosts)
        restored().setStoryBoolean(StoryBooleanPreference.HIDE_JOBS, true)
        assertTrue(restored().snapshot().story.hideDeadPosts)
        assertTrue(restored().snapshot().story.hideJobs)
        restored().setStoryBoolean(StoryBooleanPreference.HIDE_DEAD_POSTS, false)
        assertFalse(restored().snapshot().story.hideDeadPosts)
    }
}
