package com.simon.harmonichackernews.ui.comments

import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.ui.common.usesGlass
import com.simon.harmonichackernews.settings.CommentTranslationMode
import com.simon.harmonichackernews.settings.UserTagsSnapshot

import com.simon.harmonichackernews.ui.common.statusBarScrollToTop
import com.simon.harmonichackernews.ui.common.floatingButtonContentColor
import androidx.compose.material3.MaterialTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.stopScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyLayoutScrollScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import com.simon.harmonichackernews.ui.common.HarmonicPullToRefreshIndicator
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.CommentNavigationEdge
import com.simon.harmonichackernews.presentation.PortableVisibleComment
import com.simon.harmonichackernews.ui.common.harmonicScrollbar
import com.simon.harmonichackernews.ui.common.LazyContentList
import com.simon.harmonichackernews.ui.common.ModalControlScrim
import com.simon.harmonichackernews.ui.common.consumeAllPointerGestures
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.ui.content.CommentRowStyleContext
import com.simon.harmonichackernews.ui.content.PrefetchCommentContent
import com.simon.harmonichackernews.ui.content.contentTween
import com.simon.harmonichackernews.ui.content.toCommentRowStyle
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.common.HazeGlassAppearance
import com.simon.harmonichackernews.ui.common.sharedHazeBackground
import dev.chrisbanes.haze.HazeSourceSelection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlin.math.abs
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

private const val COMMENT_NAVIGATION_SPEED_STEP = 50
private const val COMMENT_NAVIGATION_APPROACH_VIEWPORTS = 3f
private val COMMENTS_UP_BUTTON_NAVIGATION_INSET = 64.dp
private const val COMMENT_PLACEMENT_DURATION_MILLIS = 220

/** Hosts may share the live list position with a containing sheet's gesture arbitration. */
@Composable
fun rememberCommentsListState(): LazyListState = rememberLazyListState()

/** Only structural list changes need placement motion; animated row/header sizes already move it. */
@Composable
private fun rememberCommentPlacementAnimation(
    visibleComments: List<PortableVisibleComment>,
    enabled: Boolean,
): Boolean {
    val visibleIds = remember(visibleComments) { CommentTreeStructure(visibleComments, idsOnly = true) }
    var previousIds by remember { mutableStateOf(visibleIds) }
    var animating by remember { mutableStateOf(false) }
    val visibilityChanged = previousIds != visibleIds && previousIds.isNotEmpty() && visibleIds.isNotEmpty()
    LaunchedEffect(visibleIds, enabled) {
        val animateChange = enabled && visibilityChanged
        previousIds = visibleIds
        animating = animateChange
        if (animateChange) {
            // Leave time for the next lazy-list measure to start the placement tween. Using the
            // animation clock (rather than delay) respects the device's animation duration scale.
            Animatable(0f).animateTo(1f, tween(COMMENT_PLACEMENT_DURATION_MILLIS + 100))
            animating = false
        }
    }
    // Enable on the composition that receives the changed list, before its first measure.
    return enabled && (visibilityChanged || animating)
}

internal fun commentScrollTopOffset(
    requestedTopOffsetPx: Int,
    searchResult: Boolean,
    navigationTopOffsetPx: Int,
    restorePosition: Boolean = false,
): Int = when {
    restorePosition -> requestedTopOffsetPx
    searchResult -> navigationTopOffsetPx
    else -> maxOf(requestedTopOffsetPx, navigationTopOffsetPx)
}

internal suspend fun LazyListState.animateToCommentNavigationTarget(
    index: Int,
    scrollOffset: Int,
    scaleLongScrollSpeed: Boolean,
) {
    if (!scaleLongScrollSpeed) {
        animateScrollToItem(index, scrollOffset)
        return
    }

    val distanceItems = abs(index - firstVisibleItemIndex)
    if (distanceItems <= COMMENT_NAVIGATION_SPEED_STEP) {
        animateScrollToItem(index, scrollOffset)
        return
    }

    // Scrolling an estimated whole-thread distance makes the lazy list measure every skipped
    // row, often hundreds in one frame. Resolve the destination first, then animate only the
    // final few viewports. Pixel bounds also cover comments that are taller than the screen.
    val forward = index > firstVisibleItemIndex
    val viewportSize = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset)
        .coerceAtLeast(0)
    val speedMultiplier = ((distanceItems - 1) / COMMENT_NAVIGATION_SPEED_STEP) + 1
    val baseDuration = (distanceItems * 16).coerceIn(240, 1000)
    val durationMillis = (baseDuration / speedMultiplier).coerceIn(180, 520)

    scroll {
        val lazyScrollScope = LazyLayoutScrollScope(this@animateToCommentNavigationTarget, this)
        lazyScrollScope.snapToItem(index, scrollOffset)
        // Both moves happen in the same scroll session before the next frame. Use the consumed
        // distance so either end of the list (including a short final comment) clamps naturally.
        val approachPixels = viewportSize * COMMENT_NAVIGATION_APPROACH_VIEWPORTS
        val approachDistance = -scrollBy(if (forward) -approachPixels else approachPixels)
        var previousValue = 0f
        animate(
            initialValue = 0f,
            targetValue = approachDistance,
            animationSpec = tween(
                durationMillis = durationMillis,
                easing = FastOutSlowInEasing,
            ),
        ) { value, _ ->
            scrollBy(value - previousValue)
            previousValue = value
        }
        lazyScrollScope.snapToItem(index, scrollOffset)
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CommentsScreen(
    controller: CommentsScreenController,
    listModifier: Modifier,
    reserveUpButtonInset: Boolean,
    pullToRefreshEnabled: Boolean = true,
    showNavigationControls: Boolean = true,
    animateComments: Boolean,
    showScrollbar: Boolean,
    smoothScroll: Boolean,
    userTags: UserTagsSnapshot = UserTagsSnapshot(emptyMap(), emptyMap()),
    onOpenLink: (String) -> Unit,
    headerContent: @Composable () -> Unit,
    searchDialog: @Composable () -> Unit,
    actionOverlay: @Composable () -> Unit,
    listState: LazyListState = rememberCommentsListState(),
) {
    val settings = controller.displaySettings
    if (settings == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.pageBackground),
            contentAlignment = Alignment.Center,
        ) {
            HarmonicLoadingIndicator(Modifier.size(42.dp))
        }
        return
    }

    val colors = MaterialTheme.colorScheme
    // Each thread gets a fresh budget for author lookups after a long browsing session.
    val newAccounts = LocalHarmonicUiDependencies.current.newAccounts
    LaunchedEffect(controller.story.id) { newAccounts.startSession() }
    val commentsHazeState = currentCommentsHazeState()
    val statusBarArtwork = LocalPostHeaderArtwork.current
    val pullToRefreshState = rememberPullToRefreshState()
    val visibleComments = controller.visibleComments
    val initialCommentsReveal = rememberInitialCommentsReveal(
        storyId = controller.story.id,
        initiallyVisible = controller.initialThreadCached || visibleComments.isNotEmpty() || controller.commentsLoaded,
        hasComments = visibleComments.isNotEmpty(),
        animateComments = animateComments,
    )
    val density = LocalDensity.current
    val topInsetPx = WindowInsets.statusBars.getTop(density)
    val navigationTopOffsetPx = topInsetPx + if (reserveUpButtonInset) {
        with(density) { COMMENTS_UP_BUTTON_NAVIGATION_INSET.roundToPx() }
    } else {
        0
    }
    val animatedRows = rememberAnimatedCommentRows(
        visibleComments, listState, animateComments, settings.collapseParent, navigationTopOffsetPx,
    )
    val translationTarget = translationTarget(settings.translation)
    val mode = settings.translation.mode
    if (translationTarget != null && mode == CommentTranslationMode.Automatic) {
        TranslateVisibleComments(controller.translations, translationTarget, listState, animatedRows.rows, settings.collapseParent)
    }
    val animateCommentPlacement = rememberCommentPlacementAnimation(visibleComments, animateComments)
    PrefetchCommentContent(
        listState = listState,
        comments = remember(visibleComments) { visibleComments.map { it.comment } },
        collectLinks = settings.collectReferenceLinks,
        headerItems = 1,
    )
    val peekEnabled = settings.peekStoryHeader &&
        !controller.initialScrollRestorationPending && !controller.predictiveBackActive
    val peekHeader = remember(listState, controller, controller.story.id, topInsetPx) {
        CommentsPeekHeaderState(listState, topInsetPx) {
            controller.isSheetExpanded() || controller.sideBySideActive
        }
    }
    val statusBarInset = with(density) { topInsetPx.toDp() }
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val navigationVisible = settings.showNavigationBar && visibleComments.size > 1
    val showCachedBadge = controller.openedFromCachedStories &&
        controller.showingCachedFallback
    val bottomPadding = navigationBottom + if (navigationVisible) 88.dp else 16.dp
    val contentInsetStart = with(density) { controller.contentInsetLeftPx.toDp() }
    val contentInsetEnd = with(density) { controller.contentInsetRightPx.toDp() }
    val itemStyle = remember(settings, animateComments) {
        settings.toCommentRowStyle(
            CommentRowStyleContext.Thread(animateChanges = animateComments),
        )
    }
    val rowTypography = rememberContentTypography(
        preferredFont = itemStyle.preferredFont,
        commentTextSize = itemStyle.textSize,
    )
    val resumedAt = rememberTimeOnResume()

    val collapseAnchorIndex = animatedRows.collapseAnchorIndex
    LaunchedEffect(collapseAnchorIndex) {
        if (collapseAnchorIndex != null) {
            peekHeader.dismissForNavigation(toHeader = false)
            // The story header occupies the first lazy-list item.
            listState.requestScrollToItem(collapseAnchorIndex + 1, -navigationTopOffsetPx)
        }
    }

    LaunchedEffect(listState, visibleComments, animatedRows.exitingIds, peekHeader, topInsetPx) {
        snapshotFlow {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }.distinctUntilChanged().collect {
            // Header animation frames must not rewrite the saved reading position.
            if (animatedRows.exitingIds.isEmpty()) controller.updateScrollPosition(listState, visibleComments)
        }
    }

    LaunchedEffect(controller, peekHeader) {
        snapshotFlow {
            if (controller.browserPullActive) 0f else peekHeader.statusBarCoverage
        }.distinctUntilChanged().collect { coverage ->
            controller.updateStatusBarHeaderCoverage(coverage)
            controller.listener.onHeaderCoverageChanged(coverage)
        }
    }

    val navigationRequest = controller.navigationRequest
    LaunchedEffect(navigationRequest, visibleComments, navigationTopOffsetPx) {
        val request = navigationRequest ?: return@LaunchedEffect
        val target = when (request.edge) {
            CommentNavigationEdge.First -> -1
            CommentNavigationEdge.Last ->
                visibleComments.indexOfLast { it.comment.depth == 0 }.coerceAtLeast(0)
            null -> findNavigationTarget(
                state = listState,
                comments = visibleComments,
                forward = request.forward,
                topLevelOnly = request.topLevelOnly,
                topOffsetPx = navigationTopOffsetPx,
            )
        }
        val listIndex = target + 1
        peekHeader.dismissForNavigation(toHeader = listIndex == 0)
        val scrollOffset = if (listIndex == 0) 0 else -navigationTopOffsetPx
        if (request.animate) {
            listState.animateToCommentNavigationTarget(
                index = listIndex,
                scrollOffset = scrollOffset,
                scaleLongScrollSpeed = request.scaleLongScrollSpeed,
            )
        } else {
            listState.scrollToItem(listIndex, scrollOffset)
        }
        controller.consumeNavigationRequest(request)
    }

    val websiteRequest = controller.showWebsiteRequest
    LaunchedEffect(websiteRequest) {
        if (websiteRequest > 0) {
            peekHeader.dismissForNavigation(toHeader = true)
            if (listState.firstVisibleItemIndex != 0 || listState.firstVisibleItemScrollOffset != 0) {
                listState.animateScrollToItem(0)
            }
            controller.consumeWebsiteRequest(websiteRequest)
            controller.listener.onCollapseSheetForWebsite()
        }
    }

    val stopScrollRequest = controller.stopScrollRequest
    LaunchedEffect(stopScrollRequest) {
        if (stopScrollRequest > 0) listState.stopScroll()
    }

    val scrollToCommentRequest = controller.scrollToCommentRequest
    LaunchedEffect(scrollToCommentRequest, visibleComments, navigationTopOffsetPx) {
        val request = scrollToCommentRequest ?: return@LaunchedEffect
        val listIndex = if (request.commentId == 0) {
            0
        } else {
            visibleComments.indexOfFirst { it.comment.id == request.commentId }
                .takeIf { it >= 0 }
                ?.plus(1)
        }
        if (listIndex != null) {
            peekHeader.dismissForNavigation(toHeader = listIndex == 0)
            val scrollOffset = if (listIndex == 0) -request.topOffsetPx else -commentScrollTopOffset(
                requestedTopOffsetPx = request.topOffsetPx,
                searchResult = request.searchResult,
                navigationTopOffsetPx = navigationTopOffsetPx,
                restorePosition = request.restorePosition,
            )
            if (request.animate) {
                listState.animateToCommentNavigationTarget(
                    index = listIndex,
                    scrollOffset = scrollOffset,
                    scaleLongScrollSpeed = controller.initialScrollRestorationPending,
                )
            } else {
                listState.scrollToItem(listIndex, scrollOffset)
            }
            if (request.searchResult) {
                controller.revealSearchResult(request.commentId, listIndex)
            } else if (request.highlight) {
                controller.highlightLinkedComment(request.commentId)
            }
        }
        controller.consumeScrollToCommentRequest(request)
        controller.completeInitialScrollRestoration()
    }

    val highlightedCommentId = controller.highlightedCommentId
    LaunchedEffect(highlightedCommentId) {
        if (highlightedCommentId > 0) {
            delay(1_200)
            controller.clearSearchHighlight(highlightedCommentId)
        }
    }

    val searchScrollTopTargetId = controller.searchScrollTopTargetId
    val searchTargetVisible by remember(searchScrollTopTargetId, listState) {
        derivedStateOf {
            searchScrollTopTargetId > 0 &&
                listState.layoutInfo.visibleItemsInfo.any { it.key == searchScrollTopTargetId }
        }
    }
    LaunchedEffect(searchScrollTopTargetId, listState) {
        if (searchScrollTopTargetId <= 0) return@LaunchedEffect
        var wasVisible = false
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.any { it.key == searchScrollTopTargetId }
        }.distinctUntilChanged().collect { visible ->
            if (visible) {
                wasVisible = true
            } else if (wasVisible) {
                controller.clearSearchScrollTopTarget()
            }
        }
    }

    val list: @Composable () -> Unit = {
        LazyContentList(
            items = animatedRows.rows,
            key = { item -> item.comment.id },
            contentType = { if (settings.hasBackground) "comment-card" else "comment" },
            modifier = Modifier
                .statusBarScrollToTop(
                    enabled = (controller.isSheetExpanded() || controller.sideBySideActive) &&
                        !controller.isCommentActionOverlayShowing() &&
                        !controller.isLinkPreviewOverlayShowing() && !controller.searchDialogVisible,
                ) {
                    peekHeader.dismissForNavigation(toHeader = true)
                    listState.animateScrollToItem(0)
                }
                .fillMaxSize()
                .then(if (peekEnabled) Modifier.nestedScroll(peekHeader) else Modifier)
                .background(MaterialTheme.colorScheme.pageBackground)
                // Keep available replies visible while waiting for the saved position's branch.
                .graphicsLayer {
                    alpha = if (
                        controller.initialScrollRestorationPending &&
                        !controller.loadingFailed &&
                        visibleComments.isNotEmpty() &&
                        scrollToCommentRequest?.animate == false
                    ) 0f else 1f
                }
                .then(listModifier),
            state = listState,
            contentPadding = PaddingValues(bottom = bottomPadding),
            headerKey = "header",
            header = {
                Column {
                    CompositionLocalProvider(LocalCommentsPeekHeader provides peekHeader) {
                        Box(Modifier.onPlaced { peekHeader.headerCoordinates = it }) {
                            headerContent()
                        }
                    }
                    AnimatedVisibility(
                        visible = controller.usingOfficialApiFallback,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        AlgoliaFallbackNotice()
                    }
                    AnimatedVisibility(
                        visible = showCachedBadge,
                        enter = fadeIn(contentTween()) + expandVertically(contentTween(), expandFrom = Alignment.Top),
                        exit = fadeOut(contentTween()) + shrinkVertically(contentTween(), shrinkTowards = Alignment.Top),
                    ) {
                        val badgeColors = MaterialTheme.colorScheme
                        val badgeBackground = if (HarmonicTheme.isDark) {
                            badgeColors.surfaceContainerHigh
                        } else {
                            badgeColors.secondaryContainer
                        }
                        val badgeText = if (HarmonicTheme.isDark) {
                            badgeColors.onSurfaceVariant
                        } else {
                            badgeColors.onSecondaryContainer
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = contentInsetStart, end = contentInsetEnd)
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "Cached version",
                                modifier = Modifier
                                    .testTag("comments-cached-version")
                                    .clip(RoundedCornerShape(50))
                                    .background(badgeBackground)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                color = badgeText,
                                fontFamily = AppUiFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            },
        ) { index, item ->
                val exiting = item.comment.id in animatedRows.exitingIds
                val tag = userTags.tagFor(item.comment.by)
                val suppressed = item.comment.id in controller.suppressedCommentIds
                val keepActionSourceVisible =
                    controller.shouldKeepCommentActionSourceVisible(item.comment.id)
                val suppressRow = suppressed && !keepActionSourceVisible
                val suppressedReferenceUrl =
                    controller.suppressedReferenceUrlForComment(item.comment.id)
                val key = item.comment.translationKey(translationTarget?.takeUnless { mode == CommentTranslationMode.Details })
                val translation = controller.translations[key]
                val author = item.comment.by.orEmpty()
                val newAccounts = LocalHarmonicUiDependencies.current.newAccounts
                // Rows ask for one bounded, deduplicated lookup instead of prefetching the thread.
                // Unknown and offline authors simply keep the plain username.
                var newAccountAuthor by remember(author, resumedAt) {
                    mutableStateOf(newAccounts.cached(author) == true)
                }
                LaunchedEffect(author, resumedAt) {
                    if (!newAccountAuthor) newAccountAuthor = newAccounts.resolve(author) == true
                }
                CommentRow(
                    comment = item.comment,
                    translatedHtml = translation?.visibleHtml,
                    waitingForTranslation = key != null && settings.translation.waitingToShowTranslation(translation),
                    translationNotice = translation?.notice.takeIf { mode == CommentTranslationMode.Button || translation?.loading == true },
                    translationEnabled = key != null,
                    headerAction = if (key != null) {
                        { TranslationButton(key, controller.translations) }
                    } else null,
                    style = if (index == collapseAnchorIndex) itemStyle.copy(animateChanges = false) else itemStyle,
                    typography = rowTypography,
                    age = remember(item.comment.time, resumedAt) {
                        ItemTimeFormatter.formatNow(item.comment.time)
                    },
                    storyAuthor = controller.story.by,
                    accountUser = controller.accountUser,
                    userTag = tag,
                    newAccount = newAccountAuthor,
                    userTagColor = userTags.colorFor(item.comment.by),
                    subtreeReplyCount = item.subtreeReplyCount,
                    collapseParent = settings.collapseParent,
                    isThreadRow = true,
                    showTopLevelIndicator = settings.showTopLevelDepthIndicator,
                    nextCommentDepth = animatedRows.rows.getOrNull(index + 1)?.comment?.depth,
                    highlighted = item.comment.id == controller.highlightedCommentId,
                    suppressedReferenceUrl = suppressedReferenceUrl,
                    captureActionSource =
                        item.comment.id == controller.getVisibleCommentActionId(),
                    suppressActionSource = suppressRow,
                    showActionsOnClick = settings.swapLongPressTap,
                    modifier = Modifier
                        .testTag("comment-row")
                        .graphicsLayer {
                            alpha = initialCommentsReveal.value
                            translationY = 6.dp.toPx() * (1f - initialCommentsReveal.value)
                        }
                        .commentsReadingWidth()
                        .padding(start = contentInsetStart, end = contentInsetEnd)
                        .then(if (exiting) Modifier
                            .clearAndSetSemantics { }
                            .clipToBounds()
                            .layout { measurable, constraints ->
                                val placeable = measurable.measure(constraints)
                                val clippedTop = animatedRows.exitGeometry.getValue(item.comment.id)
                                    .clippedTop(animatedRows.exitProgress()).coerceAtMost(placeable.height)
                                layout(placeable.width, placeable.height - clippedTop) {
                                    placeable.placeRelative(0, -clippedTop)
                                }
                            }
                            .graphicsLayer { alpha = animatedRows.exitProgress() }
                        else Modifier)
                        // A subtree entering/leaving the list needs sibling placement motion.
                        // Otherwise follow animated header/body bounds directly without a second
                        // spring making rows lag behind the header when cached threads reopen.
                        .then(if (animateComments) Modifier.animateItem(
                            placementSpec = if (animateCommentPlacement && animatedRows.exitingIds.isEmpty() && collapseAnchorIndex == null) {
                                contentTween()
                            } else {
                                null
                            },
                        ) else Modifier),
                    onToggleExpanded = { sourceBounds ->
                        if (settings.swapLongPressTap) {
                            controller.showCommentActions(item.comment, sourceBounds)
                        } else {
                            controller.listener.onToggleComment(item.comment, item.sourceIndex)
                        }
                    },
                    onShowActions = { sourceBounds ->
                        if (settings.swapLongPressTap) {
                            controller.listener.onToggleComment(item.comment, item.sourceIndex)
                        } else {
                            controller.showCommentActions(item.comment, sourceBounds)
                        }
                    },
                    onActionSourceGeometryChanged = { geometry ->
                        controller.updateCommentActionSourceGeometry(item.comment.id, geometry)
                    },
                    onLinkLongClick = { url, title, bounds ->
                        controller.showReferencePreview(
                            url = url,
                            title = title,
                            sourceBounds = bounds,
                            sourceCommentId = item.comment.id,
                        )
                    },
                    onReferenceLongClick = { link, bounds, sourceContentLayer ->
                        controller.showReferencePreview(
                            link = link,
                            sourceBounds = bounds,
                            sourceCommentId = item.comment.id,
                            sourceContainerColor = if (settings.hasBackground) {
                                colors.cardBackground
                            } else {
                                colors.pageBackground
                            },
                            sourceContentLayer = sourceContentLayer,
                        )
                    },
                    onLinkClick = onOpenLink,
                )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LaunchedEffect(controller.commentsRefreshInProgress) {
            if (!controller.commentsRefreshInProgress) {
                controller.finishPullToRefresh()
            }
        }

        // Sample the actual composite under floating controls. Capturing just the
        // list makes the glass back button see through the opaque peek header.
        PullToOpenBrowserBox(
            enabled = controller.pullToOpenBrowser && !controller.sheetGesturesBlocked,
            topInset = statusBarInset,
            onOpen = controller.listener::onHeaderClick,
            onPullActiveChanged = { controller.browserPullActive = it },
            modifier = Modifier.fillMaxSize().onGloballyPositioned {
                statusBarArtwork?.viewportTop = it.positionInWindow().y
            }.commentsHazeSource(commentsHazeState),
        ) {
            // The story type is unknown on an uncached open. Keep the list at the same
            // composition location when it becomes an integrated browser story, otherwise
            // the header and row reveal animations are discarded with the old list.
            PullToRefreshBox(
                enabled = pullToRefreshEnabled && !controller.integratedWebView &&
                    !controller.pullToOpenBrowser,
                isRefreshing = controller.pullToRefreshInProgress &&
                    controller.commentsRefreshInProgress,
                state = pullToRefreshState,
                indicator = {
                    HarmonicPullToRefreshIndicator(
                        modifier = Modifier.align(Alignment.TopCenter),
                        isRefreshing = controller.pullToRefreshInProgress &&
                            controller.commentsRefreshInProgress,
                        state = pullToRefreshState,
                    )
                },
                onRefresh = {
                    controller.beginPullToRefresh()
                    controller.listener.onHeaderAction(CommentsHeaderAction.REFRESH)
                },
                modifier = Modifier.fillMaxSize(),
            ) {
                list()
                if (peekEnabled) CommentsPeekHeader(
                    state = peekHeader,
                    controller = controller,
                    topInset = statusBarInset,
                    reserveUpButtonInset = reserveUpButtonInset,
                    onClick = { controller.scrollToComment(0, 0, true) },
                )
            }
        }

        if (showNavigationControls) CommentNavigationControls(controller)

        if (showScrollbar && (controller.isSheetExpanded() || controller.sideBySideActive)) {
            CommentsScrollbar(
                state = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxSize()
                    .padding(start = contentInsetStart, end = contentInsetEnd),
            )
        }

        AnimatedVisibility(
            visible = searchTargetVisible,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(
                    end = contentInsetEnd + 16.dp,
                    bottom = bottomPadding,
                ),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            val scrollTopShape = RoundedCornerShape(16.dp)
            val scrollTopSurface = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
            ExtendedFloatingActionButton(
                onClick = {
                    if (smoothScroll) {
                        controller.scrollToComment(0)
                    } else {
                        controller.scrollToComment(0, 0, false)
                    }
                    controller.clearSearchScrollTopTarget()
                },
                icon = {
                    Icon(
                        painterResource(Res.drawable.ic_arrow_upward),
                        contentDescription = null,
                        tint = floatingButtonContentColor(),
                    )
                },
                text = {
                    Text(
                        "Scroll to top",
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                    )
                },
                modifier = Modifier
                    // A drag cancels the click and stays on the button, without moving
                    // either the comments list or its parent sheet.
                    .pointerInput(Unit) {
                        detectDragGestures { change, _ -> change.consume() }
                    }
                    .shadow(3.dp, scrollTopShape, clip = false)
                    .sharedHazeBackground(
                        glassAppearance = HazeGlassAppearance.FloatingButton,
                        hazeState = commentsHazeState,
                        surfaceColor = scrollTopSurface,
                        shape = scrollTopShape,
                    ),
                shape = scrollTopShape,
                containerColor = Color.Transparent,
                contentColor = floatingButtonContentColor(),
                // Keep the shadow present but constant. AnimatedVisibility owns the appearance
                // transition, so Material's interaction elevation cannot flash it on entry.
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 0.dp,
                    pressedElevation = 0.dp,
                    focusedElevation = 0.dp,
                    hoveredElevation = 0.dp,
                ),
            )
        }
    }

    if (controller.searchDialogVisible) searchDialog()
    actionOverlay()
}

/**
 * Persistent comment navigation chrome. Hosts with pane-level modal transforms can place this as
 * their later sibling so captured source content always travels underneath the controls.
 */
@Composable
fun BoxScope.CommentNavigationControls(
    controller: CommentsScreenController,
    modifier: Modifier = Modifier,
    modalScrimAlpha: Float = 0f,
    modalScrimActive: Boolean = modalScrimAlpha > 0f,
) {
    val settings = controller.displaySettings ?: return
    val density = LocalDensity.current
    val navigationBottom = WindowInsets.navigationBars
        .asPaddingValues()
        .calculateBottomPadding()
    AnimatedVisibility(
        visible = settings.showNavigationBar && controller.visibleComments.size > 1,
        modifier = modifier
            .align(Alignment.BottomCenter)
            .padding(
                start = with(density) { controller.contentInsetLeftPx.toDp() },
                end = with(density) { controller.contentInsetRightPx.toDp() },
                bottom = navigationBottom,
            ),
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        // Keep the shadow inside AnimatedVisibility's bounds while its layer fades in.
        Box(modifier = Modifier.padding(16.dp)) {
            CommentNavigationButtons(
                onPrevious = { controller.navigatePrevious(true, false) },
                onNext = { controller.navigateNext(true, false) },
                onFirst = {
                    controller.navigationRequest?.let(controller::consumeNavigationRequest)
                    controller.navigateFirst()
                },
                onLast = controller::navigateLast,
                modalScrimAlpha = modalScrimAlpha,
                modalScrimActive = modalScrimActive,
                onModalDismiss = controller::requestDismissModalOverlay,
            )
        }
    }
}

@Composable
private fun AlgoliaFallbackNotice() {
    val colors = MaterialTheme.colorScheme
    val containerColor = if (colors.surface.luminance() > colors.onSurface.luminance()) {
        colors.surfaceContainerHighest
    } else {
        colors.surfaceContainerHigh
    }
    Box(
        modifier = Modifier
            .commentsReadingWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.comments_algolia_fallback),
            color = colors.onSurfaceVariant,
            fontFamily = AppUiFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(containerColor)
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun CommentsScrollbar(state: LazyListState, modifier: Modifier = Modifier) {
    val indicator = state.scrollIndicatorState ?: return
    val bounded = remember(state, indicator) { CommentsScrollIndicator(indicator, state) }
    Box(modifier.harmonicScrollbar(bounded))
}

@Composable
fun EmptyCommentsScreen() {
    val repository = LocalHarmonicUiDependencies.current.settings
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val typography = rememberContentTypography(preferredFont = settings.story.font)
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.pageBackground),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            painterResource(Res.drawable.ic_newspaper),
            contentDescription = null,
            modifier = Modifier
                .padding(bottom = 6.dp)
                .size(48.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            "Open a story",
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = typography.family,
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

private fun findNavigationTarget(
    state: LazyListState,
    comments: List<PortableVisibleComment>,
    forward: Boolean,
    topLevelOnly: Boolean,
    topOffsetPx: Int,
): Int {
    if (comments.isEmpty()) return -1

    // The header is a separate LazyColumn item. Use the last comment whose top has reached the
    // navigation anchor as the current position; the first comment may be well below the header
    // while the header is still visible. This also keeps a preceding reply from becoming the
    // current target when a top-level comment is anchored just below the inset.
    val current = state.layoutInfo.visibleItemsInfo
        .asSequence()
        .filter { item ->
            item.index > 0 &&
                item.index - 1 in comments.indices &&
                item.offset <= topOffsetPx
        }
        .maxByOrNull { it.index }
        ?.index
        ?.minus(1)
        ?: -1
    val range = if (forward) {
        (current + 1)..comments.lastIndex
    } else {
        (current - 1 downTo 0)
    }
    for (index in range) {
        if (!topLevelOnly || comments[index].comment.depth == 0) return index
    }
    return if (forward) comments.lastIndex else -1
}

@Composable
internal fun CommentNavigationButtons(
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onFirst: () -> Unit,
    onLast: () -> Unit,
    modalScrimAlpha: Float = 0f,
    modalScrimActive: Boolean = modalScrimAlpha > 0f,
    onModalDismiss: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(28.dp)
    val navigationRipple = ripple(
        bounded = true,
        radius = 48.dp,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    val hazeState = currentCommentsHazeState()
    val surfaceColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
    // Keep the backdrop stable when a modal moves above or below the persistent controls.
    val backdropSelection = remember { HazeSourceSelection.Behind.where { it.zIndex <= 0f } }

    Box {
        Row(
            modifier = Modifier
                .shadow(if (usesGlass(GlassSurface.FloatingButtons)) 2.dp else 6.dp, shape, clip = false)
                .sharedHazeBackground(
                    glassAppearance = HazeGlassAppearance.FloatingButton,
                    hazeState = hazeState,
                    surfaceColor = surfaceColor,
                    shape = shape,
                    sourceSelection = backdropSelection,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(
                        topStart = 28.dp,
                        bottomStart = 28.dp,
                        topEnd = 12.dp,
                        bottomEnd = 12.dp,
                    ))
                    .combinedClickable(
                        interactionSource = null,
                        indication = navigationRipple,
                        onClick = onPrevious,
                        onLongClick = onFirst,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_keyboard_arrow_up_dark),
                    "Previous top-level comment",
                    tint = floatingButtonContentColor(),
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .consumeAllPointerGestures(),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_explore_dark),
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = floatingButtonContentColor(),
                )
            }
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(
                        topStart = 12.dp,
                        bottomStart = 12.dp,
                        topEnd = 28.dp,
                        bottomEnd = 28.dp,
                    ))
                    .combinedClickable(
                        interactionSource = null,
                        indication = navigationRipple,
                        onClick = onNext,
                        onLongClick = onLast,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_keyboard_arrow_down_dark),
                    "Next top-level comment",
                    tint = floatingButtonContentColor(),
                )
            }
        }
        ModalControlScrim(modalScrimAlpha, shape, modalScrimActive, onModalDismiss)
    }
}
