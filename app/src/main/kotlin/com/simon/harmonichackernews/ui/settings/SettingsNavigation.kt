package com.simon.harmonichackernews.ui.settings

import android.content.pm.PackageManager
import android.os.Build
import com.simon.harmonichackernews.BuildConfig
import com.simon.harmonichackernews.naturalVoiceAvailability
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import com.simon.harmonichackernews.platform.accountOrNull
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.about.AndroidAboutScreen
import com.simon.harmonichackernews.ui.licenses.AndroidLicensesScreen
import com.simon.harmonichackernews.ui.navigation.animatedExtraPanePadding
import com.simon.harmonichackernews.ui.navigation.calculateHarmonicPaneScaffoldDirective
import com.simon.harmonichackernews.ui.navigation.StatusBarProtection

/** Android adapter for window facts, predictive back, and native settings effects. */
@OptIn(ExperimentalMaterial3AdaptiveApi::class)
@Composable
fun SettingsShell(
    initialSection: SettingsSection?,
    onBackFromSettings: () -> Unit,
    backHandlerEnabled: Boolean,
    onSectionChanged: (SettingsSection) -> Unit,
    onThemeChanged: () -> Unit,
    onPalettePreviewChanged: (Boolean?) -> Unit,
    modifier: Modifier = Modifier,
    focusHideComments: Boolean = false,
) {
    val context = LocalContext.current
    val dependencies = LocalHarmonicUiDependencies.current
    val showArticleCategories = BuildConfig.BUILD_TYPE != "fossRelease"
    val categorySettings = dependencies.articleCategorySettings.takeIf { showArticleCategories }
    val settingsAccountState by dependencies.platform.accounts.accountState.collectAsStateWithLifecycle()
    val adaptiveInfo = currentWindowAdaptiveInfoV2()
    val configuration = LocalConfiguration.current
    val naturalVoiceAvailable by produceState<Boolean?>(null, configuration.locales) {
        value = naturalVoiceAvailability()
    }
    val supportsTwoPane = configuration.smallestScreenWidthDp >= 600
    val hasHingeAngleSensor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
    val isFoldable = adaptiveInfo.windowPosture.hingeList.isNotEmpty() || hasHingeAngleSensor
    val windowWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val directive = remember(adaptiveInfo, windowWidth, supportsTwoPane, isFoldable) {
        calculateHarmonicPaneScaffoldDirective(
            adaptiveInfo = adaptiveInfo,
            windowWidth = windowWidth,
            supportsTwoPane = supportsTwoPane,
            isFoldable = isFoldable,
        ).copy(
            horizontalPartitionSpacerSize = if (isFoldable) 12.dp else 16.dp,
        )
    }
    val isTwoPane = directive.maxHorizontalPartitions > 1
    val navigation = rememberSettingsNavigationStore(initialSection, isTwoPane, focusHideComments)
    val predictiveBack = rememberSettingsPredictiveBack(
        navigation, isTwoPane, backHandlerEnabled, onBackFromSettings,
    )

    SettingsNavigationShell(
        navigation = navigation,
        directive = directive,
        supportsTwoPane = supportsTwoPane,
        searchCapabilities = SettingsSearchCapabilities(twoPane = supportsTwoPane, commentsSwipeBack = true,
            commentTranslation = dependencies.platform.commentTranslation != null,
            articleCategories = showArticleCategories, naturalVoiceAvailable = naturalVoiceAvailable == true),
        isFoldable = isFoldable,
        tabletPaneHorizontalPadding = animatedExtraPanePadding(),
        onBackFromSettings = onBackFromSettings,
        onSectionChanged = onSectionChanged,
        modifier = modifier,
        predictiveBackOverlay = predictiveBack.overlay,
        completedPredictiveBack = predictiveBack.completed,
        renderList = { selectedSection, showSelection, onBack, onSectionSelected ->
            SettingsListScreen(
                selectedSection = selectedSection,
                showSelection = showSelection,
                showDebugSettings = dependencies.metadata.debugSettingsEnabled,
                loggedIn = settingsAccountState.accountOrNull != null,
                onBack = onBack,
                onSectionSelected = onSectionSelected,
            )
        },
        renderDetail = { section, singlePane, onBack, onNavigate ->
            val openArticleCategories: (() -> Unit)? = if (showArticleCategories) {
                { onNavigate(SettingsSection.ArticleCategories, true) }
            } else null
            // A restored settings destination can predate the FOSS visibility restriction.
            val destination = when (section) {
                SettingsSection.ArticleCategories, SettingsSection.CategoryExploration ->
                    if (showArticleCategories) section else SettingsSection.AiSummary
                else -> section
            }
            when (destination) {
                SettingsSection.Search -> Unit // Shared search content belongs to SettingsNavigationShell.
                SettingsSection.Appearance -> AndroidAppearanceSettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                    onNavigate = { target ->
                        onNavigate(
                            target,
                            singlePane || target == SettingsSection.Theme ||
                                target == SettingsSection.PaletteTint || target == SettingsSection.Font ||
                                target == SettingsSection.StoriesHeader || target == SettingsSection.SurfaceEffect,
                        )
                    },
                    onThemeChanged = onThemeChanged,
                )
                SettingsSection.SurfaceEffect -> SurfaceEffectSettingsRoute(dependencies.settings, categorySettings, onBack)
                SettingsSection.StoriesHeader -> StoriesHeaderSettingsRoute(dependencies.settings, onBack)
                SettingsSection.Font -> FontSettingsRoute(dependencies.settings, onBack)
                SettingsSection.Theme -> AndroidThemeSettingsScreen(
                    showNavigation = true,
                    onBack = onBack,
                    onThemeChanged = onThemeChanged,
                )
                SettingsSection.PaletteTint -> AndroidPaletteTintSettingsScreen(
                    showNavigation = true,
                    onBack = onBack,
                    onPreviewChanged = onPalettePreviewChanged,
                )
                SettingsSection.Account -> AndroidAccountSettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                )
                SettingsSection.Stories -> AndroidStoriesSettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                    onSpacingRequested = { onNavigate(SettingsSection.StoriesSpacing, true) },
                    onSurfaceEffectRequested = { onNavigate(SettingsSection.SurfaceEffect, true) },
                    onManageFrontpages = { onNavigate(SettingsSection.Frontpages, true) },
                    onPaletteTintRequested = { onNavigate(SettingsSection.PaletteTint, true) },
                    onClickedPostsRequested = { onNavigate(SettingsSection.ClickedPosts, true) },
                    onArticleCategoriesRequested = openArticleCategories,
                )
                SettingsSection.Frontpages -> ManageFrontpagesSettingsRoute(
                    repository = dependencies.settings,
                    onBack = onBack,
                    hasAccount = settingsAccountState.accountOrNull != null,
                )
                SettingsSection.Comments -> AndroidCommentsSettingsScreen(
                    twoPane = isTwoPane,
                    showNavigation = singlePane,
                    onBack = onBack,
                    onSpacingRequested = { onNavigate(SettingsSection.CommentsSpacing, true) },
                    onSurfaceEffectRequested = { onNavigate(SettingsSection.SurfaceEffect, true) },
                    onThreadDepthRequested = { onNavigate(SettingsSection.ThreadDepth, true) },
                    onQuoteHighlightingRequested = { onNavigate(SettingsSection.QuoteHighlighting, true) },
                    onMonoBlocksRequested = { onNavigate(SettingsSection.MonoBlocks, true) },
                    onTranslationRequested = dependencies.platform.commentTranslation?.let {
                        { onNavigate(SettingsSection.CommentTranslation, true) }
                    },
                    onUserAvatarsRequested = { onNavigate(SettingsSection.UserAvatars, true) },
                )
                SettingsSection.QuoteHighlighting -> QuoteHighlightingSettingsRoute(dependencies.settings, onBack)
                SettingsSection.MonoBlocks -> MonoBlocksSettingsRoute(dependencies.settings, onBack)
                SettingsSection.StoriesSpacing -> StoriesSpacingSettingsRoute(dependencies.settings, categorySettings, onBack)
                SettingsSection.CommentsSpacing -> CommentsSpacingSettingsRoute(dependencies.settings, onBack)
                SettingsSection.HeaderDisplay -> HeaderDisplaySettingsRoute(
                    dependencies.settings, onBack,
                    onSurfaceEffectRequested = { onNavigate(SettingsSection.SurfaceEffect, true) },
                    showArticleCategories = showArticleCategories,
                    statusBarProtection = { color, height -> StatusBarProtection(color, height) },
                )
                SettingsSection.ClickedPosts -> ClickedPostsSettingsRoute(dependencies.settings, onBack, categorySettings)
                SettingsSection.CommentTranslation -> CommentTranslationSettingsRoute(dependencies.settings, onBack)
                SettingsSection.UserAvatars -> UserAvatarSettingsRoute(dependencies.settings, onBack)
                SettingsSection.ThreadDepth -> ThreadDepthIndicatorsSettingsRoute(
                    repository = dependencies.settings,
                    onBack = onBack,
                )
                SettingsSection.WebLinks -> WebLinksSettingsRoute(
                    repository = dependencies.settings,
                    showNavigation = singlePane,
                    onBack = onBack,
                    onReaderModeRequested = { onNavigate(SettingsSection.ReaderMode, true) },
                )
                SettingsSection.ReaderMode -> ReaderModeSettingsRoute(
                    dependencies.settings, onBack, preview = { reading, _ -> AndroidReaderModePreview(reading) },
                    naturalVoiceAvailable = naturalVoiceAvailable,
                )
                SettingsSection.FiltersTags -> AndroidFiltersTagsSettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                    onManageFrontpages = { onNavigate(SettingsSection.Frontpages, true) },
                )
                SettingsSection.AiSummary -> AndroidAiSummarySettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                    onArticleCategoriesRequested = openArticleCategories,
                )
                SettingsSection.ArticleCategories -> ArticleCategorySettingsScreen(onBack,
                    onHowItWorks = { onNavigate(SettingsSection.CategoryExploration, true) })
                SettingsSection.CategoryExploration -> ArticleCategoryExplorationScreen(onBack)
                SettingsSection.Data -> AndroidDataSettingsScreen(
                    showNavigation = singlePane,
                    onBack = onBack,
                    onSettingsReset = onThemeChanged,
                )
                SettingsSection.Debug -> AndroidDebugSettingsScreen(
                    onOpenAccountSettings = { onNavigate(SettingsSection.Account, true) },
                    showNavigation = singlePane,
                    onBack = onBack,
                    onOpenLinkPreviews = {
                        onNavigate(SettingsSection.DebugLinkPreviews, true)
                    },
                )
                SettingsSection.DebugLinkPreviews -> AndroidLinkPreviewsDebugScreen(onBack)
                SettingsSection.About -> AndroidAboutScreen(
                    onBack = onBack,
                    onOpenGithub = { dependencies.links.open(dependencies.metadata.projectUrl) },
                    onOpenChangelog = ChangelogDialogController::show,
                    onOpenLicenses = {
                        onNavigate(SettingsSection.Licenses, true)
                    },
                    onOpenPrivacy = { dependencies.links.open(dependencies.metadata.privacyUrl) },
                    showNavigation = singlePane,
                    singlePane = singlePane,
                )
                SettingsSection.Licenses, SettingsSection.LicenseNotice -> AndroidLicensesScreen(
                    showNotice = section == SettingsSection.LicenseNotice,
                    onShowNotice = { onNavigate(SettingsSection.LicenseNotice, true) },
                    onBack = onBack,
                    onOpenLicense = { dependencies.links.open(it) },
                    singlePane = singlePane,
                )
            }
        },
    )

    ChangelogDialogController.Content()
}
