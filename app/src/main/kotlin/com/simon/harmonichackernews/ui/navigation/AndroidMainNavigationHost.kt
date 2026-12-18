package com.simon.harmonichackernews.ui.navigation

import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.ui.draw.clipToBounds
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.ReportDrawnWhen
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBars
import com.simon.harmonichackernews.AndroidReadAloud
import com.simon.harmonichackernews.ui.reader.ReadAloudMiniPlayer
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.ViewModelProvider
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.AndroidCommentsCoordinator
import com.simon.harmonichackernews.MainActivity
import com.simon.harmonichackernews.ui.session.HarmonicSceneViewModel
import com.simon.harmonichackernews.R
import com.simon.harmonichackernews.AndroidStoriesCoordinator
import com.simon.harmonichackernews.ui.comments.SideBySideCommentsHost
import com.simon.harmonichackernews.ui.comments.LocalSideBySideCommentsPortal
import com.simon.harmonichackernews.ui.comments.EmptyCommentsScreen
import com.simon.harmonichackernews.ui.common.CaptchaDialog
import com.simon.harmonichackernews.ui.common.FailureDetailDialog
import com.simon.harmonichackernews.ui.common.PullToRefreshOverlay
import com.simon.harmonichackernews.ui.common.AndroidLoginDialog
import com.simon.harmonichackernews.ui.common.UserMessageSnackbarHost
import com.simon.harmonichackernews.ui.debug.CoulombGasScreen
import com.simon.harmonichackernews.ui.editor.EditorSubmissionState
import com.simon.harmonichackernews.ui.editor.AndroidEditorCoordinator
import com.simon.harmonichackernews.ui.editor.ComposeEditorScreen
import com.simon.harmonichackernews.ui.editor.rememberEditorDraft
import com.simon.harmonichackernews.ui.settings.LocalSettingsDialogsVisible
import com.simon.harmonichackernews.ui.settings.SettingsChangelogDialog
import com.simon.harmonichackernews.ui.settings.SettingsSection
import com.simon.harmonichackernews.ui.settings.SettingsShell
import com.simon.harmonichackernews.ui.settings.ProvideSettingsPlatformStyle
import com.simon.harmonichackernews.ui.settings.SettingsPlatformStyle
import com.simon.harmonichackernews.ui.settings.AndroidUserSettingsDialog
import com.simon.harmonichackernews.ui.settings.AndroidWelcomeScreen
import com.simon.harmonichackernews.ui.submissions.AndroidSubmissionsCoordinator
import com.simon.harmonichackernews.ui.submissions.AndroidSubmissionsScreen
import com.simon.harmonichackernews.ui.stories.CacheStoriesDialog
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.HarmonicUiDependencies
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.ProvideHarmonicUiDependencies
import com.simon.harmonichackernews.harmonicAppComposition
import com.simon.harmonichackernews.navigation.MainDestination
import com.simon.harmonichackernews.settings.AppLaunchDialog
import com.simon.harmonichackernews.settings.ThemeSelection
import com.simon.harmonichackernews.utils.AndroidActivityTheme
import com.simon.harmonichackernews.widget.refreshStoryWidgets
import java.util.concurrent.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AndroidMainNavigationHost {
    @JvmStatic
    fun install(activity: MainActivity, savedState: Bundle?): AndroidMainNavigationController {
        val appComposition = activity.harmonicAppComposition
        val scene = ViewModelProvider(activity, HarmonicSceneViewModel.factory(appComposition))[HarmonicSceneViewModel::class.java].scene
        val controller = AndroidMainNavigationController(
            scene,
            savedState,
        )
        when (
            appComposition.launchState.consumeLaunchDialog(
                metadata = appComposition.metadata,
                showChangelog = appComposition.userSettings.general.showChangelog,
            )
        ) {
            AppLaunchDialog.WELCOME -> controller.openWelcome()
            AppLaunchDialog.CHANGELOG -> controller.showChangelogDialog()
            AppLaunchDialog.NONE -> Unit
        }
        val storiesCoordinator = AndroidStoriesCoordinator(
            activity = activity,
            savedInstanceState = savedState,
            navigation = controller,
        )
        controller.attachStoriesCoordinator(storiesCoordinator)
        storiesCoordinator.composeController?.let(controller::attachStoriesScreenController)
        val composeView = ComposeView(activity).apply {
            id = R.id.main_navigation_compose
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                val dependencies = remember(appComposition, scene) {
                    HarmonicUiDependencies(appComposition, scene)
                }
                val themeSelection by appComposition.appearance.selections.collectAsStateWithLifecycle(
                    initialValue = remember(appComposition) { appComposition.appearance.selection() },
                )
                val settings by dependencies.settings.updates.collectAsStateWithLifecycle(
                    initialValue = remember(dependencies) { dependencies.settings.snapshot() },
                )
                var previewDark by remember { mutableStateOf<Boolean?>(null) }
                val windowTheme = previewDark?.let { dark ->
                    val schemes = settings.appearance.colorSchemes
                    ThemeSelection.forScheme(schemes.forMode(dark), dark, schemes.styleForMode(dark))
                } ?: themeSelection
                LaunchedEffect(windowTheme, LocalConfiguration.current) {
                    AndroidActivityTheme.setupTheme(activity, windowTheme)
                    controller.onWindowThemeApplied()
                }
                ProvideHarmonicUiDependencies(dependencies) {
                    HarmonicTheme(
                        selection = themeSelection,
                        appearance = settings.appearance,
                    ) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalPredictiveBackCompletion provides remember { PredictiveBackCompletion() },
                        ) {
                            val reading = settings.reading
                            AndroidReadAloudHost(
                                activity = activity,
                                playerEnabled = reading.readAloudEnabled && reading.readAloudMiniPlayer,
                            ) {
                                MainNavigation(
                                    activity = activity,
                                    controller = controller,
                                    commentsSwipeBackEnabled = settings.comments.swipeBack,
                                    onPalettePreviewChanged = { previewDark = it },
                                )
                            }
                            com.simon.harmonichackernews.ui.AndroidLocalNetworkPermissionHost(
                                (activity.application as com.simon.harmonichackernews.HarmonicApplication).localNetworkAccess,
                            )
                        }
                    }
                }
            }
        }
        activity.setContentView(composeView)
        return controller
    }
}

@Composable
private fun AndroidReadAloudHost(
    activity: MainActivity,
    playerEnabled: Boolean,
    content: @Composable () -> Unit,
) {
    val speech by AndroidReadAloud.state.collectAsStateWithLifecycle()
    val visible = playerEnabled && speech.count > 0
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val playerBottomInset by animateDpAsState(
        targetValue = if (visible) navigationBottom else 0.dp,
        animationSpec = tween(if (visible) 300 else 240),
        label = "Player navigation inset",
    )
    val playerInsets = PaddingValues(bottom = playerBottomInset)
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.cardBackground)
            .padding(playerInsets).consumeWindowInsets(playerInsets),
    ) {
        // AndroidView may draw beyond its resized bounds while Chromium catches up.
        Box(Modifier.weight(1f).background(MaterialTheme.colorScheme.pageBackground).clipToBounds()) { content() }
        ReadAloudMiniPlayer(speech, enabled = playerEnabled) { action ->
            AndroidReadAloud.command(activity.applicationContext, action)
        }
    }
}

@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
private fun MainNavigation(
    activity: MainActivity,
    controller: AndroidMainNavigationController,
    commentsSwipeBackEnabled: Boolean,
    onPalettePreviewChanged: (Boolean?) -> Unit,
) {
    val navigationSnapshot by controller.navigationState.state.collectAsStateWithLifecycle()
    val backCompletion = LocalPredictiveBackCompletion.current
    val backInput = rememberNavigationBackInput()
    // Include asynchronous feed population in launcher time-to-full-display. Other
    // destinations have their own loading lifecycle and must not wait for the hidden feed.
    ReportDrawnWhen {
        navigationSnapshot.currentDestination != MainDestination.STORIES ||
            controller.storiesComposeController?.let { stories ->
                stories.presentation.loadingFailed || stories.presentation.showEmptySavedList || stories.presentation.showEmptyFeed ||
                    (!stories.presentation.loading && stories.mainStories.any { it.loaded })
            } == true
    }
    val appearance = controller.scene.app.appearance
    val uiDependencies = LocalHarmonicUiDependencies.current
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val context = activity
    val supportsTwoPane = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val hasHingeAngleSensor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    val isFoldable = adaptiveInfo.windowPosture.hingeList.isNotEmpty() || hasHingeAngleSensor
    val density = LocalDensity.current
    val windowWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() }
    val tabletPaneSpacer = with(density) {
        context.resources.getDimensionPixelSize(R.dimen.margin_between_panes).toDp()
    }
    val tabletStoriesWeight = context.resources.getInteger(R.integer.stories_pane_weight)
    val directive = remember(adaptiveInfo, windowWidth, supportsTwoPane, isFoldable, tabletPaneSpacer) {
        calculateHarmonicPaneScaffoldDirective(
            adaptiveInfo = adaptiveInfo,
            windowWidth = windowWidth,
            supportsTwoPane = supportsTwoPane,
            isFoldable = isFoldable,
        ).copy(
            horizontalPartitionSpacerSize = if (isFoldable) 12.dp else tabletPaneSpacer,
        )
    }
    val isTwoPane = directive.maxHorizontalPartitions > 1
    SideEffect {
        controller.updateAdaptiveState(
            twoPane = isTwoPane,
            foldable = isTwoPane && isFoldable,
        )
        controller.updateStoriesHostDestination(navigationSnapshot.currentDestination)
        controller.updateCommentsHostDestination(navigationSnapshot.currentDestination)
    }
    val paneProportion = if (isFoldable) {
        0.5f
    } else {
        tabletStoriesWeight / (tabletStoriesWeight + LEGACY_COMMENTS_PANE_WEIGHT)
    }
    val backAnimationScope = rememberCoroutineScope()
    var activeBackAnimation by remember {
        mutableStateOf<DefaultActivityPredictiveBackAnimation?>(null)
    }
    var completedStoryKey by remember { mutableStateOf<MainNavigationSurfaceKey?>(null) }

    fun popMainBackStack() {
        if (controller.isExternalStoryEntry) {
            activity.finish()
        } else if (controller.navigationState.state.value.currentDestination == MainDestination.STORY) {
            controller.detailRemovedFromBackStack()
        } else {
            activity.finish()
        }
    }

    val scenePlan = mainNavigationScenePlan(
        navigationSnapshot, isTwoPane, controller.externalStoryEntrySerial,
    )
    // Selecting a detail does not add a screen above the root Stories/Comments surface.
    val storyAtTaskRoot = controller.isExternalStoryEntry ||
        (scenePlan.storyUsesTwoPane && scenePlan.surfaces.size == 1)
    val paneStatusBarColor = MaterialTheme.colorScheme.pageBackground
    val statusBarHeight = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    LaunchedEffect(navigationSnapshot.closeRequest) {
        if (
            navigationSnapshot.closeRequest > 0 &&
            navigationSnapshot.currentDestination == MainDestination.STORY
        ) {
            popMainBackStack()
        }
    }

    PredictiveNavigationBackHandler(
        // Let Android own Back at the task root, including a selected two-pane detail.
        // Browser history, split restoration, and comments overlays still consume Back first.
        enabled = navigationSnapshot.currentDestination == MainDestination.STORY &&
            (!storyAtTaskRoot ||
                controller.getCommentsCoordinator()?.handlesBackInternally() == true),
    ) { events ->
        val storySerialAtGestureStart = controller.navigationState.state.value.storyRequest?.serial
        if (backCompletion.handleFollowingBack(events, backInput)) {
            return@PredictiveNavigationBackHandler
        }
        fun popGestureStoryIfStillCurrent(completedGesture: Boolean = false) {
            if (controller.navigationState.state.value.storyRequest?.serial == storySerialAtGestureStart) {
                controller.detailRemovedFromBackStack()
                if (completedGesture && storySerialAtGestureStart != null) {
                    completedStoryKey = MainNavigationSurfaceKey(MainDestination.STORY, storySerialAtGestureStart)
                }
            }
        }
        val internalBackCoordinator = controller.getCommentsCoordinator()
            ?.takeIf(AndroidCommentsCoordinator::handlesBackInternally)
        if (internalBackCoordinator != null) {
            var predictiveBackStarted = false
            try {
                events.collect { event ->
                    if (predictiveBackStarted) {
                        internalBackCoordinator.updateInternalPredictiveBack(event)
                    } else {
                        predictiveBackStarted = true
                        internalBackCoordinator.startInternalPredictiveBack(event)
                    }
                }
                internalBackCoordinator.commitInternalBack()
            } catch (_: CancellationException) {
                if (predictiveBackStarted) {
                    internalBackCoordinator.cancelInternalPredictiveBack()
                }
            }
            return@PredictiveNavigationBackHandler
        }

        if (scenePlan.storyUsesTwoPane) {
            var frozenWebViewCoordinator: AndroidCommentsCoordinator? = null
            try {
                events.collect {
                    val currentFrozenCoordinator = frozenWebViewCoordinator
                    if (currentFrozenCoordinator == null) {
                        controller.getCommentsCoordinator()
                            ?.takeIf { it.beginWebViewPredictiveBack() }
                            ?.let { frozenWebViewCoordinator = it }
                    } else {
                        currentFrozenCoordinator
                            .maintainWebViewPredictiveBack()
                    }
                }
                popGestureStoryIfStillCurrent()
            } catch (_: CancellationException) {
                // A cancelled two-pane gesture keeps the current detail selected.
            } finally {
                frozenWebViewCoordinator?.endWebViewPredictiveBack()
            }
            return@PredictiveNavigationBackHandler
        }

        var animation: DefaultActivityPredictiveBackAnimation? = null
        var frozenWebViewCoordinator: AndroidCommentsCoordinator? = null
        try {
            events.collect { event ->
                val currentFrozenCoordinator = frozenWebViewCoordinator
                if (currentFrozenCoordinator == null) {
                    controller.getCommentsCoordinator()
                        ?.takeIf { it.beginWebViewPredictiveBack() }
                        ?.let { frozenWebViewCoordinator = it }
                } else {
                    currentFrozenCoordinator.maintainWebViewPredictiveBack()
                }
                val currentAnimation = animation
                    ?: DefaultActivityPredictiveBackAnimation(event).also {
                        animation = it
                        activeBackAnimation = it
                    }
                backAnimationScope.launch {
                    currentAnimation.animate(event)
                }
            }

            val currentAnimation = animation
            if (currentAnimation == null) {
                popGestureStoryIfStillCurrent()
                return@PredictiveNavigationBackHandler
            }
            val retainedWebView = frozenWebViewCoordinator
            frozenWebViewCoordinator = null
            backCompletion.finish(
                scope = backAnimationScope,
                animation = currentAnimation,
                frameHoldCount = 3,
                onCommit = {
                    popGestureStoryIfStillCurrent(completedGesture = true)
                },
                onFinished = {
                    if (activeBackAnimation === currentAnimation) activeBackAnimation = null
                    retainedWebView?.endWebViewPredictiveBack()
                },
            )
        } catch (_: CancellationException) {
            withContext(NonCancellable) {
                animation?.cancel()
                if (activeBackAnimation === animation) activeBackAnimation = null
            }
        } finally {
            frozenWebViewCoordinator?.endWebViewPredictiveBack()
        }
    }

    val settingsRequest = navigationSnapshot.settingsRequest
    fun closeSettings() {
        controller.closeSettings()
        controller.applySettingsChanges()
    }

    val settingsPredictiveBack = rememberDefaultActivityPredictiveBackState(
        requestKey = settingsRequest?.let { MainNavigationSurfaceKey(MainDestination.SETTINGS, it.serial) },
        enabled = navigationSnapshot.currentDestination == MainDestination.SETTINGS,
        completedFrameHoldCount = 3,
        onBack = ::closeSettings,
    )

    val submissionsRequest = navigationSnapshot.submissionsRequest
    val submissionsPredictiveBack = rememberDefaultActivityPredictiveBackState(
        requestKey = submissionsRequest?.let { MainNavigationSurfaceKey(MainDestination.SUBMISSIONS, it.serial) },
        enabled = navigationSnapshot.currentDestination == MainDestination.SUBMISSIONS,
        onBack = controller::closeSubmissions,
    )
    val editorRequest = navigationSnapshot.editorRequest
    val editorIsCurrent = navigationSnapshot.currentDestination == MainDestination.EDITOR
    var editorPredictiveBackEnabled by remember(editorRequest?.serial) {
        mutableStateOf(false)
    }
    val editorPredictiveBack = rememberDefaultActivityPredictiveBackState(
        requestKey = editorRequest?.let { MainNavigationSurfaceKey(MainDestination.EDITOR, it.serial) },
        enabled = editorIsCurrent && editorPredictiveBackEnabled,
        completedFrameHoldCount = 3,
        onBack = controller::closeEditor,
    )

    val welcomeRequest = navigationSnapshot.welcomeRequest
    val welcomePredictiveBack = rememberDefaultActivityPredictiveBackState(
        requestKey = welcomeRequest?.let { MainNavigationSurfaceKey(MainDestination.WELCOME, it.serial) },
        enabled = navigationSnapshot.currentDestination == MainDestination.WELCOME,
        completedFrameHoldCount = 3,
        onBack = controller::closeWelcome,
    )

    PredictiveNavigationBackHandler(
        enabled = navigationSnapshot.currentDestination == MainDestination.IMMERSIVE,
    ) { events ->
        try {
            events.collect { }
            controller.closeCoulombGas()
        } catch (_: CancellationException) {
            // A cancelled gesture leaves the simulation open.
        }
    }

    val storiesController = controller.storiesComposeController
    PredictiveNavigationBackHandler(
        // Let the preview's Back callback dismiss the overlay before leaving search.
        enabled = storiesController?.searching == true &&
            !storiesController.isStoryPreviewShowing() &&
            navigationSnapshot.currentDestination == MainDestination.STORIES,
    ) { events ->
        val searchController = storiesController ?: return@PredictiveNavigationBackHandler
        var started = false
        try {
            events.collect { event ->
                if (started) {
                    searchController.updateSearchBack(event.progress)
                } else {
                    started = searchController.startSearchBack(event.progress)
                }
            }
            searchController.finishSearchBack()
        } catch (_: CancellationException) {
            if (started) searchController.cancelSearchBack()
        }
    }

    val gesture = activeBackAnimation ?: settingsPredictiveBack.animation ?:
        submissionsPredictiveBack.animation ?: editorPredictiveBack.animation ?: welcomePredictiveBack.animation
    val preview = rememberMainNavigationBackPreview(
        scenePlan, gesture, gesture?.enterModifier ?: Modifier, gesture?.exitModifier ?: Modifier,
    )
    HarmonicAppRoot(
        plan = scenePlan,
        commentsSwipeBackEnabled = commentsSwipeBackEnabled,
        canStartCommentsSwipeBack = {
            controller.getCommentsCoordinator()?.canSwipeBackFromComments() == true
        },
        onCommentsSwipeBack = {
            // A link or system Back can change the store before the next composition.
            if (controller.navigationState.state.value.storyRequest?.serial == navigationSnapshot.storyRequest?.serial &&
                controller.navigationState.state.value.currentDestination == MainDestination.STORY) {
                popMainBackStack()
            }
        },
        preview = preview,
        completedPredictiveBack = setOfNotNull(
            completedStoryKey,
            settingsPredictiveBack.completedRequestKey,
            submissionsPredictiveBack.completedRequestKey,
            editorPredictiveBack.completedRequestKey,
            welcomePredictiveBack.completedRequestKey,
        ),
        modifier = Modifier.background(MaterialTheme.colorScheme.pageBackground)
            .semantics { testTagsAsResourceId = true },
        stories = { detail, paneComments ->
            val stories: @Composable () -> Unit = {
                StoriesPane(
                    controller = controller,
                    statusBarColor = paneStatusBarColor,
                    statusBarHeight = statusBarHeight,
                    drawStatusBarProtection = true,
                )
            }
            if (isTwoPane) {
                SideBySideCommentsHost { listOverlay ->
                    MainNavigationScene(
                        listPaneOverlay = listOverlay,
                        storyRequest = detail,
                        directive = directive,
                        paneProportion = paneProportion,
                        isFoldable = isFoldable,
                        onBack = ::popMainBackStack,
                        stories = stories,
                        emptyDetail = { EmptyCommentsScreen() },
                        animateDetailVisibilityChanges = true,
                        comments = paneComments,
                    )
                }
            } else {
                stories()
            }
        },
        comments = { request, fullScreen ->
            // External links and nested stories retain their own navigation surface. They can
            // temporarily use both panes without introducing a synthetic story list underneath.
            if (fullScreen && isTwoPane) {
                SideBySideCommentsHost(standalone = true) { listOverlay ->
                    val split = LocalSideBySideCommentsPortal.current?.controller?.sideBySideActive == true
                    val comments = remember(request.serial) {
                        movableContentOf { showUp: Boolean ->
                            CommentsPane(request, controller, showUp, statusBarHeight, true)
                        }
                    }
                    MainNavigationScene(
                        storyRequest = request,
                        directive = directive,
                        paneProportion = paneProportion,
                        isFoldable = isFoldable,
                        onBack = ::popMainBackStack,
                        stories = {},
                        emptyDetail = {},
                        listPaneOverlay = listOverlay,
                        comments = { comments(!split) },
                    )
                }
            } else {
                CommentsPane(
                    request = request,
                    controller = controller,
                    showUpButton = fullScreen,
                    statusBarHeight = statusBarHeight,
                    drawStatusBarProtection = true,
                )
            }
        },
        settings = { request ->
            ProvideSettingsPlatformStyle(
                style = SettingsPlatformStyle(
                    topBarHeight = dimensionResource(
                        R.dimen.compose_settings_toolbar_height,
                    ),
                    topBarNavigationHeight = dimensionResource(
                        R.dimen.detail_toolbar_navigation_height,
                    ),
                    topBarNavigationInset = dimensionResource(
                        R.dimen.detail_toolbar_navigation_inset,
                    ),
                    textStyle = TextStyle(
                        platformStyle = PlatformTextStyle(
                            includeFontPadding = true,
                        ),
                    ),
                ),
            ) {
                SettingsShell(
                    focusHideComments = request.initialSectionRoute ==
                        com.simon.harmonichackernews.ui.settings.HideCommentsSettingsRoute,
                    initialSection = controller
                        .getInitialSettingsSectionRoute(request)
                        ?.let(SettingsSection::fromRoute),
                    onBackFromSettings = ::closeSettings,
                    backHandlerEnabled = navigationSnapshot.currentDestination ==
                        MainDestination.SETTINGS && settingsRequest?.serial == request.serial,
                    onSectionChanged = controller::updateSettingsSection,
                    onPalettePreviewChanged = onPalettePreviewChanged,
                    onThemeChanged = {
                        appearance.refreshSelection()
                        refreshStoryWidgets(activity, reloadStories = false)
                    },
                )
            }
        },
        submissions = { request, detail, paneComments ->
            key(request.serial) {
                val viewModel = com.simon.harmonichackernews.ui.session.submissionsViewModel(controller.scene, request)
                val coordinator = remember(request.serial) {
                    AndroidSubmissionsCoordinator(
                        activity = activity,
                        viewModel = viewModel,
                        userName = request.userName,
                        scene = controller.scene,
                        navigator = AndroidSubmissionsCoordinator.Navigator { destination ->
                            controller.openSubmissionStory(destination)
                        },
                    )
                }
                DisposableEffect(coordinator) {
                    onDispose(coordinator::close)
                }
                val submissionsContent: @Composable () -> Unit = {
                    val startInset = animatedExtraPanePadding()
                    Box(Modifier.fillMaxSize().padding(start = startInset)) {
                        PullToRefreshOverlay {
                            AndroidSubmissionsScreen(
                                userName = coordinator.userName,
                                store = coordinator.store,
                                displaySettings = coordinator.displaySettings,
                                initialScrollRestoration = coordinator.initialScrollRestoration,
                                onBack = controller::closeSubmissions,
                            )
                        }
                        StatusBarProtection(
                            color = paneStatusBarColor,
                            statusBarHeight = statusBarHeight,
                        )
                    }
                }
                if (isTwoPane) {
                    SideBySideCommentsHost { listOverlay ->
                        MainNavigationScene(
                            listPaneOverlay = listOverlay,
                            storyRequest = detail,
                            directive = directive,
                            paneProportion = paneProportion,
                            isFoldable = isFoldable,
                            onBack = ::popMainBackStack,
                            stories = submissionsContent,
                            emptyDetail = { EmptyCommentsScreen() },
                            animateDetailVisibilityChanges = true,
                            modifier = Modifier.background(MaterialTheme.colorScheme.pageBackground),
                            comments = paneComments,
                        )
                    }
                } else {
                    submissionsContent()
                }
            }
        },
        editor = { request ->
            key(request.serial) {
                val isCurrent = editorIsCurrent && editorRequest?.serial == request.serial
                // A shared story can cover the editor without disposing its draft. Only
                // release focus if it still belongs to this editor, never the new screen.
                var hasFocus by remember { mutableStateOf(false) }
                val focusManager = LocalFocusManager.current
                LaunchedEffect(isCurrent, hasFocus) {
                    if (!isCurrent && hasFocus) focusManager.clearFocus(force = true)
                }
                Box(Modifier.fillMaxSize().onFocusChanged { hasFocus = it.hasFocus }.focusGroup()) {
                    val editorController = remember(request.serial) {
                        EditorSubmissionState()
                    }
                    val coordinator = remember(request.serial) {
                        AndroidEditorCoordinator(
                            activity,
                            request.destination,
                            controller,
                            onFinished = {
                                val state = controller.navigationState.state.value
                                if (state.currentDestination == MainDestination.EDITOR &&
                                    state.editorRequest?.serial == request.serial
                                ) controller.closeEditor()
                            },
                        )
                    }
                    DisposableEffect(coordinator) {
                        onDispose(coordinator::close)
                    }
                    SideEffect {
                        coordinator.attachController(editorController)
                    }
                    CompositionLocalProvider(LocalSettingsDialogsVisible provides isCurrent) {
                        ComposeEditorScreen(
                            type = coordinator.type,
                            draftStorage = rememberEditorDraft(
                                controller.scene.app, request.destination, controller.scene.userMessages,
                            ),
                            parentText = coordinator.parentText,
                            postTitle = coordinator.postTitle,
                            user = coordinator.user,
                            submitting = editorController.submitting,
                            isCurrent = isCurrent,
                            predictiveBackEnabled = editorPredictiveBackEnabled,
                            onPredictiveBackEnabledChanged = {
                                editorPredictiveBackEnabled = it
                            },
                            onClose = controller::closeEditor,
                            onSubmit = coordinator::submit,
                            onOpenLink = { uiDependencies.links.open(it) },
                        )
                    }
                }
            }
        },
        immersive = {
            DisposableEffect(activity) {
                activity.setImmersiveContentEnabled(true)
                onDispose {
                    activity.setImmersiveContentEnabled(false)
                }
            }
            CoulombGasScreen()
        },
        welcome = { request ->
            AndroidWelcomeScreen(
                styleChooser = request.styleChooser,
                onDismiss = controller::closeWelcome,
            )
        },
        foreground = {
        if (navigationSnapshot.changelogDialogVisible) {
            SettingsChangelogDialog(
                onDismiss = controller::dismissChangelogDialog,
                onOpenGithub = {
                    uiDependencies.links.open(uiDependencies.metadata.projectUrl)
                },
            )
        }

        if (navigationSnapshot.cacheStoriesDialogVisible) {
            CacheStoriesDialog(
                initialStoryCount = uiDependencies.userSettings
                    .cache.storiesToCache,
                availableStoryCount = controller.storiesComposeController?.availableStoriesToCache() ?: 0,
                integratedWebView = uiDependencies.userSettings.reading.integratedWebView,
                onDismiss = controller::dismissCacheStoriesDialog,
                onConfirm = controller::confirmCacheStories,
            )
        }

        if (navigationSnapshot.loginDialogVisible) {
            AndroidLoginDialog(
                onDismiss = controller::dismissLoginDialog,
            )
        }

        navigationSnapshot.captchaRequest?.let { request ->
            key(request.serial) {
                CaptchaDialog(
                    challenge = request.challenge,
                    onDismiss = {
                        if (controller.navigationState.state.value.captchaRequest?.serial == request.serial) {
                            controller.dismissCaptchaDialog()
                        }
                    },
                    onCaptchaResponse = { response ->
                        if (controller.navigationState.state.value.captchaRequest?.serial == request.serial) {
                            controller.completeCaptchaDialog(response)
                        }
                    },
                )
            }
        }

        navigationSnapshot.userRequest?.let { request ->
            key(request.serial) {
                AndroidUserSettingsDialog(
                    userName = request.userName,
                    onDismiss = controller::dismissUserDialog,
                    onTagChanged = controller::notifyUserTagChanged,
                )
            }
        }

        navigationSnapshot.failureRequest?.let { request ->
            key(request.serial) {
                FailureDetailDialog(
                    title = request.title,
                    message = request.message,
                    showCopyComment = request.clipboardText != null,
                    onCopyComment = {
                        request.clipboardText?.let { text ->
                            uiDependencies.platform.clipboard.copy("Hacker News comment", text)
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                controller.showMessage("Comment copied to clipboard")
                            }
                        }
                        controller.dismissFailureDetailDialog()
                    },
                    onDismiss = controller::dismissFailureDetailDialog,
                )
            }
        }

            UserMessageSnackbarHost(
                messages = uiDependencies.userMessages,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(100f),
            )
        },
    )
}
