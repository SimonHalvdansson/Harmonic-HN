package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.toArgb
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import com.simon.harmonichackernews.ui.common.relativeTimeOnResume
import com.simon.harmonichackernews.network.FaviconUrlBuilder
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_public
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.painterResource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.computedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.ui.common.layoutHeight
import com.simon.harmonichackernews.ui.common.layoutVerticalPadding
import com.simon.harmonichackernews.ui.content.StoryTitleText
import com.simon.harmonichackernews.ui.content.UserAvatar
import com.simon.harmonichackernews.ui.content.headerImageUrl
import com.simon.harmonichackernews.ui.content.headerSiteDomain
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.content.storyTitlePresentation
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlin.math.roundToInt

internal val LocalCommentsPeekHeader = staticCompositionLocalOf<CommentsPeekHeaderState?> { null }

/** Geometry is relative to the lazy header, so it remains useful when that item is recycled. */
@Stable
internal class CommentsPeekHeaderState(
    val list: LazyListState,
    private val topInsetPx: Int,
    private val sheetExpanded: () -> Boolean = { true },
) : NestedScrollConnection {
    var layer: GraphicsLayer? = null
    var layerBounds by mutableStateOf(Rect.Zero)
    var peekSurfaceCoordinates: LayoutCoordinates? = null
    fun visibleBottomInWindow(): Float? = peekSurfaceCoordinates
        ?.takeIf { it.isAttached && visible }
        ?.boundsInWindow()?.bottom

    var headerCoordinates: LayoutCoordinates? = null
    private var surfaceBottom by mutableStateOf<Float?>(null)
    var compactHeightPx by mutableIntStateOf(0)
    private var floatingBottomPx by mutableFloatStateOf(0f)
    private var suppressed by mutableStateOf(false)
    private var flinging = false
    private val header get() = list.layoutInfo.visibleItemsInfo.firstOrNull()?.takeIf { it.index == 0 }
    private val storyBottomPx: Float
        get() = header?.let { it.offset + (surfaceBottom ?: it.size.toFloat()) } ?: 0f
    private val floatingEdgePx: Float get() = floatingBottomPx.coerceAtMost(compactHeightPx.toFloat())

    // One bottom edge: free to slide in the thread, then attached to the painted
    // story surface. Summaries and notices can extend the lazy item past this edge.
    val visibleBottomPx: Float get() = maxOf(floatingEdgePx, storyBottomPx)
    val compactOpacity: Float
        get() {
            if (suppressed || compactHeightPx == 0 || !sheetExpanded() || visibleBottomPx <= 0f) return 0f
            val item = header ?: return 1f
            if (item.offset >= 0) return 0f
            val height = surfaceBottom ?: item.size.toFloat()
            val compact = compactHeightPx.toFloat()
            val dock = if (height > compact) compact else height / 2f
            val fadeDistance = minOf(compact - topInsetPx, height - dock).coerceAtLeast(1f)
            return (1f - (storyBottomPx - dock) / fadeDistance).coerceIn(0f, 1f)
        }

    // The compact title can lie directly over the story's action row. Fade the two
    // sets of foreground content in sequence, while the background blends continuously.
    val storyHeaderVisible by computedStateOf { header != null }
    val compactContentOpacity: Float get() = (compactOpacity * 2f - 1f).coerceAtLeast(0f)
    val expandedContentOpacity: Float get() = (1f - compactOpacity * 2f).coerceAtLeast(0f)
    val visible by computedStateOf { compactOpacity > 0f }
    val interactive by computedStateOf {
        compactContentOpacity > 0f && visibleBottomPx > topInsetPx
    }
    val hasFloatingEdge: Boolean get() = visible && floatingEdgePx > storyBottomPx
    val peekCoverage: Float
        get() {
            if (topInsetPx <= 0) return 0f
            val bottom = visibleBottomPx
            val overlap = minOf(bottom, topInsetPx.toFloat()) - maxOf(0f, bottom - compactHeightPx)
            return (overlap / topInsetPx).coerceIn(0f, 1f) * compactOpacity
        }
    val statusBarCoverage: Float get() = maxOf(peekCoverage, headerCoverage)

    val headerCoverage: Float
        get() {
            val item = header ?: return 0f
            if (topInsetPx <= 0) return 0f
            val overlap = minOf(storyBottomPx, topInsetPx.toFloat()) - maxOf(item.offset, 0)
            return (overlap / topInsetPx).coerceIn(0f, 1f)
        }

    fun measureSurface(coordinates: LayoutCoordinates) {
        val parent = headerCoordinates?.takeIf { it.isAttached } ?: return
        surfaceBottom = parent.localPositionOf(coordinates, Offset.Zero).y + coordinates.size.height
    }

    fun dismissForNavigation(toHeader: Boolean) {
        suppressed = !toHeader
        flinging = false
        if (!toHeader) floatingBottomPx = 0f
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (consumed.y != 0f && sheetExpanded() && (source == NestedScrollSource.UserInput || flinging)) {
            suppressed = false
            floatingBottomPx = (floatingEdgePx + consumed.y).coerceIn(0f, compactHeightPx.toFloat())
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        flinging = true
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        flinging = false
        return Velocity.Zero
    }
}

internal fun Modifier.measureCommentsPeekSurface(state: CommentsPeekHeaderState?): Modifier =
    if (state == null) this else onPlaced(state::measureSurface)

@Composable
internal fun CommentsPeekHeader(
    state: CommentsPeekHeaderState,
    controller: CommentsScreenController,
    topInset: Dp,
    reserveUpButtonInset: Boolean,
    onClick: () -> Unit,
) {
    val settings = controller.displaySettings ?: return
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val typography = rememberContentTypography(
        preferredFont = settings.font, commentTextSize = settings.preferredTextSize,
    )
    val story = controller.story
    val title = storyTitlePresentation(story.title, story.pdfTitle, story.videoTitle)
    if (!story.isComment && title.text.isBlank()) return
    DisposableEffect(state) {
        onDispose { state.compactHeightPx = 0 }
    }
    val edgeStyle = rememberCommentsHeaderEdgeStyle(settings.effectiveHeaderEdge)
    val background = { controller.statusBarHeaderColor ?: colors.pageBackground }
    val capture = if (controller.commentActionOverlay != null && state.visible) {
        val layer = rememberGraphicsLayer()
        DisposableEffect(controller, state, layer) {
            state.layer = layer
            controller.actionPeekHeader = state
            onDispose {
                if (controller.actionPeekHeader === state) controller.actionPeekHeader = null
                state.layer = null
                state.layerBounds = Rect.Zero
            }
        }
        Modifier.onGloballyPositioned {
            state.layerBounds = Rect(it.positionInWindow(), it.size.toSize())
        }.drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            drawLayer(layer)
        }
    } else Modifier
    Column(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            layout(child.width, child.height) {
                // A drag can start on the peek and end on the moving browser sheet.
                // Its original pointer target must stay placed to deliver release and fling.
                val y = if (state.visible) {
                    (state.visibleBottomPx - state.compactHeightPx).roundToInt()
                } else {
                    -child.height
                }
                child.place(0, y)
            }
        }.then(capture)
            .then(if (state.interactive) Modifier else Modifier.clearAndSetSemantics {})
            .graphicsLayer { alpha = state.compactOpacity },
    ) {
        val domain = remember(story.url, story.isComment) { story.headerSiteDomain() }
        val favicon = remember(domain, settings.faviconProvider) {
            domain?.let { FaviconUrlBuilder.faviconUrlForHost(it, settings.faviconProvider) }
        }
        val resource = controller.headerPreviewResource
        val storyImage = story.headerImageUrl(resource).takeUnless { resource?.imageLoadFailed == true }
        PostHeaderSurface(
            modifier = Modifier.fillMaxWidth()
                .testTag("comments-peek-header")
                .onSizeChanged { state.compactHeightPx = it.height }
                .onPlaced { state.peekSurfaceCoordinates = it }
                .commentsHeaderSurface(edgeStyle, background) { state.hasFloatingEdge },
            settings = settings,
            peek = true,
            artworkOpacity = { state.peekCoverage },
            edge = edgeStyle,
            background = background,
            surfaceImageUrl = storyImage ?: favicon,
            hasStoryImage = storyImage != null,
            tintBaseColor = HarmonicTheme.targetColorScheme.cardBackground.toArgb(),
            contentModifier = Modifier.padding(top = topInset)
                // Away from the handoff the title and metrics share the surface's opacity.
                .then(if (state.storyHeaderVisible) {
                    Modifier.graphicsLayer { alpha = state.compactContentOpacity }
                } else Modifier)
                .then(if (state.interactive || state.list.isScrollInProgress || !state.visible) {
                    // A drag starting on the peek follows the same list and nested sheet
                    // as a drag on a comment, even if the peek disappears mid-gesture.
                    Modifier.nestedScroll(state)
                        .scrollable(state.list, Orientation.Vertical, reverseDirection = true)
                        .clickable(role = Role.Button, onClickLabel = "Scroll to top", onClick = onClick)
                } else Modifier)
                .layoutVerticalPadding(bottom = { edgeStyle.bottomPadding }),
        ) {
            Box(
                Modifier.commentsReadingWidth()
                    .fillMaxWidth()
                    .padding(
                        start = with(density) { controller.contentInsetLeftPx.toDp() },
                        end = with(density) { controller.contentInsetRightPx.toDp() },
                    )
                    .heightIn(min = when {
                        !story.isComment -> 56.dp
                        reserveUpButtonInset -> 52.dp
                        else -> 48.dp
                    })
                    // The host button spans 16..64dp; leave another 16dp before text.
                    .padding(start = if (reserveUpButtonInset) 80.dp else 16.dp, end = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val age = relativeTimeOnResume(story.createdAtEpochSeconds)
                    val metadataStyle = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = typography.family,
                        fontWeight = FontWeight.Normal,
                        fontSize = 12.sp,
                        lineHeight = 15.sp,
                        color = colors.onSurfaceVariant,
                    )
                    if (story.isComment) {
                        val author = story.by.orEmpty()
                        if (settings.userAvatarsEnabled && author.isNotBlank()) {
                            UserAvatar(author, Modifier.size(24.dp), settings.userAvatarOptions)
                        }
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                author.ifBlank { "Comment" },
                                modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                                color = colors.onSurface,
                                fontFamily = typography.family,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(age, modifier = Modifier.alignByBaseline(), style = metadataStyle, maxLines = 1)
                        }
                    } else Column(Modifier.weight(1f)) {
                        StoryTitleText(
                            text = title.text,
                            badge = title.badge,
                            isDead = story.isDead,
                            color = colors.onSurface,
                            fontFamily = typography.family,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            lineHeight = 18.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (domain != null) {
                                if (settings.showFavicons) {
                                    val fallback = painterResource(Res.drawable.ic_public)
                                    var faviconLoaded by remember(favicon) { mutableStateOf(false) }
                                    AsyncImage(
                                        model = favicon,
                                        contentDescription = null,
                                        placeholder = fallback,
                                        fallback = fallback,
                                        error = fallback,
                                        colorFilter = if (faviconLoaded) null else ColorFilter.tint(colors.onSurfaceVariant),
                                        onLoading = { faviconLoaded = false },
                                        onSuccess = { faviconLoaded = true },
                                        onError = { faviconLoaded = false },
                                        modifier = Modifier.size(14.dp).clip(RoundedCornerShape(3.dp)),
                                    )
                                }
                                Text(
                                    domain,
                                    modifier = Modifier.weight(1f, fill = false),
                                    style = metadataStyle,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text("\u00b7", style = metadataStyle)
                            }
                            Text(age, style = metadataStyle, maxLines = 1)
                        }
                    }
                    if (!story.isJob) HeaderPeekMetrics(controller, settings, background())
                }
            }
        }
        // Include the shadow's transparent clearance inside the fading parent layer.
        Box(Modifier.fillMaxWidth().layoutHeight { edgeStyle.edgeHeight }
            .commentsHeaderFade(edgeStyle, background) {
                if (state.hasFloatingEdge) {
                    val fadeHeight = with(density) { edgeStyle.edgeHeight.toPx() }.coerceAtLeast(1f)
                    (state.visibleBottomPx / fadeHeight).coerceAtMost(1f)
                } else 0f
            })
    }
}
