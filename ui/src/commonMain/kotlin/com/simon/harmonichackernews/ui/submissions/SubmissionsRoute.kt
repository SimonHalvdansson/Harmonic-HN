package com.simon.harmonichackernews.ui.submissions

import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.content.rememberArticleCategoryPresentation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.toArgb
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.network.StoryPreviewResourceService
import com.simon.harmonichackernews.presentation.StoryListResourceRuntime
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.presentation.SubmissionsFeatureStore
import com.simon.harmonichackernews.presentation.SubmissionsIntent
import com.simon.harmonichackernews.presentation.SubmissionsScrollRestoration
import com.simon.harmonichackernews.ui.content.rememberSubmissionStoryRowModel

/** Portable submissions Compose bridge; hosts provide only the final URL effect. */
@Composable
fun SubmissionsRoute(
    userName: String,
    store: SubmissionsFeatureStore,
    displaySettings: StoryDisplaySettings,
    initialScrollRestoration: SubmissionsScrollRestoration?,
    previewService: StoryPreviewResourceService,
    tintStore: StoryResourceTintStore,
    includeStatusBarInset: Boolean = true,
    reserveBackButtonSpace: Boolean = false,
    pullToRefreshEnabled: Boolean = true,
    onOpenLink: (String) -> Unit,
) {
    val dependencies = LocalHarmonicUiDependencies.current
    val categorySettings = dependencies.articleCategorySettings
    val categoryPreferences by categorySettings.updates.collectAsStateWithLifecycle(
        initialValue = remember(categorySettings) { categorySettings.snapshot() },
    )
    val categoryRuntime by dependencies.articleCategories.state.collectAsStateWithLifecycle()
    val state by store.state.collectAsStateWithLifecycle()
    val userTags = dependencies.userTags
    val tags by userTags.updates.collectAsStateWithLifecycle(initialValue = remember(userTags) { userTags.current() })
    val onIntent = remember(store) { { intent: SubmissionsIntent -> store.accept(intent) } }
    val previewResources = rememberSubmissionPreviews(displaySettings, previewService, tintStore)
    val states by previewResources.statesFlow.collectAsStateWithLifecycle()
    val tintBaseColor = HarmonicTheme.targetColorScheme.cardBackground.toArgb()
    key(store) {
        SubmissionsScreen(
            userName = userName,
            userTag = tags.tagFor(userName),
            tagColor = tags.colorFor(userName),
            state = state,
            displaySettings = displaySettings,
            initialScrollRestoration = initialScrollRestoration,
            onIntent = onIntent,
            previewResources = previewResources,
            includeStatusBarInset = includeStatusBarInset,
            reserveBackButtonSpace = reserveBackButtonSpace,
            pullToRefreshEnabled = pullToRefreshEnabled,
            storyItemModel = { story, settings ->
                val preview = states[story.id]?.takeIf { it.pageUrl == story.url }
                val model = rememberSubmissionStoryRowModel(
                    story = story,
                    settings = settings,
                    previewState = preview,
                    previewResources = previewResources,
                    tintBaseColor = tintBaseColor,
                )
                val categories = rememberArticleCategoryPresentation(
                    storyId = story.id, title = story.title, url = story.url,
                    description = preview?.summary?.description ?: story.linkSummaryDescription,
                    preferences = categoryPreferences, runtime = dependencies.articleCategories, runtimeState = categoryRuntime,
                    eligible = !story.isComment && !story.isFrontpageLink,
                )
                remember(model, categories) {
                    model.copy(categoryLabels = categories.labels, categoryInspection = categories.inspection)
                }
            },
            onOpenLink = onOpenLink,
        )
    }
}

@Composable
internal fun rememberSubmissionPreviews(
    displaySettings: StoryDisplaySettings,
    previewService: StoryPreviewResourceService,
    tintStore: StoryResourceTintStore,
): StoryListResourceRuntime {
    val scope = rememberCoroutineScope()
    val resources = remember(scope, previewService, tintStore) {
        StoryListResourceRuntime(scope, previewService, displaySettings, tintStore)
    }
    DisposableEffect(resources, displaySettings) {
        resources.updateSettings(displaySettings)
        onDispose { }
    }
    DisposableEffect(resources) { onDispose(resources::dispose) }
    return resources
}
