package com.simon.harmonichackernews.ui.content

import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.PostBackgroundStyle

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.offset
import kotlin.random.Random
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import com.simon.harmonichackernews.settings.PreviewTintPalette
import com.simon.harmonichackernews.settings.PreviewTintPolicy
import kotlinx.coroutines.CancellationException
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import com.simon.harmonichackernews.ui.common.presetGlass
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.rememberStoryTintColor
import dev.chrisbanes.haze.HazeInput
import org.jetbrains.compose.resources.painterResource

// Settings keep a single background layer alive while its gradient and artwork blend in or out.
internal val LocalAnimatePostBackground = staticCompositionLocalOf { false }

private val lightBlurredImageFilter = ColorFilter.tint(Color.White.copy(alpha = 0.4f), BlendMode.SrcOver)

// A stationary, single-pixel grain breaks up quantization steps after the low-opacity blur.
private val repeatImageGrain by lazy {
    val tile = ImageBitmap(32, 32)
    val canvas = Canvas(tile)
    val paint = Paint()
    val random = Random(741)
    for (y in 0 until tile.height) for (x in 0 until tile.width) {
        paint.color = if (random.nextBoolean()) Color.White else Color.Black
        canvas.drawRect(x.toFloat(), y.toFloat(), x + 1f, y + 1f, paint)
    }
    ShaderBrush(ImageShader(tile, TileMode.Repeated, TileMode.Repeated))
}

private val surfacePalettes = ResourcePreviewCache<String, PreviewTintPalette>(256)

/** A bounded decode also supplies artwork when a post header hides its thumbnail. */
@Composable
private fun rememberSurfacePainter(url: String?): Painter? {
    if (url == null) return null
    val context = LocalPlatformContext.current
    val request = remember(context, url) {
        ImageRequest.Builder(context).data(url).size(128, 128).paletteCompatible().build()
    }
    val state by rememberAsyncImagePainter(request).state.collectAsState()
    return (state as? AsyncImagePainter.State.Success)?.painter
}

@Composable
internal fun StoryRowSurfaceBackground(
    model: StoryRowModel,
    style: StoryRowStyle,
    previewAvailable: Boolean,
    baseColorArgb: Int,
    background: () -> Color,
    pageBackground: Color,
    dimAlpha: Float,
    shape: RoundedCornerShape,
    modifier: Modifier,
) {
    val url = if (previewAvailable) model.previewImageUrl else model.faviconUrl
    val bundled = if (previewAvailable) {
        model.previewImageBitmap?.let { remember(it) { BitmapPainter(it) } }
            ?: model.previewImageFallback?.let { painterResource(it) }
    } else if (!model.tintFaviconFallback) painterResource(model.faviconFallback) else null
    PostSurfaceBackground(
        modifier, shape, background, style.glassPosts, style.backgroundStyle.effective(style.glassPosts, style.tintCard, style.previewImageMode != StoryPreviewMode.OFF),
        url, bundled, baseColorArgb, style.paletteTintConfigKey, pageBackground,
        hasStoryImage = previewAvailable,
        tintOpacity = { if (style.dimClickedBackground) dimAlpha else 1f },
    )
}

@Composable
private fun rememberSurfaceSwatches(painter: Painter?, sourceKey: String?): PreviewTintPalette? {
    var palette by remember(sourceKey, painter) { mutableStateOf(sourceKey?.let { surfacePalettes[it] }) }
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    LaunchedEffect(sourceKey, painter, density, direction) {
        if (palette == null && painter != null) {
            val extract: suspend () -> PreviewTintPalette = {
                val sample = painter.toPainterPaletteSample(density, direction)
                sample.extractSwatches()
            }
            try {
                palette = paletteExtractionRunner.run {
                    if (sourceKey == null) extract() else surfacePalettes.getOrLoad(sourceKey, extract)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Keep the regular surface if a drawable cannot be sampled.
            }
        }
    }
    return palette
}

/** Only the background layer is filtered. Text, controls and the thumbnail stay sharp. */
@Composable
internal fun PostSurfaceBackground(
    modifier: Modifier,
    shape: RoundedCornerShape,
    background: () -> Color,
    glass: Boolean,
    style: PostBackgroundStyle,
    imageUrl: String?,
    bundledImage: Painter?,
    baseColorArgb: Int,
    paletteKey: String,
    pageBackground: Color,
    tintOpacity: () -> Float,
    hasStoryImage: Boolean,
    header: Boolean = false,
) {
    val animate = LocalAnimatePostBackground.current
    val glassPreferences = LocalHazePreferences.current?.glass
    val blurRadius = (if (header) glassPreferences?.headerBlurRadius else glassPreferences?.postBlurRadius)
        ?: GlassPreferences.DEFAULT_BLUR_RADIUS
    val repeatRequested = glass && style == PostBackgroundStyle.RepeatImage
    val repeatImage = repeatRequested && hasStoryImage
    val gradient = style == PostBackgroundStyle.Gradient || (repeatRequested && !hasStoryImage)
    val cachedPalette = remember(imageUrl) { imageUrl?.let { surfacePalettes[it] } }
    val painter = bundledImage ?: if (animate || repeatImage || (gradient && cachedPalette == null)) rememberSurfacePainter(imageUrl) else null
    val palette = if (animate || gradient) cachedPalette ?: rememberSurfaceSwatches(painter, imageUrl) else null
    val endpoints = remember(palette, baseColorArgb, paletteKey) {
        palette?.let {
            PreviewTintPolicy.calculateCardTint(baseColorArgb, it, paletteKey) to
                PreviewTintPolicy.calculateGradientEnd(baseColorArgb, it, paletteKey)
        }
    }
    val startColor = rememberStoryTintColor(endpoints?.first, paletteKey, pageBackground)
    val endColor = rememberStoryTintColor(endpoints?.second, paletteKey, pageBackground)
    val motion = MaterialTheme.motionScheme
    val gradientTarget = if (gradient && endColor != null) 1f else 0f
    val imageTarget = if (repeatImage && painter != null) 0.18f else 0f
    val gradientAlpha = if (animate || (header && gradient)) animateFloatAsState(gradientTarget, motion.defaultEffectsSpec(), label = "Gradient opacity") else null
    val imageAlpha = if (animate || (header && repeatImage)) animateFloatAsState(imageTarget, motion.defaultEffectsSpec(), label = "Blurred image opacity") else null
    val animatedStart = if (animate && startColor != null) animateColorAsState(startColor, motion.defaultEffectsSpec(), label = "Gradient start") else null
    val animatedEnd = if (animate && endColor != null) animateColorAsState(endColor, motion.defaultEffectsSpec(), label = "Gradient end") else null
    val paint = Modifier.drawWithCache {
        val start = background()
        val first = animatedStart?.value ?: startColor ?: start
        val brush = (animatedEnd?.value ?: endColor)?.let { end ->
            // Return to the primary tint at the header's bottom so its fading edge joins cleanly.
            if (header) Brush.linearGradient(
                listOf(end, first, start), start = Offset(size.width, 0f),
                end = Offset(size.width * 0.8f, size.height * 0.85f),
            ) else Brush.horizontalGradient(listOf(first, end))
        }
        onDrawBehind {
            drawRect(start)
            val opacity = gradientAlpha?.value ?: gradientTarget
            if (brush != null && opacity > 0f) drawRect(brush, alpha = opacity * tintOpacity())
        }
    }
    val surface = if (header) GlassSurface.Header else GlassSurface.Posts
    val preset = glassPreferences?.preset(surface) ?: surface.defaultPreset
    val artwork: @Composable (Boolean, Modifier) -> Unit = { useGlass, layer ->
        val optics = if (useGlass) Modifier.presetGlass(preset, shape, HazeInput.Content, pageBackground, artwork = true) else Modifier
        // The header container clips this oversized background. Its top rim sits above
        // the status bar while the visible bottom corners stay aligned with the content.
        val extendTop = if (header && useGlass) Modifier.layout { measurable, constraints ->
            val extra = 24.dp.roundToPx()
            val child = measurable.measure(constraints.offset(vertical = extra))
            layout(child.width, child.height - extra) { child.place(0, -extra) }
        } else Modifier
        val grain = if (repeatImage || imageAlpha != null) Modifier.drawWithContent {
            drawContent()
            val opacity = imageAlpha?.value ?: imageTarget
            if (opacity > 0f) drawRect(repeatImageGrain, alpha = opacity * 0.065f)
        } else Modifier
        Box(layer.then(extendTop).then(grain).then(optics).then(paint)) {
            if (painter != null && (repeatImage || (imageAlpha?.value ?: 0f) > 0f)) {
                val radius = if (animate) {
                    animateDpAsState(blurRadius.dp, motion.defaultEffectsSpec(), label = "Artwork blur radius")
                } else null
                Image(
                    painter = painter,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        alpha = imageAlpha?.value ?: imageTarget
                        val radiusPx = (radius?.value ?: blurRadius.dp).toPx()
                        renderEffect = BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
                        clip = true
                    },
                    contentScale = ContentScale.Crop,
                    colorFilter = if (HarmonicTheme.isDark) null else lightBlurredImageFilter,
                )
            }
        }
    }
    if (animate) {
        Crossfade(glass, modifier, animationSpec = motion.defaultEffectsSpec(), label = "Glass background") {
            artwork(it, Modifier.fillMaxSize())
        }
    } else {
        artwork(glass, modifier)
    }
}
