package com.simon.harmonichackernews.ui.navigation

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.PathEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import kotlin.math.abs

internal val ActivityNavigationTransitionOffset = 96.dp
const val ActivityNavigationTransitionDurationMillis = 450
internal const val ActivityNavigationFadeDurationMillis = 83
internal const val ActivityNavigationOpenFadeDelayMillis = 50
internal const val ActivityNavigationCloseFadeDelayMillis = 35
const val ActivityNavigationOpenContentOpaqueMillis =
    ActivityNavigationOpenFadeDelayMillis + ActivityNavigationFadeDurationMillis

/** The containing page's live transition; absent when no navigation animation is used. */
internal val LocalActivityNavigationTransition =
    staticCompositionLocalOf<Transition<EnterExitState>?> { null }

/** Marks an explicit completion action as forward navigation before its entry is removed. */
internal val LocalActivityNavigationForwardExit = staticCompositionLocalOf<() -> Unit> { {} }

/** Translate pixels without changing the coordinates used to recalculate pane safe areas. */
internal fun Modifier.navigationSurfaceTranslation(offset: DrawScope.() -> Float): Modifier =
    drawWithContent {
        val translation = offset()
        withTransform({ translate(left = translation) }) {
            this@drawWithContent.drawContent()
        }
    }

internal fun activityNavigationOpenContentTransform(
    transitionOffsetPx: Int,
): ContentTransform = ContentTransform(
    targetContentEnter = slideInHorizontally(
        tween(
            ActivityNavigationTransitionDurationMillis,
            easing = activityNavigationEasing(),
        ),
    ) { transitionOffsetPx } + fadeIn(
        tween(
            ActivityNavigationFadeDurationMillis,
            ActivityNavigationOpenFadeDelayMillis,
            LinearEasing,
        ),
    ),
    initialContentExit = slideOutHorizontally(
        tween(
            ActivityNavigationTransitionDurationMillis,
            easing = activityNavigationEasing(),
        ),
    ) { -transitionOffsetPx },
    targetContentZIndex = 1f,
)

internal fun activityNavigationPopContentTransform(
    transitionOffsetPx: Int,
): ContentTransform = ContentTransform(
    targetContentEnter = slideInHorizontally(
        tween(
            ActivityNavigationTransitionDurationMillis,
            easing = activityNavigationEasing(),
        ),
    ) { -transitionOffsetPx },
    initialContentExit = slideOutHorizontally(
        tween(
            ActivityNavigationTransitionDurationMillis,
            easing = activityNavigationEasing(),
        ),
    ) { transitionOffsetPx } + fadeOut(
        tween(
            ActivityNavigationFadeDurationMillis,
            ActivityNavigationCloseFadeDelayMillis,
            LinearEasing,
        ),
    ),
    targetContentZIndex = -1f,
)

/**
 * Recreates the platform activity surface used by Android's default open/close animations.
 *
 * Android fills the gap left by the translated destination with a stretched sample of the window's
 * edge. The destination is recorded once per transition frame for edge sampling, its edge is
 * stretched into the exposed gap, and the destination itself is drawn translated. A parent layer
 * then applies alpha once to the combined result, matching the platform surface composition.
 */
@Composable
internal fun ActivityNavigationTransitionViewport(
    transition: Transition<EnterExitState>,
    transitionOffsetPx: Int,
    baseTranslationX: () -> Float = { 0f },
    skipExitAnimation: Boolean = false,
    forwardExit: Boolean = false,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    surfaceVisible: Boolean = true,
    opening: StoryOpening? = null,
    content: @Composable () -> Unit,
) {
    val transitionTranslationX by transition.animateFloat(
        transitionSpec = {
            if (opening != null || (targetState != EnterExitState.Visible && skipExitAnimation)) {
                snap()
            } else {
                tween(
                    durationMillis = ActivityNavigationTransitionDurationMillis,
                    easing = activityNavigationEasing(),
                )
            }
        },
        label = "activity navigation translation",
    ) { state ->
        when (state) {
            EnterExitState.Visible -> 0f
            EnterExitState.PreEnter -> if (opening == null) transitionOffsetPx.toFloat() else 0f
            EnterExitState.PostExit -> if (forwardExit) -transitionOffsetPx.toFloat() else transitionOffsetPx.toFloat()
        }
    }
    val transitionAlpha by transition.animateFloat(
        transitionSpec = {
            if (opening != null || (targetState != EnterExitState.Visible && skipExitAnimation)) {
                snap()
            } else {
                tween(
                    durationMillis = ActivityNavigationFadeDurationMillis,
                    delayMillis = if (targetState == EnterExitState.Visible) {
                        ActivityNavigationOpenFadeDelayMillis
                    } else {
                        ActivityNavigationCloseFadeDelayMillis
                    },
                    easing = LinearEasing,
                )
            }
        },
        label = "activity navigation alpha",
    ) { state ->
        if (state == EnterExitState.Visible || opening != null) 1f else 0f
    }

    ActivityNavigationViewportLayout(
        translationX = { baseTranslationX() + transitionTranslationX },
        alpha = { transitionAlpha },
        modifier = modifier,
        contentModifier = contentModifier.storyOpeningViewport(opening, transition),
        surfaceVisible = surfaceVisible,
        content = content,
    )
}

@Composable
internal fun ActivityNavigationViewportLayout(
    translationX: () -> Float,
    alpha: () -> Float,
    modifier: Modifier,
    contentModifier: Modifier,
    surfaceVisible: Boolean = true,
    content: @Composable () -> Unit,
) {
    val destinationLayer = rememberGraphicsLayer()
    SideEffect {
        // Covered entries keep their composition but no longer draw, so the draw callback
        // cannot release their buffer. Do it here even if their retained offset is nonzero.
        if (!surfaceVisible) destinationLayer.compositingStrategy = CompositingStrategy.Auto
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer {
                this.alpha = alpha()
            },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent destination@{
                    if (!surfaceVisible) return@destination
                    // Translation changes drawing only; reading it here keeps the animation
                    // from recomposing the viewport on every frame.
                    val offset = translationX()
                    if (abs(offset) < 0.01f) {
                        // The sampled surface is unused at rest; do not retain its GPU buffer.
                        destinationLayer.compositingStrategy = CompositingStrategy.Auto
                        drawContent()
                        return@destination
                    }

                    // Sample pixels instead of replaying child RenderNodes and rounded clips
                    // under the extreme scale of the one-pixel edge (#416, Android 11). The
                    // parent's alpha stops providing offscreen isolation after the short fade,
                    // while the slide is still running. Rasterize throughout translation; the
                    // parent still applies alpha once to the combined page and edge.
                    destinationLayer.compositingStrategy = CompositingStrategy.Offscreen
                    // Refresh every frame, then reuse the recording for both the surface and edge.
                    destinationLayer.record { this@destination.drawContent() }
                    withTransform({ translate(left = offset) }) {
                        drawLayer(destinationLayer)
                    }
                    val extensionWidth = abs(offset).coerceAtMost(size.width)
                    if (offset > 0f) {
                        drawActivityNavigationEdge(
                            layer = destinationLayer,
                            extensionLeft = 0f,
                            extensionWidth = extensionWidth,
                            sourceLeft = ActivityNavigationEdgeSampleX,
                        )
                    } else {
                        val extensionLeft = size.width - extensionWidth
                        drawActivityNavigationEdge(
                            layer = destinationLayer,
                            extensionLeft = extensionLeft,
                            extensionWidth = extensionWidth,
                            sourceLeft = size.width - ActivityNavigationEdgeSampleX - 1f,
                        )
                    }
                }
                .then(contentModifier),
        ) {
            content()
        }
    }
}

private fun DrawScope.drawActivityNavigationEdge(
    layer: androidx.compose.ui.graphics.layer.GraphicsLayer,
    extensionLeft: Float,
    extensionWidth: Float,
    sourceLeft: Float,
) {
    val extensionRight = extensionLeft + extensionWidth
    val edgeTransform = Matrix().apply {
        this[0, 0] = extensionWidth.coerceAtLeast(1f)
        this[3, 0] = extensionLeft - this[0, 0] * sourceLeft
    }
    clipRect(left = extensionLeft, right = extensionRight) {
        withTransform({ transform(edgeTransform) }) {
            drawLayer(layer)
        }
    }
}

// Sample inside the texture so filtering never mixes the edge with transparent padding.
private const val ActivityNavigationEdgeSampleX = 4.5f

internal fun activityNavigationEasing(): Easing = PathEasing(
    Path().apply {
        moveTo(0f, 0f)
        cubicTo(0.05f, 0f, 0.133333f, 0.06f, 0.166666f, 0.4f)
        cubicTo(0.208333f, 0.82f, 0.25f, 1f, 1f, 1f)
    },
)
