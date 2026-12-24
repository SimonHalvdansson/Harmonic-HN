package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.settings.UserAvatarOptions
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewAccountAuthorRenderingTest {
    @Test
    fun newAccountsTintTheAuthorNameAndDescribeThemselves() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) {
            val scheme = if (dark) darkColorScheme() else lightColorScheme()
            var accent = Color.Unspecified
            var newAccount by mutableStateOf(true)
            val scene = ImageComposeScene(420, 48, Density(1f)) {
                HarmonicTheme(scheme, dark) {
                    accent = newAccountAuthorColor()
                    Box(Modifier.fillMaxSize().background(scheme.surface)) {
                        CommentMeta(
                            author = "alice", newAccount = newAccount, avatarsEnabled = false,
                            avatarOptions = UserAvatarOptions(), age = "1h", byOp = false, byUser = false,
                            userTag = null, hiddenPreview = null, subtreeReplyCount = null,
                            showHiddenReplyCount = false, emphasized = false,
                            fontFamily = FontFamily.SansSerif, animateChanges = false,
                        )
                    }
                }
            }
            try {
                repeat(5) { scene.render(it * 16_666_667L).close() }
                scene.render(100_000_000L).use { image ->
                    val pixels = image.toComposeImageBitmap().toPixelMap()
                    val ink = floatArrayOf(accent.red, accent.green, accent.blue)
                    val paper = floatArrayOf(scheme.surface.red, scheme.surface.green, scheme.surface.blue)
                    val channel = (0..2).maxBy { abs(ink[it] - paper[it]) }
                    var accentPixels = 0
                    for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                        val color = pixels[x, y]
                        val actual = floatArrayOf(color.red, color.green, color.blue)
                        val coverage = (actual[channel] - paper[channel]) / (ink[channel] - paper[channel])
                        if (coverage in .5f..1.05f && (0..2).all {
                            abs(actual[it] - (paper[it] + (ink[it] - paper[it]) * coverage)) < .04f
                        }) accentPixels++
                    }
                    assertTrue(accentPixels > 12, "the author name turns green (dark=$dark)")
                }
                val lighter = maxOf(accent.luminance(), scheme.surface.luminance())
                val darker = minOf(accent.luminance(), scheme.surface.luminance())
                assertTrue(
                    (lighter + .05f) / (darker + .05f) >= 4.5f,
                    "the new-account green must stay readable (dark=$dark)",
                )
                assertTrue(
                    "alice, new account" in describedNodes(scene),
                    "screen readers must hear that the account is new (dark=$dark)",
                )
                newAccount = false
                repeat(5) { scene.render(it * 16_666_667L).close() }
                assertEquals(emptyList<String>(), describedNodes(scene).filter { "new account" in it })
            } finally {
                scene.close()
            }
        }
    }

    private fun describedNodes(scene: ImageComposeScene): List<String> =
        scene.semanticsOwners.flatMap { descendants(it.rootSemanticsNode) }
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() }

    private fun descendants(node: SemanticsNode): List<SemanticsNode> =
        listOf(node) + node.children.flatMap(::descendants)
}
