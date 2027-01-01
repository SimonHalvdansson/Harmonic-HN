package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.SettingsSearchEntry
import com.simon.harmonichackernews.settings.SettingsSearchIndex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SettingsSearchTest {
    @Test fun shorterQueryOffersOnlyUsefulSearches() {
        val index = SettingsSearchIndex(entries())
        assertEquals("font", index.shorterQuery(" font  sixe "))
        assertEquals("Dark mode", index.shorterQuery("Dark mode test"))
        assertEquals(null, index.shorterQuery("unknown"))
        assertEquals(null, index.shorterQuery("zzzzzzz test"))
    }

    @Test fun searchLocationsDoNotRepeatGroupAndPageNames() {
        // The generic test catalogue uses enum names. Use the actual page title here to
        // exercise the duplicated segment from the production Color scheme page.
        val localized = settingsSearchCatalog(labels + (SettingsSection.Theme to "Color scheme"), SettingsSearchAvailability())
        val black = localized.first { it.title == "Pure black dark mode" }
        assertEquals("Color scheme", settingsSearchLocation(black, recent = false))
        assertEquals("Appearance › Color scheme", settingsSearchLocation(black, recent = true))
        val font = entries().first { it.title == "Font" && it.settingTitle == null }
        assertEquals(null, settingsSearchLocation(font, recent = false))
        assertEquals("Appearance", settingsSearchLocation(font, recent = true))
        assertEquals("Font › Text size", settingsSearchLocation(target("Story text size"), recent = false))
        assertEquals("Color scheme › Night schedule", settingsSearchLocation(localized.first { it.title == "Use a nighttime color scheme" }, recent = false))
    }

    @Test fun theSuggestedSearchTermsHaveResults() {
        val index = SettingsSearchIndex(entries())
        for (query in listOf("Font", "Dark mode", "Glass", "Hidden comments")) assertTrue(index.search(query).isNotEmpty(), query)
    }

    @Test fun storyOpeningIsDiscoverableByAnimationAndModeOutsideDebug() {
        val index = SettingsSearchIndex(entries())
        for (query in listOf("animation", "transition", "Trace", "Bloom")) {
            val entry = index.search(query).single { it.title == "Story opening" }
            assertEquals(SettingsSection.Appearance.route, entry.screenRoute)
            assertEquals(listOf("Appearance", "Layout and surfaces"), entry.path)
        }
    }

    @Test fun voiceChoiceIsOnlyIndexedWhenAvailable() {
        assertEquals("Text to speech", target("Read aloud").path.last())
        assertEquals("Text to speech", target("Show mini-player").path.last())
        assertFalse(entries().any { it.title == "Use ML Kit voice" })
        val supported = SettingsSearchAvailability(capabilities = SettingsSearchCapabilities(naturalVoiceAvailable = true))
        assertEquals(SettingsSection.ReaderMode.route, entries(supported).single { it.title == "Use ML Kit voice" }.screenRoute)
    }

    @Test fun miniPlayerSettingIsOnlyIndexedForMobileHosts() {
        assertEquals(SettingsSection.ReaderMode.route, target("Show mini-player").screenRoute)
        val desktop = SettingsSearchAvailability(capabilities = SettingsSearchCapabilities(
            webLinks = WebLinksSettingsCapabilities(readAloudMiniPlayer = false),
        ))
        assertFalse(entries(desktop).any { it.title == "Show mini-player" })
    }

    @Test fun readPostAppearanceHasOneDirectDestinationAndBothSpellingsWork() {
        val index = SettingsSearchIndex(entries())
        val page = index.search("grayed").filter { it.title == "Grayed-out appearance" }
        assertEquals(1, page.size)
        assertEquals(SettingsSection.ClickedPosts.route, page.single().screenRoute)
        assertEquals(null, page.single().settingTitle)
        for (query in listOf("grey", "opacity", "background", "read")) {
            assertTrue(index.search(query).any { it.id == page.single().id }, query)
        }
        assertEquals(SettingsSection.ClickedPosts.route, target("Read post opacity").screenRoute)
    }

    private val labels = SettingsSection.entries.associateWith {
        if (it == SettingsSection.ClickedPosts) "Grayed-out appearance" else it.name
    }
    private fun entries(availability: SettingsSearchAvailability = SettingsSearchAvailability()) =
        settingsSearchCatalog(labels, availability)
    private fun target(title: String): SettingsSearchEntry = entries().first { it.title == title }

    @Test fun articleCategoryVisibilityCoversPagesAndControlsInOtherSections() {
        val routes = setOf(SettingsSection.ArticleCategories.route, SettingsSection.CategoryExploration.route)
        val controls = setOf("Article categories", "Category tag location", "Article category tags")
        val hidden = entries(SettingsSearchAvailability(capabilities = SettingsSearchCapabilities(articleCategories = false)))
        assertFalse(hidden.any { it.screenRoute in routes || it.title in controls })
        assertTrue(entries().map { it.screenRoute }.containsAll(routes))
        assertTrue(entries().map { it.title }.containsAll(controls))
    }

    @Test fun surfaceEffectIsSearchableUnderAppearanceWithoutDebug() {
        val section = SettingsSection.SurfaceEffect
        val entries = entries().filter { it.screenRoute == section.route }
        assertEquals(listOf("Appearance", section.name), entries.single { it.id == section.route }.path)
        assertTrue(entries.any { it.title == "Post background" })
        assertTrue(entries.any { it.title == "Header background" })
        assertTrue(entries.any { it.title == "Menus" })
        assertEquals(section, SettingsSection.fromRoute("glass"))
    }

    @Test fun glassCommentsOpensThePresetDirectlyAndOldRefreshTermsStillWork() {
        val index = SettingsSearchIndex(entries(SettingsSearchAvailability(debug = true)))
        for (query in listOf("glass comments", "glass presets for comments", "comment tint")) {
            val result = index.search(query).first()
            assertEquals(SettingsSection.SurfaceEffect.route, result.screenRoute, query)
            assertEquals("Comments", result.settingTitle, query)
        }
        assertEquals("Always show Refresh button", index.search("tap to update").first().title)
    }

    @Test fun spacingAndDividersNavigateToTheirOwnPages() {
        val entries = entries()
        val dividerTargets = entries.filter { it.title == "Dividers" }
        assertEquals(setOf("stories_spacing", "comments_spacing"), dividerTargets.map { it.screenRoute }.toSet())
        for ((section, parent) in listOf(
            SettingsSection.StoriesSpacing to SettingsSection.Stories,
            SettingsSection.CommentsSpacing to SettingsSection.Comments,
        )) {
            assertTrue(entries.single { it.id == section.route }.path.contains(labels.getValue(parent)))
            for (twoPane in listOf(false, true)) {
                val navigation = SettingsNavigationStore(twoPane = twoPane)
                navigation.navigateTo(parent)
                navigation.navigateTo(section, preserveCurrentDetail = true)
                assertTrue(navigation.navigateBack())
                assertEquals(parent, navigation.state.value.selectedSection)
            }
        }
    }

    @Test fun everyEntryHasAUniqueIdAndNavigableDestination() {
        val entries = entries(SettingsSearchAvailability(loggedIn = true, debug = true, geminiNano = true))
        assertEquals(entries.size, entries.map { it.id }.toSet().size)
        entries.forEach {
            assertTrue(SettingsSection.fromRoute(it.screenRoute) != null, it.id)
            assertTrue(it.path.isNotEmpty(), it.id)
            assertFalse(it.screenRoute == SettingsSection.Search.route)
        }
    }

    @Test fun synonymsFindTheExpectedSettingsWithoutChangingVisibleCopy() {
        val index = SettingsSearchIndex(entries())
        for ((query, expected) in listOf(
            "dead comments" to "Hide comments", "flagged" to "Hide comments",
            "code shading" to "Tint code block background",
            "adblock" to "Block in-app browser ads", "grey" to "Grayed-out appearance",
            "typeface" to "Font", "avatar" to "UserAvatars", "backup" to "Export settings",
        )) assertTrue(index.search(query).any { it.title == expected }, query)
        assertEquals(SettingsSection.Theme.route, index.search("dark mode").first().screenRoute)
        assertEquals(SettingsSection.Font.route, index.search("comments font").first().screenRoute)
    }

    @Test fun unavailableControlsAreNotIndexed() {
        val availability = SettingsSearchAvailability(capabilities = SettingsSearchCapabilities(
            webLinks = WebLinksSettingsCapabilities(adBlocking = false, readerMode = false,
                closeWebViewOnBack = false, preloadWebsites = false),
            notifications = false, systemSettings = false, volumeNavigation = false,
            peekStoryHeader = false,
        ), cloudAi = false)
        val unavailable = setOf("Block in-app browser ads", "Reader mode", "Hide browser on back",
            "Peek story header", "Preload websites", "Notifications", "Volume buttons for navigation", "Transparent status bar", "API Key")
        assertFalse(entries(availability).any { it.title in unavailable || it.screenRoute == "debug" })
        assertFalse(entries().any { it.screenRoute == "notifications" })
        assertTrue(entries().any { it.screenRoute == "account" && it.title == "Account" })
        assertTrue(entries().any { it.title == "Log in" })
        assertEquals("account", target("Flag and vouch").screenRoute)
        assertFalse(entries().any { it.title == "Check now" })
    }

    @Test fun accountSearchIncludesActivityAlertsMutingAndOldRouteCompatibility() {
        val entries = entries(SettingsSearchAvailability(loggedIn = true))
        val account = entries.filter { it.screenRoute == "account" }
        for (title in listOf("Flag and vouch", "Recent activity", "Check now", "Replies to your comments", "Comments on your submissions", "Muted discussions", "Wi-Fi only", "Limit checking hours", "Log out")) {
            assertTrue(account.any { it.title == title }, title)
        }
        assertEquals(SettingsSection.Account, SettingsSection.fromRoute("notifications"))
    }

    @Test fun debugPreviewExposesAccountActivityWithoutEnablingAuthenticatedActions() {
        val entries = entries(SettingsSearchAvailability(accountPreview = true, debug = true,
            capabilities = SettingsSearchCapabilities(notifications = false)))
        assertTrue(entries.any { it.screenRoute == "account" && it.title == "Check now" })
        assertTrue(entries.any { it.screenRoute == "account" && it.title == "Use real account" })
        assertFalse(entries.any { it.title == "Add all bookmarks to HN favorites" })
        assertFalse(entries.any { it.title == "Check automatically" })
        assertTrue(entries.any { it.screenRoute == "debug" && it.title == "Account preview" })
    }

    @Test fun twoPaneSearchDoesNotAdvertiseRetiredControls() {
        val entries = entries(SettingsSearchAvailability(capabilities = SettingsSearchCapabilities(twoPane = true)))
        val retired = setOf("Allow adjustments", "Enable side by side", "Portrait split ratio", "Landscape split ratio")
        assertFalse(entries.any { it.title in retired })
        assertTrue(entries.any { it.title == "Extra side padding" })
    }

    @Test fun localOnlyHostDoesNotAdvertiseCloudSettingsOrProviders() {
        val entries = entries(SettingsSearchAvailability(cloudAiSupported = false, localAi = true))
        val aiEntries = entries.filter { it.screenRoute == SettingsSection.AiSummary.route }
        assertFalse(aiEntries.any { it.title in setOf("Base URL", "API Key", "Model") })
        assertTrue(aiEntries.any { it.title == "Downloadable models" })
        val index = SettingsSearchIndex(aiEntries)
        for (query in listOf("cloud", "openai", "anthropic", "ollama")) {
            assertTrue(index.search(query).isEmpty(), query)
        }
    }

    @Test fun resultAndNestedDetailReturnToTheSameSearchBeforeClosing() {
        for (twoPane in listOf(false, true)) {
            val navigation = SettingsNavigationStore(twoPane = twoPane)
            navigation.navigateTo(SettingsSection.Search)
            navigation.updateSearchQuery("dead comments")
            assertTrue(navigation.openSearchResult(target("Hide comments")))
            navigation.navigateTo(SettingsSection.ThreadDepth, preserveCurrentDetail = true)
            assertTrue(navigation.navigateBack())
            assertEquals(SettingsSection.Comments, navigation.state.value.selectedSection)
            assertTrue(navigation.navigateBack())
            assertEquals(SettingsSection.Search, navigation.state.value.selectedSection)
            assertEquals("dead comments", navigation.state.value.searchQuery)
            assertEquals(listOf(target("Hide comments").id), navigation.state.value.recentSearchResultIds)
            assertTrue(navigation.navigateBack())
            assertFalse(SettingsSection.Search in navigation.state.value.detailStack)
        }
    }

    @Test fun restorationPreservesSearchAndItsTargetAcrossLayoutChanges() {
        val original = SettingsNavigationStore()
        original.navigateTo(SettingsSection.Search)
        original.updateSearchQuery("dead")
        val target = target("Hide comments")
        original.openSearchResult(target)
        val state = original.state.value
        val restored = SettingsNavigationStore(twoPane = true, restoredRoutes = original.savedRoutes(),
            restoredSearchQuery = state.searchQuery, restoredSearchResultId = state.searchResultId,
            restoredRecentSearchResultIds = state.recentSearchResultIds)
        restored.updateLayout(false)
        assertEquals(target.id, restored.state.value.searchResultId)
        assertTrue(restored.navigateBack())
        assertEquals("dead", restored.state.value.searchQuery)
        assertEquals(SettingsSection.Search, restored.state.value.selectedSection)
        restored.updateLayout(true)
        assertTrue(restored.navigateBack())
    }

    @Test fun repeatedResultsDoNotAccumulateDestinationsOrRecentDuplicates() {
        val navigation = SettingsNavigationStore(twoPane = true, initialSection = SettingsSection.Comments)
        navigation.navigateTo(SettingsSection.Search)
        repeat(8) {
            navigation.openSearchResult(target("Hide comments"))
            assertEquals(listOf(SettingsSection.Search, SettingsSection.Comments), navigation.state.value.detailStack)
            navigation.navigateBack()
        }
        assertEquals(1, navigation.state.value.recentSearchResultIds.size)
        navigation.navigateTo(SettingsSection.Stories)
        assertFalse(navigation.openSearchResult(target("Hide comments")))
        assertEquals(null, navigation.state.value.searchResultId)
    }

    @Test fun closingWideSearchRemovesItsResultAndReopeningStartsAFreshQuery() {
        val navigation = SettingsNavigationStore(twoPane = true)
        navigation.navigateTo(SettingsSection.Search)
        navigation.updateSearchQuery("dead")
        navigation.openSearchResult(target("Hide comments"))
        navigation.closeSearch()
        assertEquals(listOf(SettingsSection.Appearance), navigation.state.value.detailStack)
        assertEquals(null, navigation.state.value.searchResultId)
        navigation.navigateTo(SettingsSection.Search)
        assertEquals("", navigation.state.value.searchQuery)
        assertEquals(1, navigation.state.value.recentSearchResultIds.size)
    }

    @Test fun wideSearchRestoresThePreviousDetailHierarchyAfterBackOrClose() {
        for (useToolbar in listOf(false, true)) {
            val navigation = SettingsNavigationStore(twoPane = true)
            navigation.navigateTo(SettingsSection.Theme, preserveCurrentDetail = true)
            navigation.navigateTo(SettingsSection.Search)
            navigation.openSearchResult(target("Hide comments"))
            val state = navigation.state.value
            val restored = SettingsNavigationStore(twoPane = true, restoredRoutes = navigation.savedRoutes(),
                restoredSearchOriginRoutes = state.searchOriginRoutes)
            if (useToolbar) restored.closeSearch() else {
                assertTrue(restored.navigateBack())
                assertEquals(SettingsSection.Search, restored.state.value.selectedSection)
                assertTrue(restored.navigateBack())
            }
            assertEquals(listOf(SettingsSection.Appearance, SettingsSection.Theme), restored.state.value.detailStack)
            assertTrue(restored.state.value.searchOriginRoutes.isEmpty())
        }
    }
}
