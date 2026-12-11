package com.simon.harmonichackernews.ui.comments

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.painter.Painter
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.ui.content.LocalAnimatePostBackground
import com.simon.harmonichackernews.ui.content.PostSurfaceBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.CommentsHeaderEdge
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import dev.chrisbanes.haze.HazeState

/** Shared by the scrolling story surface and its compact overlay. Read in layout/draw. */
internal class CommentsHeaderEdgeStyle(
    radius: State<Dp>, padding: State<Dp>, shadow: State<Dp>, spacing: State<Dp>, fade: State<Float>,
) {
    val bottomRadius by radius
    val bottomPadding by padding
    val shadowElevation by shadow
    val edgeHeight by spacing
    val fadeAlpha by fade
}

@Composable
internal fun rememberCommentsHeaderEdgeStyle(edge: CommentsHeaderEdge?): CommentsHeaderEdgeStyle {
    val radius = animateDpAsState(if (edge == CommentsHeaderEdge.ROUNDED) 24.dp else 0.dp, tween(240))
    val padding = animateDpAsState(if (edge != null && edge != CommentsHeaderEdge.FADE) 12.dp else 0.dp, tween(240))
    val shadow = animateDpAsState(if (edge == CommentsHeaderEdge.SHADOW) 1.5.dp else 0.dp, tween(240))
    val spacing = animateDpAsState(when {
        edge == null -> 8.dp
        edge == CommentsHeaderEdge.FADE -> 32.dp
        else -> 16.dp
    }, tween(240))
    val fade = animateFloatAsState(if (edge == CommentsHeaderEdge.FADE) 1f else 0f, tween(240))
    return remember(radius, padding, shadow, spacing, fade) {
        CommentsHeaderEdgeStyle(radius, padding, shadow, spacing, fade)
    }
}

internal fun Modifier.commentsHeaderSurface(
    edge: CommentsHeaderEdgeStyle,
    color: () -> Color,
    showShadow: () -> Boolean = { true },
): Modifier =
    graphicsLayer {
        // Retain one layer through zero elevation so changing styles cannot flash an old outline.
        shadowElevation = if (showShadow()) edge.shadowElevation.toPx() else 0f
        shape = RoundedCornerShape(bottomStart = edge.bottomRadius, bottomEnd = edge.bottomRadius)
        clip = true
    }.drawBehind { drawRect(color()) }

internal fun Modifier.commentsHeaderFade(
    edge: CommentsHeaderEdgeStyle,
    color: () -> Color,
    opacity: () -> Float = { 1f },
): Modifier =
    graphicsLayer { alpha = edge.fadeAlpha * opacity() }.drawWithCache {
        val tint = color()
        val brush = Brush.verticalGradient(
            0f to tint,
            0.25f to tint.copy(alpha = tint.alpha * 0.84f),
            0.55f to tint.copy(alpha = tint.alpha * 0.42f),
            1f to tint.copy(alpha = 0f),
        )
        onDrawBehind { drawRect(brush) }
    }

private fun Modifier.blendArtworkIntoFade(edge: CommentsHeaderEdgeStyle, background: () -> Color): Modifier =
    drawWithCache {
        val tint = background()
        val band = Rect(0f, (size.height - edge.edgeHeight.toPx()).coerceAtLeast(0f), size.width, size.height)
        val brush = Brush.verticalGradient(listOf(tint.copy(alpha = 0f), tint), startY = band.top, endY = band.bottom)
        onDrawWithContent {
            drawContent()
            // The fade below the action row starts at the header tint across its entire width.
            if (edge.fadeAlpha > 0f && !band.isEmpty) drawRect(brush, band.topLeft, band.size, alpha = edge.fadeAlpha)
        }
    }

@Composable
internal fun PostHeaderSurface(
    modifier: Modifier,
    contentModifier: Modifier,
    settings: CommentDisplaySettings,
    edge: CommentsHeaderEdgeStyle,
    background: () -> Color,
    surfaceImageUrl: String?,
    hasStoryImage: Boolean,
    tintBaseColor: Int,
    bundledImage: Painter? = null,
    progress: () -> Float = { 1f },
    peek: Boolean = false,
    artworkOpacity: () -> Float = { 1f },
    summaryBackdrop: HazeState? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(modifier) {
        if (LocalAnimatePostBackground.current || settings.hasArtworkHeader ||
            (LocalPostHeaderArtwork.current?.toolbarHeightPx ?: 0) > 0
        ) {
            val style = settings.headerTint.backgroundStyle.effective(settings.showHeaderPreviewImage)
            val fade = if (style == PostBackgroundStyle.RepeatImage && hasStoryImage) {
                Modifier.blendArtworkIntoFade(edge, background)
            } else Modifier
            PostSurfaceBackground(
                modifier = Modifier.matchParentSize().sharedHazeSource(summaryBackdrop)
                    .capturePostHeaderArtwork(peek, artworkOpacity)
                    .graphicsLayer { alpha = progress() }.then(fade),
                shape = RoundedCornerShape(bottomStart = edge.bottomRadius, bottomEnd = edge.bottomRadius),
                background = background,
                glass = settings.glassHeader,
                style = style,
                imageUrl = surfaceImageUrl,
                bundledImage = bundledImage,
                baseColorArgb = tintBaseColor,
                paletteKey = settings.paletteTintMode,
                pageBackground = MaterialTheme.colorScheme.pageBackground,
                tintOpacity = { 1f },
                hasStoryImage = hasStoryImage,
                header = true,
            )
        }
        Column(contentModifier, content = content)
    }
}
