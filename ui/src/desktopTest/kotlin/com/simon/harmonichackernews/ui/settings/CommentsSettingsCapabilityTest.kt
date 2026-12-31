package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.semantics.SemanticsActions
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
    @Test fun commentsLinkAndSearchOpenTheCommentsPreviewAndRevealItsSwitch() = SwingUtilities.invokeAndWait {
        val bootstrap = DesktopHarmonicAppBootstrap.inMemory("CommentsGlassLinkTest")
        try {
            for (parent in listOf(SettingsSection.Comments, SettingsSection.Search)) {
                val scene = ImageComposeScene(400, 800) {
                    HarmonicTheme(HarmonicThemeCatalog.scheme("dynamic", false).colorScheme, false) {
                        CompositionLocalProvider(
                            LocalHarmonicUiDependencies provides HarmonicUiDependencies(bootstrap.app, bootstrap.scene),
                            LocalSettingsParentSection provides parent,
                            LocalSettingsFocusSetting provides "Comments".takeIf { parent == SettingsSection.Search },
                        ) {
                            SurfaceEffectSettingsRoute(bootstrap.app.settings, null, onBack = {})
                        }
                    }
                }
                try {
                    repeat(60) { scene.render(it * 16_666_667L).close() }
                    fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
                    val nodes = scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
                    assertTrue(nodes.any { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "Comments preview" } == true
                    })
                    val toggle = nodes.single { "Comments" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
                    assertTrue(toggle.boundsInRoot.center.y in 300f..730f, "The Comments switch should be in view")
                } finally { scene.close() }
            }
        } finally { bootstrap.close() }
    }

    @Test fun portableHostsHideUnsupportedVolumeKeysWhileAndroidKeepsThem() = SwingUtilities.invokeAndWait {
        val bootstrap = DesktopHarmonicAppBootstrap.inMemory("CommentsSettingsCapabilityTest")
        try {
            for ((portable, peekSupported) in listOf(true to false, true to true, false to true)) {
                var destination: SettingsSection? = null
                val scene = ImageComposeScene(600, 4000) {
                    HarmonicTheme(HarmonicThemeCatalog.scheme("dynamic", false).colorScheme, false) {
                        CompositionLocalProvider(LocalHarmonicUiDependencies provides HarmonicUiDependencies(bootstrap.app, bootstrap.scene)) {
                            if (portable) PortableSettingsDetail(
                                peekStoryHeaderSupported = peekSupported,
                                section = SettingsSection.Comments, app = bootstrap.app, scene = bootstrap.scene,
                                singlePane = true, onBack = {}, onNavigate = { target, preserve ->
                                    assertTrue(preserve)
                                    destination = target
                                },
                                appIcon = ColorPainter(Color.Gray), debugPlatformVersion = "test",
                                debugNotificationsMessage = "test", aiSettings = {}, dataSettings = {},
                                readerPreview = { _, _ -> },
                            ) else CommentsSettingsRoute(
                                onSurfaceEffectRequested = { destination = SettingsSection.SurfaceEffect },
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
                    assertTrue("Glass comments" !in text)
                    val glassLink = text.indexOf("Glass presets for comments")
                    assertTrue(glassLink > badgeIndex && glassLink < text.indexOf("Interactions"))
                    val link = scene.semanticsOwners.flatMap { walk(it.rootSemanticsNode) }.single {
                        it.config.getOrNull(SemanticsProperties.Text)?.any { label -> label.text == "Glass presets for comments" } == true
                    }
                    assertEquals(null, link.config.getOrNull(SemanticsProperties.ToggleableState))
                    val original = bootstrap.app.settings.snapshot().surfaceEffects
                    assertTrue(link.config[SemanticsActions.OnClick].action!!.invoke())
                    assertEquals(SettingsSection.SurfaceEffect, destination)
                    assertEquals(original, bootstrap.app.settings.snapshot().surfaceEffects)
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
