package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalPlatformWindowInsets
import androidx.compose.ui.platform.PlatformInsets
import androidx.compose.ui.platform.PlatformWindowInsets
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.runBlocking
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalMaterial3Api::class, InternalComposeUiApi::class)
class PullToRefreshIndicatorTest {
    @Test
    fun diskStaysRoundAboveTheCoverAndSettlesBelowATallStatusBar() = SwingUtilities.invokeAndWait {
        val state = PullToRefreshState()
        val insets = object : PlatformWindowInsets {
            override val displayCutout = PlatformInsets(top = 12)
            override val systemBars = PlatformInsets(top = 64)
        }
        val scheme = lightColorScheme(primary = Color.White, surfaceContainerLowest = Color.White)
        val scene = ImageComposeScene(120, 150, Density(1f)) {
            CompositionLocalProvider(LocalPlatformWindowInsets provides insets) {
                MaterialTheme(colorScheme = scheme) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        PullToRefreshOverlay {
                            Box(Modifier.fillMaxSize()) { HarmonicPullToRefreshIndicator(state, false) }
                        }
                        Box(Modifier.fillMaxWidth().height(64.dp).zIndex(100.5f).background(Color.Red))
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun centerColumn(fraction: Float): List<Float> {
                runBlocking { state.snapTo(fraction) }
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    val pixels = it.toComposeImageBitmap().toPixelMap()
                    (0 until pixels.height).map { y -> pixels[60, y].green }
                }
            }
            fun diskRows(fraction: Float): List<Int> {
                val column = centerColumn(fraction)
                return column.indices.filter { column[it] > 0.9f }
            }
            assertTrue(centerColumn(0.0625f).max() in 0.45f..0.55f)
            assertTrue(centerColumn(0.125f).max() > 0.99f)
            val early = diskRows(0.25f)
            // A rasterized circle's edge can fall below the brightness cutoff for one pixel.
            assertTrue(early.size in 19..20, "Expected a complete 20px disk, found ${early.size} bright rows")
            assertTrue(early.first() >= insets.displayCutout.top && early.last() < insets.systemBars.top)
            val resting = diskRows(1f)
            assertTrue(resting.size in 39..40)
            assertTrue(resting.first() - insets.systemBars.top in 8..9)
            assertTrue(centerColumn(0.0625f).max() in 0.45f..0.55f)
            assertTrue(centerColumn(0f).max() == 0f)
        } finally {
            scene.close()
        }
    }
}
