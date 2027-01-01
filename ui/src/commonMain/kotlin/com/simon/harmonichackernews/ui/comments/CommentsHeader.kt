@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.simon.harmonichackernews.ui.comments

import com.simon.harmonichackernews.resources.ic_comment
import androidx.compose.animation.animateColorAsState
import androidx.compose.ui.semantics.selected
import com.simon.harmonichackernews.settings.UserTagColor

import com.simon.harmonichackernews.settings.CommentsHeaderButton

import com.simon.harmonichackernews.ui.navigation.LocalBrowserPaneControls
import com.simon.harmonichackernews.summary.AskSource
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.presentation.CommentsSheetAction
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import com.simon.harmonichackernews.ui.content.ContentMotionEasing
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.SharedTransitionScope
import com.simon.harmonichackernews.ui.content.contentTween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.flow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.ButtonDefaults
import com.simon.harmonichackernews.ui.navigation.LocalStoryOpening
import com.simon.harmonichackernews.ui.navigation.storyOpeningLayer
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import androidx.compose.material3.Text
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.HarmonicTooltip
import com.simon.harmonichackernews.presentation.CommentsMoreAction
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.computedStateOf
import androidx.compose.ui.draw.drawBehind
import com.simon.harmonichackernews.ui.common.layoutHeight
import com.simon.harmonichackernews.ui.common.layoutVerticalPadding
import com.simon.harmonichackernews.ui.common.relativeTimeOnResume
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.settings.CommentsHeaderMetaInfo
import com.simon.harmonichackernews.settings.CommentsHeaderLayout
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import com.simon.harmonichackernews.ui.content.UserAvatar
import com.simon.harmonichackernews.ui.content.annotatedUserTagLabel
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.content.userTagColor
import com.simon.harmonichackernews.ui.content.linkPreviewDescription
import com.simon.harmonichackernews.utils.HtmlTextUtils
import com.simon.harmonichackernews.ui.content.StoryTitleText
import com.simon.harmonichackernews.ui.content.storyTitlePresentation
import kotlin.math.roundToInt
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

internal const val CommentsHeaderRevealDurationMillis = 320

/**
 * Platform-neutral comments header. The preview slot uses shared Coil and Harmonic palette UI;
 * the host supplies only surrounding platform actions such as opening links.
 */
@Composable
fun CommentsHeader(
    controller: CommentsScreenController,
    settings: CommentDisplaySettings,
    contentVersion: Int,
    storyPosterTag: String,
    tintBaseColor: Int,
    initialTint: Int?,
    headerTopPadding: Dp,
    bookmarksEnabled: Boolean,
    lastRefreshedText: String?,
    textStyle: TextStyle,
    previewPlatform: CommentsPreviewPlatform,
    includeStatusBarSpacer: Boolean = true,
    sheetActionsInHeader: Boolean = true,
    headerPreviewImageDisplayed: Boolean = false,
    headerImageInspected: Boolean = controller.isLinkPreviewImageShowing(),
    linkPreviewsEnabled: Boolean = true,
    onBrowserBack: (() -> Unit)? = null,
    faviconPreview: Painter? = null,
    previewCommentActions: Boolean = false,
    animateSettingsPreview: Boolean = false,
    onButtonsOverflowChanged: (List<CommentsHeaderButton>) -> Unit = {},
    contentWindowInsets: WindowInsets = WindowInsets(0),
    horizontalContentInsets: WindowInsets? = null,
    storyPosterTagColor: UserTagColor = UserTagColor.Theme,
    surfaceImageUrl: String? = null,
    surfaceFaviconUrl: String? = null,
    surfacePreviewPainter: Painter? = null,
    headerPreviewImage: @Composable (modifier: Modifier, visibleBackground: Color, onTintLoaded: (Int) -> Unit) -> Unit,
) {
    val categories = LocalCommentStoryCategories.current
    val peekHeader = LocalCommentsPeekHeader.current
    val effectiveMetaInfo = settings.headerMetaInfo.resolve(settings.hasAccountDetails)
    val detailSettings = settings.copy(headerMetaInfo = effectiveMetaInfo)
    val headerSheetProgress = { if (controller.sideBySideActive) 1f else controller.sheetSlideOffset }
    val density = LocalDensity.current
    // Keep derived header objects keyed to the immutable story revision supplied by the store.
    val story = remember(controller.story, contentVersion) { controller.story }
    val opening = LocalStoryOpening.current?.takeIf { it.storyId == story.id }
    var actionsExpanded by rememberSaveable(story.id, settings.minimalisticHeader) { mutableStateOf(false) }
    val storyTitle = storyTitlePresentation(
        title = story.title,
        pdfTitle = story.pdfTitle,
        videoTitle = story.videoTitle,
    )
    val pollOptions = remember(story.pollOptions, contentVersion) {
        story.pollOptions?.map { option ->
            PollOptionUi(
                id = option.id,
                loaded = option.loaded,
                loadFailed = option.loadFailed,
                text = option.text,
                points = option.points,
            )
        }
    }
    val colors = MaterialTheme.colorScheme
    val headerTypography = rememberContentTypography(
        preferredFont = settings.font,
        commentTextSize = settings.preferredTextSize,
    )
    val showHeaderShimmer = !story.loaded && story.title.isNullOrBlank() && !controller.loadingFailed
    val headerColors = LocalCommentsHeaderColors.current ?: rememberCommentsHeaderColors(
        controller, settings, contentVersion, tintBaseColor, initialTint, headerSheetProgress,
    )
    val visibleHeaderBackground = headerColors.visible
    val summaryContainerColor = {
        if (settings.tintHeader) lerpCommentsColor(colors.surfaceContainerHigh, visibleHeaderBackground(), 0.52f)
        else colors.surfaceContainerHigh
    }
    val summaryBackdrop = if (settings.glassHeader && !story.aiSummaryText.isNullOrBlank()) rememberHazeState() else null
    val statusBars = WindowInsets.statusBars
    val topSpacer = {
        if (includeStatusBarSpacer) with(density) {
            (statusBars.getTop(this) * headerSheetProgress()).roundToInt().toDp()
        } else 0.dp
    }
    val sideMarginStart = with(density) { controller.contentInsetLeftPx.toDp() }
    val sideMarginEnd = with(density) { controller.contentInsetRightPx.toDp() }
    // Native Compose hosts can resolve safe areas during measurement, before animated image
    // bounds are initialized. Controller insets may arrive a frame later through host effects.
    val horizontalContentPadding = if (horizontalContentInsets != null) {
        Modifier.windowInsetsPadding(horizontalContentInsets)
    } else {
        Modifier.padding(start = sideMarginStart, end = sideMarginEnd)
    }
    val sheetHandleInset = {
        if (controller.integratedWebView && controller.showSheetControls) {
            (CommentsSheetHandleTopPadding + CommentsSheetHandleHeight + CommentsSheetHandleBottomPadding) *
                if (controller.sideBySideActive) controller.sheetSlideOffset else 1f
        } else 0.dp
    }
    val edgeStyle = rememberCommentsHeaderEdgeStyle(settings.effectiveHeaderEdge)
    val upButtonClearanceProgress by animateFloatAsState(
        if (settings.showUpButton) 1f else 0f,
        contentTween(), label = "header up button clearance",
    )

    Column(Modifier.fillMaxWidth()) {
        PostHeaderSurface(
            modifier = Modifier.fillMaxWidth().zIndex(1f)
                .storyOpeningLayer(opening?.header)
                .measureCommentsPeekSurface(peekHeader)
                .commentsHeaderSurface(edgeStyle, visibleHeaderBackground) { peekHeader?.hasFloatingEdge != true },
            contentModifier = Modifier.windowInsetsPadding(contentWindowInsets)
                .graphicsLayer {
                    alpha = peekHeader?.expandedContentOpacity ?: 1f
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                }
                .layoutVerticalPadding(bottom = { edgeStyle.bottomPadding }),
            settings = settings,
            artworkOpacity = { peekHeader?.headerCoverage ?: 1f },
            summaryBackdrop = summaryBackdrop,
            edge = edgeStyle,
            background = visibleHeaderBackground,
            surfaceImageUrl = surfaceImageUrl ?: surfaceFaviconUrl,
            hasStoryImage = surfaceImageUrl != null || surfacePreviewPainter != null,
            bundledImage = surfacePreviewPainter ?: faviconPreview,
            tintBaseColor = tintBaseColor,
            progress = { if (showHeaderShimmer) 0f else headerColors.progress() },
        ) {
            Spacer(Modifier.layoutHeight(topSpacer))
            if (controller.integratedWebView && controller.showSheetControls) {
                CommentsSheetControls(
                    sideBySideAvailable = controller.sideBySideAvailable,
                    sideBySideActive = controller.sideBySideActive,
                    onSideBySide = controller::toggleSideBySide,
                    readerModeAvailable = controller.readerModeAvailable,
                    readerModeEnabled = controller.readerModeEnabled,
                    showInvert = settings.showInvert,
                    progress = { 1f - headerSheetProgress() },
                    showActions = sheetActionsInHeader,
                    commentCount = story.descendants,
                    contentAlpha = { if (controller.sideBySideActive) {
                        0f
                    } else if (controller.predictiveBackActive) {
                        1f - controller.predictiveBackProgress * 0.7f
                    } else {
                        1f
                    } },
                    onAction = controller.listener::onSheetAction,
                    onBrowserBack = onBrowserBack,
                    modifier = horizontalContentPadding
                        .graphicsLayer { alpha = if (controller.sideBySideActive) 0f else 1f }
                        .then(if (controller.sideBySideActive) Modifier.clearAndSetSemantics { } else Modifier)
                        .layout { measurable, constraints ->
                            val placeable = measurable.measure(constraints)
                            val height = if (controller.sideBySideActive) {
                                (placeable.height * controller.sheetSlideOffset).roundToInt()
                            } else placeable.height
                            layout(placeable.width, height) { placeable.place(0, 0) }
                        },
                )
            }

            if (includeStatusBarSpacer && !sheetActionsInHeader) {
                // Without the growing button row, removing the top inset can shorten the
                // lazy header during a drag. Retain that space below the handle so the list
                // stays at its top and does not cancel the sheet gesture.
                Spacer(Modifier.layoutHeight {
                    with(density) { statusBars.getTop(this).toDp() } - topSpacer()
                })
            }

            Column(
                modifier = Modifier
                    .commentsReadingWidth()
                    .then(horizontalContentPadding),
            ) {
                AnimatedContent(
                    targetState = showHeaderShimmer,
                    modifier = Modifier.graphicsLayer {
                        alpha = if (controller.predictiveBackActive && !controller.sideBySideActive) {
                            controller.predictiveBackProgress * 0.7f
                        } else 1f
                    },
                    transitionSpec = {
                        (fadeIn(tween(240, delayMillis = 80)) togetherWith fadeOut(tween(120))).using(
                            SizeTransform(clip = false) { _, _ ->
                                tween(CommentsHeaderRevealDurationMillis, easing = FastOutSlowInEasing)
                            },
                        )
                    },
                    label = "comments story header reveal",
                ) { loadingHeader ->
                    if (loadingHeader) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .combinedClickable(
                                    enabled = story.isLink,
                                    onClick = controller.listener::onHeaderClick,
                                    onLongClick = null,
                                )
                                .semantics(mergeDescendants = true) {
                                    if (story.isLink) {
                                        contentDescription = "Open article"
                                        role = Role.Button
                                    }
                                },
                        ) {
                            Column(Modifier.layoutVerticalPadding(top = {
                                24.dp + (45.dp - sheetHandleInset()) * upButtonClearanceProgress
                            })) {
                                CommentsHeaderShimmer()
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth()) {
                            if (story.isComment) {
                                RootCommentHeading(
                                    controller = controller,
                                    settings = detailSettings,
                                    posterTag = storyPosterTag,
                                    posterTagColor = storyPosterTagColor,
                                    textStyle = textStyle,
                                    background = visibleHeaderBackground,
                                    modifier = Modifier.fillMaxWidth().layoutVerticalPadding(top = {
                                        12.dp + (45.dp - sheetHandleInset()) * upButtonClearanceProgress
                                    }, bottom = { 4.dp }),
                                )
                            } else StoryHeaderClickArea(
                                enabled = story.isLink,
                                title = storyTitle.text,
                                onClick = controller.listener::onHeaderClick,
                            ) {
                                SharedTransitionLayout {
                                    val boundsTransform = BoundsTransform { _, _ -> headerLayoutTween() }
                                    val targetLayout = HeaderVisualLayout(
                                        settings.headerLayout, headerPreviewImageDisplayed, effectiveMetaInfo,
                                    )
                                    AnimatedContent(
                                        targetState = targetLayout,
                                        transitionSpec = {
                                            // Clear outgoing text before the image moves through its space;
                                            // reveal rewrapped text when that movement is nearly complete.
                                            (fadeIn(tween(80, delayMillis = 220)) togetherWith fadeOut(tween(80))).using(
                                                SizeTransform(clip = true) { _, _ -> headerLayoutTween() },
                                            )
                                        },
                                        label = "header layout",
                                    ) { visual ->
                                        val visibility = this
                                        val visualSettings = detailSettings.copy(headerMetaInfo = visual.metaInfo)
                                        val sideImage = visual.layout == CommentsHeaderLayout.BALANCED
                                        val titleLayout = HeaderTitleLayout(
                                            layout = visual.layout,
                                            sideImage = sideImage && visual.imageVisible,
                                            stackedMetrics = visual.metaInfo == CommentsHeaderMetaInfo.ON_IMAGE &&
                                                !visual.imageVisible,
                                        )
                                        val backClearanceProgress by animateFloatAsState(
                                            if (settings.showUpButton && !(visual.imageVisible && !sideImage)) {
                                                1f
                                            } else 0f,
                                            contentTween(), label = "header back clearance",
                                        )
                                        val clearance = {
                                            (45.dp - sheetHandleInset()) * backClearanceProgress
                                        }
                                        val title: @Composable (Modifier) -> Unit = { modifier ->
                                            Column(modifier.storyOpeningLayer(opening?.targetTitle)) {
                                                StoryTitleText(
                                                    text = storyTitle.text,
                                                    badge = storyTitle.badge,
                                                    isDead = story.isDead && !story.isComment,
                                                    // Preserve text when its wrapping is unchanged. When the
                                                    // image crosses the title, fade through at the two endpoints.
                                                    modifier = Modifier.sharedElement(
                                                        rememberSharedContentState(titleLayout), visibility,
                                                        boundsTransform = boundsTransform,
                                                    ).semantics { heading() },
                                                    color = colors.onSurface,
                                                    fontFamily = headerTypography.family,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = (headerTypography.commentsHeaderTitleSize * if (sideImage) 0.85f else 1f).sp,
                                                    style = textStyle,
                                                )
                                                com.simon.harmonichackernews.ui.content.StoryCategoryLabels(
                                                    if (settings.showHeaderCategories) categories.labels else emptyList(), 1f,
                                                    tintedSurface = visibleHeaderBackground.takeIf { settings.tintHeader },
                                                    topSpacing = 3.dp, bottomSpacing = 4.dp, inspection = categories.inspection,
                                                    categoryIds = categories.categoryIds)
                                            }
                                        }
                                        val linkInfo: @Composable () -> Unit = {
                                            Box(Modifier.sharedBounds(
                                                rememberSharedContentState("link info" to titleLayout), visibility,
                                                enter = fadeIn(tween(140, delayMillis = 80)),
                                                exit = fadeOut(tween(80)),
                                                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                                                boundsTransform = boundsTransform,
                                            )) {
                                                CommentsPreviewPlatformProvider(previewPlatform) {
                                                    HeaderLinkInfo(story, visualSettings, faviconPreview, storyPosterTag, storyPosterTagColor,
                                                        animateSettingsPreview = animateSettingsPreview)
                                                }
                                            }
                                        }
                                        val preview: @Composable (Modifier) -> Unit = { modifier ->
                                            val imageHazeState = rememberHazeState()
                                            Box(modifier.storyOpeningLayer(opening?.targetImage).sharedBounds(
                                                rememberSharedContentState("image bounds"), visibility,
                                                enter = fadeIn(tween(140, delayMillis = 160)),
                                                exit = fadeOut(tween(80)),
                                                boundsTransform = boundsTransform,
                                                resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
                                            )) {
                                                Box(
                                                    modifier = if (sideImage) Modifier.matchParentSize() else Modifier.fillMaxWidth(),
                                                    propagateMinConstraints = sideImage,
                                                ) {
                                                    HeaderColorContent(visibleHeaderBackground) { background ->
                                                        headerPreviewImage(
                                                            Modifier.sharedElement(
                                                                rememberSharedContentState("image"), visibility,
                                                                boundsTransform = boundsTransform,
                                                            ).fillMaxSize()
                                                                .onGloballyPositioned {
                                                                    if (controller.isLinkPreviewImageShowing()) {
                                                                        controller.updateImagePreviewBounds(it.boundsInWindow())
                                                                    }
                                                                }
                                                                .clip(RoundedCornerShape(8.dp)).hazeSource(imageHazeState),
                                                            background,
                                                            headerColors.onTintLoaded,
                                                        )
                                                    }
                                                }
                                                val metricsAlpha by animateFloatAsState(
                                                    if (headerImageInspected) 0f else 1f,
                                                    tween(120), label = "header image metrics handoff",
                                                )
                                                HeaderImageMetrics(
                                                    controller, visualSettings, imageHazeState, textStyle,
                                                    Modifier.align(Alignment.BottomEnd)
                                                        .graphicsLayer {
                                                            // The overlay takes over the image at its source bounds.
                                                            // Never leave floating badges over the vacated thumbnail.
                                                            alpha = if (controller.headerPreviewSuppressed) 0f
                                                            else metricsAlpha * (opening?.targetMetricsAlpha ?: 1f)
                                                        }
                                                        .renderInSharedTransitionScopeOverlay(zIndexInOverlay = 1f)
                                                        .animateEnterExit(
                                                            enter = fadeIn(tween(140, delayMillis = 160)),
                                                            exit = fadeOut(tween(80)),
                                                        ),
                                                    stacked = sideImage,
                                                    animateSettingsPreview = animateSettingsPreview,
                                                )
                                            }
                                        }
                                        val stackedMetrics: @Composable () -> Unit = {
                                            Box(Modifier.animateEnterExit(
                                                enter = fadeIn(tween(140, delayMillis = 160)),
                                                exit = fadeOut(tween(80)),
                                            )) {
                                                HeaderColorContent(visibleHeaderBackground) { background ->
                                                    HeaderStackedMetrics(
                                                        controller, visualSettings, textStyle, background,
                                                        visual.metaInfo == CommentsHeaderMetaInfo.ON_IMAGE && !visual.imageVisible,
                                                        animateSettingsPreview = animateSettingsPreview,
                                                    )
                                                }
                                            }
                                        }
                                        BoxWithConstraints(
                                            Modifier.fillMaxWidth().padding(
                                                top = if (visual.imageVisible && !sideImage) headerTopPadding else 0.dp,
                                            ),
                                        ) {
                                            val thumbnailHeight = if (maxWidth < 360.dp) 88.dp else 104.dp
                                            val thumbnailWidth = if (maxWidth < 360.dp) 112.dp else 128.dp
                                            if (sideImage) {
                                                Row(
                                                    Modifier.fillMaxWidth().layoutVerticalPadding(top = { 12.dp + clearance() }),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                ) {
                                                    Column(Modifier.weight(1f)) {
                                                        title(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                                                        linkInfo()
                                                    }
                                                    stackedMetrics()
                                                    if (visual.imageVisible) Box(Modifier.padding(end = 16.dp)) {
                                                        preview(Modifier.width(thumbnailWidth).heightIn(min = thumbnailHeight))
                                                    }
                                                }
                                            } else {
                                                Column {
                                                    if (visual.imageVisible) {
                                                        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                                                            preview(Modifier.fillMaxWidth().heightIn(max = 216.dp))
                                                        }
                                                        Spacer(Modifier.height(10.dp))
                                                    }
                                                    Row(
                                                        Modifier.fillMaxWidth().layoutVerticalPadding(top = {
                                                            (if (visual.imageVisible) 0.dp else 16.dp) + clearance()
                                                        }),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        Column(Modifier.weight(1f)) {
                                                            title(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
                                                            linkInfo()
                                                        }
                                                        stackedMetrics()
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                if (story.isLink) {
                                    val resource = controller.headerPreviewResource
                                    val description = if (settings.showHeaderSummary) story.linkPreviewDescription(
                                        resource?.takeIf { it.pageUrl == story.url }?.summary?.description,
                                    ) else null
                                    AnimatedContent(
                                        targetState = description,
                                        modifier = Modifier.fillMaxWidth(),
                                        contentAlignment = Alignment.TopStart,
                                        transitionSpec = {
                                            (fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(90)))
                                                .using(SizeTransform { _, _ -> tween(260, easing = ContentMotionEasing) })
                                        },
                                        label = "post header summary",
                                    ) { excerpt ->
                                        if (excerpt != null) {
                                            Text(
                                                text = remember(excerpt) { HtmlTextUtils.decodeEntities(excerpt) },
                                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                                                    .padding(top = 8.dp, bottom = 4.dp),
                                                style = textStyle,
                                                fontFamily = headerTypography.family,
                                                fontSize = headerTypography.commentTextSize.sp,
                                                lineHeight = (headerTypography.commentTextSize * 1.4f).sp,
                                                color = colors.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                            CommentsPreviewPlatformProvider(previewPlatform) {
                                HeaderStoryBody(
                                    story = story,
                                    settings = settings,
                                    suppressedReferenceUrl = controller.suppressedHeaderReferenceUrl,
                                    onReferenceLongClick = { link, bounds, sourceContentLayer ->
                                        controller.showReferencePreview(
                                            link = link,
                                            sourceBounds = bounds,
                                            headerReference = true,
                                            sourceContainerColor = visibleHeaderBackground(),
                                            sourceContentLayer = sourceContentLayer,
                                        )
                                    },
                                    onLinkLongClick = { url, title, bounds ->
                                        controller.showReferencePreview(
                                            url = url,
                                            title = title,
                                            sourceBounds = bounds,
                                            headerReference = true,
                                        )
                                    },
                                )
                                HeaderColorContent(visibleHeaderBackground) { background ->
                                    LinkPreviewContent(story, contentVersion, settings, background, enabled = linkPreviewsEnabled)
                                }
                            }
                            PollOptions(
                                pollOptions,
                                controller.pollVoteInFlightOptionId,
                                controller.listener::onPollOption,
                                typography = headerTypography,
                            )
                            // Keep selectable summary text outside the article click target so a
                            // long press starts text selection instead of opening the WebView.
                            CommentsPreviewPlatformProvider(previewPlatform) {
                                StoryAiSummary(
                                    story = story,
                                    settings = settings,
                                    onOpenLink = previewPlatform.openLink,
                                    diagnostics = controller.summaryDiagnostics,
                                    streaming = controller.storySummaryLoading,
                                    containerColorProvider = summaryContainerColor,
                                    glassBackdrop = summaryBackdrop,
                                    onAsk = controller::openPostAsk,
                                    askVisible = controller.postAsk?.let { it.coveringSource && it.subject is AskSource.Post } == true,
                                    selectionController = controller,
                                )
                            }
                            if (story.isComment && !settings.minimalisticHeader) {
                                val actions = buildList {
                                    if (story.parentId > 0) add(Triple("Open parent", Res.drawable.ic_reply, CommentsMoreAction.OPEN_PARENT))
                                    if (story.rootStoryId > 0) add(Triple("Open top level", Res.drawable.ic_arrow_upward, CommentsMoreAction.OPEN_TOP_LEVEL))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    actions.forEachIndexed { index, (label, icon, action) ->
                                        Button(
                                            onClick = { controller.listener.onMoreAction(action) },
                                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            shape = RoundedCornerShape(
                                                topStart = if (index == 0) 24.dp else 8.dp,
                                                bottomStart = if (index == 0) 24.dp else 8.dp,
                                                topEnd = if (index == actions.lastIndex) 24.dp else 8.dp,
                                                bottomEnd = if (index == actions.lastIndex) 24.dp else 8.dp,
                                            ),
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                            ),
                                        ) {
                                            Icon(painterResource(icon), null, Modifier.size(18.dp))
                                            Text(label, Modifier.padding(start = 6.dp), fontFamily = AppUiFontFamily,
                                                fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            AnimatedContent(
                                targetState = effectiveMetaInfo,
                                transitionSpec = { headerSettingsTransition() },
                                label = "header details",
                            ) { metaInfo ->
                                Column {
                                    val actionSettings = settings.copy(headerMetaInfo = metaInfo)
                                    HeaderColorContent(visibleHeaderBackground) { background ->
                                        CommentsHeaderMetadata(
                                            story = story,
                                            settings = actionSettings,
                                            storyPosterTag = storyPosterTag,
                                            storyPosterTagColor = storyPosterTagColor,
                                            textStyle = textStyle,
                                            onAuthorClick = { controller.listener.onHeaderAction(CommentsHeaderAction.USER) },
                                            downvoted = controller.headerDownvoted,
                                            showDownvote = controller.showHeaderDownvote,
                                            onVoteChoice = controller.listener::onHeaderAction,
                                            onVoteClick = { controller.listener.onHeaderAction(CommentsHeaderAction.VOTE) },
                                            onReplyClick = { controller.listener.onHeaderAction(CommentsHeaderAction.REPLY) },
                                            upvoted = controller.isUpvoted(story.id, story.isComment),
                                            voteLoading = controller.storyVoteLoading,
                                            commentVoteLoadingAction = controller.commentActionVoteLoadingAction,
                                            commented = controller.storyCommented,
                                            headerColor = background,
                                            animateSettingsPreview = animateSettingsPreview,
                                            actionsExpanded = actionsExpanded,
                                            onToggleActions = { actionsExpanded = !actionsExpanded },
                                        )
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = !settings.minimalisticHeader || actionsExpanded,
                                enter = expandVertically(contentTween(), expandFrom = Alignment.Top) +
                                    fadeIn(tween(160, delayMillis = 55)) +
                                    scaleIn(contentTween(), initialScale = 0.96f),
                                exit = shrinkVertically(contentTween(), shrinkTowards = Alignment.Top) +
                                    fadeOut(tween(120)) + scaleOut(contentTween(), targetScale = 0.96f),
                            ) {
                                CommentsHeaderActions(
                                    controller = controller,
                                    settings = detailSettings,
                                    contentVersion = contentVersion,
                                    bookmarksEnabled = bookmarksEnabled,
                                    previewCommentActions = previewCommentActions,
                                    onButtonsOverflowChanged = onButtonsOverflowChanged,
                                )
                            }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().layoutHeight { edgeStyle.edgeHeight }
            .commentsHeaderFade(edgeStyle, visibleHeaderBackground) {
                if (peekHeader?.hasFloatingEdge == true) 0f else 1f
            })
        Column(Modifier.windowInsetsPadding(contentWindowInsets).commentsReadingWidth()
            .then(horizontalContentPadding)) {
            DiscussionSummaryCard(controller, settings, previewPlatform.openLink)
            OpFilterBanner(controller)
            CommentsHeaderStatus(controller = controller, lastRefreshedText = lastRefreshedText)
        }
    }
}

@Composable
private fun RootCommentHeading(
    controller: CommentsScreenController,
    settings: CommentDisplaySettings,
    posterTag: String,
    posterTagColor: UserTagColor,
    textStyle: TextStyle,
    background: () -> Color,
    modifier: Modifier,
) {
    val story = controller.story
    val author = story.by.orEmpty()
    val displayName = author.ifBlank { "Comment" }
    val label = if (posterTag.isBlank()) displayName else "$displayName ($posterTag)"
    val age = relativeTimeOnResume(story.createdAtEpochSeconds)
    val typography = rememberContentTypography(settings.font, commentTextSize = settings.preferredTextSize)
    val colors = MaterialTheme.colorScheme
    Row(modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).padding(end = 16.dp)
                .clickable(enabled = author.isNotBlank(), role = Role.Button, onClickLabel = "Open profile") {
                    controller.listener.onHeaderAction(CommentsHeaderAction.USER)
                }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (settings.userAvatarsEnabled && author.isNotBlank()) {
                UserAvatar(author, Modifier.size(40.dp), settings.userAvatarOptions)
            }
            Column(verticalArrangement = Arrangement.spacedBy((-6).dp)) {
                Text(
                    annotatedUserTagLabel(label, posterTag, userTagColor(posterTagColor)),
                    modifier = Modifier.semantics { heading() },
                    style = TextStyle.Default,
                    fontFamily = typography.family,
                    fontWeight = FontWeight.Bold,
                    fontSize = typography.commentsHeaderTitleSize.sp,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    if (author.isBlank()) age else "Comment · $age",
                    style = TextStyle.Default,
                    fontFamily = typography.family,
                    fontSize = typography.commentsHeaderMetaSize.sp,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        HeaderStackedMetrics(
            controller, settings, textStyle, background(),
            visible = settings.headerMetaInfo == CommentsHeaderMetaInfo.ON_IMAGE,
        )
    }
}

private data class HeaderVisualLayout(
    val layout: CommentsHeaderLayout,
    val imageVisible: Boolean,
    val metaInfo: CommentsHeaderMetaInfo,
)

private data class HeaderTitleLayout(
    val layout: CommentsHeaderLayout,
    val sideImage: Boolean,
    val stackedMetrics: Boolean,
)

private fun <T> headerLayoutTween() = tween<T>(220, delayMillis = 80, easing = ContentMotionEasing)

private fun <S> androidx.compose.animation.AnimatedContentTransitionScope<S>.headerSettingsTransition() =
    (fadeIn(tween(140, delayMillis = 80)) togetherWith fadeOut(tween(80))).using(
        SizeTransform(clip = true) { _, _ -> contentTween() },
    )

/** Expands only the indication. The measured content and its siblings retain their positions. */
@Composable
internal fun StoryHeaderClickArea(
    enabled: Boolean,
    title: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val topInsetPx = with(LocalDensity.current) { 12.dp.roundToPx().toFloat() }
    val indicationSource = remember(interactionSource, topInsetPx) {
        object : InteractionSource {
            override val interactions = flow {
                val presses = mutableMapOf<PressInteraction.Press, PressInteraction.Press>()
                interactionSource.interactions.collect { interaction ->
                    emit(when (interaction) {
                        is PressInteraction.Press -> PressInteraction.Press(
                            interaction.pressPosition + Offset(0f, topInsetPx),
                        ).also { presses[interaction] = it }
                        is PressInteraction.Release -> PressInteraction.Release(
                            presses.remove(interaction.press) ?: interaction.press,
                        )
                        is PressInteraction.Cancel -> PressInteraction.Cancel(
                            presses.remove(interaction.press) ?: interaction.press,
                        )
                        else -> interaction
                    })
                }
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    enabled = enabled,
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = null,
                )
                .semantics(mergeDescendants = true) {
                    if (enabled) {
                        contentDescription = "Open article: $title"
                        role = Role.Button
                    }
                },
        ) { content() }
        if (enabled) {
            Box(
                Modifier.matchParentSize()
                    .layout { measurable, constraints ->
                        val top = 12.dp.roundToPx()
                        // Metadata begins with 6dp of padding; stop halfway through that gap.
                        val bottom = 3.dp.roundToPx()
                        val placeable = measurable.measure(constraints.copy(
                            minHeight = constraints.minHeight + top + bottom,
                            maxHeight = constraints.maxHeight + top + bottom,
                        ))
                        layout(constraints.maxWidth, constraints.maxHeight) {
                            placeable.placeRelative(0, -top)
                        }
                    }
                    .indication(indicationSource, ripple()),
            )
        }
    }
}

@Composable
fun CommentsSheetControls(
    readerModeAvailable: Boolean,
    readerModeEnabled: Boolean,
    sideBySideAvailable: Boolean = false,
    sideBySideActive: Boolean = false,
    onSideBySide: () -> Unit = {},
    showInvert: Boolean,
    progress: () -> Float,
    contentAlpha: () -> Float,
    onAction: (CommentsSheetAction) -> Unit,
    onBrowserBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    showActions: Boolean = true,
    commentCount: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    val collapsedProgress = { if (showActions) progress().coerceIn(0f, 1f) else 0f }
    val actionsVisible by remember(collapsedProgress, contentAlpha) {
        computedStateOf { collapsedProgress() >= 0.001f && contentAlpha() > 0f }
    }
    val navigationBarClearance = with(LocalDensity.current) {
        WindowInsets.navigationBars.getBottom(this).toDp()
    }
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .testTag("comments-sheet-handle")
                .padding(top = CommentsSheetHandleTopPadding, bottom = CommentsSheetHandleBottomPadding)
                .align(Alignment.CenterHorizontally)
                .size(width = 50.dp, height = CommentsSheetHandleHeight)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.onSurfaceVariant.copy(alpha = 0.6f)),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .layoutHeight { CommentsSheetButtonSize * collapsedProgress() }
                .then(if (!actionsVisible) Modifier.clearAndSetSemantics { } else Modifier)
                .graphicsLayer {
                    val p = collapsedProgress()
                    alpha = p * p * p * contentAlpha()
                }
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Alpha and a zero-height row do not remove IconButton touch targets or tooltips.
            // Keep the row's layout animation, but only compose actions while they are visible.
            if (!actionsVisible) return@Row
            val paneControls = LocalBrowserPaneControls.current
            AnimatedSheetButtonSlot(
                visible = paneControls.restoreVisible,
                icon = Res.drawable.ic_arrow_forward,
                description = "Restore two panes",
                onClick = paneControls.restore,
            )
            if (sideBySideAvailable) {
                SheetButtonSlot(
                    Res.drawable.ic_chrome_reader_mode,
                    if (sideBySideActive) "Exit side by side" else "Read side by side",
                    tint = if (sideBySideActive) colors.primary else colors.onSurfaceVariant,
                    onClick = onSideBySide,
                )
            }
            if (onBrowserBack != null) {
                SheetButtonSlot(Res.drawable.ic_arrow_back, "Back") { onBrowserBack() }
            }
            SheetButtonSlot(Res.drawable.ic_refresh, "Refresh website") {
                onAction(CommentsSheetAction.REFRESH)
            }
            if (!sideBySideAvailable) {
                SheetButtonSlot(Res.drawable.ic_comment, "Show comments") {
                    onAction(CommentsSheetAction.EXPAND)
                }
            }
            SheetButtonSlot(Res.drawable.ic_public, "Open in browser") {
                onAction(CommentsSheetAction.BROWSER)
            }
            AnimatedSheetButtonSlot(
                visible = readerModeAvailable,
                icon = Res.drawable.ic_book_ribbon,
                description = if (readerModeEnabled) "Reader mode on" else "Reader mode",
                tint = if (readerModeEnabled) colors.onSecondaryContainer else colors.onSurfaceVariant,
                checked = readerModeEnabled,
                onClick = { onAction(CommentsSheetAction.READER) },
            )
            AnimatedSheetButtonSlot(
                visible = showInvert,
                icon = Res.drawable.ic_invert_colors,
                description = "Invert colors",
                onClick = { onAction(CommentsSheetAction.INVERT) },
            )
        }
        // The peek height includes the system navigation inset. Keep header content below that
        // inset while collapsed, then remove the clearance as the comments sheet expands.
        Spacer(Modifier.layoutHeight { navigationBarClearance * progress().coerceIn(0f, 1f) })
    }
}

/** Fixed controls for hosts with a system-status strip beside the browser. */
@Composable
internal fun CommentsBrowserActionRail(
    readerModeAvailable: Boolean,
    readerModeEnabled: Boolean,
    showInvert: Boolean,
    onAction: (CommentsSheetAction) -> Unit,
    onBrowserBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        SheetButtonContent(Res.drawable.ic_arrow_back, "Back", colors.onSurfaceVariant, onClick = onBrowserBack)
        SheetButtonContent(Res.drawable.ic_refresh, "Refresh website", colors.onSurfaceVariant) {
            onAction(CommentsSheetAction.REFRESH)
        }
        SheetButtonContent(Res.drawable.ic_comment, "Show comments", colors.onSurfaceVariant) {
            onAction(CommentsSheetAction.EXPAND)
        }
        SheetButtonContent(Res.drawable.ic_public, "Open in browser", colors.onSurfaceVariant) {
            onAction(CommentsSheetAction.BROWSER)
        }
        // Availability changes animate independently of the sheet exposing the fixed rail.
        androidx.compose.animation.AnimatedVisibility(
            visible = readerModeAvailable,
            enter = expandVertically(tween(180), expandFrom = Alignment.Top) +
                fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f),
            exit = shrinkVertically(tween(140), shrinkTowards = Alignment.Top) +
                fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.8f),
        ) {
            SheetButtonContent(
                Res.drawable.ic_book_ribbon,
                if (readerModeEnabled) "Reader mode on" else "Reader mode",
                if (readerModeEnabled) colors.onSecondaryContainer else colors.onSurfaceVariant,
                checked = readerModeEnabled,
            ) { onAction(CommentsSheetAction.READER) }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = showInvert,
            enter = expandVertically(tween(180), expandFrom = Alignment.Top) +
                fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f),
            exit = shrinkVertically(tween(140), shrinkTowards = Alignment.Top) +
                fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.8f),
        ) {
            SheetButtonContent(Res.drawable.ic_invert_colors, "Invert colors", colors.onSurfaceVariant) {
                onAction(CommentsSheetAction.INVERT)
            }
        }
    }
}

@Composable
private fun RowScope.ShowCommentsSlot(count: Int?, onClick: () -> Unit) {
    val description = "Show comments"
    BoxWithConstraints(Modifier.weight(1f), contentAlignment = Alignment.Center) {
        val brief = when {
            count == null || count < 0 -> ""
            count < 1000 -> count.toString()
            else -> "${count / 1000}k+"
        }
        val label = brief.isNotEmpty() && maxWidth >= 56.dp && LocalDensity.current.fontScale <= 1.12f
        HarmonicTooltip(description) {
            IconButton(onClick = onClick, modifier = Modifier.size(CommentsSheetButtonSize)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Icon(painterResource(Res.drawable.ic_comment), description, Modifier.size(if (label) 20.dp else 24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (label) Text(
                        brief, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = "$count comments" },
                    )
                }
            }
        }
    }
}

@Composable
private fun RowScope.SheetButtonSlot(
    icon: DrawableResource,
    description: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
        SheetButtonContent(icon, description, tint, onClick = onClick)
    }
}

@Composable
private fun SheetButtonContent(
    icon: DrawableResource,
    description: String,
    tint: Color,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    HarmonicTooltip(description) {
        IconButton(onClick = onClick, modifier = Modifier.size(CommentsSheetButtonSize)
            .then(if (checked == null) Modifier else Modifier.semantics { selected = checked })) {
            val selection = if (checked == null) Modifier else {
                val fill by animateColorAsState(
                    if (checked) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                    tween(160), label = "Reader mode background",
                )
                Modifier.background(fill, RoundedCornerShape(18.dp)).padding(horizontal = 11.dp, vertical = 5.dp)
            }
            Icon(
                painter = painterResource(icon),
                contentDescription = description,
                modifier = selection.size(24.dp),
                tint = tint,
            )
        }
    }
}

@Composable
private fun RowScope.AnimatedSheetButtonSlot(
    visible: Boolean,
    icon: DrawableResource,
    description: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val slotWeight by animateFloatAsState(
        targetValue = if (visible) 1f else 0.001f,
        animationSpec = tween(if (visible) 180 else 140),
        label = "browser action slot width",
    )
    Box(Modifier.weight(slotWeight), contentAlignment = Alignment.Center) {
        androidx.compose.animation.AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.8f),
            exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.8f),
        ) {
            SheetButtonContent(icon, description, tint, checked, onClick)
        }
    }
}

@Composable
private fun CommentsHeaderShimmer() {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Box(
            Modifier
                .size(width = 260.dp, height = 31.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surfaceContainerHighest),
        )
        Box(
            Modifier
                .padding(top = 12.dp)
                .size(width = 112.dp, height = 16.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(colors.surfaceContainerHighest),
        )
        Row(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) {
                Box(
                    Modifier
                        .size(width = 50.dp, height = 14.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(colors.surfaceContainerHighest),
                )
            }
        }
        Spacer(Modifier.height(42.dp))
    }
}

/** Shared with platform sheet controls so adjoining surfaces use the same color interpolation. */
fun lerpCommentsColor(start: Color, end: Color, fraction: Float): Color = Color(
    red = start.red + (end.red - start.red) * fraction,
    green = start.green + (end.green - start.green) * fraction,
    blue = start.blue + (end.blue - start.blue) * fraction,
    alpha = start.alpha + (end.alpha - start.alpha) * fraction,
)


/** An animated color invalidates only the component whose appearance depends on it. */
@Composable
private fun HeaderColorContent(color: () -> Color, content: @Composable (Color) -> Unit) {
    content(color())
}
