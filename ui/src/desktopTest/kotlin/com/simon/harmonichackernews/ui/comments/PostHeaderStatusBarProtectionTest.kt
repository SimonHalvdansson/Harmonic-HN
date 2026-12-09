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
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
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
    fun scrimFadesFromRestAndClearsAsTheImageOrPlainHeaderLeaves() = SwingUtilities.invokeAndWait {
        val list = LazyListState()
        val artwork = PostHeaderArtwork(list)
        val hasImage = mutableStateOf(true)
        var headerOrigin: LayoutCoordinates? = null
        val palette = HarmonicThemeCatalog.resolve("material_light", false)
        val scene = ImageComposeScene(80, 160, Density(1f)) {
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) {
                    Box(Modifier.fillMaxSize().background(Color.Black)) {
                        LazyColumn(state = list) {
                            item {
                                Column(Modifier.fillMaxWidth().onPlaced { headerOrigin = it }
                                    .trackStatusBarFadeEdge(!hasImage.value) { headerOrigin }) {
                                    if (hasImage.value) Box(Modifier.height(96.dp).trackStatusBarFadeEdge(true) { headerOrigin })
                                    Box(Modifier.height(128.dp))
                                }
                            }
                            items(10) { Box(Modifier.height(88.dp)) }
                        }
                        PostHeaderStatusBarProtection(32.dp, useArtwork = false) {
                            Box(Modifier.fillMaxWidth().height(32.dp).background(Color.White))
                        }
                    }
                }
            }
        }
        try {
            var frame = 0L
            fun opacity(): Float {
                repeat(3) { scene.render(frame++ * 16_666_667L).close() }
                return scene.render(frame++ * 16_666_667L).use {
                    it.toComposeImageBitmap().toPixelMap()[40, 4].red
                }
            }
            for (image in listOf(true, false)) {
                hasImage.value = image
                assertEquals(0f, opacity())
                list.dispatchRawDelta(16f)
                assertEquals(0.5f, opacity(), 0.01f)
                list.dispatchRawDelta(16f)
                assertEquals(1f, opacity())
                val edge = if (image) 96f else 128f
                list.dispatchRawDelta(edge - 48f)
                assertEquals(0.5f, opacity(), 0.01f)
                list.dispatchRawDelta(16f)
                assertEquals(0f, opacity())
                list.dispatchRawDelta(300f)
                assertEquals(0f, opacity(), "The standalone settings preview has scrolled away")
                artwork.commentsHeader = CommentsPeekHeaderState(list, 32, 8f)
                assertEquals(1f, opacity(), "The reading scrim survives recycling the post header")
                artwork.commentsHeader = null
                list.dispatchRawDelta(-1000f)
                assertEquals(0f, opacity())
            }
        } finally {
            scene.close()
        }
    }

    @Test
    fun desktopToolbarAndHeaderShowAdjacentPartsOfOneBackground() = SwingUtilities.invokeAndWait {
        val artwork = PostHeaderArtwork(LazyListState())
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
            artwork.list = LazyListState(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 65)
            assertEquals(Color.Red.toArgb(), pixel(0))
            headerVisible.value = false
            artwork.list = LazyListState(firstVisibleItemIndex = 3)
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
        val artwork = PostHeaderArtwork(LazyListState(firstVisibleItemScrollOffset = 32)).apply {
            fadeEdgeBottom = mutableFloatStateOf(80f)
        }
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
            val solid = column()
            assertTrue(solid.first() != Color.Black.toArgb())
            useArtwork.value = true
            assertEquals(solid, column())
        } finally {
            scene.close()
        }
    }

    @Test
    fun clockUsesThePaintedHeaderAndReleasesTheRevealedBrowser() = SwingUtilities.invokeAndWait {
        val artwork = PostHeaderArtwork(LazyListState(firstVisibleItemScrollOffset = 32)).apply {
            fadeEdgeBottom = mutableFloatStateOf(240f)
        }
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
            val revealed = Color(pixel(20, 6))
            assertTrue(revealed.red in 0.7f..0.95f && revealed.green > 0f)
            assertEquals(Color.Red.toArgb(), pixel(20, 18))
            coverage.floatValue = 0f
            assertEquals(palette.colorScheme.pageBackground.toArgb(), pixel(20, 18))
            artwork.viewportTop = 96f
            assertEquals(Color.Green.toArgb(), pixel(20, 6))
        } finally {
            scene.close()
        }
    }
}
