@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.simon.harmonichackernews.ui.content

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_arrow_drop_up
import com.simon.harmonichackernews.resources.ic_comment
import com.simon.harmonichackernews.resources.ic_comment_filled
import com.simon.harmonichackernews.ui.common.onSecondaryClick
import com.simon.harmonichackernews.ui.navigation.storyOpeningLayer
import com.simon.harmonichackernews.ui.theme.HarmonicRipple
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

internal val MediumPreviewImageMinimumHeight = 104.dp

// Photos need more contrast than the solid surface under the other comment buttons.
private val MediumImageRippleAlpha = RippleAlpha(
    draggedAlpha = 0.16f,
    focusedAlpha = 0.10f,
    hoveredAlpha = 0.08f,
    pressedAlpha = 0.16f,
)

@Composable
private fun Modifier.sharedStoryPreviewImage(
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedContentKey: Any?,
): Modifier = if (
    sharedTransitionScope != null &&
    animatedVisibilityScope != null &&
    sharedContentKey != null
) {
    with(sharedTransitionScope) {
        this@sharedStoryPreviewImage.sharedElement(
            sharedContentState = rememberSharedContentState(sharedContentKey),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = BoundsTransform { _, _ -> contentTween() },
        )
    }
} else {
    this
}

private fun Modifier.renderOverSharedStoryPreviewImage(
    sharedTransitionScope: SharedTransitionScope?,
): Modifier = if (sharedTransitionScope != null) {
    with(sharedTransitionScope) {
        this@renderOverSharedStoryPreviewImage.renderInSharedTransitionScopeOverlay(
            zIndexInOverlay = 1f,
        )
    }
} else {
    this
}

@Composable
internal fun StoryMediumPreviewRail(
    model: StoryRowModel,
    style: StoryRowStyle,
    typography: ContentTypography,
    hasPreview: Boolean,
    dimAlpha: Float,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?,
    onPreviewLoadFailed: () -> Unit,
    onPreviewLoadSuccess: () -> Unit,
    tintBaseColorArgb: Int,
    paletteTintConfigKey: String,
    extractPreviewTint: Boolean,
    onPreviewTintExtracted: (Int) -> Unit,
    capturePreviewSource: Boolean,
    itemGeometry: StoryRowGeometry,
    animateChanges: Boolean,
    sourceAccessoryAlpha: Float,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedContentKey: Any?,
    modifier: Modifier = Modifier,
    placementAnimation: StoryRowPlacementAnimation? = null,
) {
    val nativePillMotion = placementAnimation == null || placementAnimation.visibility?.metadataAnimating == true
    val pillEnter = if (nativePillMotion) fadeIn(contentTween()) + expandHorizontally(contentTween()) else EnterTransition.None
    val pillExit = if (nativePillMotion) fadeOut(contentTween()) + shrinkHorizontally(contentTween()) else ExitTransition.None
    val hazeState = if (hasPreview) rememberHazeState() else null
    val showPoints = style.showPoints && !style.compact
    val showCommentPill = style.showCommentCount && !style.compact
    val showCommentText = showCommentPill
    val borderlessImage = hasPreview && style.borderlessLargeImage
    val imageVerticalInset = if (animateChanges) {
        val animatedInset by animateDpAsState(
            targetValue = if (borderlessImage) 0.dp else 8.dp,
            animationSpec = contentTween(),
            label = "medium story image vertical inset",
        )
        animatedInset
    } else if (borderlessImage) {
        0.dp
    } else {
        8.dp
    }
    val imageEndInset = if (animateChanges) {
        val animatedInset by animateDpAsState(
            targetValue = if (borderlessImage) 0.dp else 8.dp,
            animationSpec = contentTween(),
            label = "medium story image end inset",
        )
        animatedInset
    } else if (borderlessImage) {
        0.dp
    } else {
        8.dp
    }
    val imageHeight = if (animateChanges) {
        val animatedHeight by animateDpAsState(
            targetValue = if (borderlessImage) MediumPreviewImageMinimumHeight else style.mediumPreviewImageHeight,
            animationSpec = contentTween(),
            label = "medium story image height",
        )
        animatedHeight
    } else if (borderlessImage) {
        MediumPreviewImageMinimumHeight
    } else {
        style.mediumPreviewImageHeight
    }
    val imageStartRadius = if (animateChanges) {
        val animatedRadius by animateDpAsState(
            targetValue = if (borderlessImage) 0.dp else 10.dp,
            animationSpec = contentTween(),
            label = "medium story image start radius",
        )
        animatedRadius
    } else if (borderlessImage) {
        0.dp
    } else {
        10.dp
    }
    val imageEndRadius = if (animateChanges) {
        val animatedRadius by animateDpAsState(
            targetValue = if (borderlessImage) 8.dp else 10.dp,
            animationSpec = contentTween(),
            label = "medium story image end radius",
        )
        animatedRadius
    } else if (borderlessImage) {
        8.dp
    } else {
        10.dp
    }
    val railPadding = when {
        hasPreview -> PaddingValues(
            start = 4.dp,
            top = imageVerticalInset * style.spacingScale,
            end = imageEndInset,
            bottom = imageVerticalInset * style.spacingScale,
        )
        showPoints || showCommentPill ->
            PaddingValues(start = 4.dp, top = 4.dp, end = 12.dp, bottom = 4.dp)
        else -> PaddingValues(0.dp)
    }
    val pointsDescription = "${model.points} ${if (model.points == 1) "point" else "points"}"
    val commentsDescription =
        "${model.commentCount} ${if (model.commentCount == 1) "comment" else "comments"}" +
            if (style.commented) ", you commented" else ""
    val commentIcon = if (style.commented) Res.drawable.ic_comment_filled else Res.drawable.ic_comment

    Box(
        modifier = modifier.testTag("story-medium-preview")
            .then(if (hasPreview) Modifier.fillMaxSize() else Modifier.fillMaxHeight())
            .then(
                if (!hasPreview) Modifier.combinedClickable(
                    enabled = onClick != null,
                    onClickLabel = "Open comments",
                    onLongClick = onLongClick,
                    onClick = { onClick?.invoke() },
                ).onSecondaryClick { onLongClick?.invoke() } else Modifier,
            )
            .padding(railPadding),
        contentAlignment = if (hasPreview) Alignment.Center else Alignment.CenterEnd,
    ) {
        if (hasPreview && hazeState != null) {
            Box(
                modifier = Modifier
                    .testTag("story-medium-preview-image")
                    .fillMaxWidth()
                    .height(imageHeight)
                    .storyOpeningLayer(itemGeometry.opening?.sourceImage)
                    .then(if (placementAnimation == null) Modifier.clip(
                        RoundedCornerShape(
                            topStart = imageStartRadius,
                            topEnd = imageEndRadius,
                            bottomEnd = imageEndRadius,
                            bottomStart = imageStartRadius,
                        ),
                    ) else Modifier)
                    .combinedClickable(
                        interactionSource = null,
                        indication = HarmonicRipple(LocalContentColor.current, MediumImageRippleAlpha),
                        enabled = onClick != null,
                        onClickLabel = "Open comments",
                        onLongClick = onLongClick,
                        onClick = { onClick?.invoke() },
                    ).onSecondaryClick { onLongClick?.invoke() },
            ) {
                StoryPreviewImage(
                    model = model,
                    placementAnimation = placementAnimation,
                    cornerRadius = imageStartRadius,
                    endCornerRadius = imageEndRadius,
                    modifier = Modifier
                        .sharedStoryPreviewImage(
                            sharedTransitionScope = sharedTransitionScope,
                            animatedVisibilityScope = animatedVisibilityScope,
                            sharedContentKey = sharedContentKey,
                        )
                        .fillMaxSize()
                        .then(if (placementAnimation == null) Modifier.clip(
                            RoundedCornerShape(
                                topStart = imageStartRadius,
                                topEnd = imageEndRadius,
                                bottomEnd = imageEndRadius,
                                bottomStart = imageStartRadius,
                            ),
                        ) else Modifier)
                        .hazeSource(hazeState)
                        .captureStoryPreviewElement(
                            enabled = capturePreviewSource,
                            onPositioned = { itemGeometry.smallImageCoordinates = it },
                            onLayerChanged = { itemGeometry.smallImageLayer = it },
                        )
                        .graphicsLayer(alpha = dimAlpha),
                    onLoadFailed = onPreviewLoadFailed,
                    onLoadSuccess = onPreviewLoadSuccess,
                    tintBaseColorArgb = tintBaseColorArgb,
                    paletteTintConfigKey = paletteTintConfigKey,
                    extractTint = extractPreviewTint,
                    onTintExtracted = onPreviewTintExtracted,
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        // Keep the outgoing pills intact while the image rail narrows.
                        // Their short fade completes before the image reaches small size.
                        .wrapContentWidth(Alignment.End, unbounded = true)
                        .storySettingsAlpha(placementAnimation, "preview-image")
                        .renderOverSharedStoryPreviewImage(sharedTransitionScope)
                        .captureStoryPreviewElement(
                            enabled = capturePreviewSource,
                            onPositioned = { itemGeometry.commentsCoordinates = it },
                            onLayerChanged = { itemGeometry.commentsLayer = it },
                        )
                        .graphicsLayer {
                            alpha = sourceAccessoryAlpha * (itemGeometry.opening?.sourceMetricsAlpha ?: 1f)
                        },
                    horizontalArrangement = Arrangement.Start,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StoryVisibility(
                        visible = showPoints,
                        animate = animateChanges || placementAnimation != null,
                        enter = pillEnter,
                        exit = pillExit,
                    ) {
                        StoryRowMovingContent(placementAnimation, "points") { StoryMetricPill(
                            animateSize = placementAnimation == null,
                            icon = Res.drawable.ic_arrow_drop_up,
                            text = compactStoryMetric(model.points),
                            contentDescription = pointsDescription,
                            typography = typography,
                            dimAlpha = dimAlpha,
                            hazeState = hazeState,
                            iconSize = 24.dp,
                            iconSlotWidth = 14.dp,
                            iconScale = 1.35f,
                            startPadding = 2.dp,
                            endPadding = 10.dp,
                            iconTextSpacing = 0.dp,
                        ) }
                    }
                    StoryVisibility(
                        visible = showPoints && showCommentPill,
                        animate = animateChanges || placementAnimation != null,
                        enter = if (nativePillMotion) expandHorizontally(contentTween()) else EnterTransition.None,
                        exit = if (nativePillMotion) shrinkHorizontally(contentTween()) else ExitTransition.None,
                    ) {
                        Box(Modifier.width(4.dp))
                    }
                    StoryVisibility(
                        visible = showCommentPill,
                        animate = animateChanges || placementAnimation != null,
                        enter = pillEnter,
                        exit = pillExit,
                    ) {
                        StoryRowMovingContent(placementAnimation, "comments") { StoryMetricPill(
                            animateSize = placementAnimation == null,
                            modifier = Modifier.storySettingsAlpha(placementAnimation, "comment-count"),
                            icon = commentIcon,
                            text = model.commentCount
                                .takeIf { showCommentText }
                                ?.let(::compactStoryMetric),
                            contentDescription = if (showCommentText) {
                                commentsDescription
                            } else {
                                if (style.commented) "Comments, you commented" else "Comments"
                            },
                            typography = typography,
                            dimAlpha = dimAlpha,
                            hazeState = hazeState,
                            iconSize = 12.dp,
                            highlighted = style.commented,
                        ) }
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .captureStoryPreviewElement(
                        enabled = capturePreviewSource,
                        onPositioned = { itemGeometry.commentsCoordinates = it },
                        onLayerChanged = { itemGeometry.commentsLayer = it },
                    )
                    .graphicsLayer(alpha = sourceAccessoryAlpha),
                horizontalArrangement = Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StoryVisibility(
                    visible = showPoints,
                    animate = animateChanges || placementAnimation != null,
                    enter = pillEnter,
                    exit = pillExit,
                ) {
                    StoryRowMovingContent(placementAnimation, "points") { StoryMetricPill(
                        animateSize = placementAnimation == null,
                        icon = Res.drawable.ic_arrow_drop_up,
                        text = compactStoryMetric(model.points),
                        contentDescription = pointsDescription,
                        typography = typography,
                        dimAlpha = dimAlpha,
                        iconSize = 24.dp,
                        iconSlotWidth = 14.dp,
                        iconScale = 1.35f,
                        startPadding = 2.dp,
                        endPadding = 10.dp,
                        iconTextSpacing = 0.dp,
                    ) }
                }
                StoryVisibility(
                    visible = showPoints && showCommentPill,
                    animate = animateChanges || placementAnimation != null,
                    enter = if (nativePillMotion) expandHorizontally(contentTween()) else EnterTransition.None,
                    exit = if (nativePillMotion) shrinkHorizontally(contentTween()) else ExitTransition.None,
                ) {
                    Box(Modifier.width(4.dp))
                }
                StoryVisibility(
                    visible = showCommentPill,
                    animate = animateChanges || placementAnimation != null,
                    enter = pillEnter,
                    exit = pillExit,
                ) {
                    StoryRowMovingContent(placementAnimation, "comments") { StoryMetricPill(
                        animateSize = placementAnimation == null,
                        modifier = Modifier.storySettingsAlpha(placementAnimation, "comment-count"),
                        icon = commentIcon,
                        text = model.commentCount
                            .takeIf { showCommentText }
                            ?.let(::compactStoryMetric),
                        contentDescription = if (showCommentText) {
                            commentsDescription
                        } else {
                            if (style.commented) "Comments, you commented" else "Comments"
                        },
                        typography = typography,
                        dimAlpha = dimAlpha,
                        iconSize = 12.dp,
                        highlighted = style.commented,
                    ) }
                }
            }
        }
    }
}

@Composable
internal fun StorySmallPreviewImage(
    model: StoryRowModel,
    dimAlpha: Float,
    onPreviewLoadFailed: () -> Unit,
    onPreviewLoadSuccess: () -> Unit,
    tintBaseColorArgb: Int,
    paletteTintConfigKey: String,
    extractPreviewTint: Boolean,
    onPreviewTintExtracted: (Int) -> Unit,
    capturePreviewSource: Boolean,
    itemGeometry: StoryRowGeometry,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
    sharedContentKey: Any?,
    modifier: Modifier = Modifier,
    placementAnimation: StoryRowPlacementAnimation? = null,
) {
    Box(
        modifier = modifier.testTag("story-small-preview")
            .padding(start = 4.dp, top = 6.dp, bottom = 6.dp)
            .size(width = 72.dp, height = 52.dp),
    ) {
        StoryPreviewImage(
            model = model,
            placementAnimation = placementAnimation,
            cornerRadius = 6.dp,
            modifier = Modifier
                .sharedStoryPreviewImage(
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                    sharedContentKey = sharedContentKey,
                )
                .fillMaxSize()
                .storyOpeningLayer(itemGeometry.opening?.sourceImage)
                .then(if (placementAnimation == null) Modifier.clip(RoundedCornerShape(6.dp)) else Modifier)
                .captureStoryPreviewElement(
                    enabled = capturePreviewSource,
                    onPositioned = { itemGeometry.smallImageCoordinates = it },
                    onLayerChanged = { itemGeometry.smallImageLayer = it },
                )
                .graphicsLayer(alpha = dimAlpha),
            onLoadFailed = onPreviewLoadFailed,
            onLoadSuccess = onPreviewLoadSuccess,
            tintBaseColorArgb = tintBaseColorArgb,
            paletteTintConfigKey = paletteTintConfigKey,
            extractTint = extractPreviewTint,
            onTintExtracted = onPreviewTintExtracted,
        )
    }
}
