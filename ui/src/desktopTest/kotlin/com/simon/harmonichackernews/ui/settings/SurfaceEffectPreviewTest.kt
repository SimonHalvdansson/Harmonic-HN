package com.simon.harmonichackernews.ui.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.simon.harmonichackernews.app.DesktopHarmonicAppBootstrap
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

class SurfaceEffectPreviewTest {
    @Test
    fun backgroundAndBlurEditsKeepOnePostPreviewThroughoutTheTransition() = SwingUtilities.invokeAndWait {
        val app = DesktopHarmonicAppBootstrap.inMemory("SurfaceEffectPreview")
        val settings = app.app.userSettings
        var preview by mutableStateOf(
            SurfacePreviewState(
                surface = GlassSurface.Posts,
                story = settings.story.copy(tintCardsFromImages = true, backgroundStyle = PostBackgroundStyle.RepeatImage),
                comments = settings.comments,
                bookmarksEnabled = false,
                effects = SurfaceEffectPreferences(glass = GlassPreferences(enabled = mapOf(GlassSurface.Posts to true))),
                sampleTag = null,
            ),
        )
        val scene = ImageComposeScene(420, 420) {
            MaterialTheme {
                SurfaceEffectPreview(preview, onSurfaceChange = {})
            }
        }
        fun countPreviewTitles(node: SemanticsNode): Int {
            val matches = node.config.getOrNull(SemanticsProperties.Text)?.any {
                it.text == SkylinePreviewStory.title
            } == true
            return (if (matches) 1 else 0) + node.children.sumOf(::countPreviewTitles)
        }
        var frame = 0L
        fun assertSinglePreview(frames: Int) {
            repeat(frames) {
                scene.render(frame++ * 16_666_667L).close()
                assertEquals(
                    1,
                    scene.semanticsOwners.sumOf { countPreviewTitles(it.unmergedRootSemanticsNode) },
                    "Post previews on frame $frame",
                )
            }
        }
        try {
            assertSinglePreview(1)
            for (radius in listOf(40, 8)) {
                preview = preview.copy(effects = preview.effects.copy(glass = preview.effects.glass.copy(postBlurRadius = radius)))
                assertSinglePreview(4)
            }
            preview = preview.copy(story = preview.story.copy(backgroundStyle = PostBackgroundStyle.Solid))
            assertSinglePreview(20)
        } finally {
            scene.close()
            app.close()
        }
    }
}
