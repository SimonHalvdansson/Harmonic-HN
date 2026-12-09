package com.simon.harmonichackernews.ui.submissions

import com.simon.harmonichackernews.ui.common.statusBarScrollToTop
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import org.jetbrains.compose.resources.DrawableResource
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity

import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.resources.*

import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.overscroll
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.withoutVisualEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.HarmonicFilterButton
import com.simon.harmonichackernews.ui.common.harmonicFilterButtonColors
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import androidx.compose.material3.Icon
import com.simon.harmonichackernews.ui.common.OutlinedButton
import androidx.compose.material3.Text
import com.simon.harmonichackernews.ui.common.HarmonicPullToRefreshIndicator
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.network.AlgoliaSubmissionCount
import com.simon.harmonichackernews.settings.UserTagColor
import com.simon.harmonichackernews.ui.content.annotatedUserTagLabel
import com.simon.harmonichackernews.ui.content.userTagColor
import com.simon.harmonichackernews.utils.GroupedNumberFormatter
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.presentation.StoryListResourceRuntime
import com.simon.harmonichackernews.network.StoryResourceTintKind
import com.simon.harmonichackernews.presentation.SubmissionFilter
import com.simon.harmonichackernews.presentation.SubmissionsIntent
import com.simon.harmonichackernews.presentation.SubmissionsScrollRestoration
import com.simon.harmonichackernews.presentation.SubmissionsUiState
import com.simon.harmonichackernews.ui.content.CommentFeedItem
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.content.StoryRowModel
import com.simon.harmonichackernews.ui.content.toStoryRowStyle
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.navigation.LocalSplitPaneLayout

/**
 * The header and rows fill a split pane, matching Stories, or share a centered content column
 * with the app-wide maximum width in a single-pane layout.
 * A retained header scrolls away with the rows and returns as soon as scrolling reverses.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubmissionsScreen(
    userName: String,
    state: SubmissionsUiState,
    displaySettings: StoryDisplaySettings,
    initialScrollRestoration: SubmissionsScrollRestoration?,
    onIntent: (SubmissionsIntent) -> Unit,
    previewResources: StoryListResourceRuntime,
    includeStatusBarInset: Boolean = true,
    reserveBackButtonSpace: Boolean = false,
    pullToRefreshEnabled: Boolean = true,
    storyItemModel: @Composable (Story, StoryDisplaySettings) -> StoryRowModel,
    onOpenLink: (String) -> Unit,
    userTag: String = "",
    tagColor: UserTagColor = UserTagColor.Theme,
) {
    val listState = rememberLazyListState()
    val hazeState = currentSharedHazeState()
    val overscrollEffect = rememberOverscrollEffect()
    val currentOnIntent by rememberUpdatedState(onIntent)
    var pendingScrollRestoration by remember(initialScrollRestoration) {
        mutableStateOf(initialScrollRestoration)
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.collect {
            val listIndex = listState.firstVisibleItemIndex
            currentOnIntent(
                SubmissionsIntent.RecordScrollPosition(
                    firstVisibleStoryPosition = (listIndex - 1).coerceAtLeast(0),
                    firstVisibleStoryTop = if (listIndex == 0) {
                        0
                    } else {
                        -listState.firstVisibleItemScrollOffset
                    },
                    appBarCollapsed = listIndex > 0 || listState.firstVisibleItemScrollOffset > 0,
                ),
            )
        }
    }

    LaunchedEffect(
        pendingScrollRestoration,
        state.items.size,
        state.loadedSuccessfully,
    ) {
        val restoration = pendingScrollRestoration ?: return@LaunchedEffect
        if (!state.loadedSuccessfully && state.items.isEmpty()) {
            return@LaunchedEffect
        }
        if (restoration.appBarCollapsed && state.items.isNotEmpty()) {
            val index = (restoration.firstVisibleStoryPosition.coerceAtLeast(0) + 1)
                .coerceAtMost(state.items.size)
            listState.scrollToItem(
                index = index,
                scrollOffset = (-restoration.firstVisibleStoryTop).coerceAtLeast(0),
            )
        } else {
            listState.scrollToItem(0)
        }
        pendingScrollRestoration = null
    }

    val modifier = Modifier
        .fillMaxSize()
        .background(MaterialTheme.colorScheme.pageBackground)
        .sharedHazeSource(hazeState)
    val content: @Composable BoxScope.() -> Unit = {
        // Render bounce/stretch once around both layers so the header stays with the rows.
        // Keep translated content inside the viewport, beneath the host's status-bar protection.
        Box(Modifier.fillMaxSize().clipToBounds().overscroll(overscrollEffect)) {
            SubmissionsList(
                overscrollEffect = overscrollEffect,
                userName = userName,
                userTag = userTag,
                tagColor = tagColor,
                submissions = state.items,
                selectedFilter = state.filter,
                showFilter = state.hasUnfilteredItems || state.loadedSuccessfully,
                storyCount = state.storyCount,
                commentCount = state.commentCount,
                canLoadMore = state.canLoadMore,
                loadedSuccessfully = state.loadedSuccessfully,
                loading = state.loading,
                loadingFailed = state.loadingFailed,
                emptyText = state.emptyText,
                displaySettings = displaySettings,
                contentVersion = state.revision,
                listState = listState,
                initiallyCollapsed = initialScrollRestoration?.appBarCollapsed == true,
                onIntent = onIntent,
                previewResources = previewResources,
                includeStatusBarInset = includeStatusBarInset,
                reserveBackButtonSpace = reserveBackButtonSpace,
                storyItemModel = storyItemModel,
                onOpenLink = onOpenLink,
            )
        }

        if (state.showInitialLoading) {
            HarmonicLoadingIndicator(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(42.dp),
            )
        }
    }

    if (pullToRefreshEnabled) {
        val refreshState = rememberPullToRefreshState()
        PullToRefreshBox(
            state = refreshState,
            indicator = {
                HarmonicPullToRefreshIndicator(
                    state = refreshState,
                    isRefreshing = state.refreshing,
                    modifier = Modifier.align(Alignment.TopCenter),
                    includeTopInset = includeStatusBarInset,
                )
            },
            isRefreshing = state.refreshing,
            onRefresh = { onIntent(SubmissionsIntent.Refresh) },
            modifier = modifier,
            content = content,
        )
    } else {
        Box(
            modifier = modifier,
            content = content,
        )
    }
}

@Composable
private fun BoxScope.SubmissionsList(
    userTag: String,
    tagColor: UserTagColor,
    overscrollEffect: OverscrollEffect?,
    userName: String,
    submissions: List<Story>,
    selectedFilter: SubmissionFilter,
    showFilter: Boolean,
    storyCount: AlgoliaSubmissionCount?,
    commentCount: AlgoliaSubmissionCount?,
    canLoadMore: Boolean,
    loadedSuccessfully: Boolean,
    loading: Boolean,
    loadingFailed: Boolean,
    emptyText: String,
    displaySettings: StoryDisplaySettings,
    contentVersion: Int,
    listState: LazyListState,
    initiallyCollapsed: Boolean,
    onIntent: (SubmissionsIntent) -> Unit,
    previewResources: StoryListResourceRuntime,
    includeStatusBarInset: Boolean,
    reserveBackButtonSpace: Boolean,
    storyItemModel: @Composable (Story, StoryDisplaySettings) -> StoryRowModel,
    onOpenLink: (String) -> Unit,
) {
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val sideMargin = 0.dp
    val contentWidthModifier = if (LocalSplitPaneLayout.current.supportsTwoPane) {
        Modifier
    } else {
        Modifier.widthIn(max = HarmonicDimens.fullscreen_content_max_width)
    }
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var scrollToTopJob by remember { mutableStateOf<Job?>(null) }
    var headerHeightPx by remember { mutableIntStateOf(0) }
    var headerOffsetPx by remember { mutableFloatStateOf(0f) }
    var headerRestored by remember { mutableStateOf(!initiallyCollapsed) }
    val headerScroll = remember(listState) {
        object : NestedScrollConnection {
            private var revealing = false

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                // Follow the rows, not unconsumed input at an edge or on a short list.
                if (consumed.y != 0f) revealing = consumed.y > 0f
                headerOffsetPx = (headerOffsetPx + consumed.y)
                    .coerceIn(-headerHeightPx.toFloat(), 0f)
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                if (headerOffsetPx < 0f && headerOffsetPx > -headerHeightPx) {
                    val collapseLimit = if (listState.firstVisibleItemIndex == 0) {
                        minOf(headerHeightPx, listState.firstVisibleItemScrollOffset)
                    } else {
                        headerHeightPx
                    }
                    val target = if (revealing || !listState.canScrollBackward) 0f
                        else -collapseLimit.toFloat()
                    animate(headerOffsetPx, target, animationSpec = tween(180)) { value, _ ->
                        headerOffsetPx = value
                    }
                }
                return Velocity.Zero
            }
        }
    }
    // A jump to the top (including restoration) must not leave an empty header spacer.
    LaunchedEffect(listState) {
        snapshotFlow {
            Triple(listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset, headerHeightPx)
        }.collect { (index, offset, height) ->
            if (!headerRestored && index > 0 && height > 0) {
                headerOffsetPx = -height.toFloat()
                headerRestored = true
            } else if (index == 0) {
                headerOffsetPx = headerOffsetPx.coerceAtLeast(-offset.toFloat())
            }
        }
    }

    val resumedAt = rememberTimeOnResume()
    LazyColumn(
        modifier = Modifier
            .statusBarScrollToTop { listState.animateScrollToItem(0) }
            .then(contentWidthModifier)
            .fillMaxSize()
            .align(Alignment.TopCenter)
            .nestedScroll(headerScroll),
        state = listState,
        overscrollEffect = overscrollEffect?.withoutVisualEffect(),
        contentPadding = PaddingValues(bottom = navigationBottom),
    ) {
        item(key = "header", contentType = "header") {
            Spacer(Modifier.height(with(density) { headerHeightPx.toDp() }))
        }

        if (loadedSuccessfully && !loading && !loadingFailed && submissions.isEmpty()) {
            item(key = "empty", contentType = "empty") {
                EmptySubmissions(
                    text = emptyText,
                    modifier = Modifier
                        .animateItem()
                        .padding(horizontal = sideMargin),
                )
            }
        }

        items(
            items = submissions,
            key = { it.id },
            contentType = { if (it.isComment) "comment" else "story" },
        ) { story ->
            Box(
                modifier = Modifier
                    .animateItem()
                    .padding(horizontal = sideMargin),
            ) {
                if (story.isComment) {
                    CommentFeedItem(
                        rootStoryTitle = story.rootStoryTitle,
                        timeText = remember(story.createdAtEpochSeconds, resumedAt) {
                            ItemTimeFormatter.formatNow(story.createdAtEpochSeconds)
                        },
                        html = story.text.orEmpty(),
                        canOpenStory = story.rootStoryId > 0 || story.parentId > 0,
                        displaySettings = displaySettings,
                        onOpenLink = onOpenLink,
                        onStoryClick = { onIntent(SubmissionsIntent.OpenRootStory(story)) },
                        onRepliesClick = { onIntent(SubmissionsIntent.OpenCommentReplies(story)) },
                    )
                } else {
                    val model = storyItemModel(story, displaySettings)
                    StoryRow(
                        model = model,
                        style = displaySettings.toStoryRowStyle(
                            StoryRowStyleContext(
                                score = story.score,
                                commentCount = story.descendants,
                                isRead = story.isRead,
                                showIndex = false,
                            ),
                        ),
                        listItem = true,
                        animateChanges = true,
                        onLinkClick = { onIntent(SubmissionsIntent.OpenStoryLink(story)) },
                        onCommentClick = { onIntent(SubmissionsIntent.OpenStoryComments(story)) },
                        onPreviewLoadSuccess = {
                            model.previewImageUrl?.let { imageUrl ->
                                previewResources.completePreviewImageLoad(
                                    story.id,
                                    story.url.orEmpty(),
                                    imageUrl,
                                    success = true,
                                )
                            }
                        },
                        onPreviewLoadFailed = {
                            model.previewImageUrl?.let { imageUrl ->
                                previewResources.completePreviewImageLoad(
                                    story.id,
                                    story.url.orEmpty(),
                                    imageUrl,
                                    success = false,
                                )
                            }
                        },
                        onPreviewTintExtracted = { tintColor ->
                            val sourceUrl = model.previewImageUrl
                            val baseColor = model.tintFallbackArgb
                            if (sourceUrl != null && baseColor != null) {
                                previewResources.recordTint(
                                    story = story,
                                    kind = StoryResourceTintKind.PREVIEW_IMAGE,
                                    sourceUrl = sourceUrl,
                                    baseColorArgb = baseColor,
                                    paletteConfigKey = displaySettings.paletteTintMode,
                                    tintColorArgb = tintColor,
                                )
                            }
                        },
                        onFaviconTintExtracted = { tintColor ->
                            val sourceUrl = model.faviconUrl
                            val baseColor = model.tintFallbackArgb
                            if (sourceUrl != null && baseColor != null) {
                                previewResources.recordTint(
                                    story = story,
                                    kind = StoryResourceTintKind.FAVICON,
                                    sourceUrl = sourceUrl,
                                    baseColorArgb = baseColor,
                                    paletteConfigKey = displaySettings.paletteTintMode,
                                    tintColorArgb = tintColor,
                                )
                            }
                        },
                    )
                }
            }
        }

        // Keep errors after the rows so a failed request cannot shift their saved indices.
        if (loadingFailed && !loading) {
            item(key = "error", contentType = "error") {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Couldn't load submissions",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = AppUiFontFamily,
                    )
                    OutlinedButton(
                        onClick = { onIntent(SubmissionsIntent.Retry) },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Text("Retry")
                    }
                }
            }
        }

        item(key = "load-more", contentType = "load-more") {
            AnimatedVisibility(
                visible = canLoadMore && !loadingFailed,
                modifier = Modifier.animateItem(),
                enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
                exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
            ) {
                LoadMoreButton(
                    loading = loading,
                    onClick = { onIntent(SubmissionsIntent.LoadMore) },
                    modifier = Modifier
                        .padding(horizontal = sideMargin),
                )
            }
        }
    }
    Box(
        Modifier
            .align(Alignment.TopCenter)
            .then(contentWidthModifier)
            .fillMaxWidth()
            .graphicsLayer { translationY = headerOffsetPx }
            .nestedScroll(headerScroll)
            .scrollable(
                state = listState,
                orientation = Orientation.Vertical,
                reverseDirection = true,
                overscrollEffect = overscrollEffect,
            )
            .onSizeChanged { headerHeightPx = it.height },
    ) {
        SubmissionsHeader(
            userName = userName,
            userTag = userTag,
            tagColor = tagColor,
            selectedFilter = selectedFilter,
            showFilter = showFilter,
            storyCount = storyCount,
            commentCount = commentCount,
            compact = displaySettings.compactHeader,
            sideMargin = sideMargin,
            includeStatusBarInset = includeStatusBarInset,
            reserveBackButtonSpace = reserveBackButtonSpace,
            onFilterSelected = { filter ->
                scrollToTopJob?.cancel()
                if (filter == selectedFilter) {
                    scrollToTopJob = scope.launch { listState.animateScrollToItem(0) }
                } else {
                    onIntent(SubmissionsIntent.SelectFilter(filter))
                }
            },
        )
    }
}

@Composable
private fun SubmissionsHeader(
    userName: String,
    userTag: String,
    tagColor: UserTagColor,
    selectedFilter: SubmissionFilter,
    showFilter: Boolean,
    storyCount: AlgoliaSubmissionCount?,
    commentCount: AlgoliaSubmissionCount?,
    compact: Boolean,
    sideMargin: androidx.compose.ui.unit.Dp,
    includeStatusBarInset: Boolean,
    reserveBackButtonSpace: Boolean,
    onFilterSelected: (SubmissionFilter) -> Unit,
) {
    val summary = listOfNotNull(
        formatSubmissionCount(storyCount, "story", "stories"),
        formatSubmissionCount(commentCount, "comment", "comments"),
    ).joinToString(" · ")
    val visibleSummary = if (showFilter) summary else ""
    val titleBottomPadding by animateDpAsState(
        targetValue = if (visibleSummary.isNotEmpty()) 4.dp else if (compact) 8.dp else 16.dp,
        animationSpec = tween(200),
        label = "submission title spacing",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.pageBackground)
            .padding(horizontal = sideMargin)
            .padding(horizontal = 16.dp)
            .then(
                if (includeStatusBarInset) {
                    Modifier.windowInsetsPadding(WindowInsets.statusBars)
                } else {
                    Modifier
                },
            ),
    ) {
        val title = "$userName's submissions"
        val taggedTitle = if (userTag.isBlank()) title else "$title ($userTag)"
        Text(
            text = annotatedUserTagLabel(taggedTitle, userTag, userTagColor(tagColor)),
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    top = if (reserveBackButtonSpace) {
                        64.dp
                    } else if (compact) {
                        15.75.dp
                    } else {
                        35.75.dp
                    },
                    bottom = titleBottomPadding,
                )
                .semantics {
                    heading()
                    contentDescription = "Submissions by $userName"
                },
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = AppUiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 26.sp,
            style = legacyTextStyle,
        )

        AnimatedContent(
            targetState = visibleSummary,
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopStart,
            transitionSpec = {
                (fadeIn(tween(200)) togetherWith fadeOut(tween(200)))
                    .using(SizeTransform(clip = false) { _, _ -> tween(200) })
            },
            label = "submission counts",
        ) { animatedSummary ->
            // Keep both states full-width so only the height changes as the counts fade in.
            Box(Modifier.fillMaxWidth()) {
                if (animatedSummary.isNotEmpty()) {
                    Text(
                        text = animatedSummary,
                        modifier = Modifier.padding(bottom = if (compact) 12.dp else 16.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 14.sp,
                        style = legacyTextStyle,
                    )
                }
            }
        }
        if (showFilter) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val density = LocalDensity.current
                val measurer = rememberTextMeasurer()
                val textStyle = LocalTextStyle.current.copy(fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold, fontSize = 14.sp)
                val widths = listOf("Stories", "All", "Comments").map {
                    with(density) { measurer.measure(it, textStyle, maxLines = 1).size.width.toDp().value }
                }
                val layout = submissionFilterLayout(maxWidth.value, widths)
                val totalWeight = layout.weights.sum()
                val weights = layout.weights.mapIndexed { index, weight ->
                    animateFloatAsState(weight / totalWeight, tween(200), label = "submission filter $index width").value
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SubmissionFilterButton(
                        label = "Stories",
                        icon = Res.drawable.ic_newspaper,
                        selected = selectedFilter == SubmissionFilter.STORIES,
                        position = 0,
                        onClick = { onFilterSelected(SubmissionFilter.STORIES) },
                        modifier = Modifier.weight(weights[0]),
                        showIcons = layout.showIcons, showLabels = layout.showLabels,
                    )
                    SubmissionFilterButton(
                        label = "All",
                        icon = Res.drawable.ic_stacks,
                        selected = selectedFilter == SubmissionFilter.BOTH,
                        position = 1,
                        onClick = { onFilterSelected(SubmissionFilter.BOTH) },
                        modifier = Modifier.weight(weights[1]),
                        showIcons = layout.showIcons, showLabels = layout.showLabels,
                    )
                    SubmissionFilterButton(
                        label = "Comments",
                        icon = Res.drawable.ic_comment,
                        selected = selectedFilter == SubmissionFilter.COMMENTS,
                        position = 2,
                        onClick = { onFilterSelected(SubmissionFilter.COMMENTS) },
                        modifier = Modifier.weight(weights[2]),
                        showIcons = layout.showIcons, showLabels = layout.showLabels,
                    )
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

private fun formatSubmissionCount(count: AlgoliaSubmissionCount?, singular: String, plural: String): String? {
    if (count == null || count.value <= 0) return null
    // Algolia's exhaustiveNbHits flag, rather than a fixed count threshold, controls accuracy.
    val roundingUnit = when {
        count.exact -> 1
        count.value >= 1000 -> 1000
        count.value >= 100 -> 100
        count.value >= 10 -> 10
        else -> 1
    }
    val value = count.value / roundingUnit * roundingUnit
    val amount = GroupedNumberFormatter.format(value).replace(',', ' ') + if (count.exact) "" else "+"
    return "$amount ${if (count.exact && value == 1) singular else plural}"
}

@Composable
private fun SubmissionFilterButton(
    label: String,
    icon: DrawableResource,
    selected: Boolean,
    position: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showIcons: Boolean,
    showLabels: Boolean,
) {
    HarmonicFilterButton(
        label = label,
        icon = icon,
        showIcon = showIcons,
        showLabel = showLabels,
        selected = selected,
        position = position,
        colors = harmonicFilterButtonColors(),
        onClick = onClick,
        modifier = modifier,
    )
}

@Composable
private fun LoadMoreButton(
    loading: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .height(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(targetState = loading, label = "submissions load more") { isLoading ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (isLoading) {
                    HarmonicLoadingIndicator(modifier = Modifier.size(32.dp))
                } else {
                    OutlinedButton(
                        onClick = onClick,
                        modifier = Modifier.height(56.dp),
                    ) {
                        Icon(painterResource(Res.drawable.ic_add), contentDescription = null)
                        Text(
                            text = "Load more",
                            modifier = Modifier.padding(start = 8.dp),
                            fontFamily = AppUiFontFamily,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptySubmissions(
    text: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 56.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_subject),
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = text,
            modifier = Modifier.padding(top = 4.dp, bottom = 36.dp),
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = AppUiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            style = legacyTextStyle,
        )
    }
}

private val legacyTextStyle = TextStyle()
