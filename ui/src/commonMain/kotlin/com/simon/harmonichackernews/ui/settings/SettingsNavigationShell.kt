package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.ui.common.LocalStatusBarScrollToTopEnabled
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import com.simon.harmonichackernews.ui.theme.themeBackground

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.navigation3.ListDetailSceneStrategy
import androidx.compose.material3.adaptive.navigation3.rememberListDetailSceneStrategy
import com.simon.harmonichackernews.ui.navigation.ActivityBackPreview
import com.simon.harmonichackernews.ui.navigation.ActivityNavigationStack
import com.simon.harmonichackernews.ui.navigation.SplitPaneViewport
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.scene.SceneInfo
import androidx.navigation3.scene.rememberSceneState
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.compose.rememberNavigationEventState
import com.simon.harmonichackernews.ui.navigation.ActivityNavigationTransitionOffset
import com.simon.harmonichackernews.ui.navigation.activityNavigationOpenContentTransform
import com.simon.harmonichackernews.ui.navigation.activityNavigationPopContentTransform

/** The retained destination keeps its own navigation origin, including in two-pane layouts. */
internal val LocalSettingsParentSection = staticCompositionLocalOf<SettingsSection?> { null }
internal val LocalSettingsLicenseUrl = staticCompositionLocalOf<MutableState<String?>> { error("Missing settings license selection") }
internal val LocalSettingsFocusHideComments = staticCompositionLocalOf { false }

private data object SettingsListDestination : NavKey

private data object SettingsTwoPaneDetailDestination : NavKey

@Composable
internal fun rememberSettingsBackdrop(section: SettingsSection): HazeState? {
    val effects = LocalHazePreferences.current
    val dialogs = effects?.modeFor(GlassSurface.Dialogs) ?: SurfaceEffectMode.Solid
    val menus = effects?.modeFor(GlassSurface.Menus)
    val floatingReset = section == SettingsSection.Frontpages || section == SettingsSection.PaletteTint ||
        section == SettingsSection.SurfaceEffect
    // Haze records this source only while a visible effect requests it.
    val needsBackdrop = dialogs != SurfaceEffectMode.Solid || menus == SurfaceEffectMode.Glass ||
        (floatingReset && effects?.modeFor(GlassSurface.FloatingButtons) != SurfaceEffectMode.Solid)
    return if (needsBackdrop) rememberHazeState() else null
}

data class SettingsPredictiveBackOverlay(
    val enterModifier: Modifier,
    val exitModifier: Modifier,
    val sourceSection: SettingsSection,
    val parentSection: SettingsSection?,
)

@Composable
fun rememberSettingsNavigationStore(
    initialSection: SettingsSection?,
    twoPane: Boolean,
    focusHideComments: Boolean = false,
): SettingsNavigationStore = viewModel<SettingsNavigationViewModel> {
    SettingsNavigationViewModel(createSavedStateHandle(), initialSection, twoPane, focusHideComments)
}.navigation

/**
 * KMP list/detail settings scene. A host supplies native settings adapters and optional Android
 * predictive-back modifiers, while stack ownership, restoration and adaptive scene layout stay
 * shared.
 */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun SettingsNavigationShell(
    navigation: SettingsNavigationStore,
    directive: PaneScaffoldDirective,
    isFoldable: Boolean,
    tabletPaneHorizontalPadding: Dp,
    onBackFromSettings: () -> Unit,
    onSectionChanged: (SettingsSection) -> Unit,
    renderList: @Composable (
        selectedSection: SettingsSection,
        showSelection: Boolean,
        onBack: () -> Unit,
        onSectionSelected: (SettingsSection) -> Unit,
    ) -> Unit,
    renderDetail: @Composable (
        section: SettingsSection,
        singlePane: Boolean,
        onBack: () -> Unit,
        onNavigate: (SettingsSection, Boolean) -> Unit,
    ) -> Unit,
    modifier: Modifier = Modifier,
    predictiveBackOverlay: SettingsPredictiveBackOverlay? = null,
    completedPredictiveBack: Boolean = false,
    animateDetailChanges: Boolean = true,
    supportsTwoPane: Boolean = directive.maxHorizontalPartitions > 1,
    paneProportion: Float = if (isFoldable) 0.5f else 0.4f,
    snapToCenter: Boolean = isFoldable,
    searchCapabilities: SettingsSearchCapabilities = SettingsSearchCapabilities(twoPane = supportsTwoPane),
    sceneReflowKey: Any? = Unit,
) {
    val isTwoPane = directive.maxHorizontalPartitions > 1
    val scrollToTopEnabled = LocalStatusBarScrollToTopEnabled.current
    val navigationState by navigation.state.collectAsStateWithLifecycle()
    val searchRequested = SettingsSection.Search in navigationState.detailStack || navigationState.searchResultId != null
    val visitedSearch = remember(navigation) { mutableStateOf(false) }
    val searchEntries = if (searchRequested || visitedSearch.value) {
        // Keep the catalog available while the popped search surface finishes its exit.
        SideEffect { visitedSearch.value = true }
        rememberSettingsSearchEntries(searchCapabilities)
    } else emptyList()
    val licenseUrl = rememberSaveable { mutableStateOf<String?>(null) }
    val searchTarget = navigationState.searchResultId?.let { id -> searchEntries.firstOrNull { it.id == id } }
    val retainedContent = rememberSettingsRetainedContent(navigationState, isTwoPane)
    val listContent: @Composable (SettingsSection, Boolean, () -> Unit, (SettingsSection) -> Unit) -> Unit =
        { selected, showSelection, onBack, onSelect ->
            retainedContent.List {
                CompositionLocalProvider(LocalSettingsSearchTransition provides navigation.searchTransition) {
                    renderList(selected, showSelection, onBack, onSelect)
                }
            }
        }
    val renderDetailWithOrigin: @Composable (SettingsSection, Boolean, () -> Unit, (SettingsSection, Boolean) -> Unit) -> Unit =
        { section, singlePane, onBack, onNavigate ->
            retainedContent.Section(section) {
                val parent = navigationState.detailStack.getOrNull(navigationState.detailStack.indexOf(section) - 1)
                CompositionLocalProvider(
                    LocalSettingsParentSection provides parent,
                    LocalSettingsLicenseUrl provides licenseUrl,
                    LocalSettingsFocusHideComments provides (navigation.focusHideComments && searchTarget == null),
                    LocalSettingsFocusSetting provides searchTarget?.takeIf { it.screenRoute == section.route }?.settingTitle,
                    LocalStatusBarScrollToTopEnabled provides (scrollToTopEnabled &&
                        section == navigationState.selectedSection &&
                        (isTwoPane || navigationState.detailStack.isNotEmpty())),
                ) {
                    if (section == SettingsSection.Search) {
                        SettingsSearchScreen(navigation, searchEntries, navigation::closeSearch)
                    } else {
                        // A dialog is often a sibling of its SettingsPage in a separate window.
                        HazeHost(rememberSettingsBackdrop(section)) {
                            // Results retain an Up affordance even in a wide window with no system Back key.
                            renderDetail(section, singlePane || parent == SettingsSection.Search, onBack, onNavigate)
                        }
                    }
                }
            }
        }
    // Hosts may need fresh Lookahead/scene machinery at an adaptive breakpoint. Keep that
    // reset below destination ownership: movable slots retain open dialogs, drafts and scroll.
    key(sceneReflowKey) {
        SplitPaneViewport(
            directive = directive,
            defaultRatio = paneProportion,
            supportsTwoPane = supportsTwoPane,
            isFoldable = isFoldable,
            snapToCenter = snapToCenter,
            modifier = modifier.fillMaxSize().themeBackground { pageBackground }
                .padding(horizontal = if (isTwoPane) tabletPaneHorizontalPadding else 0.dp),
        ) { paneExpansionState, layoutDirective ->
            val selectedSection = navigationState.selectedSection

            fun navigateTo(section: SettingsSection, preserveCurrentDetail: Boolean = false) {
                navigation.navigateTo(section, preserveCurrentDetail)
            }

            fun navigateBack() {
                handleSettingsBack(navigation, onBackFromSettings)
            }

            // An empty one-pane stack represents the settings list. `selectedSection` intentionally has
            // an Appearance fallback for list highlighting and the two-pane placeholder, but that fallback
            // is not a real navigation destination and must not be persisted. Persisting it immediately
            // pushes Appearance again and makes Up from every detail land there instead of on the list.
            LaunchedEffect(navigationState.detailStack) {
                navigationState.detailStack.lastOrNull()?.takeUnless {
                    it == SettingsSection.Search || it == SettingsSection.LicenseNotice
                }?.let(onSectionChanged)
            }
            LaunchedEffect(isTwoPane) { navigation.updateLayout(isTwoPane) }

            if (!isTwoPane) {
                SinglePaneSettingsNavigation(
                    detailStack = navigationState.detailStack,
                    selectedSection = selectedSection,
                    onBackFromSettings = onBackFromSettings,
                    onNavigateBack = ::navigateBack,
                    onNavigateTo = ::navigateTo,
                    renderList = listContent,
                    renderDetail = renderDetailWithOrigin,
                    predictiveBackOverlay = predictiveBackOverlay,
                    completedPredictiveBack = completedPredictiveBack,
                    modifier = Modifier.fillMaxSize(),
                    searchTransition = navigation.searchTransition,
                )
            } else {
                val searching = SettingsSection.Search in navigationState.detailStack
                val twoPaneDetail: @Composable (SettingsSection) -> Unit = { section ->
                    if (section == SettingsSection.Search) {
                        SettingsSearchDetailPlaceholder()
                    } else {
                        renderDetailWithOrigin(section, false, ::navigateBack, ::navigateTo)
                    }
                }
                val sceneStrategy = rememberListDetailSceneStrategy<NavKey>(
                    directive = layoutDirective,
                    paneExpansionState = paneExpansionState,
                )
                val provider = entryProvider<NavKey> {
                    entry<SettingsListDestination>(
                        metadata = ListDetailSceneStrategy.listPane(
                            detailPlaceholder = {
                                renderDetailWithOrigin(
                                    SettingsSection.Appearance,
                                    false,
                                    ::navigateBack,
                                    ::navigateTo,
                                )
                            },
                        ),
                    ) {
                        ActivityNavigationStack(
                            entries = if (searching) listOf(SettingsSection.Search) else emptyList(),
                            entryKey = { it },
                            completedPredictiveBack = completedPredictiveBack,
                            surfaceTransitions = mapOf(SettingsSection.Search to { transition, skipExit, content ->
                                SettingsSearchTransitionViewport(navigation.searchTransition, transition, skipExit, content)
                            }),
                            root = { listContent(selectedSection, false, onBackFromSettings) { navigateTo(it) } },
                            content = { renderDetailWithOrigin(it, false, ::navigateBack, ::navigateTo) },
                        )
                    }
                    entry<SettingsTwoPaneDetailDestination>(
                        metadata = ListDetailSceneStrategy.detailPane(),
                    ) {
                        if (!animateDetailChanges) {
                            twoPaneDetail(selectedSection)
                        } else {
                            SettingsDetailTransition(navigationState) { section ->
                                twoPaneDetail(section)
                            }
                        }
                    }
                }
                // These entries arrange the panes. The retained content above owns screen state
                // in both layouts, so the pane wrappers need no second saveable-state holder.
                val entries = listOf<NavKey>(SettingsListDestination, SettingsTwoPaneDetailDestination).map(provider)
                val sceneState = rememberSceneState(
                    entries = entries,
                    sceneStrategies = listOf(sceneStrategy),
                    onBack = ::navigateBack,
                )
                val navigationEventState = rememberNavigationEventState(
                    currentInfo = SceneInfo(sceneState.currentScene),
                )
                val transitionOffsetPx = with(LocalDensity.current) {
                    ActivityNavigationTransitionOffset.roundToPx()
                }

                NavDisplay(
                    sceneState = sceneState,
                    navigationEventState = navigationEventState,
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = {
                        activityNavigationOpenContentTransform(transitionOffsetPx)
                    },
                    popTransitionSpec = {
                        activityNavigationPopContentTransform(transitionOffsetPx)
                    },
                    predictivePopTransitionSpec = {
                        activityNavigationPopContentTransform(transitionOffsetPx)
                    },
                )
            }
        }
    }
}

/**
 * Retains the one-pane Settings back stack so full-screen changes can use the same composed
 * surface animation as the app's other activity-style destinations. Navigation3's ordinary
 * slide/fade transform cannot extend the destination edge into the translated gap.
 */
@Composable
private fun SinglePaneSettingsNavigation(
    searchTransition: SettingsSearchTransitionState,
    detailStack: List<SettingsSection>,
    selectedSection: SettingsSection,
    onBackFromSettings: () -> Unit,
    onNavigateBack: () -> Unit,
    onNavigateTo: (SettingsSection, Boolean) -> Unit,
    renderList: @Composable (
        selectedSection: SettingsSection,
        showSelection: Boolean,
        onBack: () -> Unit,
        onSectionSelected: (SettingsSection) -> Unit,
    ) -> Unit,
    renderDetail: @Composable (
        section: SettingsSection,
        singlePane: Boolean,
        onBack: () -> Unit,
        onNavigate: (SettingsSection, Boolean) -> Unit,
    ) -> Unit,
    predictiveBackOverlay: SettingsPredictiveBackOverlay? = null,
    completedPredictiveBack: Boolean = false,
    modifier: Modifier = Modifier,
) {
    ActivityNavigationStack(
        entries = detailStack,
        entryKey = { it },
        completedPredictiveBack = completedPredictiveBack,
        preview = predictiveBackOverlay?.let {
            ActivityBackPreview(it.sourceSection, it.parentSection, it.enterModifier, it.exitModifier)
        },
        modifier = modifier,
        surfaceTransitions = mapOf(SettingsSection.Search to { transition, skipExit, content ->
            SettingsSearchTransitionViewport(searchTransition, transition, skipExit, content)
        }),
        root = {
            Box(Modifier.fillMaxSize().themeBackground { pageBackground }) {
                CompositionLocalProvider(LocalStatusBarScrollToTopEnabled provides
                    (LocalStatusBarScrollToTopEnabled.current && detailStack.isEmpty())) {
                    renderList(selectedSection, false, onBackFromSettings) { onNavigateTo(it, false) }
                }
            }
        },
        content = { renderDetail(it, true, onNavigateBack, onNavigateTo) },
    )
}
