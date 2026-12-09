package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.ui.theme.pageBackground

internal val CommentDisplaySettings.hasArtworkHeader: Boolean
    get() = glassHeader || headerTint.backgroundStyle == PostBackgroundStyle.Gradient

internal fun LazyListState.statusBarScrollFraction(insetPx: Int): Float =
    if (firstVisibleItemIndex > 0) 1f else
        (firstVisibleItemScrollOffset.toFloat() / insetPx.coerceAtLeast(1)).coerceIn(0f, 1f)

internal class PostHeaderArtwork(initialList: LazyListState? = null) {
    class Source(val layer: GraphicsLayer, val opacity: () -> Float)
    var header by mutableStateOf<Source?>(null)
    var peek by mutableStateOf<Source?>(null)
    var commentsHeader by mutableStateOf<CommentsPeekHeaderState?>(null)
    var list by mutableStateOf(initialList)
    var pinnedHeaderLayer by mutableStateOf<GraphicsLayer?>(null)
    var toolbarHeightPx by mutableIntStateOf(0)
    var viewportTop by mutableFloatStateOf(0f)
    var fadeEdgeBottom by mutableStateOf<FloatState?>(null)
}

internal val LocalPostHeaderArtwork = staticCompositionLocalOf<PostHeaderArtwork?> { null }

/** Follow the preview image (or the header surface for a text-only post) as it leaves the inset. */
@Composable
internal fun Modifier.trackStatusBarFadeEdge(enabled: Boolean, header: () -> LayoutCoordinates?): Modifier {
    val artwork = LocalPostHeaderArtwork.current ?: return this
    if (!enabled) return this
    val bottom = remember { mutableFloatStateOf(0f) }
    DisposableEffect(artwork, bottom) {
        artwork.fadeEdgeBottom = bottom
        onDispose { if (artwork.fadeEdgeBottom === bottom) artwork.fadeEdgeBottom = null }
    }
    return onGloballyPositioned { edge ->
        val origin = header()?.takeIf { it.isAttached } ?: return@onGloballyPositioned
        bottom.floatValue = origin.localPositionOf(edge, Offset(0f, edge.size.height.toFloat())).y
    }
}

/** Share the painted background only. The moving thumbnail, title and comments stay below the icons. */
@Composable
internal fun Modifier.capturePostHeaderArtwork(peek: Boolean, opacity: () -> Float): Modifier {
    val artwork = LocalPostHeaderArtwork.current ?: return this
    val layer = artwork.pinnedHeaderLayer?.takeUnless { peek } ?: rememberGraphicsLayer()
    val currentOpacity by rememberUpdatedState(opacity)
    DisposableEffect(artwork, layer, peek) {
        val source = PostHeaderArtwork.Source(layer) { currentOpacity() }
        if (peek) artwork.peek = source else artwork.header = source
        onDispose {
            if (artwork.peek === source) artwork.peek = null
            if (artwork.header === source) artwork.header = null
        }
    }
    // Record one continuous surface, including the portion drawn in the desktop toolbar.
    // The scrolling header clips the extra pixels above its own bounds.
    val extra = artwork.toolbarHeightPx
    val extended = if (extra == 0) this else layout { measurable, constraints ->
        val child = measurable.measure(constraints.offset(vertical = extra))
        layout(child.width, child.height - extra) { child.place(0, -extra) }
    }
    return extended.drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        drawLayer(layer)
    }
}

@Composable
fun PostHeaderStatusBarProtection(
    statusBarHeight: Dp,
    useArtwork: Boolean,
    modifier: Modifier = Modifier,
    modalScrimAlpha: Float = 0f,
    headerCoverage: Float = 1f,
    headerOffsetPx: (() -> Float)? = null,
    solidProtection: @Composable () -> Unit,
) {
    if (statusBarHeight <= 0.dp) return
    val artwork = LocalPostHeaderArtwork.current
    if (artwork == null) {
        Box(modifier) { solidProtection() }
        return
    }
    var barTop by remember { mutableFloatStateOf(0f) }
    val fadingBar = modifier.fillMaxWidth()
        .onGloballyPositioned { barTop = it.positionInWindow().y }
        .graphicsLayer {
            val list = artwork.list
            val scroll = list?.statusBarScrollFraction(statusBarHeight.roundToPx()) ?: 0f
            val top = headerOffsetPx?.invoke() ?: if (list?.firstVisibleItemIndex == 0) {
                artwork.viewportTop - barTop - list.firstVisibleItemScrollOffset
            } else Float.NEGATIVE_INFINITY
            val coverage = ((top + (artwork.fadeEdgeBottom?.floatValue ?: 0f)) / statusBarHeight.toPx())
                .coerceIn(0f, 1f)
            // Keep the image-edge fade while the post is visible. As comments enter the inset,
            // restore the page scrim, including after the lazy list recycles the entire header.
            val commentsCoverage = artwork.commentsHeader?.let { 1f - it.statusBarCoverage } ?: 0f
            alpha = minOf(scroll, coverage + commentsCoverage)
            compositingStrategy = if (useArtwork) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            clip = useArtwork
        }
    if (!useArtwork) {
        Box(fadingBar) { solidProtection() }
        return
    }
    Box(fadingBar) {
        Box(Modifier.matchParentSize().drawWithCache {
            val sheetTop = (artwork.viewportTop - barTop).coerceAtLeast(0f)
            val reach = statusBarHeight.toPx()
            val browserFade = if (sheetTop > 0f && sheetTop < size.height + reach) {
                Brush.verticalGradient(
                    listOf(Color.Transparent, Color.Black), startY = sheetTop - reach, endY = sheetTop,
                )
            } else null
            onDrawWithContent {
                if (browserFade != null) clipRect(bottom = minOf(sheetTop, size.height)) {
                    // Extend the header's top edge into the newly exposed inset, then let
                    // the browser background take over as the sheet moves farther away.
                    scale(1f, size.height.coerceAtLeast(1f), Offset.Zero) {
                        this@onDrawWithContent.drawContent()
                    }
                    drawRect(browserFade, blendMode = BlendMode.DstIn)
                }
                if (sheetTop < size.height) clipRect(top = sheetTop) {
                    this@onDrawWithContent.drawContent()
                }
                if (modalScrimAlpha > 0f) drawRect(Color.Black, alpha = modalScrimAlpha, blendMode = BlendMode.SrcAtop)
            }
        }.background(MaterialTheme.colorScheme.pageBackground)) {
            @Composable fun Surface(source: PostHeaderArtwork.Source?) {
                if (source != null) Spacer(
                    Modifier.matchParentSize().graphicsLayer {
                        alpha = source.opacity() * headerCoverage
                        clip = true
                    }.drawBehind { drawLayer(source.layer) },
                )
            }
            Surface(artwork.header)
            Surface(artwork.peek)
        }
        // The platform scrim supplies both the measured height and the per-pixel opacity.
        Box(Modifier.graphicsLayer { blendMode = BlendMode.DstIn }) { solidProtection() }
    }
}
