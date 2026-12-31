package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.navigation.toDestination
import com.simon.harmonichackernews.platform.ExternalLinkRequest
import com.simon.harmonichackernews.presentation.DomainSubmissionsStore
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.data.ReadSource
import androidx.compose.ui.graphics.toArgb
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.submissions.SubmissionStoryRow
import com.simon.harmonichackernews.ui.content.rememberArticleCategoryPresentation
import com.simon.harmonichackernews.ui.content.rememberSubmissionStoryRowModel
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.submissions.rememberSubmissionPreviews
import com.simon.harmonichackernews.ui.settings.SettingsModalBottomSheet

/**
 * The in-app result list for a link story's domain. It reads the same
 * `news.ycombinator.com/from?site=` listing a browser would show and opens a submission in the
 * shared story graph instead of leaving the app.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DomainSubmissionsSheet(
    domain: String,
    excludedStoryId: Int,
    onDismiss: () -> Unit,
) {
    val dependencies = LocalHarmonicUiDependencies.current
    val scope = rememberCoroutineScope()
    val store = remember(domain, excludedStoryId) {
        DomainSubmissionsStore(scope, dependencies.network.hackerNewsWebRepository, excludedStoryId)
    }
    val state by store.state.collectAsStateWithLifecycle()
    val settings by dependencies.settings.updates.collectAsStateWithLifecycle(
        initialValue = remember(dependencies.settings) { dependencies.settings.snapshot() },
    )
    val displaySettings = remember(settings.story) { StoryDisplaySettings.from(settings.story) }
    val previews = rememberSubmissionPreviews(displaySettings, dependencies.previewResources, dependencies.storyResourceTints)
    val resources by previews.statesFlow.collectAsStateWithLifecycle()
    val history by dependencies.platform.history.historyState.collectAsStateWithLifecycle()
    val tags by dependencies.userTags.updates.collectAsStateWithLifecycle(
        initialValue = remember(dependencies.userTags) { dependencies.userTags.current() },
    )
    val categorySettings = dependencies.articleCategorySettings
    val preferences by categorySettings.updates.collectAsStateWithLifecycle(
        initialValue = remember(categorySettings) { categorySettings.snapshot() },
    )
    val categoryState by dependencies.articleCategories.state.collectAsStateWithLifecycle()
    val tintBase = HarmonicTheme.targetColorScheme.cardBackground.toArgb()
    DisposableEffect(store) {
        store.load(domain)
        onDispose(store::cancel)
    }
    fun open(story: Story, showWebsite: Boolean) {
        onDismiss()
        val url = story.url
        if (showWebsite && !settings.reading.integratedWebView && url != null) {
            dependencies.links.openExternal(ExternalLinkRequest(url))
        } else {
            dependencies.navigation.openLinkedStory(story.toDestination(showWebsite = showWebsite))
        }
    }
    SettingsModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                text = "More from $domain",
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(12.dp))
            when {
                state.domain.isEmpty() || state.loading ->
                    SheetStatus(loading = true, message = "Loading submissions…")
                state.failure != null && state.stories.isEmpty() ->
                    SheetFailure(onRetry = store::retry, onDismiss = onDismiss)
                state.stories.isEmpty() && !state.canLoadMore -> SheetStatus(
                    loading = false,
                    message = "No other submissions from $domain",
                )
                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    itemsIndexed(state.stories, key = { _, story -> story.id }) { index, story ->
                        val preview = resources[story.id]?.takeIf { it.pageUrl == story.url }
                        val model = rememberSubmissionStoryRowModel(
                            story, displaySettings, preview, previews, tintBase, position = index,
                        )
                        val categories = rememberArticleCategoryPresentation(
                            storyId = story.id,
                            title = story.title,
                            url = story.url,
                            description = model.previewText,
                            preferences = preferences,
                            runtime = dependencies.articleCategories,
                            runtimeState = categoryState,
                        )
                        val readSource = history.sources[story.id]
                        SubmissionStoryRow(
                            story = story,
                            model = model.copy(
                                categoryLabels = categories.labels,
                                categoryIds = categories.categoryIds,
                                categoryInspection = categories.inspection,
                                authorName = story.by.orEmpty(),
                                authorTag = tags.tagFor(story.by),
                                authorTagColor = tags.colorFor(story.by),
                            ),
                            displaySettings = displaySettings,
                            previewResources = previews,
                            styleContext = StoryRowStyleContext(
                                score = story.score,
                                commentCount = story.descendants,
                                isRead = readSource != null,
                                readSource = readSource ?: ReadSource.Opened,
                                previewTextAvailable = model.previewText.isNotBlank(),
                            ),
                            onLinkClick = { open(story, showWebsite = true) },
                            onCommentClick = { open(story, showWebsite = false) },
                        )
                    }
                    if (state.failure != null) {
                        item {
                            LoadMoreFailureRow(onRetry = store::retry)
                        }
                    } else if (state.canLoadMore) {
                        item {
                            LoadMoreRow(
                                loading = state.loadingMore,
                                onClick = store::loadMore,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetStatus(loading: Boolean, message: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            HarmonicLoadingIndicator(Modifier.size(24.dp))
            Spacer(Modifier.size(12.dp))
        }
        Text(message, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun SheetFailure(onRetry: () -> Unit, onDismiss: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "Couldn't load submissions for this domain",
            style = MaterialTheme.typography.bodyMedium,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetAction("Retry", onRetry)
            SheetAction("Close", onDismiss)
        }
    }
}

@Composable
private fun LoadMoreFailureRow(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Couldn't load more submissions", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        SheetAction("Retry", onRetry)
    }
}

@Composable
private fun LoadMoreRow(loading: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            HarmonicLoadingIndicator(Modifier.size(24.dp))
        } else {
            SheetAction("Load more", onClick)
        }
    }
}

@Composable
private fun SheetAction(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        color = MaterialTheme.colorScheme.onSecondaryContainer,
        fontWeight = FontWeight.Medium,
        style = MaterialTheme.typography.labelLarge,
    )
}
