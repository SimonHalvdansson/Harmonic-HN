package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import com.simon.harmonichackernews.ui.theme.pageBackground
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PostHeaderStatusBarProtectionTest {
    @Test
    fun scrimStaysOverImageTitleAndThreadInBothScrollDirections() = SwingUtilities.invokeAndWait {
        val list = LazyListState()
        val artwork = PostHeaderArtwork()
        val scene = ImageComposeScene(80, 160, Density(1f)) {
            CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) {
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(state = list) {
                        item {
                            Column {
                                Box(Modifier.fillMaxWidth().height(96.dp).background(Color.Blue))
                                Box(Modifier.fillMaxWidth().height(48.dp).background(Color.Red))
                            }
                        }
                        items(10) { Box(Modifier.fillMaxWidth().height(88.dp).background(Color.Green)) }
                    }
                    PostHeaderStatusBarProtection(32.dp, useArtwork = false) {
                        Box(Modifier.fillMaxWidth().height(32.dp).background(Color.White.copy(alpha = 0.5f)))
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun pixel(): Color {
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    it.toComposeImageBitmap().toPixelMap()[40, 4]
                }
            }
            val image = pixel()
            assertEquals(0.5f, image.red, 0.01f, "The scrim is present at rest")
            assertEquals(1f, image.blue)
            list.dispatchRawDelta(100f)
            val title = pixel()
            assertEquals(1f, title.red)
            assertEquals(0.5f, title.blue, 0.01f, "The title retains its scrim after the image clears the inset")
            list.dispatchRawDelta(120f)
            assertEquals(0.5f, pixel().red, 0.01f, "The scrim survives header recycling")
            list.dispatchRawDelta(-120f)
            assertEquals(title, pixel())
            list.dispatchRawDelta(-100f)
            assertEquals(image, pixel())
            artwork.viewportTop = 40f
            assertEquals(Color.Blue, pixel(), "Moving the sheet uncovers the area above it")
        } finally { scene.close() }
    }

    @Test
    fun desktopToolbarAndHeaderShowAdjacentPartsOfOneBackground() = SwingUtilities.invokeAndWait {
        val artwork = PostHeaderArtwork()
        val article = mutableStateOf(false)
        val headerVisible = mutableStateOf(true)
        val palette = HarmonicThemeCatalog.resolve("material_light", false)
        val scene = ImageComposeScene(80, 120, Density(1f)) {
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) {
                    Column {
                        Box(Modifier.fillMaxWidth().height(40.dp).desktopPostHeaderBackground(article.value))
                        if (headerVisible.value) Box(Modifier.fillMaxWidth().height(80.dp).clipToBounds()) {
                            Box(Modifier.matchParentSize().capturePostHeaderArtwork(peek = false) { 1f }
                                .drawBehind {
                                    drawRect(Color.Blue)
                                    drawRect(Color.Red, size = Size(size.width, size.height / 2))
                                })
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun pixel(y: Int): Int {
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    it.toComposeImageBitmap().toPixelMap()[40, y].toArgb()
                }
            }
            assertEquals(Color.Red.toArgb(), pixel(0))
            assertEquals(Color.Red.toArgb(), pixel(59))
            assertEquals(Color.Blue.toArgb(), pixel(60))
            headerVisible.value = false
            assertEquals(Color.Red.toArgb(), pixel(10))
            article.value = true
            assertEquals(palette.colorScheme.pageBackground.toArgb(), pixel(10))
        } finally {
            scene.close()
        }
    }

    @Test
    fun artworkUsesTheSameOpacityAtEveryRowAsThePlatformScrim() = SwingUtilities.invokeAndWait {
        val useArtwork = mutableStateOf(false)
        val artwork = PostHeaderArtwork()
        val palette = HarmonicThemeCatalog.resolve("material_light", false)
        val scene = ImageComposeScene(80, 80, Density(1f)) {
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.matchParentSize().capturePostHeaderArtwork(peek = false) { 1f }
                            .background(Color.Red))
                        Box(Modifier.matchParentSize().background(Color.Black))
                        PostHeaderStatusBarProtection(32.dp, useArtwork = useArtwork.value) {
                            val tint = if (useArtwork.value) Color.Blue else Color.Red
                            Box(Modifier.fillMaxWidth().height(36.dp).background(Brush.verticalGradient(
                                listOf(tint.copy(alpha = 0.92f), tint.copy(alpha = 0.34f), tint.copy(alpha = 0f)),
                            )))
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun column(): List<Int> {
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    val pixels = it.toComposeImageBitmap().toPixelMap()
                    (0 until 80).map { y -> pixels[40, y].toArgb() }
                }
            }
            val expanded = column()
            assertTrue(expanded.first() != Color.Black.toArgb())
            for (top in listOf(44, 32, 24, 16, 8, 0, 8, 16, 24, 32, 44)) {
                artwork.viewportTop = top.toFloat()
                useArtwork.value = false
                val solid = column()
                useArtwork.value = true
                val image = column()
                for (y in solid.indices) {
                    val message = "Sheet at y=$top, pixel row $y"
                    // Scaling a gradient into the offscreen DstIn mask can round the
                    // red channel one level differently from a direct draw on black.
                    val rounded = top > 0 && solid[y] != Color.Black.toArgb() &&
                        kotlin.math.abs(solid[y] - image[y]) == 0x00010000
                    if (!rounded) assertEquals(solid[y], image[y], message)
                }
                val start = solid.indexOfFirst { it != Color.Black.toArgb() }
                assertEquals(if (top < 32) top else -1, start, "Nothing should cover the exposed browser")
                assertTrue(solid.drop(36).all { it == Color.Black.toArgb() }, "No scrim on sheet controls")
                if (top == 0) assertEquals(expanded, solid)
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun clockUsesThePaintedHeaderAndReleasesTheRevealedBrowser() = SwingUtilities.invokeAndWait {
        val artwork = PostHeaderArtwork()
        val coverage = mutableFloatStateOf(1f)
        val palette = HarmonicThemeCatalog.resolve("material_light", false)
        val scene = ImageComposeScene(160, 240, Density(1f)) {
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) {
                    Box(Modifier.fillMaxSize()) {
                        Box(Modifier.matchParentSize().capturePostHeaderArtwork(peek = false) { coverage.floatValue }
                            .drawBehind {
                                drawRect(Color.Blue)
                                drawRect(Color.Red, size = Size(size.width / 2f, size.height))
                                drawRect(Color.Yellow, size = Size(size.width, 4f))
                            })
                        Box(Modifier.matchParentSize().background(Color.Green))
                        PostHeaderStatusBarProtection(32.dp, useArtwork = true) {
                            Box(Modifier.fillMaxWidth().height(36.dp).background(Color.White))
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun pixel(x: Int, y: Int): Int {
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    it.toComposeImageBitmap().toPixelMap()[x, y].toArgb()
                }
            }
            assertEquals(Color.Red.toArgb(), pixel(20, 6))
            assertEquals(Color.Blue.toArgb(), pixel(140, 6))
            assertEquals(Color.Green.toArgb(), pixel(20, 60))
            artwork.viewportTop = 12f
            assertEquals(Color.Green.toArgb(), pixel(20, 11), "Browser remains visible up to the sheet edge")
            assertEquals(Color.Yellow.toArgb(), pixel(20, 12), "Artwork starts at the sheet edge")
            assertEquals(Color.Yellow.toArgb(), pixel(20, 15))
            assertEquals(Color.Red.toArgb(), pixel(20, 16), "Artwork should not stretch during a drag")
            assertEquals(Color.Red.toArgb(), pixel(20, 18))
            coverage.floatValue = 0f
            assertEquals(palette.colorScheme.pageBackground.toArgb(), pixel(20, 18))
            artwork.viewportTop = 96f
            assertEquals(Color.Green.toArgb(), pixel(20, 6))
            artwork.viewportTop = 0f
            assertEquals(palette.colorScheme.pageBackground.toArgb(), pixel(20, 6))
        } finally {
            scene.close()
        }
    }
}
