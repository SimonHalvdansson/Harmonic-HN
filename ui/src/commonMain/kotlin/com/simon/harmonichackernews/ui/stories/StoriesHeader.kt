@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.simon.harmonichackernews.ui.stories

import androidx.compose.runtime.SideEffect
import com.simon.harmonichackernews.presentation.StorySearchOption
import com.simon.harmonichackernews.resources.ic_file_download
import com.simon.harmonichackernews.ui.content.AnimatedMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.material3.IconButtonDefaults
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.ui.theme.menuBackground
import com.simon.harmonichackernews.presentation.NewStoriesFilter

import org.jetbrains.compose.resources.DrawableResource


import com.simon.harmonichackernews.resources.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.HarmonicTooltip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.derivedStateOf
import com.simon.harmonichackernews.ui.common.FeedPeekHeaderState
import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.settings.StoryListSelector
import com.simon.harmonichackernews.presentation.SavedItemFilter
import com.simon.harmonichackernews.presentation.StoriesMenuAction
import com.simon.harmonichackernews.ui.content.HarmonicDropdownMenu
import com.simon.harmonichackernews.ui.content.HarmonicMenuText
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.content.contentTween
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import kotlinx.coroutines.flow.first
import com.simon.harmonichackernews.ui.common.HarmonicFilterButtonColors
import com.simon.harmonichackernews.ui.common.HarmonicFilterButton

internal inline fun calculateStoriesHeaderCollapsePx(
    headerHeightPx: Int,
    firstVisibleItemIndex: Int,
    firstVisibleItemScrollOffset: Int,
    precedingItemHeightPx: (Int) -> Int,
): Int {
    if (headerHeightPx <= 0) return 0

    var collapsePx = firstVisibleItemScrollOffset.coerceAtLeast(0)
    var precedingIndex = 0
    while (precedingIndex < firstVisibleItemIndex && collapsePx < headerHeightPx) {
        collapsePx += precedingItemHeightPx(precedingIndex).coerceAtLeast(0)
        precedingIndex++
    }
    return collapsePx.coerceAtMost(headerHeightPx)
}

/** Hosts can provide a separate search control outside the scrolling header. */
internal val LocalStoriesSearchInHeader = staticCompositionLocalOf { true }
internal val LocalStoriesMoreMenuInHeader = staticCompositionLocalOf { true }
internal val LocalStoriesHeaderMenus = staticCompositionLocalOf<StoriesHeaderMenus?> { null }
internal class StoriesHeaderMenus {
    var typesExpanded by mutableStateOf(false)
    var moreExpanded by mutableStateOf(false)
}

@Composable
internal fun rememberStoriesHeaderMenus(controller: StoriesScreenController): StoriesHeaderMenus {
    val menus = remember(controller) { StoriesHeaderMenus() }
    LaunchedEffect(menus.typesExpanded, menus.moreExpanded) {
        controller.updateHeaderMenuVisibility(menus.typesExpanded || menus.moreExpanded)
    }
    LaunchedEffect(controller.headerMenuDismissRequestVersion) {
        if (controller.headerMenuDismissRequestVersion > 0) {
            menus.typesExpanded = false
            menus.moreExpanded = false
        }
    }
    DisposableEffect(controller) {
        onDispose { controller.updateHeaderMenuVisibility(false) }
    }
    return menus
}

internal fun frontpageHeaderTopSpacing(compact: Boolean) = if (compact) 8.dp else 28.dp
internal fun frontpageHeaderBottomSpacing(compact: Boolean) = if (compact) 4.dp else 8.dp
internal fun frontpageHeaderIdleStatusSpacing(compact: Boolean) = if (compact) 6.dp else 18.dp

@Composable
internal fun StoriesHeader(
    controller: StoriesScreenController,
    onTypeSelected: (Int) -> Unit,
    searchMode: Boolean,
    tapToUpdateExitProgress: () -> Float,
    suppressLastUpdated: Boolean,
    filterColors: HarmonicFilterButtonColors,
    showRefreshMenuItem: Boolean,
    showFailureStatus: Boolean,
    modifier: Modifier = Modifier,
    showWelcomeHint: Boolean = false,
    onDismissWelcomeHint: () -> Unit = {},
    collapsePx: () -> Int,
    remainingPx: () -> Int,
    peek: FeedPeekHeaderState,
    controlsScroll: Modifier,
) {
    val settings = controller.displaySettings ?: return
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val startInset = with(density) { controller.presentation.contentInsetStartPx.toDp() }
    val topSpacing = frontpageHeaderTopSpacing(settings.compactHeader)
    var controlsHeight by remember {
        mutableStateOf(56.dp)
    }
    val liftPx = with(density) { (topSpacing - 4.dp).toPx() }
    val compactSelector by remember(collapsePx, remainingPx, peek) {
        derivedStateOf { collapsePx() > 0 && remainingPx() <= peek.compactHeightPx }
    }
    val background = MaterialTheme.colorScheme.pageBackground
    Box(modifier.fillMaxWidth()) {
        StoriesHeaderContent(
            controller, onTypeSelected, searchMode, tapToUpdateExitProgress, suppressLastUpdated,
            filterColors, showFailureStatus, controlsHeight,
            Modifier.graphicsLayer {
                translationY = -collapsePx().toFloat()
                if (!searchMode && peek.compactHeightPx > 0f) {
                    val fadePx = minOf(16.dp.toPx(), size.height - peek.compactHeightPx).coerceAtLeast(1f)
                    alpha = ((remainingPx() - peek.compactHeightPx) / fadePx).coerceIn(0f, 1f)
                }
            },
        )
        if (!searchMode) {
            // Move the existing controls independently of the status and filter rows. Their menus
            // keep a single anchor as the floating controls meet the regular header at the top.
            Box(
                Modifier.fillMaxWidth().onSizeChanged { peek.compactHeightPx = it.height - liftPx }.graphicsLayer {
                    val remaining = remainingPx().toFloat()
                    val controlsBottom = maxOf(
                        size.height - collapsePx(),
                        minOf(peek.compactHeightPx, peek.bottomPx(remaining)),
                    )
                    translationY = controlsBottom - size.height
                }.then(controlsScroll).drawWithCache {
                    val fadeHeight = 16.dp.toPx()
                    val brush = Brush.verticalGradient(
                        colors = listOf(background, background.copy(alpha = 0f)),
                        startY = size.height,
                        endY = size.height + fadeHeight,
                    )
                    val edge = Offset(0f, size.height)
                    val fadeSize = Size(size.width, fadeHeight)
                    onDrawBehind {
                        drawRect(background)
                        val remaining = remainingPx().toFloat()
                        val alpha = ((peek.bottomPx(remaining) - remaining) / fadeHeight).coerceIn(0f, 1f)
                        if (alpha > 0f) drawRect(brush, topLeft = edge, size = fadeSize, alpha = alpha)
                    }
                }
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    .padding(top = topInset + topSpacing),
            ) {
                MainHeader(
                    controller, onTypeSelected, showRefreshMenuItem, showWelcomeHint, onDismissWelcomeHint,
                    modifier = Modifier.padding(
                        start = startInset + 16.dp, end = 16.dp,
                    ).onSizeChanged { controlsHeight = with(density) { it.height.toDp() } },
                    forceDropdown = compactSelector,
                )
            }
        }
    }
}

@Composable
private fun StoriesHeaderContent(
    controller: StoriesScreenController,
    onTypeSelected: (Int) -> Unit,
    searchMode: Boolean,
    tapToUpdateExitProgress: () -> Float,
    suppressLastUpdated: Boolean,
    filterColors: HarmonicFilterButtonColors,
    showFailureStatus: Boolean,
    controlsHeight: Dp,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val startInset = with(density) { controller.presentation.contentInsetStartPx.toDp() }
    val settings = controller.displaySettings ?: return
    val compact = settings.compactHeader
    val topSpacing = frontpageHeaderTopSpacing(compact)
    val bottomSpacing = frontpageHeaderBottomSpacing(compact)

    val sideStart = 16.dp + startInset
    val sideEnd = 16.dp
    // Status content grows over rows retained by animateItem during their exit fade. Only the
    // controls need an opaque surface; extending it behind the spinner wipes those rows away.
    Column(modifier = modifier.fillMaxWidth().padding(bottom = bottomSpacing)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.pageBackground)
                // Inset the viewport, so scrolling chips cannot pass beneath side system UI.
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                .padding(top = topInset + topSpacing),
        ) {
            if (searchMode) {
                SearchHeader(controller, sideStart, sideEnd)
            } else {
                Spacer(Modifier.height(controlsHeight))
                val current = controller.newStoriesFilter.takeIf { controller.canFilterNewStories && it.active }
                var retained by remember { mutableStateOf(current) }
                if (current != null) SideEffect { retained = current }
                AnimatedVisibility(
                    visible = current != null,
                    enter = expandVertically(tween(215), expandFrom = Alignment.Top) +
                        fadeIn(tween(125, delayMillis = 60)),
                    exit = shrinkVertically(tween(180), shrinkTowards = Alignment.Top) +
                        fadeOut(tween(90)),
                ) {
                    NewStoriesFilterIndicator(
                        filter = current ?: retained ?: NewStoriesFilter(),
                        onEdit = controller::showNewStoriesFilterDialog,
                        onClear = { controller.applyNewStoriesFilter(NewStoriesFilter()) },
                        modifier = Modifier.padding(start = sideStart + 12.dp, end = sideEnd, top = 4.dp, bottom = 4.dp),
                    )
                }
                AnimatedVisibility(settings.listSelector == StoryListSelector.CHIPS && !controller.presentation.cachedFallback) {
                    StoryTypeChips(
                        labels = controller.presentation.typeLabels,
                        selectedIndex = controller.presentation.selectedTypeIndex,
                        fontFamily = rememberContentTypography(
                            settings.font,
                            settings.storyTextSize,
                        ).family,
                        contentPadding = PaddingValues(start = sideStart, end = sideEnd),
                        onSelected = onTypeSelected,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }

            AnimatedVisibility(
                visible = !searchMode && controller.presentation.showSavedFilter,
                // Leave room for the entire chip outline before it becomes visible.
                enter = expandVertically(tween(230), expandFrom = Alignment.Top, clip = false) +
                    fadeIn(tween(110, delayMillis = 120)),
                exit = shrinkVertically(tween(140, delayMillis = 40), shrinkTowards = Alignment.Top, clip = false) +
                    fadeOut(tween(85)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = sideStart, top = 10.dp, end = sideEnd)
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    SavedFilterButton(
                        "Stories",
                        Res.drawable.ic_newspaper,
                        SavedItemFilter.STORIES,
                        0,
                        controller,
                        filterColors,
                        Modifier.weight(1f),
                    )
                    SavedFilterButton(
                        "All",
                        Res.drawable.ic_stacks,
                        SavedItemFilter.BOTH,
                        1,
                        controller,
                        filterColors,
                        Modifier.weight(1f),
                    )
                    SavedFilterButton(
                        "Comments",
                        Res.drawable.ic_comment,
                        SavedItemFilter.COMMENTS,
                        2,
                        controller,
                        filterColors,
                        Modifier.weight(1f),
                    )
                }
            }

            AnimatedVisibility(
                visible = !searchMode && controller.presentation.showFrontDate,
                enter = expandVertically(tween(235), expandFrom = Alignment.Top) +
                    fadeIn(tween(125, delayMillis = 60)),
                exit = shrinkVertically(tween(190), shrinkTowards = Alignment.Top) +
                    fadeOut(tween(90)),
            ) {
                val dateButtonColors = ButtonDefaults.filledTonalButtonColors()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = sideStart, top = 10.dp, end = sideEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = { controller.listener.onShiftFrontDate(-1) },
                        enabled = controller.presentation.frontPreviousEnabled,
                        colors = dateButtonColors,
                        elevation = null,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(painterResource(Res.drawable.ic_chevron_left), "Previous front page day")
                    }
                    Button(
                        onClick = controller.listener::onPickFrontDate,
                        colors = dateButtonColors,
                        elevation = null,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                            .height(56.dp),
                    ) {
                        Icon(painterResource(Res.drawable.ic_calendar_today), null)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            controller.presentation.frontDateLabel,
                            fontFamily = rememberContentTypography(settings.font).family,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                    Button(
                        onClick = { controller.listener.onShiftFrontDate(1) },
                        enabled = controller.presentation.frontNextEnabled,
                        colors = dateButtonColors,
                        elevation = null,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(56.dp),
                    ) {
                        Icon(painterResource(Res.drawable.ic_chevron_right), "Next front page day")
                    }
                }
            }

            val lastUpdated = controller.presentation.lastUpdatedText.takeIf { !searchMode }
            AnimatedContent(
                targetState = lastUpdated,
                contentKey = { it != null },
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
                transitionSpec = {
                    (fadeIn(tween(130, 40)) togetherWith fadeOut(tween(95)))
                        .using(SizeTransform { _, _ -> tween(185) })
                },
                label = "Last update visibility",
            ) { stamp ->
                if (stamp == null) {
                    Spacer(Modifier.height(frontpageHeaderIdleStatusSpacing(compact)))
                } else {
                    Text(
                        text = stamp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = sideStart, top = 4.dp, end = sideEnd)
                            .graphicsLayer {
                                val progress = tapToUpdateExitProgress()
                                alpha = if (suppressLastUpdated) {
                                    0f
                                } else {
                                    1f - progress
                                }
                                translationY = -8.dp.toPx() * progress
                            },
                        textAlign = TextAlign.Center,
                    )
                }
            }

            AnimatedVisibility(
                visible = !searchMode && controller.presentation.cacheProgressVisible,
                enter = expandVertically(tween(225), expandFrom = Alignment.Top) +
                    fadeIn(tween(140, delayMillis = 62)),
                exit = shrinkVertically(tween(195), shrinkTowards = Alignment.Top) +
                    fadeOut(tween(90)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = sideStart, top = 8.dp, end = sideEnd),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AnimatedContent(
                        targetState = controller.presentation.cacheProgressStatus,
                        transitionSpec = {
                            fadeIn(
                                tween(
                                    durationMillis = 120,
                                    delayMillis = 90,
                                    easing = StoriesEasing,
                                ),
                            ) togetherWith fadeOut(
                                tween(90, easing = StoriesEasing),
                            )
                        },
                        label = "story cache status",
                    ) { status ->
                        Text(
                            text = status,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = AppUiFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                    val targetProgress =
                        (controller.presentation.cacheProgress.toFloat() / controller.presentation.cacheProgressMax)
                            .coerceIn(0f, 1f)
                    val animatedProgress by animateFloatAsState(
                        targetValue = targetProgress,
                        animationSpec = tween(300, easing = StoriesEasing),
                        label = "story cache progress",
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

        }

        Box(Modifier.padding(start = sideStart, end = sideEnd)) {
            HeaderStatus(
                controller = controller,
                searchMode = searchMode,
                showFailure = showFailureStatus,
            )
        }
    }
}

@Composable
private fun MainHeader(
    controller: StoriesScreenController,
    onTypeSelected: (Int) -> Unit,
    showRefreshMenuItem: Boolean,
    showWelcomeHint: Boolean,
    onDismissWelcomeHint: () -> Unit,
    modifier: Modifier = Modifier,
    forceDropdown: Boolean = false,
) {
    val menus = LocalStoriesHeaderMenus.current ?: rememberStoriesHeaderMenus(controller)
    val settings = controller.displaySettings ?: return
    val cachedFallback = controller.presentation.cachedFallback
    FrontpageHeaderControls(
        settings = settings,
        title = if (cachedFallback) "Cached stories"
            else controller.presentation.typeLabels.getOrNull(controller.presentation.selectedTypeIndex)?.let {
                if (it == StoryType.FRONT.label) StoryType.FRONT.menuLabel else it
            } ?: "Stories",
        typeLabels = controller.presentation.typeLabels,
        selectedTypeIndex = if (cachedFallback) -1 else controller.presentation.selectedTypeIndex,
        menus = menus,
        onTypeSelected = onTypeSelected,
        showRefreshMenuItem = showRefreshMenuItem,
        refreshing = controller.presentation.refreshing,
        onOpenFilters = if (controller.canFilterNewStories && !controller.newStoriesFilter.active) {
            controller::showNewStoriesFilterDialog
        } else null,
        onSearch = controller.listener::onOpenSearch,
        onRefresh = controller::refresh,
        modifier = modifier,
        forceDropdown = forceDropdown || cachedFallback,
        moreMenu = { showRefresh, showSearch ->
            StoriesMoreMenuControl(
                controller = controller,
                menus = menus,
                showRefreshItem = showRefresh,
                showSearchItem = showSearch,
                showWelcomeHint = showWelcomeHint,
                onDismissWelcomeHint = onDismissWelcomeHint,
            )
        },
    )
}

/** The live frontpage and its settings preview share title sizing, selectors and control spacing. */
@Composable
internal fun FrontpageHeaderControls(
    settings: com.simon.harmonichackernews.presentation.StoryDisplaySettings,
    title: String,
    typeLabels: List<String>,
    selectedTypeIndex: Int,
    menus: StoriesHeaderMenus,
    onTypeSelected: (Int) -> Unit,
    showRefreshMenuItem: Boolean = false,
    refreshing: Boolean = false,
    onSearch: () -> Unit = {},
    onOpenFilters: (() -> Unit)? = null,
    onRefresh: () -> Unit = {},
    modifier: Modifier = Modifier,
    forceDropdown: Boolean = false,
    moreMenu: @Composable (showRefresh: Boolean, showSearch: Boolean) -> Unit,
) {
    DisposableEffect(menus) {
        onDispose { menus.typesExpanded = false }
    }
    val typography = rememberContentTypography(settings.font, settings.storyTextSize)
    val useDropdown = forceDropdown || settings.listSelector == StoryListSelector.DROPDOWN
    LaunchedEffect(useDropdown) {
        if (!useDropdown) menus.typesExpanded = false
    }
    val density = LocalDensity.current
    val searchInHeader = LocalStoriesSearchInHeader.current
    val moreInHeader = LocalStoriesMoreMenuInHeader.current
    val textMeasurer = rememberTextMeasurer()
    val iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    BoxWithConstraints(modifier.fillMaxWidth().height(56.dp).testTag("stories-header-controls")) {
        val preferredSize = typography.storiesDropdownSelectedSize
        val minimumSize = preferredSize * 0.65f
        val titleWidth = with(density) {
            textMeasurer.measure(
                title,
                TextStyle(
                    fontFamily = typography.family,
                    fontWeight = FontWeight.Bold,
                    fontSize = preferredSize.dp.toSp(),
                    letterSpacing = 0.sp,
                ),
                softWrap = false,
            ).size.width.toDp().value
        }
        // Leave a pixel-rounding margin, and use the same tracking for measuring and drawing.
        val showRefreshButton = showRefreshMenuItem &&
            maxWidth.value >= titleWidth + 24f + 32f +
                (1 + (if (searchInHeader) 1 else 0) + (if (moreInHeader) 1 else 0)) * 48f
        val hasFilterSpace = onOpenFilters != null && !showRefreshButton &&
            maxWidth.value >= titleWidth * .85f + 56f +
                (1 + (if (searchInHeader) 1 else 0) + (if (moreInHeader) 1 else 0)) * 48f
        val sizing = storyHeaderSizing(
            maxWidth.value - (if (showRefreshButton || hasFilterSpace) 48f else 0f),
            titleWidth + 1f,
            minimumSize / preferredSize,
            searchInHeader = searchInHeader,
            moreInHeader = moreInHeader,
        )
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier
                        // Grow the hit/ripple bounds around the existing text origin.
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .offset(x = (-4).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .then(
                            if (useDropdown) Modifier.combinedClickable(
                                role = androidx.compose.ui.semantics.Role.Button,
                                onClickLabel = "Choose story list",
                                onClick = { menus.typesExpanded = true },
                                onLongClick = null,
                            ) else Modifier,
                        )
                        .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AnimatedContent(
                        targetState = title to selectedTypeIndex,
                        contentKey = { it.first },
                        modifier = Modifier.weight(1f, fill = false),
                        contentAlignment = Alignment.CenterStart,
                        transitionSpec = {
                            val direction = when {
                                targetState.second > initialState.second -> 1
                                targetState.second < initialState.second -> -1
                                else -> 0
                            }
                            val travel = with(density) { 8.dp.roundToPx() } * direction
                            val enter = fadeIn(tween(120, delayMillis = 310, easing = LinearEasing)) +
                                slideInVertically(
                                    tween(120, delayMillis = 310, easing = FastOutSlowInEasing),
                                    initialOffsetY = { travel },
                                )
                            val exit = fadeOut(tween(90, easing = LinearEasing)) +
                                slideOutVertically(
                                    tween(90, easing = FastOutSlowInEasing),
                                    targetOffsetY = { -travel },
                                )
                            (enter togetherWith exit)
                                .using(SizeTransform(clip = false) { _, _ ->
                                    tween(220, delayMillis = 90, easing = FastOutSlowInEasing)
                                })
                        },
                        label = "story section title",
                    ) { (visibleTitle, _) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = visibleTitle,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = typography.family,
                                fontWeight = FontWeight.Bold,
                                fontSize = with(density) {
                                    (preferredSize * sizing.textScale).dp.toSp()
                                },
                                letterSpacing = 0.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
                            )
                            Spacer(Modifier.width(sizing.arrowGap.dp))
                        }
                    }
                    AnimatedVisibility(
                        visible = useDropdown,
                        enter = fadeIn(tween(160, easing = LinearEasing)),
                        exit = fadeOut(tween(160, easing = LinearEasing)),
                    ) {
                        Icon(
                            painterResource(Res.drawable.ic_keyboard_arrow_down),
                            contentDescription = "Choose story list",
                            modifier = Modifier.size(24.dp),
                            tint = iconColor,
                        )
                    }
                }
                StoryTypeDropdownMenu(
                    expanded = useDropdown && menus.typesExpanded,
                    onDismiss = { menus.typesExpanded = false },
                    types = typeLabels.map(StoryType::fromLabel),
                    selectedType = typeLabels.getOrNull(selectedTypeIndex)?.let(StoryType::fromLabel),
                    fontFamily = typography.family,
                    fontSize = typography.storiesDropdownItemSize.sp,
                    onSelected = { type ->
                        menus.typesExpanded = false
                        onTypeSelected(typeLabels.indexOf(type.label))
                    },
                )
            }
            AnimatedVisibility(
                visible = hasFilterSpace,
                enter = expandHorizontally(tween(175), expandFrom = Alignment.End) + fadeIn(tween(100, 65)),
                exit = shrinkHorizontally(tween(160), shrinkTowards = Alignment.End) + fadeOut(tween(75)),
            ) {
                HarmonicTooltip("Filter stories") {
                    IconButton(onClick = { onOpenFilters?.invoke() }, enabled = hasFilterSpace) {
                        Icon(painterResource(Res.drawable.ic_filter_list), "Filter stories", tint = iconColor)
                    }
                }
            }
            if (searchInHeader && !sizing.searchInMenu) HarmonicTooltip("Search") {
                IconButton(
                    onClick = onSearch,
                ) {
                    Icon(
                        painterResource(Res.drawable.ic_search),
                        "Search",
                        tint = iconColor,
                    )
                }
            }
            AnimatedVisibility(
                visible = showRefreshButton,
                enter = expandHorizontally(tween(200), expandFrom = Alignment.End) + fadeIn(tween(150)),
                exit = shrinkHorizontally(tween(200), shrinkTowards = Alignment.End) + fadeOut(tween(100)),
            ) {
                HarmonicTooltip("Refresh") {
                    IconButton(onClick = onRefresh, enabled = !refreshing) {
                        Icon(painterResource(Res.drawable.ic_refresh), "Refresh",
                            tint = iconColor)
                    }
                }
            }
            if (moreInHeader) {
                moreMenu(showRefreshMenuItem && !showRefreshButton, searchInHeader && sizing.searchInMenu)
            }
        }
    }
}

@Composable
internal fun StoriesMoreMenuControl(
    controller: StoriesScreenController,
    menus: StoriesHeaderMenus,
    showRefreshItem: Boolean = false,
    showSearchItem: Boolean = false,
    showWelcomeHint: Boolean = false,
    onDismissWelcomeHint: () -> Unit = {},
    buttonModifier: Modifier = Modifier,
) {
    DisposableEffect(menus) {
        onDispose { menus.moreExpanded = false }
    }
    Box {
        StoriesMenuWelcomeHint(showWelcomeHint, onDismissWelcomeHint) { highlighted ->
            val highlight by animateColorAsState(
                MaterialTheme.colorScheme.primary.copy(alpha = if (highlighted) .12f else 0f),
                animationSpec = contentTween(),
                label = "welcome menu highlight",
            )
            IconButton(
                onClick = {
                    onDismissWelcomeHint()
                    menus.moreExpanded = true
                },
                modifier = buttonModifier,
                colors = IconButtonDefaults.iconButtonColors(containerColor = highlight),
            ) {
                Icon(
                    painterResource(Res.drawable.ic_more_vert),
                    "More options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        StoriesMoreMenu(
            controller = controller,
            expanded = menus.moreExpanded,
            showRefreshItem = showRefreshItem,
            showSearchItem = showSearchItem,
            dismiss = { menus.moreExpanded = false },
        )
    }
}

@Composable
private fun SearchHeader(
    controller: StoriesScreenController,
    sideStart: androidx.compose.ui.unit.Dp,
    sideEnd: androidx.compose.ui.unit.Dp,
) {
    val colors = MaterialTheme.colorScheme
    StorySearchHeader(
        state = StorySearchPresentationState(
            active = controller.searching,
            draft = controller.searchDraft,
            suppressAutoFocus = controller.suppressSearchAutoFocus,
            sortLabel = controller.presentation.searchSortLabel,
            dateLabel = controller.presentation.searchDateLabel,
            pointsLabel = controller.presentation.searchPointsLabel,
            commentsLabel = controller.presentation.searchCommentsLabel,
            sortLabels = controller.presentation.searchSortLabels,
            dateLabels = controller.presentation.searchDateLabels,
            pointsLabels = controller.presentation.searchPointsLabels,
            commentsLabels = controller.presentation.searchCommentsLabels,
            source = controller.presentation.searchSource,
        ),
        sideStart = sideStart,
        sideEnd = sideEnd,
        iconColor = colors.onSurfaceVariant,
        menuColor = colors.menuBackground,
        menuTextColor = colors.onSurface,
        fontFamily = AppUiFontFamily,
        onDraftChanged = controller::updateSearchDraft,
        onSearch = { query ->
            controller.finishPullToRefresh()
            controller.listener.onSearch(query)
        },
        onClose = controller.listener::onCloseSearch,
        consumeFocusRequest = controller.listener::consumeSearchFocusRequest,
        onOptionSelected = controller.listener::onSearchOption,
        onApplyFilters = controller.listener::onApplySearchFilters,
    )
}

@Composable
private fun StoriesMoreMenu(
    controller: StoriesScreenController,
    expanded: Boolean,
    showRefreshItem: Boolean,
    showSearchItem: Boolean,
    dismiss: () -> Unit,
) {
    HarmonicDropdownMenu(
        expanded = expanded,
        onDismiss = dismiss,
        modifier = Modifier.width(196.dp),
    ) {
        if (showSearchItem) {
            DropdownMenuItem(
                text = { HarmonicMenuText("Search") },
                leadingIcon = { StoriesMenuIcon(Res.drawable.ic_search) },
                onClick = {
                    dismiss()
                    controller.listener.onOpenSearch()
                },
            )
        }
        if (controller.canFilterNewStories) {
            DropdownMenuItem(
                text = { HarmonicMenuText("Filter stories") },
                leadingIcon = { StoriesMenuIcon(Res.drawable.ic_filter_list) },
                onClick = {
                    dismiss()
                    controller.showNewStoriesFilterDialog()
                },
            )
        }
        if (showRefreshItem) {
            DropdownMenuItem(
                text = { HarmonicMenuText("Refresh") },
                leadingIcon = { StoriesMenuIcon(Res.drawable.ic_refresh) },
                onClick = {
                    dismiss()
                    controller.refresh()
                },
            )
        }
        AnimatedMenuItem(visible = controller.presentation.loggedIn) {
            Column {
                MoreItem("Profile", StoriesMenuAction.PROFILE, controller, dismiss)
                MoreItem("Submit", StoriesMenuAction.SUBMIT, controller, dismiss)
            }
        }
        MoreItem(if (controller.presentation.loggedIn) "Log out" else "Log in", StoriesMenuAction.ACCOUNT, controller, dismiss)
        AnimatedMenuItem(visible = controller.presentation.canCache) {
            MoreItem("Download stories", StoriesMenuAction.CACHE, controller, dismiss)
        }
        AnimatedMenuItem(visible = controller.presentation.canClearHistory) {
            MoreItem("Clear history", StoriesMenuAction.CLEAR_HISTORY, controller, dismiss)
        }
        MoreItem("Settings", StoriesMenuAction.SETTINGS, controller, dismiss)
    }
}

@Composable
private fun MoreItem(
    label: String,
    action: StoriesMenuAction,
    controller: StoriesScreenController,
    dismiss: () -> Unit,
) {
    DropdownMenuItem(
        text = { HarmonicMenuText(label) },
        leadingIcon = {
            StoriesMenuIcon(when (action) {
                StoriesMenuAction.PROFILE -> Res.drawable.ic_account_circle
                StoriesMenuAction.SUBMIT -> Res.drawable.ic_send
                StoriesMenuAction.ACCOUNT -> if (controller.presentation.loggedIn) Res.drawable.ic_logout else Res.drawable.ic_login
                StoriesMenuAction.CACHE -> Res.drawable.ic_file_download
                StoriesMenuAction.CLEAR_HISTORY -> Res.drawable.ic_history
                StoriesMenuAction.SETTINGS -> Res.drawable.ic_settings
            })
        },
        onClick = {
            dismiss()
            controller.listener.onMoreAction(action)
        },
    )
}

@Composable
private fun StoriesMenuIcon(icon: DrawableResource) {
    Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SavedFilterButton(
    label: String,
    icon: DrawableResource,
    value: SavedItemFilter,
    position: Int,
    controller: StoriesScreenController,
    colors: HarmonicFilterButtonColors,
    modifier: Modifier,
) {
    HarmonicFilterButton(
        label = label,
        selected = controller.presentation.savedFilter == value,
        onClick = { controller.listener.onSavedFilterSelected(value) },
        position = position,
        colors = colors,
        modifier = modifier,
        icon = icon,
    )
}

@Composable
internal fun HeaderStatus(
    controller: StoriesScreenController,
    searchMode: Boolean,
    centerFailure: Boolean = false,
    showFailure: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(
        visible = !centerFailure && !searchMode && controller.presentation.showEmptyFeed,
        enter = expandVertically(tween(210), expandFrom = Alignment.Top) +
            fadeIn(tween(128, delayMillis = 104)),
        exit = shrinkVertically(tween(115), shrinkTowards = Alignment.Top) +
            fadeOut(tween(52)),
    ) {
        val filtered = controller.canFilterNewStories && controller.newStoriesFilter.active
        val downloads = controller.presentation.isDownloads
        if (downloads) {
            EmptyState(
                text = "No downloads",
                hint = "In a feed, open the menu and tap Download stories. Recent discussions also appear here for seven days.",
                icon = Res.drawable.ic_file_download,
                color = colors.onSurface,
                fontFamily = AppUiFontFamily,
                large = true,
            )
        } else Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 24.dp)) {
            Text(
                when {
                    filtered -> "No stories match these filters"
                    else -> "No stories to show"
                },
                color = colors.onSurface, fontFamily = AppUiFontFamily,
            )
            if (filtered) {
                Text(
                    "Try lower minimums or clear the filters.",
                    color = colors.onSurfaceVariant, fontFamily = AppUiFontFamily,
                )
            }
            if (filtered) {
                androidx.compose.material3.TextButton(onClick = { controller.applyNewStoriesFilter(NewStoriesFilter()) }) {
                    Text("Clear filters")
                }
            }
        }
    }
    StoryListStatus(
        state = StoryListStatusState(
            loading = !centerFailure && controller.presentation.loading && !controller.isPullRefreshing(searchMode),
            loadingFailed = controller.presentation.loadingFailed,
            serverError = controller.presentation.loadingFailedServerError,
            failureMessage = controller.presentation.loadingFailedMessage,
            showCachedAction = controller.presentation.showCachedAction,
            showEmptySavedList = !centerFailure && controller.presentation.showEmptySavedList,
            emptySavedListText = controller.presentation.emptySavedListText,
            emptySavedListHint = controller.presentation.emptySavedListHint,
            emptySavedListIcon = controller.presentation.emptySavedListIcon,
            showEmptySearch = !centerFailure && controller.presentation.showEmptySearch,
        ),
        searchMode = searchMode,
        normalColor = colors.onSurface,
        disabledColor = colors.onSurfaceVariant,
        fontFamily = AppUiFontFamily,
        loadingIndicator = { HarmonicLoadingIndicator(Modifier.size(48.dp)) },
        centerFailure = centerFailure,
        showFailure = showFailure,
        onRetry = controller::refresh,
        onShowCached = controller.listener::onShowCached,
        searchFilterCount = if (!searchMode) 0 else with(controller.presentation) {
            (if (searchDateLabel != searchDateLabels.firstOrNull()) 1 else 0) +
                (if (searchPointsLabel != searchPointsLabels.firstOrNull()) 1 else 0) +
                (if (searchCommentsLabel != searchCommentsLabels.firstOrNull()) 1 else 0)
        },
        clearSearchFilters = { controller.listener.onSearchOption(StorySearchOption.CLEAR_FILTERS, 0) },
    )
}

internal data class StoryHeaderSizing(val textScale: Float, val arrowGap: Float, val searchInMenu: Boolean)

/** Prefer a 20dp caret gap, reducing it before shrinking the title or moving Search. */
internal fun storyHeaderSizing(
    width: Float,
    titleWidth: Float,
    minimumScale: Float,
    searchInHeader: Boolean = true,
    moreInHeader: Boolean = true,
): StoryHeaderSizing {
    // Title padding, dropdown arrow, More, and an optional Search action.
    val fixedWidth = 12f + 24f + (if (moreInHeader) 48f else 0f) +
        if (searchInHeader) 48f else 0f
    val minimumGap = 4f
    val minimum = minimumScale.coerceIn(0f, 1f)
    val searchInMenu = searchInHeader && titleWidth * minimum + fixedWidth + minimumGap > width
    val available = (width - fixedWidth + if (searchInMenu) 48f else 0f).coerceAtLeast(0f)
    val scale = if (titleWidth > 0f) ((available - minimumGap) / titleWidth).coerceIn(minimum, 1f) else 1f
    val gap = (available - titleWidth * scale).coerceIn(minimumGap, 20f)
    return StoryHeaderSizing(scale, gap, searchInMenu)
}
