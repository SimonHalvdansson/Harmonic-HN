package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.ui.theme.pageBackground

internal val CommentDisplaySettings.hasArtworkHeader: Boolean
    get() = glassHeader || headerTint.backgroundStyle.effective(showHeaderPreviewImage) != PostBackgroundStyle.Solid

internal class PostHeaderArtwork {
    class Source(val layer: GraphicsLayer, val opacity: () -> Float)
    var header by mutableStateOf<Source?>(null)
    var peek by mutableStateOf<Source?>(null)
    var pinnedHeaderLayer by mutableStateOf<GraphicsLayer?>(null)
    var toolbarHeightPx by mutableIntStateOf(0)
    var viewportTop by mutableFloatStateOf(0f)
}

internal val LocalPostHeaderArtwork = staticCompositionLocalOf<PostHeaderArtwork?> { null }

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
    solidProtection: @Composable () -> Unit,
) {
    if (statusBarHeight <= 0.dp) return
    val artwork = LocalPostHeaderArtwork.current
    if (artwork == null) {
        Box(modifier) { solidProtection() }
        return
    }
    var barTop by remember { mutableFloatStateOf(0f) }
    // The viewport moves with the sheet, but stays pinned when the list scrolls.
    // A retained two-pane host can already be travelling with the viewport.
    val sheetTop = { (artwork.viewportTop - barTop).coerceAtLeast(0f) }
    val bar = modifier.fillMaxWidth()
        .onGloballyPositioned { barTop = it.positionInWindow().y }
        .drawWithContent {
            val top = sheetTop()
            if (top < statusBarHeight.toPx()) {
                translate(top = top) { this@drawWithContent.drawContent() }
            }
        }
    // Fit just the gradient to the overlap. The artwork keeps its original scale
    // so the pixels behind the clock line up with the moving header below it.
    val mask = Modifier.drawWithContent {
        val overlap = (1f - sheetTop() / statusBarHeight.toPx()).coerceAtLeast(0f)
        scale(1f, overlap, Offset.Zero) { this@drawWithContent.drawContent() }
    }
    if (!useArtwork) {
        Box(bar.then(mask)) { solidProtection() }
        return
    }
    Box(bar.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; clip = true }) {
        Box(Modifier.matchParentSize().drawWithContent {
            drawContent()
            if (modalScrimAlpha > 0f) drawRect(Color.Black, alpha = modalScrimAlpha, blendMode = BlendMode.SrcAtop)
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
        Box(Modifier.graphicsLayer { blendMode = BlendMode.DstIn }.then(mask)) { solidProtection() }
    }
}
