package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.WelcomePreset
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.app.DesktopHarmonicAppBootstrap
import com.simon.harmonichackernews.settings.AppSettingsRepository
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import com.simon.harmonichackernews.ui.HarmonicUiDependencies
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.harmonicFilterButtonColors
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import kotlinx.coroutines.flow.emptyFlow
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue

class WelcomePreviewColorTest {
    private data class SurfaceFrame(val fills: List<Color>, val actionRim: Color) {
        val actionFill get() = fills.last()
    }

    @Test
    fun presetChangesFadeSurfacesWithoutPassingThroughBlack() = SwingUtilities.invokeAndWait {
        val settings = AppSettingsRepository(InMemoryKeyValueStore(), emptyFlow()).snapshot()
        for (dark in listOf(false, true)) {
            val bootstrap = DesktopHarmonicAppBootstrap.inMemory("WelcomePreviewColorTest")
            val scene = ImageComposeScene(400, 1000, Density(1f)) {
                val theme = HarmonicThemeCatalog.scheme("dynamic", dark)
                HarmonicTheme(theme.colorScheme, theme.dark) {
                    CompositionLocalProvider(LocalHarmonicUiDependencies provides HarmonicUiDependencies(bootstrap.app, bootstrap.scene)) {
                        WelcomeScreenContent(
                            styleChooser = false,
                            initialPreset = WelcomePreset.Expressive,
                            storyPreferences = settings.story,
                            commentPreferences = settings.comments,
                            onApplyPreset = { _, _ -> },
                            filterButtonColors = harmonicFilterButtonColors(),
                            contentWindowInsets = WindowInsets(0),
                            launcherIcon = {},
                            // Keep the decorative background still and all entrance fades complete.
                            entranceTime = mutableStateOf(10_000.0),
                        )
                    }
                }
            }
            try {
                var time = 0L
                fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
                fun allNodes() = scene.semanticsOwners.flatMap { nodes(it.rootSemanticsNode) }
                fun sample(): SurfaceFrame = scene.render(time.also { time += 16_666_667L }).use { image ->
                    val pixels = image.toComposeImageBitmap().toPixelMap()
                    val surfaceBounds = listOf("welcome-story-preview", "welcome-comment-preview", "welcome-action").map { tag ->
                        allNodes().single {
                            it.config.getOrNull(SemanticsProperties.TestTag) == tag
                        }.boundsInRoot
                    }
                    val fills = surfaceBounds.map { bounds ->
                        // Inside the surface, in the empty gutter to the left of the text.
                        pixels[(bounds.left + 20).toInt(), bounds.center.y.toInt()]
                    }
                    val action = surfaceBounds.last()
                    // Glass can match the frosted fill in dark mode. Its finish changes at the rim.
                    SurfaceFrame(fills, pixels[action.center.x.toInt(), action.top.toInt()])
                }
                fun choose(label: String) {
                    val center = allNodes().single {
                        it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true
                    }.boundsInRoot.center
                    scene.sendPointerEvent(PointerEventType.Press, center)
                    scene.sendPointerEvent(PointerEventType.Release, center)
                }
                repeat(35) { sample() }
                val expressive = sample()
                choose("Simple")
                val outgoing = List(20) { sample() }
                val simple = sample()
                choose("Expressive")
                val incoming = List(20) { sample() }
                fun buttonDistance(a: Color, b: Color) =
                    kotlin.math.abs(a.red - b.red) + kotlin.math.abs(a.green - b.green) + kotlin.math.abs(a.blue - b.blue)
                fun assertButtonTransition(from: Color, frames: List<Color>, to: Color) {
                    val change = buttonDistance(from, to)
                    assertTrue(change > .05f, "Preset must change the action surface (dark=$dark)")
                    assertTrue(frames.any {
                        buttonDistance(it, from) > change * .2f && buttonDistance(it, to) > change * .2f
                    }, "The action surface must have intermediate frames (dark=$dark)")
                }
                assertButtonTransition(expressive.actionFill, outgoing.map(SurfaceFrame::actionFill), simple.actionFill)
                assertButtonTransition(simple.actionFill, incoming.map(SurfaceFrame::actionFill), expressive.actionFill)
                choose("Glass")
                val toGlass = List(36) { sample() }
                val glass = toGlass.last()
                choose("Expressive")
                val toExpressive = List(36) { sample() }
                for ((start, frames) in listOf(expressive to toGlass, glass to toExpressive)) {
                    val end = frames.last()
                    assertButtonTransition(start.actionRim, frames.map(SurfaceFrame::actionRim), end.actionRim)
                    for (frame in frames) {
                        val color = frame.actionFill
                        for (channel in listOf(Color::red, Color::green, Color::blue)) {
                            val low = minOf(channel(start.actionFill), channel(end.actionFill)) - .012f
                            val high = maxOf(channel(start.actionFill), channel(end.actionFill)) + .012f
                            assertTrue(channel(color) in low..high, "Glass finish flashed outside its endpoints (dark=$dark)")
                        }
                    }
                }
                for ((frameIndex, frame) in (outgoing + incoming).withIndex()) {
                    for (row in frame.fills.indices) {
                        fun channels(color: Color) = listOf(color.red, color.green, color.blue)
                        val from = channels(expressive.fills[row])
                        val to = channels(simple.fills[row])
                        for ((channel, value) in channels(frame.fills[row]).withIndex()) {
                            assertTrue(value >= minOf(from[channel], to[channel]) - .04f,
                                "Surface must not darken below either endpoint (dark=$dark, row=$row, frame=$frameIndex, channel=$channel, value=$value, endpoints=${from[channel]}, ${to[channel]})")
                        }
                    }
                }
            } finally {
                scene.close()
                bootstrap.close()
            }
        }
    }
}
