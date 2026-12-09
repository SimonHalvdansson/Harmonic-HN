package com.simon.harmonichackernews.ui.common

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.LayerOutsets
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.simon.harmonichackernews.ui.theme.HarmonicTheme

@OptIn(ExperimentalMaterial3Api::class)
private data class RefreshIndicator(
    val state: PullToRefreshState,
    val isRefreshing: Boolean,
    val includeTopInset: Boolean,
)

private val LocalRefreshIndicatorOverlay = staticCompositionLocalOf<MutableState<RefreshIndicator?>?> { null }
private val RefreshShadowOutsets = LayerOutsets(8.dp)

/** Draw the active list's disk above the Android pane's status-bar protection. */
@Composable
fun BoxScope.PullToRefreshOverlay(showIndicator: Boolean = true, content: @Composable () -> Unit) {
    val active = remember { mutableStateOf<RefreshIndicator?>(null) }
    CompositionLocalProvider(LocalRefreshIndicatorOverlay provides active, content = content)
    if (showIndicator) {
        active.value?.let { RefreshDisk(it, Modifier.align(Alignment.TopCenter).zIndex(101f)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HarmonicPullToRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
    includeTopInset: Boolean = true,
) {
    val visible by remember(state) { derivedStateOf { state.distanceFraction > 0f } }
    if (!visible) return
    val indicator = remember(state, isRefreshing, includeTopInset) {
        RefreshIndicator(state, isRefreshing, includeTopInset)
    }
    val overlay = LocalRefreshIndicatorOverlay.current
    if (overlay == null) {
        RefreshDisk(indicator, modifier)
    } else {
        DisposableEffect(overlay, indicator) {
            overlay.value = indicator
            onDispose { if (overlay.value === indicator) overlay.value = null }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RefreshDisk(indicator: RefreshIndicator, modifier: Modifier) {
    val (state, isRefreshing, includeTopInset) = indicator
    val scheme = MaterialTheme.colorScheme
    val surface = if (HarmonicTheme.isDark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest
    val safeDrawing = WindowInsets.safeDrawing
    val cutout = WindowInsets.displayCutout
    Box(
        modifier = modifier.size(40.dp).graphicsLayer {
            val fraction = state.distanceFraction
            val reveal = (fraction * 2f).coerceIn(0f, 1f)
            val safeTop = if (includeTopInset) safeDrawing.getTop(this).toFloat() else 0f
            val startTop = if (includeTopInset) cutout.getTop(this).toFloat() else 0f
            val threshold = PullToRefreshDefaults.PositionalThreshold.toPx()
            val restingTop = maxOf(threshold - size.height, safeTop + 8.dp.toPx())
            // Grow from the top edge without drawing any part of the disk offscreen.
            transformOrigin = TransformOrigin(0.5f, 0f)
            scaleX = reveal
            scaleY = reveal
            // Fade only while the disk is smaller than a quarter of its full diameter.
            alpha = (reveal / 0.25f).coerceAtMost(1f)
            outsets = RefreshShadowOutsets
            translationY = startTop + (restingTop - startTop) * fraction.coerceIn(0f, 1f) +
                threshold * (fraction - 1f).coerceAtLeast(0f)
        }.shadow(4.dp, CircleShape).background(surface),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(isRefreshing) { refreshing ->
            HarmonicLoadingIndicator(
                modifier = Modifier.size(28.dp).graphicsLayer {
                    rotationZ = if (refreshing) 0f else (state.distanceFraction - 1f).coerceAtLeast(0f) * 180f
                },
                color = scheme.primary,
                progress = if (refreshing) null else ({ state.distanceFraction }),
            )
        }
    }
}
