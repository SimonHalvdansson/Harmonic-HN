package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies

internal val LocalCommentStoryCategories = staticCompositionLocalOf {
    com.simon.harmonichackernews.ui.content.ArticleCategoryLabelPresentation.Empty
}

/**
 * Shared comments feature route. Platform hosts only add interop modifiers and the small pieces
 * that still require native formatting, PDF handling or WebView integration.
 */
@Composable
fun CommentsRoute(
    controller: CommentsScreenController,
    listModifier: Modifier = Modifier,
    reserveUpButtonInset: Boolean = false,
    pullToRefreshEnabled: Boolean = true,
    showNavigationControls: Boolean = true,
    headerTintProgress: (() -> Float?)? = null,
    headerContent: @Composable (CommentDisplaySettings, CommentsHeaderPresentation) -> Unit,
    dialogLinkPreview: @Composable () -> Unit,
    actionOverlay: @Composable (CommentDisplaySettings) -> Unit,
    maxResultsDialogHeight: Dp = 720.dp,
    listState: LazyListState = rememberCommentsListState(),
) {
    val dependencies = LocalHarmonicUiDependencies.current
    val settings = controller.displaySettings
    val categorySettings = dependencies.articleCategorySettings
    val categoryPreferences by categorySettings.updates.collectAsStateWithLifecycle(
        initialValue = remember(categorySettings) { categorySettings.snapshot() },
    )
    val categoryRuntime by dependencies.articleCategories.state.collectAsStateWithLifecycle()
    val story = controller.story
    val tintBase = HarmonicTheme.targetColorScheme.cardBackground.toArgb()
    val resource = controller.headerPreviewResource?.takeIf { it.pageUrl == story.url }
    val presentation = settings?.let { display ->
        remember(
            story, controller.contentVersion, resource, display.faviconProvider, display.paletteTintMode,
            tintBase, controller.lastRefreshed, dependencies,
        ) {
            CommentsHeaderPresentationFactory.create(
                story = story,
                previewResource = resource,
                faviconProvider = display.faviconProvider,
                paletteTintMode = display.paletteTintMode,
                tintBaseColor = tintBase,
                tintStore = dependencies.storyResourceTints,
                userTags = dependencies.userTags,
                lastRefreshedMillis = controller.lastRefreshed,
                formatTime = dependencies.platform.timeFormatting::time,
            )
        }
    }
    val headerColors = if (settings != null && presentation != null) {
        rememberCommentsHeaderColors(controller, settings, controller.contentVersion, tintBase,
            presentation.tint.initialTintArgb) {
            headerTintProgress?.invoke() ?: if (controller.sideBySideActive) 1f else controller.sheetSlideOffset
        }
    } else null
    val categoryDescription = story.presentation.linkSummaryDescription
    val categories = com.simon.harmonichackernews.ui.content.rememberArticleCategoryPresentation(
        storyId = story.id, title = story.title, url = story.url, description = categoryDescription,
        preferences = categoryPreferences, runtime = dependencies.articleCategories, runtimeState = categoryRuntime,
        eligible = !story.isFrontpageLink, requestDelayMillis = 0,
        cachedDescription = { story.url?.let { dependencies.previewResources.cachedLinkSummary(it)?.description } },
    )
    val commentPreferences = dependencies.userSettings.comments
    val tags = dependencies.userTags
    val userTags by tags.updates.collectAsStateWithLifecycle(initialValue = remember(tags) { tags.current() })
    val openLink: (String) -> Unit = remember(dependencies.links) {
        { url: String -> dependencies.links.open(url).let { } }
    }
    CommentsScreen(
        controller = controller,
        listState = listState,
        listModifier = listModifier,
        reserveUpButtonInset = reserveUpButtonInset,
        pullToRefreshEnabled = pullToRefreshEnabled,
        showNavigationControls = showNavigationControls,
        animateComments = commentPreferences.animateChanges,
        showScrollbar = commentPreferences.showScrollbar,
        smoothScroll = commentPreferences.smoothScroll,
        userTags = userTags,
        // Keep the callback stable so CommentBodyText can retain its parsed AnnotatedString when
        // loading, voting, sheet progress, or another screen-level state causes recomposition.
        onOpenLink = openLink,
        headerContent = {
            if (settings != null && presentation != null) CompositionLocalProvider(
                LocalCommentStoryCategories provides categories,
                LocalCommentsHeaderColors provides headerColors,
            ) { headerContent(settings, presentation) }
        },
        searchDialog = {
            if (settings != null) {
                CommentResultsDialog(controller, settings, maxResultsDialogHeight, openLink, dialogLinkPreview)
            }
        },
        actionOverlay = { settings?.let { actionOverlay(it) } },
    )
}
