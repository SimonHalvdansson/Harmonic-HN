@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.ExperimentalFoundationApi::class,
)

package com.simon.harmonichackernews.ui.stories

import androidx.compose.animation.Crossfade
import com.simon.harmonichackernews.settings.UserAvatarOptions
import androidx.compose.runtime.SideEffect
import com.simon.harmonichackernews.data.ReadSource



import com.simon.harmonichackernews.ui.common.statusBarScrollToTop
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.resources.*

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.shape.RoundedCornerShape
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.ui.common.MeasuredHeaderState
import com.simon.harmonichackernews.ui.common.measuredHeaderContent
import com.simon.harmonichackernews.ui.common.MeasuredHeaderLayout
import com.simon.harmonichackernews.ui.common.MeasuredHeaderPadding
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.Icon
import org.jetbrains.compose.resources.painterResource
import androidx.compose.material3.MaterialTheme
import com.simon.harmonichackernews.ui.common.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.simon.harmonichackernews.ui.common.HarmonicPullToRefreshIndicator
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import com.simon.harmonichackernews.presentation.ScrolledPastStoriesTracker
import com.simon.harmonichackernews.presentation.storyIdOrderKey
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import com.simon.harmonichackernews.presentation.CommentPreloadCandidate
import com.simon.harmonichackernews.presentation.toCommentPreloadCandidate
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simon.harmonichackernews.categorization.ArticleCategoryPreferences
import com.simon.harmonichackernews.categorization.ArticleCategoryRuntime
import com.simon.harmonichackernews.categorization.ArticleCategoryRuntimeState
import com.simon.harmonichackernews.categorization.ArticleCategorySettings
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.LookaheadScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import com.simon.harmonichackernews.ui.common.rememberFeedPeekHeader
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.time.Clock
import com.simon.harmonichackernews.settings.RowSpacingPreferences
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.ui.content.ContentTypography
import com.simon.harmonichackernews.ui.content.StoryIndex
import com.simon.harmonichackernews.ui.content.StoryIndexWidth
import com.simon.harmonichackernews.ui.content.StoryTitleRowStartPadding
import com.simon.harmonichackernews.ui.content.cardHorizontalPadding
import com.simon.harmonichackernews.ui.content.CommentFeedItem
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.content.StoryRowModel
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.content.toStoryRowStyle
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.ui.common.LazyContentList
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import com.simon.harmonichackernews.ui.common.HarmonicFilterButtonColors
import com.simon.harmonichackernews.ui.navigation.LocalSplitPaneLayout

private const val StoriesRowMotionDurationMillis = 350

// Keep the boxed value once, rather than boxing a primitive in a State<Float> bridge per read.
private class FixedStoryState<T>(override val value: T) : State<T>
private val RevealedStoryAlpha: State<Float> = FixedStoryState(1f)

/** Recycled rows that were already revealed need no reveal state, effect, or animation. */
@Composable
internal fun rememberStoryRevealAlpha(storyId: Int, controller: StoriesScreenController): State<Float> {
    // Capture the initial flag: marking a new row must not switch branches and cut its fade short.
    val initiallyRevealed = remember(storyId, controller) { controller.hasRevealedStory(storyId) }
    if (initiallyRevealed) return RevealedStoryAlpha

    var revealed by remember(storyId, controller) { mutableStateOf(false) }
    LaunchedEffect(storyId, controller) {
        controller.markStoryRevealed(storyId)
        revealed = true
    }
    return animateFloatAsState(
        targetValue = if (revealed) 1f else 0f,
        animationSpec = tween(220, easing = StoriesEasing),
        label = "loaded story reveal",
    )
}

@Composable
internal fun StoriesList(
    controller: StoriesScreenController,
    settings: StoryDisplaySettings,
    stories: List<StoryListItemSnapshot>,
    listState: LazyListState,
    searchMode: Boolean,
    tapToUpdateExitProgress: () -> Float,
    suppressTapToUpdateRowExit: Boolean,
    storyItemModelCacheKey: Int,
    storyItemModel: (
        StoryListItemSnapshot,
        Int,
        StoryDisplaySettings,
        StoryPreviewResourceState?,
        Long,
    ) -> StoryRowModel,
    filterColors: HarmonicFilterButtonColors,
    pullToRefreshEnabled: Boolean,
    showRefreshMenuItem: Boolean,
    onVisibleStoriesChanged: ((List<CommentPreloadCandidate>) -> Unit)?,
    modifier: Modifier = Modifier,
    showWelcomeHint: Boolean = false,
    onDismissWelcomeHint: () -> Unit = {},
    categorySettings: ArticleCategorySettings? = null,
    categoryRuntimeService: ArticleCategoryRuntime? = null,
    userTags: com.simon.harmonichackernews.settings.UserTagsRepository? = null,
    savedCommentAvatar: UserAvatarOptions? = null,
) {
    val authorTags = userTags?.updates?.collectAsStateWithLifecycle(
        initialValue = remember(userTags) { userTags.current() },
    )?.value
        ?: com.simon.harmonichackernews.settings.UserTagsSnapshot(emptyMap(), emptyMap())
    val categoryPreferences = categorySettings?.updates?.collectAsStateWithLifecycle(
        initialValue = remember(categorySettings) { categorySettings.snapshot() },
    )?.value ?: ArticleCategoryPreferences()
    val categoryRuntime = categoryRuntimeService?.state?.collectAsStateWithLifecycle()?.value ?: ArticleCategoryRuntimeState()
    // Every story uses the same font and size. Retain their resources outside recycled rows.
    val rowTypography = rememberContentTypography(
        preferredFont = settings.font,
        storyTextSize = settings.storyTextSize,
    )
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    var sectionChangeJob by remember { mutableStateOf<Job?>(null) }
    val onTypeSelected: (Int) -> Unit = { index ->
        sectionChangeJob?.cancel()
        sectionChangeJob = scope.launch {
            // Changing sections clears the feed, which resets LazyListState immediately.
            // Expand the header while the current rows still provide a scrollable viewport.
            listState.animateScrollToItem(0)
            controller.listener.onTypeSelected(index)
        }
    }
    fun dismissSearchKeyboard() {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    val visibleCount = (
        if (searchMode) controller.presentation.searchVisibleCount else controller.presentation.mainVisibleCount
    ).coerceIn(0, stories.size)
    // Refresh cached ages per feed/resume. A single arriving row must not expire other models.
    val modelTimeRefresh = rememberTimeOnResume(
        searchMode,
        controller.presentation.selectedTypeIndex,
        controller.mainListGeneration,
        controller.scrollToTopRequestVersion,
        controller.presentation.lastSearch.takeIf { searchMode },
    )
    val centerFailure = !searchMode && visibleCount == 0 &&
        (controller.presentation.loadingFailed || controller.presentation.loadingFailedServerError)
    val cachedRowsAlpha = remember(controller.mainListGeneration) {
        Animatable(if (!searchMode && controller.presentation.cachedFallback) 0f else 1f)
    }
    LaunchedEffect(cachedRowsAlpha) {
        if (cachedRowsAlpha.value < 1f) cachedRowsAlpha.animateTo(1f, tween(240))
    }
    val bottomPadding = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val density = LocalDensity.current
    val tapToUpdateExitOffsetPx = with(density) { 8.dp.toPx() }
    val pullToRefreshState = rememberPullToRefreshState()
    val startInset = with(density) { controller.presentation.contentInsetStartPx.toDp() }
    val headerHeight = remember(searchMode) { MeasuredHeaderState() }
    val undo = remember(listState, controller.presentation.selectedTypeIndex, controller.mainListGeneration) {
        FirstRowUndo()
    }
    if (!searchMode) SideEffect {
        if (undo.onFirstChanged(stories.firstOrNull()?.id, !listState.canScrollBackward && !listState.isScrollInProgress)) {
            // The previous item 2 must not become the scroll anchor when item 1 returns.
            listState.requestScrollToItem(0)
        }
    }
    val contentPadding = remember(startInset, bottomPadding, controller.presentation.showRefreshPrompt, headerHeight, density) {
        MeasuredHeaderPadding(
            PaddingValues(start = startInset,
                bottom = bottomPadding + if (controller.presentation.showRefreshPrompt) 88.dp else 8.dp),
            headerHeight.height,
            density,
        )
    }
    val headerCollapsePx by remember(listState, headerHeight, stories) {
        derivedStateOf {
            val headerHeightPx = headerHeight.height.intValue
            calculateStoriesHeaderCollapsePx(
                headerHeightPx = headerHeightPx,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                firstVisibleItemScrollOffset = listState.firstVisibleItemScrollOffset,
            ) { precedingIndex ->
                stories.getOrNull(precedingIndex)
                    ?.let { story -> controller.getAdjacentStoryPagingDistance(story.id) }
                    ?: headerHeightPx
            }
        }
    }
    val peek = rememberFeedPeekHeader(listState, controller.presentation.selectedTypeIndex)

    val storyIds = if (settings.markScrolledPostsRead) {
        remember(storyIdOrderKey(stories)) { stories.map { it.id } }
    } else emptyList()
    val currentStoryIds by rememberUpdatedState(storyIds)
    LaunchedEffect(
        listState, searchMode, settings.markScrolledPostsRead,
        controller.presentation.selectedTypeIndex, controller.mainListGeneration,
        controller.presentation.lastSearch, controller.searching,
    ) {
        if (!settings.markScrolledPostsRead || searchMode != controller.searching) return@LaunchedEffect
        val tracker = ScrolledPastStoriesTracker()
        snapshotFlow {
            Triple(currentStoryIds, listState.firstVisibleItemIndex,
                listState.isScrollInProgress && !controller.isStoryPreviewShowing())
        }.distinctUntilChanged().collect { (ids, first, scrolling) ->
            val passed = tracker.update(ids, first, scrolling)
            if (passed.isNotEmpty()) controller.listener.onStoriesScrolledPast(passed)
        }
    }

    LaunchedEffect(listState, searchMode) {
        snapshotFlow {
            val visible = listState.layoutInfo.visibleItemsInfo
            (visible.firstOrNull()?.index ?: 0) to (visible.lastOrNull()?.index ?: 0)
        }
            .distinctUntilChanged()
            .collect { (first, last) ->
                controller.listener.onVisibleStoryRange(first.coerceAtLeast(0), last.coerceAtLeast(0))
            }
    }

    if (onVisibleStoriesChanged != null) {
        val currentStories by rememberUpdatedState(stories)
        val currentVisibleCount by rememberUpdatedState(visibleCount)
        val submitCandidates by rememberUpdatedState(onVisibleStoriesChanged)
        val visibleIndices by remember(listState) {
            derivedStateOf(structuralEqualityPolicy()) {
                val visible = listState.layoutInfo.visibleItemsInfo
                (visible.firstOrNull()?.index ?: 0)..(visible.lastOrNull()?.index ?: -1)
            }
        }
        LaunchedEffect(listState) {
            snapshotFlow {
                val rows = currentStories
                val count = currentVisibleCount
                visibleIndices.mapNotNull { index ->
                    if (index < count) rows.getOrNull(index)?.toCommentPreloadCandidate() else null
                }
            }.collect { submitCandidates(it) }
        }
    }

    val paneInsetsHandled = LocalSplitPaneLayout.current.supportsTwoPane
    val content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit = {
        // SplitPaneListContent resolves insets before the pane slides off-screen. Recalculating
        // them here would squeeze the list by the amount translated beyond the window edge.
        MeasuredHeaderLayout(
            headerHeight = headerHeight,
            modifier = Modifier.fillMaxSize().then(if (paneInsetsHandled) Modifier else Modifier.recalculateWindowInsets()),
            header = {
                StoriesHeader(
                    controller = controller,
                    onTypeSelected = onTypeSelected,
                    searchMode = searchMode,
                    tapToUpdateExitProgress = tapToUpdateExitProgress,
                    suppressLastUpdated = controller.tapToUpdateRefreshStarted,
                    filterColors = filterColors,
                    showRefreshMenuItem = showRefreshMenuItem,
                    showFailureStatus = !centerFailure,
                    showWelcomeHint = showWelcomeHint,
                    onDismissWelcomeHint = onDismissWelcomeHint,
                    modifier = Modifier.zIndex(1f),
                    collapsePx = { headerCollapsePx },
                    remainingPx = { headerHeight.height.intValue - headerCollapsePx },
                    peek = peek,
                    controlsScroll = Modifier.nestedScroll(peek).scrollable(
                        state = listState,
                        orientation = Orientation.Vertical,
                        reverseDirection = true,
                    ),
                )
            },
            foreground = if (!searchMode) {
                {
                    Box(Modifier.fillMaxSize().zIndex(2f)) {
                        HeaderStatus(controller, searchMode = false, centerFailure = true, showFailure = centerFailure)
                    }
                }
            } else null,
        ) {
            LookaheadScope {
                LazyContentList(
                    contentGeneration = if (searchMode) 0 else controller.mainListGeneration,
                    items = stories,
                    itemCount = visibleCount,
                    state = listState,
                    cacheWindow = remember { LazyLayoutCacheWindow(aheadFraction = 1f, behindFraction = 1f) },
                    key = { story -> story.id },
                    contentType = { story -> if (story.isComment) "comment" else "story" },
                    modifier = Modifier
                        .then(
                            if (searchMode) Modifier.sharedHazeSource(currentSharedHazeState())
                                .background(MaterialTheme.colorScheme.pageBackground)
                            else Modifier,
                        )
                        .then(if (searchMode) Modifier else Modifier.nestedScroll(peek))
                        .statusBarScrollToTop(
                            enabled = searchMode == controller.searching && !controller.isStoryPreviewShowing(),
                        ) { listState.animateScrollToItem(0) }
                        .fillMaxSize()
                        .measuredHeaderContent(headerHeight)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                        .graphicsLayer {
                            val progress = tapToUpdateExitProgress()
                            alpha = (1f - progress) * cachedRowsAlpha.value
                            translationY = -tapToUpdateExitOffsetPx * progress
                        },
                    contentPadding = contentPadding,
                    footerKey = "${if (searchMode) "search" else "main"}-load-more",
                    footer = if (controller.presentation.showLoadMore) {
                        {
                            Box(
                                Modifier.fillMaxWidth().padding(20.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                val busy = controller.presentation.loadMoreLoading
                                OutlinedButton(
                                    onClick = controller.listener::onLoadMore,
                                    enabled = !busy,
                                ) {
                                    Crossfade(busy, animationSpec = tween(130), label = "Next page") { loading ->
                                        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                            if (loading) HarmonicLoadingIndicator(modifier = Modifier.size(19.dp))
                                            else Icon(painterResource(Res.drawable.ic_add), contentDescription = null)
                                        }
                                    }
                                    Text("Load more", Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                    } else {
                        null
                    },
                ) { index, story ->
                    // Lookahead gives placement and size transitions the same final geometry,
                    // including when a short skeleton becomes a taller loaded story.
                    val itemAnimationModifier = Modifier.animateItem(
                        fadeInSpec = tween(
                            SavedListTransitionDurationMillis,
                            easing = StoriesEasing,
                        ),
                        placementSpec = tween(StoriesRowMotionDurationMillis, easing = StoriesEasing),
                        // The parent list already fades for Tap to update. A second row exit would
                        // become visible after replacement, briefly resurrecting the old rows.
                        fadeOutSpec = if (suppressTapToUpdateRowExit) {
                            null
                        } else {
                            tween(
                                SavedListTransitionDurationMillis,
                                easing = StoriesEasing,
                            )
                        },
                    )
                    val reveal = if (story.loaded && !story.isComment) {
                        rememberStoryRevealAlpha(story.id, controller)
                    } else null
                    StoryItemTransition(
                        modifier = itemAnimationModifier,
                        index = index,
                        settings = settings,
                        typography = rowTypography,
                        loading = !story.loaded && !story.loadingFailed && !story.isComment,
                        storyReveal = reveal,
                    ) { contentAlpha ->
                        if (story.isComment) {
                            val itemHeightModifier = Modifier.onSizeChanged { size ->
                                controller.updateStoryItemHeight(story.id, size.height)
                            }
                            SavedCommentStoryRow(
                                avatar = savedCommentAvatar,
                                story = story,
                                settings = settings,
                                onStory = {
                                    dismissSearchKeyboard()
                                    controller.listener.onCommentStoryClick(story)
                                },
                                onReplies = {
                                    dismissSearchKeyboard()
                                    controller.listener.onCommentRepliesClick(story)
                                },
                                timeText = remember(story.createdAtEpochSeconds, modelTimeRefresh) {
                                    ItemTimeFormatter.formatNow(story.createdAtEpochSeconds)
                                },
                                modifier = itemHeightModifier,
                            )
                        } else if (!story.loaded && story.loadingFailed) {
                            StoryLoadFailureItem(
                                onRetry = {
                                    dismissSearchKeyboard()
                                    controller.listener.onLinkClick(story)
                                },
                                modifier = Modifier.onSizeChanged { size ->
                                    controller.updateStoryItemHeight(story.id, size.height)
                                },
                            )
                        } else if (!story.loaded) {
                            val itemHeightModifier = Modifier.onSizeChanged { size ->
                                controller.updateStoryItemHeight(story.id, size.height)
                            }
                            StoryLoadingItem(
                                index = index,
                                settings = settings,
                                typography = rowTypography,
                                modifier = itemHeightModifier,
                            )
                        } else {
                            val pagingAlpha = controller.storyPagingAlphaState(story.id)
                            val suppressed = controller.isStorySuppressed(story.id)
                            val keepPreviewSourceVisible =
                                controller.shouldKeepStoryPreviewSourceVisible(story.id)
                            val storyRevision = controller.storyRevision(story.id)
                            val previewResource = controller.previewResource(story.id)
                                ?.takeIf { it.pageUrl == story.url }
                            val categoryDescription = previewResource?.summary?.description
                                ?: story.presentation.linkSummaryDescription
                            val categories = com.simon.harmonichackernews.ui.content.rememberArticleCategoryPresentation(
                                storyId = story.id, title = story.title, url = story.url, description = categoryDescription,
                                preferences = categoryPreferences, runtime = categoryRuntimeService, runtimeState = categoryRuntime,
                                eligible = !story.isFrontpageLink,
                            )
                            // Rebuild cached ages on resume, and palette tints when the theme's
                            // card background changes.
                            val authorTag = authorTags.tagFor(story.by)
                            val authorColor = authorTags.colorFor(story.by)
                            val model = remember(
                                story,
                                index,
                                settings,
                                storyRevision,
                                previewResource,
                                storyItemModelCacheKey,
                                modelTimeRefresh,
                                categories,
                                authorTag,
                                authorColor,
                            ) {
                                storyItemModel(
                                    story,
                                    index,
                                    settings,
                                    previewResource,
                                    // New or changed rows still need the current time during a long session.
                                    Clock.System.now().toEpochMilliseconds(),
                                ).copy(categoryLabels = categories.labels,
                                    categoryIds = categories.categoryIds,
                                    authorName = story.by.orEmpty(),
                                    authorTag = authorTag,
                                    authorTagColor = authorColor)
                            }
                            val commented = story.id in controller.commentedStoryIds
                            val source = controller.readSources[story.id] ?: ReadSource.Opened
                            val style = remember(story, settings, storyRevision, model.previewText, commented, source) {
                                settings.toStoryRowStyle(
                                    StoryRowStyleContext(
                                        score = story.score,
                                        commentCount = story.descendantCount,
                                        isRead = story.isRead,
                                        readSource = source,
                                        commented = commented,
                                        previewTextAvailable = model.previewText.isNotBlank(),
                                    ),
                                )
                            }
                            val untintedStoryBackground = if (style.hasBackground) {
                                MaterialTheme.colorScheme.cardBackground
                            } else {
                                MaterialTheme.colorScheme.pageBackground
                            }
                            val storyTintBase = if (style.tintCard) {
                                model.tintFallbackArgb
                                    ?: HarmonicTheme.targetColorScheme.cardBackground.toArgb()
                            } else {
                                untintedStoryBackground.toArgb()
                            }
                            val itemModifier = Modifier
                                .graphicsLayer {
                                    val revealAlpha = contentAlpha.value
                                    alpha = if (keepPreviewSourceVisible) {
                                        revealAlpha
                                    } else {
                                        (if (suppressed) 0f else pagingAlpha.floatValue) * revealAlpha
                                    }
                                }
                            SwipeToHideStory(
                                enabled = controller.canHidePosts && !searchMode && !story.isFrontpageLink,
                                onHide = {
                                    undo.hide(story.id, !searchMode && index == 0 && !listState.canScrollBackward)
                                    controller.listener.onHidePost(story)
                                },
                            ) {
                                StoryRow(
                                    storyId = story.id,
                                    model = model,
                                    style = style,
                                    typographyOverride = rowTypography,
                                    modifier = itemModifier,
                                    listItem = true,
                                    pageBackground = MaterialTheme.colorScheme.pageBackground,
                                    animateChanges = true,
                                    onLinkClick = {
                                        dismissSearchKeyboard()
                                        controller.listener.onLinkClick(story)
                                    },
                                    onLinkLongClick = {
                                        dismissSearchKeyboard()
                                        controller.listener.onStoryLongClick(
                                            story,
                                            storyTintBase,
                                        )?.let { deck ->
                                            controller.showStoryPreview(
                                                if (style.tintCard) {
                                                    deck
                                                } else {
                                                    deck.copy(
                                                        cardColors = List(deck.stories.size) {
                                                            storyTintBase
                                                        },
                                                    )
                                                },
                                            )
                                        }
                                    },
                                    onCommentClick = {
                                        dismissSearchKeyboard()
                                        controller.listener.onCommentClick(story)
                                    },
                                    onGeometryChanged = { bounds, itemHeightPx ->
                                        controller.updateStoryItemHeight(story.id, itemHeightPx)
                                        controller.updateStoryBounds(story.id, bounds)
                                    },
                                    onPreviewSourceGeometryChanged = { geometry ->
                                        controller.updateStoryPreviewSourceGeometry(story.id, geometry)
                                    },
                                    capturePreviewSourceGeometry =
                                        controller.visibleStoryPreviewId == story.id,
                                    onPreviewLoadSuccess = {
                                        model.previewImageUrl?.let { imageUrl ->
                                            controller.listener.onStoryPreviewImageLoaded(
                                                story.id,
                                                story.url.orEmpty(),
                                                imageUrl,
                                            )
                                        }
                                    },
                                    onPreviewLoadFailed = {
                                        model.previewImageUrl?.let { imageUrl ->
                                            controller.listener.onStoryPreviewImageLoadFailed(
                                                story.id,
                                                story.url.orEmpty(),
                                                imageUrl,
                                            )
                                        }
                                    },
                                    onPreviewTintExtracted = { tintColor ->
                                        val sourceUrl = model.previewImageUrl
                                        val baseColor = model.tintFallbackArgb
                                        if (sourceUrl != null && baseColor != null) {
                                            controller.listener.onStoryTintExtracted(
                                                story,
                                                sourceUrl,
                                                baseColor,
                                                style.paletteTintConfigKey,
                                                tintColor,
                                                false,
                                            )
                                            controller.invalidateStory(story.id)
                                        }
                                    },
                                    onFaviconTintExtracted = { tintColor ->
                                        val sourceUrl = model.faviconUrl
                                        val baseColor = model.tintFallbackArgb
                                        if (sourceUrl != null && baseColor != null) {
                                            controller.listener.onStoryTintExtracted(
                                                story,
                                                sourceUrl,
                                                baseColor,
                                                style.paletteTintConfigKey,
                                                tintColor,
                                                true,
                                            )
                                            controller.invalidateStory(story.id)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (pullToRefreshEnabled) {
        val isPullRefreshing = controller.isPullRefreshing(searchMode)
        PullToRefreshBox(
            isRefreshing = isPullRefreshing,
            state = pullToRefreshState,
            indicator = {
                if (searchMode == controller.searching) {
                    HarmonicPullToRefreshIndicator(
                        modifier = Modifier.align(Alignment.TopCenter),
                        isRefreshing = isPullRefreshing,
                        state = pullToRefreshState,
                    )
                }
            },
            onRefresh = {
                controller.beginPullToRefresh()
                controller.refresh()
            },
            modifier = modifier.fillMaxSize(),
            content = content,
        )
    } else {
        Box(
            modifier = modifier.fillMaxSize(),
            content = content,
        )
    }
}

// The placeholder leaves during the first part of the eased reveal, before the title appears.
private const val PlaceholderFadeEnd = 0.22f

@Composable
internal fun StoryItemTransition(
    modifier: Modifier,
    index: Int,
    settings: StoryDisplaySettings,
    typography: ContentTypography,
    loading: Boolean,
    storyReveal: State<Float>?,
    content: @Composable (State<Float>) -> Unit,
) {
    // Lazy items are keyed by story ID. A cached story entering the list must never flash a skeleton.
    val startedWithPlaceholder = remember { loading }
    val reveal = storyReveal ?: RevealedStoryAlpha
    val transitioning = startedWithPlaceholder && storyReveal != null &&
        remember(reveal) { derivedStateOf { reveal.value < 1f } }.value
    // A late image can resize the row after the reveal has finished. Clip the growing
    // card to its animated bounds, then leave its normal shadows and dividers alone.
    var targetHeight by remember { mutableIntStateOf(0) }
    val hasCard = settings.hasBackground && storyReveal != null
    val backing = if (hasCard) {
        val color = MaterialTheme.colorScheme.cardBackground
        val horizontal = settings.cardHorizontalPadding
        val vertical = 4.dp * RowSpacingPreferences.scale(settings.spacing)
        // Draw at the animated size, outside the clip applied by animateContentSize.
        Modifier.drawWithCache {
            if (!transitioning && size.height >= targetHeight) {
                return@drawWithCache onDrawWithContent { drawContent() }
            }
            val x = horizontal.roundToPx().toFloat()
            val y = vertical.roundToPx().toFloat()
            val bounds = Rect(x, y, size.width - x, size.height - y)
            val path = Path().apply { addRoundRect(RoundRect(bounds, CornerRadius(8.dp.toPx()))) }
            onDrawWithContent {
                clipPath(path) {
                    if (transitioning) drawRect(color)
                    this@onDrawWithContent.drawContent()
                }
            }
        }
    } else Modifier
    // Constrain width first so pane resizing reflows text immediately.
    Box(
        modifier.fillMaxWidth().then(backing).animateContentSize(
            animationSpec = tween(StoriesRowMotionDurationMillis, easing = StoriesEasing),
        ).then(if (hasCard) Modifier.onSizeChanged { targetHeight = it.height } else Modifier),
    ) {
        val contentAlpha = if (transitioning) {
            StoryLoadingItem(
                index, settings, typography,
                modifier = Modifier.matchParentSize().clearAndSetSemantics {}.graphicsLayer {
                    alpha = (1f - reveal.value / PlaceholderFadeEnd).coerceAtLeast(0f)
                },
            )
            remember(reveal) {
                derivedStateOf { ((reveal.value - PlaceholderFadeEnd) / (1f - PlaceholderFadeEnd)).coerceAtLeast(0f) }
            }
        } else reveal
        content(contentAlpha)
    }
}

@Composable
private fun StoryLoadingItem(
    index: Int,
    settings: StoryDisplaySettings,
    typography: ContentTypography,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = if (settings.hasBackground) MaterialTheme.colorScheme.cardBackground else Color.Transparent,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = settings.cardHorizontalPadding, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (settings.showIndex) StoryTitleRowStartPadding else 18.dp,
                end = 18.dp, top = 18.dp, bottom = 18.dp,
            ),
        ) {
            if (settings.showIndex) {
                StoryIndex("${index + 1}.", typography, Modifier.width(StoryIndexWidth))
            }
            Column {
                Box(Modifier.fillMaxWidth(0.78f).height(16.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
                Box(Modifier.padding(top = 10.dp).fillMaxWidth(0.5f).height(12.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest))
            }
        }
    }
}

@Composable
private fun SavedCommentStoryRow(
    avatar: UserAvatarOptions?,
    story: StoryListItemSnapshot,
    settings: StoryDisplaySettings,
    onStory: () -> Unit,
    onReplies: () -> Unit,
    timeText: String,
    modifier: Modifier = Modifier,
) {
    val links = LocalHarmonicUiDependencies.current.links
    CommentFeedItem(
        author = story.author,
        avatar = avatar,
        rootStoryTitle = story.presentation.rootStory?.title,
        timeText = timeText,
        html = story.text.orEmpty(),
        canOpenStory = story.rootStoryId > 0 || story.parentId > 0,
        displaySettings = settings,
        onOpenLink = remember(links) { { url -> links.open(url).let { } } },
        onStoryClick = onStory,
        onRepliesClick = onReplies,
        modifier = modifier,
    )
}

/** Only correct the first row's reinsertion if we have stayed at the start throughout. */
internal class FirstRowUndo {
    private var pending: Int? = null
    private var removed = false

    fun hide(id: Int, atStart: Boolean) {
        pending = id.takeIf { atStart }
        removed = false
    }

    fun onFirstChanged(id: Int?, atStart: Boolean): Boolean {
        val wanted = pending ?: return false
        if (!atStart) {
            pending = null
            return false
        }
        if (id != wanted) removed = true
        if (!removed || id != wanted) return false
        pending = null
        return true
    }
}
