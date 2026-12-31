package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import com.simon.harmonichackernews.app.DesktopHarmonicAppBootstrap
import com.simon.harmonichackernews.ui.HarmonicUiDependencies
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommentsSettingsCapabilityTest {
    @Test fun portableHostsHideUnsupportedVolumeKeysWhileAndroidKeepsThem() = SwingUtilities.invokeAndWait {
        val bootstrap = DesktopHarmonicAppBootstrap.inMemory("CommentsSettingsCapabilityTest")
        try {
            for ((portable, peekSupported) in listOf(true to false, true to true, false to true)) {
                val scene = ImageComposeScene(600, 4000) {
                    HarmonicTheme(HarmonicThemeCatalog.scheme("dynamic", false).colorScheme, false) {
                        CompositionLocalProvider(LocalHarmonicUiDependencies provides HarmonicUiDependencies(bootstrap.app, bootstrap.scene)) {
                            if (portable) PortableSettingsDetail(
                                peekStoryHeaderSupported = peekSupported,
                                section = SettingsSection.Comments, app = bootstrap.app, scene = bootstrap.scene,
                                singlePane = true, onBack = {}, onNavigate = { _, _ -> },
                                appIcon = ColorPainter(Color.Gray), debugPlatformVersion = "test",
                                debugNotificationsMessage = "test", aiSettings = {}, dataSettings = {},
                                readerPreview = { _, _ -> },
                            ) else CommentsSettingsRoute(
                                onSurfaceEffectRequested = {},
                                repository = bootstrap.app.settings, showNavigation = true, onBack = {}, onSpacingRequested = {},
                                onThreadDepthRequested = {}, onQuoteHighlightingRequested = {}, onMonoBlocksRequested = {}, onUserAvatarsRequested = {},
                            )
                        }
                    }
                }
                try {
                    repeat(10) { scene.render(it * 16_666_667L).close() }
                    fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
                    val nodes = scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
                    val text = nodes.flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }.map { it.text }
                    val badgeIndex = text.indexOf("New account badges")
                    assertTrue(text.indexOf("Mark new comments") in 0 until badgeIndex)
                    assertTrue(badgeIndex < text.indexOf("Interactions"))
                    assertTrue(nodes.none {
                        "New account" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                    }, "Opening settings with badges enabled should leave the sample badge hidden")
                    assertTrue("Navigation" in text, "The navigation settings must be rendered")
                    assertEquals(peekSupported, "Peek story header" in text)
                    assertEquals(!portable, "Volume buttons for navigation" in text)
                } finally { scene.close() }
            }
        } finally { bootstrap.close() }
    }
}
