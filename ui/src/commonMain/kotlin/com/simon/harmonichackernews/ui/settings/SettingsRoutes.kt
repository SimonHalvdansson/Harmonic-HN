package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.CommentBooleanPreference

import com.simon.harmonichackernews.settings.AppearanceRuntime
import com.simon.harmonichackernews.settings.ColorSchemeStyle

import com.simon.harmonichackernews.network.AiSummaryProviders
import com.simon.harmonichackernews.network.CloudSummaryDefaults
import com.simon.harmonichackernews.settings.GeneralBooleanPreference
import com.simon.harmonichackernews.summary.LocalModelCatalog
import com.simon.harmonichackernews.ui.navigation.LocalSplitPaneLayout
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.simon.harmonichackernews.format.DelimitedListPolicy
import com.simon.harmonichackernews.settings.PaletteTintPreferences
import com.simon.harmonichackernews.settings.AppSettingsRepository
import com.simon.harmonichackernews.settings.AiModelDefaultsUseCase
import com.simon.harmonichackernews.categorization.ArticleCategories
import com.simon.harmonichackernews.categorization.ArticleCategory
import com.simon.harmonichackernews.categorization.ArticleCategoryPreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.AiSummaryMode
import com.simon.harmonichackernews.settings.AiSummarySettingsRepository
import com.simon.harmonichackernews.settings.AiSummaryTextSetting
import com.simon.harmonichackernews.settings.CommentVolumeNavigationMode
import com.simon.harmonichackernews.settings.ContentFilterRepository
import com.simon.harmonichackernews.settings.ContentFilterType
import com.simon.harmonichackernews.settings.ArchiveRedirectDomainCatalog
import com.simon.harmonichackernews.settings.UserTagsRepository
import com.simon.harmonichackernews.settings.DebugBooleanPreference
import com.simon.harmonichackernews.settings.DataSettingsCounts
import com.simon.harmonichackernews.settings.DataSettingsPolicy
import com.simon.harmonichackernews.utils.ArchiveRedirectPolicy
import com.simon.harmonichackernews.ui.content.LocalAnimatePostBackground
import com.simon.harmonichackernews.ui.content.StoryRowModel
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.content.toStoryRowStyle
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.ui.theme.HarmonicThemePalette
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog

/**
 * Portable Data settings route. Hosts provide the counts and perform the genuinely platform
 * specific actions (document pickers, OS settings and cache deletion).
 */
@Composable
fun DataSettingsRoute(
    repository: AppSettingsRepository,
    counts: DataSettingsCounts,
    loggedIn: Boolean,
    showNavigation: Boolean,
    showAppLinkSettings: Boolean = true,
    onBack: () -> Unit,
    onAction: (DataSettingsAction) -> Unit,
    contentVersion: Int = 0,
) {
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    DataSettingsScreen(
        state = DataSettingsPolicy.snapshot(
            settings = settings,
            counts = counts,
            loggedIn = loggedIn,
        ),
        showNavigation = showNavigation,
        showAppLinkSettings = showAppLinkSettings,
        onBack = onBack,
        onBookmarksEnabledChanged = {
            repository.setGeneralBoolean(
                GeneralBooleanPreference.BOOKMARKS_ENABLED,
                it,
            )
        },
        onShowChangelogChanged = {
            repository.setGeneralBoolean(
                GeneralBooleanPreference.SHOW_CHANGELOG,
                it,
            )
        },
        onAction = onAction,
        contentVersion = settings.hashCode() + contentVersion,
    )
}

// Restore local edits, but require a fresh tap to open the network-backed model picker.
private val AiSummaryDialogSaver = Saver<AiSummarySettingsDialog?, String>(
    save = { it?.takeUnless { dialog -> dialog == AiSummarySettingsDialog.Model }?.name },
    restore = { AiSummarySettingsDialog.valueOf(it) },
)

/**
 * Portable AI settings route. Device capability probing and the local-model panel remain host
 * services; configuration completeness, default selection and mode enforcement are shared.
 */
@Composable
fun AiSummarySettingsRoute(
    repository: AiSummarySettingsRepository,
    modelDefaults: AiModelDefaultsUseCase,
    localSummarizationSupported: Boolean,
    localAvailabilityResolved: Boolean,
    localConfigurationReady: Boolean,
    localModeAvailable: Boolean,
    localUnavailableReason: String? = null,
    selectedLocalModelId: String? = null,
    geminiNanoAvailable: Boolean = false,
    showNavigation: Boolean,
    contentVersion: Int,
    onBack: () -> Unit,
    onLocalModeUnavailable: () -> Unit,
    onArticleCategoriesRequested: (() -> Unit)? = null,
    localModelsContent: @Composable () -> Unit,
    onTextSettingSaved: () -> Unit,
) {
    val persistedSettings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    var dialog by rememberSaveable(stateSaver = AiSummaryDialogSaver) {
        mutableStateOf<AiSummarySettingsDialog?>(null)
    }

    // Only the Enable action requests a recommendation. Neither opening the page nor
    // restoring saved settings starts a network request. Leaving setup cancels the work.
    var lookup by remember(repository, persistedSettings.mode, persistedSettings.baseUrl) {
        mutableStateOf(ModelLookup.Idle)
    }
    if (lookup == ModelLookup.Loading && persistedSettings.cloudEnabled) {
        LaunchedEffect(modelDefaults, persistedSettings.baseUrl) {
            lookup = if (modelDefaults.chooseCloudDefault()) ModelLookup.Idle else ModelLookup.Failed
        }
    }
    LaunchedEffect(
        localAvailabilityResolved,
        localSummarizationSupported,
        localModeAvailable,
        geminiNanoAvailable,
        localConfigurationReady,
    ) {
        if (localAvailabilityResolved) {
            repository.preferLocalModeByDefault(
                localAvailable = geminiNanoAvailable && localConfigurationReady,
            )
        }
        if (
            localAvailabilityResolved &&
            (!localSummarizationSupported || !localModeAvailable)
        ) {
            repository.forceCloudMode()
        }
    }

    val cloudMode = persistedSettings.mode == AiSummaryMode.CLOUD
    val enabled = persistedSettings.explicitlyEnabled
    LaunchedEffect(cloudMode, localAvailabilityResolved, localConfigurationReady, enabled, persistedSettings.credentialsLoaded) {
        if (!cloudMode && localAvailabilityResolved) {
            repository.disableIfConfigurationIncomplete(localConfigurationReady)
        }
    }

    AiSummarySettingsScreen(
        state = AiSummarySettingsUiState(
            cloudAiSupported = repository.cloudAiSupported,
            enabled = enabled,
            canToggle = enabled || cloudMode || (localAvailabilityResolved && localConfigurationReady),
            modelLookup = lookup,
            localSummarizationSupported = localSummarizationSupported,
            localUnavailableReason = localUnavailableReason,
            mode = persistedSettings.mode,
            baseUrl = persistedSettings.baseUrl,
            apiKeyPreview = persistedSettings.apiKeyPreview,
            model = persistedSettings.requestModel,
            systemPrompt = persistedSettings.systemPrompt,
            discussionSystemPrompt = persistedSettings.discussionSystemPrompt,
            streamResponses = persistedSettings.streamResponses,
            autoSummarizeArticles = persistedSettings.autoSummarizeArticles,
            enableBoldFormatting = persistedSettings.enableBoldFormatting,
            showAdditionalInfo = persistedSettings.showAdditionalInfo,
            geminiNanoSelected = geminiNanoAvailable &&
                selectedLocalModelId ==
                LocalModelCatalog.MODEL_GEMINI_NANO,
            geminiNanoSummaryMode = persistedSettings.geminiNanoSummaryMode,
            setupHint = when {
                !cloudMode || !enabled -> null
                persistedSettings.credentialsLoaded && persistedSettings.apiKey.isBlank() -> "Add your API key to get started"
                persistedSettings.systemPrompt.isBlank() -> "Set an article summary prompt to get started"
                else -> null
            },
        ),
        showNavigation = showNavigation,
        contentVersion = persistedSettings.hashCode() + contentVersion,
        onBack = onBack,
        onEnabledChanged = { checked ->
            repository.setEnabled(checked)
            lookup = if (checked && cloudMode && persistedSettings.model.isBlank() &&
                AiSummaryProviders.getProviderForBaseUrl(persistedSettings.baseUrl) != null
            ) ModelLookup.Loading else ModelLookup.Idle
        },
        onModeSelected = { selectedMode ->
            if (selectedMode == AiSummaryMode.LOCAL && !localModeAvailable) {
                onLocalModeUnavailable()
            } else {
                repository.setMode(selectedMode)
            }
        },
        onGeminiNanoSummaryModeSelected = repository::setGeminiNanoSummaryMode,
        onStreamChanged = repository::setStreamResponses,
        onAutoSummarizeChanged = repository::setAutoSummarizeArticles,
        onEnableBoldFormattingChanged = repository::setEnableBoldFormatting,
        onShowAdditionalInfoChanged = repository::setShowAdditionalInfo,
        onDialogRequested = { dialog = it },
        localModelsContent = localModelsContent,
        onArticleCategoriesRequested = onArticleCategoriesRequested,
    )
    dialog?.takeIf {
        repository.cloudAiSupported || it == AiSummarySettingsDialog.SystemPrompt || it == AiSummarySettingsDialog.DiscussionPrompt
    }?.let { activeDialog ->
        val dismiss = { dialog = null }
        when (activeDialog) {
            AiSummarySettingsDialog.BaseUrl -> AiSummaryBaseUrlDialog(onDismiss = dismiss)
            AiSummarySettingsDialog.ApiKey -> AiSummaryTextDialog(
                setting = AiSummaryTextSetting.API_KEY,
                title = "API Key",
                hint = "API Key",
                defaultValue = "",
                minLines = 1,
                maxLines = 1,
                textSizeSp = 16,
                trimValue = true,
                allowEmpty = true,
                showReset = false,
                onDismiss = dismiss,
                onSaved = onTextSettingSaved,
            )
            AiSummarySettingsDialog.Model -> if (persistedSettings.cloudEnabled) {
                AiModelSelectorRoute(onDismiss = dismiss)
            }
            AiSummarySettingsDialog.SystemPrompt, AiSummarySettingsDialog.DiscussionPrompt -> AiSummaryTextDialog(
                setting = if (activeDialog == AiSummarySettingsDialog.DiscussionPrompt) AiSummaryTextSetting.DISCUSSION_SYSTEM_PROMPT
                    else AiSummaryTextSetting.SYSTEM_PROMPT,
                title = if (activeDialog == AiSummarySettingsDialog.DiscussionPrompt) "Discussion summary system prompt"
                    else "Article summary system prompt",
                hint = "System prompt",
                defaultValue = if (activeDialog == AiSummarySettingsDialog.DiscussionPrompt) CloudSummaryDefaults.DISCUSSION_SYSTEM_PROMPT
                    else CloudSummaryDefaults.SYSTEM_PROMPT,
                minLines = 5,
                maxLines = 10,
                textSizeSp = 15,
                trimValue = false,
                allowEmpty = true,
                showReset = true,
                onDismiss = dismiss,
                onSaved = onTextSettingSaved,
            )
        }
    }
}

@Composable
fun DebugSettingsRoute(
    repository: AppSettingsRepository,
    environment: DebugEnvironmentUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onOpenHnId: (Int) -> Unit,
    onOpenUserProfile: (String) -> Unit,
    onOpenWithoutCache: () -> Unit,
    onCachePost: () -> Unit,
    onOpenNewCommentsPost: () -> Unit,
    onOpenLink: (String) -> Unit,
    onOpenLinkPreviews: () -> Unit,
    onEasterEggRequested: () -> Unit,
    dialogContent: @Composable (DebugSettingsDialog, onDismiss: () -> Unit) -> Unit,
    onWidgetDebugInfoChanged: () -> Unit = {},
    onWelcomeRequested: () -> Unit,
    debugAccountIdentity: com.simon.harmonichackernews.presentation.DebugAccountIdentity? = null,
    onOpenAccountSettings: () -> Unit = {},
) {
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    var dialog by rememberSaveable { mutableStateOf<DebugSettingsDialog?>(null) }
    DebugSettingsScreen(
        accountContent = debugAccountIdentity?.let { identity -> { DebugAccountControls(identity, onOpenAccountSettings) } },
        showNavigation = showNavigation,
        contentVersion = settings.hashCode(),
        alwaysShowTapToRefresh = settings.debug.alwaysShowTapToRefresh,
        showWidgetDebugInfo = settings.debug.showWidgetDebugInfo,
        mockAiAnswers = settings.debug.mockAiAnswers,
        storyLoadFailurePercent = settings.debug.storyLoadFailurePercent,
        onStoryLoadFailurePercentChanged = repository::setStoryLoadFailurePercent,
        onMockAiAnswersChanged = {
            repository.setDebugBoolean(DebugBooleanPreference.MOCK_AI_ANSWERS, it)
        },
        environment = environment,
        onBack = onBack,
        onAlwaysShowTapToRefreshChanged = {
            repository.setDebugBoolean(DebugBooleanPreference.ALWAYS_SHOW_TAP_TO_REFRESH, it)
        },
        onShowWidgetDebugInfoChanged = {
            repository.setDebugBoolean(DebugBooleanPreference.SHOW_WIDGET_DEBUG_INFO, it)
            onWidgetDebugInfoChanged()
        },
        onOpenHnId = onOpenHnId,
        onOpenUserProfile = onOpenUserProfile,
        onOpenWithoutCache = onOpenWithoutCache,
        onCachePost = onCachePost,
        onOpenNewCommentsPost = onOpenNewCommentsPost,
        onOpenLink = onOpenLink,
        onLinkPreviewsRequested = onOpenLinkPreviews,
        onWelcomeRequested = onWelcomeRequested,
        onDialogRequested = { dialog = it },
        onEasterEggRequested = onEasterEggRequested,
    )
    dialog?.let { dialogContent(it) { dialog = null } }
}

data class AppearanceRouteLabels(
    val dynamicColorAvailable: Boolean = true,
    val showExtraSidePadding: Boolean = false,
)

data class ThemeRouteLabels(
    val is24Hour: Boolean,
    val activeDark: Boolean,
    val dynamicColorAvailable: Boolean = true,
)

@Composable
fun AppearanceSettingsRoute(
    repository: AppSettingsRepository,
    labels: AppearanceRouteLabels,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onNavigate: (SettingsSection) -> Unit,
    onStyleRequested: () -> Unit,
) {
    val presenter = remember(repository) { AppearanceSettingsPresenter(repository) }
    var showStoryOpening by rememberSaveable { mutableStateOf(false) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val splitLayout = LocalSplitPaneLayout.current
    AppearanceSettingsScreen(
        state = presenter.state(
            settings = settings,
            themeLabel = themeSettingsSummary(
                settings.appearance,
            ),
            fontLabel = settings.story.fontChoice.label,
        ).copy(
            showExtraSidePadding = splitLayout.supportsTwoPane && labels.showExtraSidePadding,
            extraSidePadding = settings.appearance.extraSidePadding,
        ),
        showNavigation = showNavigation,
        onBack = onBack,
        onNavigate = onNavigate,
        onStyleRequested = onStyleRequested,
        onExtraSidePaddingChanged = repository::setExtraSidePadding,
        onStoryOpeningRequested = { showStoryOpening = true },
        contentVersion = settings.hashCode(),
    )
    if (showStoryOpening) {
        StoryOpeningDialog(
            settings = settings,
            onApply = repository::setStoryOpeningMode,
            onDismiss = { showStoryOpening = false },
        )
    }
}

@Composable
fun PaletteTintSettingsRoute(
    repository: AppSettingsRepository,
    showNavigation: Boolean,
    onBack: () -> Unit,
    previewThemeEffect: @Composable (Boolean) -> Unit = {},
    resolvePreviewScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette =
        { scheme, dark, style -> HarmonicThemeCatalog.scheme(scheme, dark, style) },
) {
    val presenter = remember(repository) { AppearanceSettingsPresenter(repository) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val config = settings.story.paletteTintConfigKey
    val activeDark = com.simon.harmonichackernews.ui.theme.HarmonicTheme.isDark
    var previewDark by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val dark = previewDark ?: activeDark
    val schemes = settings.appearance.colorSchemes
    val palette = resolvePreviewScheme(schemes.forMode(dark), dark, schemes.styleForMode(dark))
    com.simon.harmonichackernews.ui.theme.HarmonicTheme(palette.colorScheme, dark) {
        previewThemeEffect(dark)
        PaletteTintSettingsScreen(
            initialMode = PaletteTintPreferences.sanitizeMode(config),
            initialStrength = PaletteTintPreferences.strength(config),
            initialColorfulness = PaletteTintPreferences.colorfulness(config),
            initialTone = PaletteTintPreferences.tone(config),
            initialAvoidBackgroundColor = PaletteTintPreferences.avoidBackgroundColor(config),
            previewStyle = StoryDisplaySettings.from(settings.story).toStoryRowStyle(
                StoryRowStyleContext(score = 28, commentCount = 42, isRead = false),
            ).copy(preferredFont = settings.appearance.font),
            showNavigation = showNavigation,
            onBack = onBack,
            onSettingsChanged = { mode, strength, colorfulness, tone, avoidBackgroundColor ->
                presenter.setPaletteTint(mode, strength, colorfulness, tone, avoidBackgroundColor)
            },
            previewDark = dark,
            onTogglePreview = if (settings.appearance.followSystem || settings.general.specialNighttimeTheme) {
                { previewDark = !dark }
            } else null,
            onReset = { presenter.clearPaletteTint() },
            backgroundSettings = {
                BackgroundStyleSettings(settings, repository::setPostBackgroundStyle, repository::setHeaderBackgroundStyle) {
                    CompositionLocalProvider(LocalAnimatePostBackground provides true) {
                        SurfaceSample(SurfacePreviewState(
                            surface = GlassSurface.Header,
                            story = settings.story,
                            comments = settings.comments,
                            bookmarksEnabled = settings.general.bookmarksEnabled,
                            effects = settings.surfaceEffects,
                            sampleTag = null,
                        ))
                    }
                }
            },
        )
    }
}

@Composable
fun ThemeSettingsRoute(
    repository: AppSettingsRepository,
    appearance: AppearanceRuntime,
    labels: ThemeRouteLabels,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onThemeChanged: () -> Unit,
    resolvePreviewScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette =
        HarmonicThemeCatalog::scheme,
) {
    val presenter = remember(repository) { AppearanceSettingsPresenter(repository) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())

    fun applyThemeChange(block: () -> Set<SettingsPlatformEffect>) {
        if (SettingsPlatformEffect.ThemeChanged in block()) onThemeChanged()
    }

    ThemeSettingsScreen(
        state = presenter.themeState(
            activeDark = labels.activeDark,
            dynamicColorAvailable = labels.dynamicColorAvailable,
            settings = settings,
        ),
        showNavigation = showNavigation,
        onBack = onBack,
        onFollowSystemChanged = { value -> applyThemeChange { presenter.setFollowSystem(value) } },
        onManualDarkChanged = { value -> applyThemeChange { presenter.setManualDark(value) } },
        onColorSchemeSelected = { value -> applyThemeChange { presenter.setColorScheme(value) } },
        onColorStyleSelected = { value -> applyThemeChange { presenter.setColorStyle(value) } },
        onPureBlackTintSelected = { value, nighttime -> applyThemeChange { presenter.setPureBlackTint(value, nighttime) } },
        onPureBlackDarkModeChanged = { value -> applyThemeChange { presenter.setPureBlackDarkMode(value) } },
        onNighttimePureBlackDarkModeChanged = { value -> applyThemeChange { presenter.setNighttimePureBlackDarkMode(value) } },
        onNighttimeColorStyleSelected = { value -> applyThemeChange { presenter.setNighttimeColorStyle(value) } },
        onNighttimeColorSchemeSelected = { value -> applyThemeChange { presenter.setNighttimeColorScheme(value) } },
        onSpecialNighttimeChanged = { value ->
            applyThemeChange { presenter.setSpecialNighttime(value) }
        },
        nighttimeRangeSetting = { enabled -> NighttimeRangeSetting(appearance, labels.is24Hour, enabled, onThemeChanged) },
        resolvePreviewScheme = resolvePreviewScheme,
        previewStyle = StoryDisplaySettings.from(settings.story).toStoryRowStyle(
            StoryRowStyleContext(score = 53, commentCount = 18, isRead = false),
        ).copy(preferredFont = settings.appearance.font),
        commentPreviewStyle = remember(repository) { CommentsSettingsPresenter(repository) }
            .state(settings.copy(pureBlackDarkMode = false)).toPreviewCommentRowStyle().copy(animateChanges = false),
        contentVersion = settings.hashCode(),
    )
}

internal fun ArticleCategoryPreferences?.previewTags(): List<ArticleCategory> = when {
    DebugStoryCategoryPreview.enabled -> if (DebugStoryCategoryPreview.showTags) ArticleCategories.defaults.take(2) else emptyList()
    this == null || !enabled -> emptyList()
    else -> categories.filter { it.id in selected }.map { it.copy(name = name(it)) }
}

@Composable
fun StoriesSettingsRoute(
    repository: AppSettingsRepository,
    categorySettings: com.simon.harmonichackernews.categorization.ArticleCategorySettings? = null,
    previewModel: StoryRowModel,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onSpacingRequested: () -> Unit,
    onSurfaceEffectRequested: () -> Unit,
    onPlatformEffect: (SettingsPlatformEffect) -> Unit,
    onManageFrontpages: () -> Unit,
    onPaletteTintRequested: () -> Unit,
    onClickedPostsRequested: () -> Unit,
    onArticleCategoriesRequested: (() -> Unit)? = {},
    categoryAvailability: StoryCategoryAvailability = StoryCategoryAvailability(),
) {
    var showHotnessDialog by rememberSaveable { mutableStateOf(false) }
    val presenter = remember(repository) { StoriesSettingsPresenter(repository) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val story = settings.story
    val categories = categorySettings?.updates?.collectAsStateWithLifecycle(initialValue = categorySettings.snapshot())?.value
    val mockCategories = DebugStoryCategoryPreview.enabled
    val enabled = if (mockCategories) DebugStoryCategoryPreview.showTags else categories?.enabled == true
    val previewCategories = categories.previewTags().take(minOf(2, categories?.maxLabels ?: 2))
    val state = presenter.state(settings, previewModel.copy(
        categoryLabels = previewCategories.map { it.name },
        categoryIds = previewCategories.map { it.id }))
        .copy(categorizationEnabled = enabled,
            canEnableCategorization = mockCategories || categoryAvailability.canEnable,
            categorizationUnavailableReason = if (mockCategories) null else categoryAvailability.reason)
    StoriesSettingsScreen(
        state = state,
        showNavigation = showNavigation,
        onBack = onBack,
        onSpacingRequested = onSpacingRequested,
        onSurfaceEffectRequested = onSurfaceEffectRequested,
        onBackgroundStyleChanged = repository::setPostBackgroundStyle,
        onBooleanChanged = { setting, value ->
            presenter.setBoolean(setting, value).forEach(onPlatformEffect)
        },
        onPreviewImageModeChanged = presenter::setPreviewImageMode,
        onManageFrontpages = onManageFrontpages,
        onPaletteTintRequested = onPaletteTintRequested,
        onClickedPostsRequested = onClickedPostsRequested,
        onArticleCategoriesRequested = onArticleCategoriesRequested,
        onCategorizationEnabledChanged = { value ->
            if (mockCategories) DebugStoryCategoryPreview.showTags = value
            else if (!value || categoryAvailability.canEnable) categorySettings?.setEnabled(value)
        },
        onStringChanged = presenter::setString,
        onTextSizeOffsetChanged = presenter::setTextSizeOffset,
        onResetLayout = {
            presenter.resetLayout().forEach(onPlatformEffect)
        },
        onFaviconProviderChanged = presenter::setFaviconProvider,
        onHotnessRequested = { showHotnessDialog = true },
        contentVersion = settings.hashCode(),
    )
    if (showHotnessDialog) {
        SettingsChoiceDialog(
            "Highlight hot stories",
            listOf(
                "-1" to "Never",
                "100" to "Points + comments > 100",
                "200" to "Points + comments > 200",
                "300" to "Points + comments > 300",
                "400" to "Points + comments > 400",
            ),
            story.hotnessThreshold.toString(),
            { showHotnessDialog = false },
            presenter::setHotness,
        )
    }
}

@Composable
fun CommentsSettingsRoute(
    repository: AppSettingsRepository,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onSpacingRequested: () -> Unit,
    onSurfaceEffectRequested: () -> Unit,
    onThreadDepthRequested: () -> Unit,
    onQuoteHighlightingRequested: () -> Unit,
    onMonoBlocksRequested: () -> Unit,
    onUserAvatarsRequested: () -> Unit,
    onTranslationRequested: (() -> Unit)? = null,
    volumeNavigationSupported: Boolean = true,
    peekStoryHeaderSupported: Boolean = true,
    swipeBackSupported: Boolean = false,
    twoPane: Boolean = false,
) {
    var dialog by rememberSaveable { mutableStateOf<CommentsSettingsDialog?>(null) }
    val presenter = remember(repository) { CommentsSettingsPresenter(repository) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val state = presenter.state(settings)
    CommentsSettingsScreen(
        state = state,
        volumeNavigationSupported = volumeNavigationSupported,
        peekStoryHeaderSupported = peekStoryHeaderSupported,
        swipeBackSupported = swipeBackSupported,
        twoPane = twoPane,
        showNavigation = showNavigation,
        onBack = onBack,
        onSpacingRequested = onSpacingRequested,
        onSurfaceEffectRequested = onSurfaceEffectRequested,
        onDisplayStyleChanged = presenter::setDisplayStyle,
        onSortingChanged = { presenter.setSorting(it.storedValue) },
        onCollectedLinksModeChanged = presenter::setCollectedLinksMode,
        onTextSizeOffsetChanged = presenter::setTextSizeOffset,
        onBooleanChanged = presenter::setBoolean,
        onDialogRequested = { dialog = it },
        onThreadDepthRequested = onThreadDepthRequested,
        onThreadDepthEnabledChanged = repository::setCommentDepthIndicatorsEnabled,
        onQuoteHighlightingRequested = onQuoteHighlightingRequested,
        onMonoBlocksRequested = onMonoBlocksRequested,
        onUserAvatarsRequested = onUserAvatarsRequested,
        onUserAvatarsEnabledChanged = repository::setUserAvatarsEnabled,
        onTranslationRequested = onTranslationRequested,
        translation = settings.comments.translation,
        onTranslationEnabledChanged = { repository.setCommentBoolean(CommentBooleanPreference.TRANSLATION, it) },
        contentVersion = settings.hashCode(),
    )
    when (dialog) {
        CommentsSettingsDialog.Provider -> CommentsProviderDialog(
            selected = state.provider,
            onProviderSelected = { presenter.setProvider(it.storedValue) },
            onDismiss = { dialog = null },
        )
        CommentsSettingsDialog.VolumeNavigation -> SingleChoiceDialog(
            title = "Volume buttons for navigation",
            options = CommentVolumeNavigationMode.entries.map { it.storedValue to it.label },
            selected = state.volumeNavigation.storedValue,
            onDismiss = { dialog = null },
            showDoneButton = true,
            onSelected = presenter::setVolumeNavigation,
        )
        CommentsSettingsDialog.HiddenComments -> HiddenCommentsDialog(
            hideFlaggedComments = state.hideFlaggedComments,
            hideDeadComments = state.hideDeadComments,
            hideDelayedComments = state.hideDelayedComments,
            onBooleanChanged = presenter::setBoolean,
            onDismiss = { dialog = null },
        )
        CommentsSettingsDialog.Preload -> PreloadCommentsDialog(
            initialMode = settings.comments.preloadCommentsMode,
            initialBattery = settings.comments.preloadCommentsMinimumBattery,
            onSave = presenter::setPreload,
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
fun WebLinksSettingsRoute(
    repository: AppSettingsRepository,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onReaderModeRequested: () -> Unit,
    capabilities: WebLinksSettingsCapabilities = WebLinksSettingsCapabilities(),
    archiveDomainsSubtitle: String = "Choose domains where Harmonic should automatically redirect the " +
        "embedded browser to the archive.is version.",
) {
    var dialog by rememberSaveable { mutableStateOf<WebLinksSettingsDialog?>(null) }
    val presenter = remember(repository) { WebLinksSettingsPresenter(repository) }
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val reading = settings.reading
    WebLinksSettingsScreen(
        state = presenter.state(reading.readerModeFont.label, settings),
        showNavigation = showNavigation,
        onBack = onBack,
        onBooleanChanged = presenter::setBoolean,
        onReaderModeRequested = onReaderModeRequested,
        onDialogRequested = { dialog = it },
        contentVersion = settings.hashCode(),
        capabilities = capabilities,
    )
    when (dialog) {
        WebLinksSettingsDialog.Preload -> PreloadWebViewDialog(
            initialMode = reading.preloadWebViewMode,
            initialBattery = reading.preloadWebViewMinimumBattery,
            onSave = presenter::setPreload,
            onDismiss = { dialog = null },
        )
        WebLinksSettingsDialog.ArchiveDomains -> StringListEditorDialog(
            title = "Redirect to archive version",
            subtitle = archiveDomainsSubtitle,
            inputLabel = "Domain",
            initialItems = reading.archiveRedirectDomains,
            emptyMessage = "No archive redirect domains",
            suggestedItems = ArchiveRedirectDomainCatalog.suggested,
            suggestionsLabel = "Suggested domains",
            parseInput = ArchiveRedirectPolicy::parseDomainInput,
            emptyInputError = "Enter valid domains separated by commas",
            onItemsChanged = presenter::setArchiveDomains,
            onDismiss = { dialog = null },
        )
        WebLinksSettingsDialog.NitterInstance -> NitterInstanceDialog(
            initialValue = reading.nitterInstanceUrl,
            onSave = presenter::setNitterInstanceUrl,
            onDismiss = { dialog = null },
        )
        WebLinksSettingsDialog.LinkPreviews -> LinkPreviewsSettingsDialog(
            enabledTypes = reading.enabledLinkPreviews,
            previewsEnabled = reading.linkPreviewsEnabled,
            redirectNitter = reading.redirectNitter,
            onEnabledChanged = presenter::setLinkPreview,
            onAllEnabledChanged = presenter::setAllLinkPreviewTypes,
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
fun FiltersTagsSettingsRoute(
    settings: AppSettingsRepository,
    filters: ContentFilterRepository,
    userTags: UserTagsRepository,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onManageFrontpages: () -> Unit,
    onProfileAccepted: (String) -> Unit = {},
    profileDialog: @Composable (
        userName: String,
        onDismiss: () -> Unit,
        onTagChanged: () -> Unit,
    ) -> Unit,
) {
    val presenter = remember(settings, filters, userTags) {
        FiltersTagsSettingsPresenter(settings, filters, userTags)
    }
    val snapshot by settings.updates.collectAsStateWithLifecycle(initialValue = settings.snapshot())
    var refresh by remember { mutableIntStateOf(0) }
    var filterDialog by rememberSaveable { mutableStateOf<ContentFilterDialog?>(null) }
    var tagDialogUser by rememberSaveable { mutableStateOf<String?>(null) }
    var legacyTagUser by rememberSaveable { mutableStateOf<String?>(null) }
    var legacyBlockUser by rememberSaveable { mutableStateOf<String?>(null) }
    var profileUser by rememberSaveable { mutableStateOf<String?>(null) }
    FiltersTagsSettingsScreen(
        state = presenter.state(snapshot),
        showNavigation = showNavigation,
        onBack = onBack,
        onHideJobsChanged = presenter::setHideJobs,
        onHideDeadPostsChanged = presenter::setHideDeadPosts,
        onAdditionalFrontpagesRequested = onManageFrontpages,
        onFilterRequested = { filterDialog = it },
        onProfileRequested = { onProfileAccepted(it); profileUser = it },
        onTagEditRequested = { tagDialogUser = it },
        onTagDeleteRequested = {
            presenter.setTag(it, "")
            refresh++
        },
        onLegacyTagReviewRequested = { legacyTagUser = it },
        onLegacyTagDeleteRequested = { userTags.discardLegacyTag(it); refresh++ },
        contentVersion = snapshot.hashCode() + refresh,
    )
    when (filterDialog) {
        ContentFilterDialog.StoryTitle -> TitleFilterRulesDialog(
            initialRules = filters.titleRules(),
            editable = filters.canEditTitleRules(),
            onRulesChanged = { filters.setTitleRules(it); refresh++ },
            onDismiss = { filterDialog = null },
        )
        ContentFilterDialog.Domain -> DomainFilterRulesDialog(
            initialRules = filters.domainRules(),
            editable = filters.canEditDomainRules(),
            onRulesChanged = { filters.setDomainRules(it); refresh++ },
            onDismiss = { filterDialog = null },
        )
        ContentFilterDialog.User -> {
            BlockedUsersDialog(
                users = filters.items(ContentFilterType.USER),
                legacyUsers = filters.legacyUsers(),
                onUsersChanged = { filters.setItems(ContentFilterType.USER, it); refresh++ },
                onProfileRequested = { userName -> onProfileAccepted(userName); profileUser = userName },
                onLegacyReviewRequested = { legacyBlockUser = it },
                onLegacyDiscardRequested = { filters.discardLegacyUser(it); refresh++ },
                nestedDialog = {
                    profileUser?.let { userName ->
                        profileDialog(userName, { profileUser = null }) { refresh++ }
                    }
                    legacyBlockUser?.let { legacy ->
                        LegacyUsernameReviewDialog(
                            title = "Confirm blocked user",
                            savedUsername = legacy,
                            onResolve = { exact ->
                                if (filters.resolveLegacyUser(legacy, exact)) {
                                    refresh++
                                    null
                                } else "Enter one exact username for this saved block."
                            },
                            onDismiss = { legacyBlockUser = null },
                        )
                    }
                },
                onDismiss = { filterDialog = null },
            )
        }
        null -> Unit
    }
    tagDialogUser?.let { userName ->
        UserTagDialog(
            currentTag = presenter.tagFor(userName),
            currentColor = userTags.colorFor(userName),
            userName = userName,
            onSave = { tag, color ->
                presenter.setTag(userName, tag, color)
                refresh++
                tagDialogUser = null
            },
            onDismiss = { tagDialogUser = null },
        )
    }
    legacyTagUser?.let { legacyUsername ->
        userTags.legacyTags().firstOrNull { it.username == legacyUsername }?.let { legacy ->
            LegacyUsernameReviewDialog(
                title = "Confirm tagged user",
                savedUsername = legacy.username,
                savedTag = legacy.tag,
                onResolve = { exact ->
                    when (userTags.resolveLegacyTag(legacy.username, exact)) {
                        com.simon.harmonichackernews.settings.LegacyTagResolution.RESOLVED -> {
                            refresh++
                            null
                        }
                        com.simon.harmonichackernews.settings.LegacyTagResolution.TARGET_EXISTS ->
                            "That exact user already has a tag. Both saved tags have been kept."
                        com.simon.harmonichackernews.settings.LegacyTagResolution.INVALID_USERNAME ->
                            "Use the same username with the capitalization shown on Hacker News."
                        com.simon.harmonichackernews.settings.LegacyTagResolution.INVALID_DATA ->
                            "The saved tag data could not be read. It has been kept unchanged."
                        com.simon.harmonichackernews.settings.LegacyTagResolution.NOT_FOUND ->
                            "This saved tag is no longer awaiting review."
                    }
                },
                onDismiss = { legacyTagUser = null },
                profileDialog = { name, dismiss ->
                    profileDialog(name, dismiss) { refresh++ }
                },
            )
        }
    }
    if (filterDialog == null) {
        profileUser?.let { userName ->
            profileDialog(userName, { profileUser = null }) { refresh++ }
        }
    }
}

@Composable
private fun SettingsChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit,
) = SingleChoiceDialog(
    title = title,
    options = options,
    selected = selected,
    onDismiss = onDismiss,
    onSelected = {
        onSelected(it)
        onDismiss()
    },
)
