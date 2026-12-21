package com.simon.harmonichackernews.ui.navigation

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.simon.harmonichackernews.navigation.MainNavigationEntry
import com.simon.harmonichackernews.settings.StoryOpeningMode
import com.simon.harmonichackernews.ui.common.lerpRect
import com.simon.harmonichackernews.ui.common.roundedRectPath
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlin.math.max
import kotlin.math.min

internal fun MainNavigationScenePlan.storyOpeningRequest(mode: StoryOpeningMode): StoryOpeningSpec? {
    if (mode == StoryOpeningMode.Default || isTwoPane || surfaces.size != 2 ||
        surfaces.first().entry != MainNavigationEntry.Stories
    ) return null
    val story = current.entry as? MainNavigationEntry.Story ?: return null
    val route = story.request.route
    if (route.showWebsite || route.scrollToCommentId > 0) return null
    return StoryOpeningSpec(story.request.storyId, mode)
}

internal data class StoryOpeningSpec(val storyId: Int, val mode: StoryOpeningMode)

internal val LocalStoryOpening = compositionLocalOf<StoryOpening?> { null }

/** Owned by one push. Only the matching row and header record layers, and only during entry. */
internal class StoryOpening(val storyId: Int, val mode: StoryOpeningMode) {
    // AnimatedVisibility may compose a frame before it starts drawing. Until the clock
    // actually advances, the feed still owns all its pixels.
    var clock by mutableStateOf<State<Float>?>(null)
    private val inPlace = derivedStateOf { (clock?.value ?: 0f) == 0f }
    // Score pills sit over the crop. Remove them before scaling a thumbnail into a
    // full-width image, then bring back the header's own metrics at their resting size.
    val sourceMetricsAlpha get() = 1f - (clock?.value ?: 0f).ramp(0f, 0.16f)
    val targetMetricsAlpha get() = (clock?.value ?: 0f).ramp(0.52f, 0.82f)

    val sourceTitle = OpeningLayer(inPlace)
    val sourceImage = OpeningLayer(inPlace)
    val targetTitle = OpeningLayer()
    val targetImage = OpeningLayer()
    val row = if (mode == StoryOpeningMode.Lift || mode == StoryOpeningMode.Expand) OpeningLayer(inPlace) else null
    val header = if (mode == StoryOpeningMode.Lift) OpeningLayer() else null
    val clip = Path()
    var viewport: LayoutCoordinates? = null
}

internal class OpeningLayer(val inPlace: State<Boolean>? = null) {
    var coordinates: LayoutCoordinates? = null
    var recording: GraphicsLayer? = null

    fun bounds(origin: Offset): Rect? {
        val placed = coordinates?.takeIf { it.isAttached } ?: return null
        if (recording?.isReleased != false || placed.size.width == 0 || placed.size.height == 0) return null
        return Rect(placed.positionInRoot() - origin, placed.size.toSize())
    }
}

// Both pages stay laid out at their resting size. Replay the two different text layouts above
// their parents' clips, using the same clock that controls navigation and initial comment reveal.
@Composable
internal fun Modifier.storyOpeningLayer(element: OpeningLayer?): Modifier {
    if (element == null) return this
    val layer = rememberGraphicsLayer()
    return onPlaced { element.coordinates = it }.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        element.recording = layer
        if (element.inPlace?.value == true) drawLayer(layer)
    }
}

@Composable
internal fun Modifier.storyOpeningViewport(
    opening: StoryOpening?,
    transition: Transition<EnterExitState>,
): Modifier {
    if (opening == null) return this
    val duration = when (opening.mode) {
        StoryOpeningMode.Default -> return this
        StoryOpeningMode.Dissolve -> 220
        StoryOpeningMode.Drift -> 240
        StoryOpeningMode.Trace -> 275
        StoryOpeningMode.Bloom -> 290
        StoryOpeningMode.Glide -> 300
        StoryOpeningMode.Lift -> 345
        StoryOpeningMode.Expand -> 390
    }
    val progress = transition.animateFloat(
        transitionSpec = { tween(duration, easing = LinearEasing) },
        label = "story opening",
    ) { if (it == EnterExitState.PreEnter) 0f else 1f }
    SideEffect { opening.clock = progress }
    val page = rememberGraphicsLayer()
    val background = MaterialTheme.colorScheme.pageBackground
    return onPlaced { opening.viewport = it }.drawWithContent {
        page.record { this@drawWithContent.drawContent() }
        val time = progress.value
        if (time > 0f) drawOpening(opening, page, background, time)
    }
}

private val OpeningEasing = CubicBezierEasing(0.24f, 0f, 0.16f, 1f)
private val ImageEasing = CubicBezierEasing(0.23f, 0f, 0.13f, 1f)
private val ResizeEasing = CubicBezierEasing(0.34f, 0f, 0.23f, 1f)

private fun Float.ramp(start: Float, end: Float): Float = ((this - start) / (end - start)).coerceIn(0f, 1f)

private fun Float.fade(start: Float, end: Float): Float {
    val x = ramp(start, end)
    return x * x * (3f - 2f * x)
}

// Keep the picture continuous as the source crop gives way to the header crop. Both
// layers carry their own corner treatment, so remove the extra clip before landing.
private fun DrawScope.drawMovingImage(
    opening: StoryOpening, start: Rect, end: Rect, image: Rect, time: Float,
) = with(opening) {
    val radius = 8.dp.toPx() * time.ramp(0f, 0.16f) * (1f - time.ramp(0.65f, 1f))
    clipPath(roundedRectPath(image, radius, path = clip)) {
        drawCropLayer(sourceImage, start, image, 1f - time.fade(0.26f, 0.35f))
        drawCropLayer(targetImage, end, image, time.fade(0.1f, 0.26f))
    }
}

// Finish the axis facing the headline first. The crop can keep widening above the
// text, or keep rising beside it, without masking the first line as it fades in.
internal fun imageOpeningBounds(start: Rect, end: Rect, title: Rect?, time: Float, bloom: Boolean): Rect {
    val p = ImageEasing.transform(time)
    val crop = if (bloom) {
        val center = lerp(start.center, end.center, p)
        val extent = lerp(start.size, end.size, ResizeEasing.transform(time))
        Rect(center - Offset(extent.width, extent.height) / 2f, extent)
    } else lerpRect(start, end, p)
    if (title == null) return crop
    val settled = lerpRect(crop, end, time.fade(0.1f, 0.6f))
    return when {
        title.top >= end.bottom -> Rect(crop.left, settled.top, crop.right, settled.bottom)
        title.right <= end.left || title.left >= end.right -> Rect(settled.left, crop.top, settled.right, crop.bottom)
        else -> crop
    }
}

// For the image-led styles the text is never translated or scaled.
private fun DrawScope.drawImageOpening(
    opening: StoryOpening, page: GraphicsLayer, background: Color, time: Float,
    startTitle: Rect?, endTitle: Rect?, start: Rect?, end: Rect?,
) = with(opening) {
    val drift = mode == StoryOpeningMode.Drift
    val bloom = mode == StoryOpeningMode.Bloom
    val image = if (start != null && end != null && !drift) {
        imageOpeningBounds(start, end, endTitle, time, bloom)
    } else null
    val gap = when {
        image == null || end == null || endTitle == null -> null
        endTitle.top >= end.bottom -> endTitle.top - image.bottom
        endTitle.right <= end.left -> image.left - endTitle.right
        endTitle.left >= end.right -> endTitle.left - image.right
        else -> null
    }
    // A flush layout has no gap even at rest. In that case fade once the axis has landed.
    val ready = if (gap == null) 1f else max(gap.fade(0f, 10.dp.toPx()), time.fade(0.6f, 0.78f))
    drawRect(background, alpha = time.fade(0f, 0.44f))
    page.alpha = if (image == null) time.fade(0.24f, 0.8f)
        else time.fade(if (bloom) 0.4f else 0.32f, 0.86f) * (0.35f + 0.65f * ready)
    drawLayer(page)
    if (startTitle != null) drawOpeningLayer(sourceTitle, startTitle.topLeft, 1f - time.fade(0.02f, 0.35f))
    if (endTitle != null) drawOpeningLayer(targetTitle, endTitle.topLeft, time.fade(0.25f, 0.64f) * ready)
    if (image != null && start != null && end != null) {
        drawMovingImage(opening, start, end, image, time)
    } else {
        // Drift leaves a short gap between the two crops on long journeys. If either
        // screen omits the image there is no invented starting point for the other.
        val travel = if (start != null && end != null) (end.center - start.center).limitedTo(64.dp.toPx())
            else Offset.Zero
        if (start != null) {
            drawOpeningLayer(sourceImage, start.topLeft + travel * (0.5f * ImageEasing.transform(time)), 1f - time.fade(0.03f, 0.4f))
        }
        if (end != null) {
            val remaining = 1f - ImageEasing.transform(time.ramp(0.14f, 1f))
            val scale = if (start != null) 1f - 0.1f * remaining else 1f
            val offset = (end.center - end.topLeft) * (1f - scale) - travel * (0.5f * remaining)
            drawOpeningLayer(targetImage, end.topLeft + offset, time.fade(0.16f, 0.66f), scale)
        }
    }
}

private fun DrawScope.drawOpening(
    opening: StoryOpening,
    page: GraphicsLayer,
    background: Color,
    time: Float,
) = with(opening) {
    val origin = viewport?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
    val from = row?.bounds(origin)
    val to = header?.bounds(origin)
    val startTitle = sourceTitle.bounds(origin)
    val endTitle = targetTitle.bounds(origin)
    val startImage = sourceImage.bounds(origin)
    val endImage = targetImage.bounds(origin)
    if (mode == StoryOpeningMode.Drift || mode == StoryOpeningMode.Trace || mode == StoryOpeningMode.Bloom) {
        return@with drawImageOpening(opening, page, background, time, startTitle, endTitle, startImage, endImage)
    }
    val dissolve = mode == StoryOpeningMode.Dissolve
    val titleOnly = !dissolve && startImage == null && endImage == null
    // For a text-only post leave the headline in place until adjacent rows start clearing.
    val p = OpeningEasing.transform(if (titleOnly) time.ramp(0.13f, 1f) else time)
    val image = if (!dissolve && startImage != null && endImage != null) lerpRect(startImage, endImage, p) else null
    val movingHeader = if (from != null && to != null) lerpRect(from, to, p) else null
    val titleTravel = travel(startTitle, endTitle, 14.dp.toPx())

    // Move the metadata and actions with their title so long headlines never cross them.
    // The title must also clear the lower edge when a thumbnail grows into a wide image.
    val remaining = 1f - p
    val headerShift = if (movingHeader != null && to != null) movingHeader.top - to.top else 0f
    val shift = when {
        movingHeader != null -> headerShift
        dissolve || titleOnly -> -titleTravel.y * remaining
        else -> -titleTravel.y.coerceIn(-48.dp.toPx(), 48.dp.toPx()) * remaining
    }
    // A compact header can start above the expanding page and cross the feed toolbar.
    // Keep its leading edge inside the reveal, including a header-only preview.
    val expanding = mode == StoryOpeningMode.Expand
    val pageY = when {
        expanding && from != null && image == null && endImage != null -> from.top * remaining
        image != null && endImage != null && endTitle != null && endTitle.top >= endImage.bottom ->
            max(shift, image.bottom - endImage.bottom)
        expanding && from != null && endTitle != null -> max(shift, (from.top - endTitle.top) * remaining)
        else -> shift
    }

    // Clear the feed before revealing cached replies. Otherwise both sets of text remain
    // legible in the same space halfway through a simple crossfade.
    page.alpha = when {
        dissolve -> time.fade(0.17f, 0.74f)
        movingHeader != null -> time.fade(0.48f, 0.88f)
        else -> time.fade(0.24f, 0.78f)
    }
    val pageOffset = if (movingHeader == null) pageY else 0f
    if (expanding && from != null) {
        // Soften the surrounding feed before the growing window cuts across its text.
        drawRect(background, alpha = time.fade(0.08f, 0.62f))
        drawOpeningLayer(row, from.topLeft, 1f - time.fade(0f, 0.22f))
        val window = lerpRect(from, size.toRect(), p)
        clipPath(roundedRectPath(window, (1f - p) * 12.dp.toPx(), path = clip)) {
            drawRect(background, alpha = time.fade(0f, 0.23f))
            withTransform({ translate(0f, pageOffset) }) { drawLayer(page) }
        }
    } else {
        drawRect(background, alpha = time.fade(0f, if (dissolve) 0.46f else 0.38f))
        withTransform({ translate(0f, pageOffset) }) { drawLayer(page) }
        if (from != null) {
            val position = movingHeader ?: from
            // While the lifted surface is translucent, keep neighboring rows from
            // showing through its headline as it crosses the previous story.
            if (movingHeader != null && time < 0.38f) {
                clipPath(roundedRectPath(position, (1f - p) * 10.dp.toPx(), path = clip)) {
                    drawRect(background)
                }
            }
            drawOpeningLayer(row, position.topLeft, 1f - time.fade(0f, 0.28f), position.width / from.width)
        }
        if (to != null) {
            val position = (movingHeader ?: to).translate(0f, pageY - headerShift)
            if (p > 0.99f) {
                drawOpeningLayer(header, position.topLeft, 1f, position.width / to.width)
            } else clipPath(roundedRectPath(position, (1f - p) * 10.dp.toPx(), path = clip)) {
                drawOpeningLayer(header, position.topLeft, time.fade(0.08f, 0.57f), position.width / to.width)
            }
        }
    }

    if (startTitle != null) {
        val offset = when {
            movingHeader != null && from != null -> movingHeader.topLeft - from.topLeft
            startImage != null && startTitle.top >= startImage.bottom ->
                Offset(0f, if (image == null) 0f else image.bottom - startImage.bottom)
            titleOnly -> titleTravel * p
            else -> Offset(titleTravel.x, titleTravel.y.coerceIn(-36.dp.toPx(), 36.dp.toPx())) * p
        }
        val alpha = when {
            titleOnly -> 1f - time.fade(0.19f, 0.39f)
            dissolve -> 1f - time.fade(0f, 0.36f)
            movingHeader != null -> 1f - time.fade(0f, 0.22f)
            else -> 1f - time.fade(0f, 0.3f)
        }
        drawOpeningLayer(sourceTitle, startTitle.topLeft + offset, alpha)
    }
    if (endTitle != null) {
        // Keep the destination's line breaks. A side thumbnail needs horizontal room
        // before the title can appear, especially when coming from a full-width image.
        val available = when {
            image != null && endImage != null && endTitle.right <= endImage.left ->
                1f - (endTitle.right - image.left).fade(0f, 36.dp.toPx())
            image != null && endImage != null && endTitle.left >= endImage.right ->
                1f - (image.right - endTitle.left).fade(0f, 36.dp.toPx())
            movingHeader != null && to != null ->
                (movingHeader.height - (endTitle.bottom - to.top)).fade(-16.dp.toPx(), 0f)
            else -> 1f
        }
        val position = endTitle.topLeft + Offset(-titleTravel.x * remaining, pageY)
        val alpha = if (titleOnly) time.fade(0.26f, 0.53f) else time.fade(if (dissolve) 0.16f else 0.24f, 0.6f)
        drawOpeningLayer(targetTitle, position, alpha * available, 0.95f + 0.05f * p)
    }

    if (image != null && startImage != null && endImage != null) {
        drawMovingImage(opening, startImage, endImage, image, time)
    } else {
        val imageShift = travel(startImage, endImage, 16.dp.toPx())
        if (startImage != null) {
            drawOpeningLayer(sourceImage, startImage.topLeft + imageShift * p, 1f - time.fade(0f, 0.42f))
        }
        if (endImage != null) {
            val offset = if (expanding) Offset(0f, pageY) else -imageShift * remaining
            drawOpeningLayer(targetImage, endImage.topLeft + offset, time.fade(0.13f, 0.68f))
        }
    }
}

private fun Offset.limitedTo(distance: Float) = this * min(1f, distance / getDistance().coerceAtLeast(1f))

private fun StoryOpening.travel(start: Rect?, end: Rect?, maxShift: Float): Offset {
    if (start == null || end == null) return Offset.Zero
    val delta = end.topLeft - start.topLeft
    return if (mode == StoryOpeningMode.Dissolve) delta.limitedTo(maxShift) else delta
}

private fun DrawScope.drawCropLayer(element: OpeningLayer, bounds: Rect, destination: Rect, alpha: Float) {
    val scale = max(destination.width / bounds.width, destination.height / bounds.height)
    drawOpeningLayer(element, destination.center - Offset(bounds.width, bounds.height) * (scale / 2f), alpha, scale)
}

private fun DrawScope.drawOpeningLayer(element: OpeningLayer, offset: Offset, alpha: Float, scale: Float = 1f) {
    if (alpha <= 0f) return
    val layer = element.recording?.takeUnless { it.isReleased } ?: return
    layer.alpha = alpha
    withTransform({
        translate(offset.x, offset.y)
        scale(scale, scale, Offset.Zero)
    }) { drawLayer(layer) }
}
