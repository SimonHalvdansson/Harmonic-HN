package com.simon.harmonichackernews.ui.navigation

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.StoryOpeningMode
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StoryOpeningRenderingTest {
    @Test
    fun imageLedStylesLeaveBothTextLayoutsAtRest() = SwingUtilities.invokeAndWait {
        for (mode in listOf(StoryOpeningMode.Drift, StoryOpeningMode.Trace, StoryOpeningMode.Bloom)) {
            val open = mutableStateOf(false)
            val scene = ImageComposeScene(120, 180, Density(1f)) {
                ActivityNavigationStack(
                    entries = if (open.value) listOf(1) else emptyList(),
                    entryKey = { it },
                    rootStoryOpening = if (open.value) StoryOpeningSpec(42, mode) else null,
                    root = {
                        val opening = LocalStoryOpening.current
                        Box(Modifier.fillMaxSize().background(Color.White)) {
                            Box(Modifier.offset(8.dp, 136.dp).size(48.dp, 20.dp)
                                .storyOpeningLayer(opening?.sourceTitle).background(Color.Red))
                            Box(Modifier.offset(76.dp, 126.dp).size(36.dp)
                                .storyOpeningLayer(opening?.sourceImage).background(Color.Blue))
                        }
                    },
                    content = {
                        val opening = LocalStoryOpening.current
                        Box(Modifier.fillMaxSize().background(Color.White)) {
                            Box(Modifier.offset(8.dp, 8.dp).size(104.dp, 56.dp)
                                .storyOpeningLayer(opening?.targetImage).background(Color.Blue))
                            Box(Modifier.offset(8.dp, 70.dp).size(104.dp, 30.dp)
                                .storyOpeningLayer(opening?.targetTitle).background(Color.Red))
                        }
                    },
                )
            }
            var crossedGap = false
            try {
                repeat(54) { frame ->
                    if (frame == 4) open.value = true
                    scene.render(frame * 8_333_333L).use { image ->
                        val pixels = image.toComposeImageBitmap().toPixelMap()
                        for (y in 0 until 180 step 2) {
                            val text = pixels[16, y]
                            if (text.red - text.blue > 0.1f) {
                                assertTrue(y in 136..155 || y in 70..99, "$mode moved the title to $y at frame $frame")
                            }
                        }
                        if (pixels[82, 102] == Color.Blue) crossedGap = true
                        if (frame == 0) assertEquals(Color.Red, pixels[16, 140])
                        if (frame == 53) assertEquals(Color.Red, pixels[16, 80])
                    }
                }
                assertEquals(mode != StoryOpeningMode.Drift, crossedGap, mode.name)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun selectedImageNeverBlinksBeforeTakeoffAndReturnsOnPop() = SwingUtilities.invokeAndWait {
        for (mode in StoryOpeningMode.entries - StoryOpeningMode.Default) {
            val open = mutableStateOf(false)
            val scene = ImageComposeScene(120, 180, Density(1f)) {
                ActivityNavigationStack(
                    entries = if (open.value) listOf(1) else emptyList(),
                    entryKey = { it },
                    rootStoryOpening = if (open.value) StoryOpeningSpec(42, mode) else null,
                    hideCoveredRoot = true,
                    root = {
                        val opening = LocalStoryOpening.current
                        Box(Modifier.fillMaxSize().background(Color.White)) {
                            Box(Modifier.offset(10.dp, 90.dp).size(100.dp, 70.dp)
                                .storyOpeningLayer(opening?.row).background(Color.Gray)) {
                                Box(Modifier.offset(60.dp, 15.dp).size(36.dp)
                                    .storyOpeningLayer(opening?.sourceImage).background(Color.Red))
                            }
                        }
                    },
                    content = {
                        val opening = LocalStoryOpening.current
                        Box(Modifier.fillMaxSize().background(Color.White)) {
                            Box(Modifier.size(120.dp, 70.dp).storyOpeningLayer(opening?.header)) {
                                Box(Modifier.offset(10.dp, 5.dp).size(100.dp, 60.dp)
                                    .storyOpeningLayer(opening?.targetImage).background(Color.Red))
                            }
                        }
                    },
                )
            }
            var tick = 0L
            fun frame() = scene.render(tick++ * 8_333_333L)
            fun pixel(x: Int, y: Int) = frame().use { it.toComposeImageBitmap().toPixelMap()[x, y] }
            try {
                repeat(5) { frame().close() }
                open.value = true
                repeat(4) {
                    val source = pixel(88, 123)
                    assertTrue(source.red > 0.9f && source.green < 0.2f, "$mode frame $it was $source")
                }
                repeat(60) { frame().close() }
                assertEquals(Color.Red, pixel(60, 35), mode.name)
                open.value = false
                repeat(65) { frame().close() }
                assertEquals(Color.Red, pixel(88, 123), mode.name)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun compactTitleStaysInsideExpandingPageWhenOnlyTheListShowsAnImage() = SwingUtilities.invokeAndWait {
        val open = mutableStateOf(false)
        val scene = ImageComposeScene(120, 200, Density(1f)) {
            ActivityNavigationStack(
                entries = if (open.value) listOf(1) else emptyList(),
                entryKey = { it },
                rootStoryOpening = if (open.value) StoryOpeningSpec(42, StoryOpeningMode.Expand) else null,
                root = {
                    val opening = LocalStoryOpening.current
                    Box(Modifier.fillMaxSize().background(Color.Green)) {
                        Box(Modifier.offset(y = 140.dp).size(120.dp, 60.dp)
                            .storyOpeningLayer(opening?.row).background(Color.Gray)) {
                            Box(Modifier.offset(x = 75.dp).size(40.dp)
                                .storyOpeningLayer(opening?.sourceImage).background(Color.Blue))
                        }
                    }
                },
                content = {
                    val opening = LocalStoryOpening.current
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        Box(Modifier.offset(40.dp, 4.dp).size(40.dp, 18.dp)
                            .storyOpeningLayer(opening?.targetTitle).background(Color.Red))
                    }
                },
            )
        }
        try {
            repeat(60) { frame ->
                if (frame == 4) open.value = true
                scene.render(frame * 8_333_333L).use { image ->
                    val pixels = image.toComposeImageBitmap().toPixelMap()
                    // Compare the title column with a clear strip of feed at the same height.
                    for (y in 0 until 80) {
                        if (pixels[20, y] == Color.Green) {
                            assertEquals(Color.Green, pixels[60, y], "Title outside page at frame $frame, y=$y")
                        }
                    }
                    if (frame == 59) assertEquals(Color.Red, pixels[60, 10])
                }
            }
        } finally {
            scene.close()
        }
    }
}
