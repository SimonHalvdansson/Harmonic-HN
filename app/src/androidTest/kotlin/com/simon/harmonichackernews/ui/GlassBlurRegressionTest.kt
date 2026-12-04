@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.simon.harmonichackernews.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PixelMap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simon.harmonichackernews.HarmonicApplication
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_arrow_drop_up
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.settings.GlassPreset
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import com.simon.harmonichackernews.ui.common.AppDialogBackdropHost
import com.simon.harmonichackernews.ui.stories.CacheStoriesDialog
import com.simon.harmonichackernews.ui.common.HazeGlassAppearance
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeBackground
import com.simon.harmonichackernews.ui.common.sharedHazeDialogBackground
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import com.simon.harmonichackernews.ui.content.SettingsStoryPreviewModel
import com.simon.harmonichackernews.ui.content.StoryMetricPill
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowStyle
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.settings.SettingsResetButton
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.ui.settings.SettingsNavigationShell
import com.simon.harmonichackernews.ui.settings.SettingsNavigationStore
import com.simon.harmonichackernews.ui.settings.SettingsPage
import com.simon.harmonichackernews.ui.settings.SettingsSection
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class GlassBlurRegressionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @OptIn(ExperimentalMaterial3AdaptiveApi::class)
    @Test fun settingsDialogUsesPageColorsAcrossTheWindowBoundary() {
        val mode = mutableStateOf(SurfaceEffectMode.Solid)
        val app = (compose.activity.application as HarmonicApplication).composition
        val scene = app.createScene()
        val dependencies = HarmonicUiDependencies(app, scene)
        val navigation = SettingsNavigationStore(SettingsSection.WebLinks)
        compose.setContent {
            DisposableEffect(scene) { onDispose { scene.close() } }
            val palette = HarmonicThemeCatalog.resolve("light", false)
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(
                    LocalHarmonicUiDependencies provides dependencies,
                    LocalHazePreferences provides SurfaceEffectPreferences(mode = mode.value,
                        glass = GlassPreferences(presets = mapOf(GlassSurface.Dialogs to GlassPreset.Clear))),
                ) {
                    SettingsNavigationShell(navigation, PaneScaffoldDirective(1, 0.dp, 1, 0.dp, 360.dp, emptyList()),
                        false, 0.dp, {}, {}, renderList = { _, _, _, _ -> },
                        renderDetail = { _, _, _, _ ->
                            SettingsPage("Page", false, {}, showTopAppBar = false, topOverlay = {
                                Canvas(Modifier.fillMaxSize()) {
                                    drawRect(Color.Red)
                                    drawRect(Color.Blue, Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
                                }
                            }) {}
                            SettingsAlertDialog(onDismissRequest = {}, confirmButton = {}, showButtons = false,
                                containerColor = Color.Gray, text = { Spacer(Modifier.height(90.dp)) })
                        },
                    )
                }
            }
        }
        val dialog = compose.onNodeWithTag("settings-dialog-animated-content")
        val solid = dialog.captureToImage().toPixelMap()
        assertEquals(solid[solid.width / 4, solid.height / 2], solid[3 * solid.width / 4, solid.height / 2])
        compose.runOnIdle { mode.value = SurfaceEffectMode.Glass }
        compose.waitUntil(5_000) {
            val glass = dialog.captureToImage().toPixelMap()
            val left = glass[glass.width / 4, glass.height / 2]
            val right = glass[3 * glass.width / 4, glass.height / 2]
            left.red > left.blue + 0.1f && right.blue > right.red + 0.1f
        }
    }

    @Test fun cacheStoriesUsesTheAppBackdropForBlurAndGlass() {
        val mode = mutableStateOf(SurfaceEffectMode.Solid)
        compose.setContent {
            val palette = HarmonicThemeCatalog.resolve("light", false)
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalHazePreferences provides SurfaceEffectPreferences(mode = mode.value)) {
                    AppDialogBackdropHost {
                        Canvas(Modifier.fillMaxSize()) {
                            drawRect(Color.Red)
                            drawRect(Color.Blue, Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
                        }
                        CacheStoriesDialog(initialStoryCount = 20, availableStoryCount = 30,
                            integratedWebView = true, onDismiss = {}, onConfirm = { _, _ -> })
                    }
                }
            }
        }
        val dialog = compose.onNodeWithTag("settings-dialog-animated-content")
        fun backdropContrast(): Float {
            val pixels = dialog.captureToImage().toPixelMap()
            // Sample the empty top padding, clear of the corners and title.
            val left = pixels[pixels.width / 4, pixels.height / 24]
            val right = pixels[3 * pixels.width / 4, pixels.height / 24]
            return (left.red - right.red + right.blue - left.blue) / 2
        }
        assertEquals(0f, backdropContrast(), 0.01f)
        for (effect in listOf(SurfaceEffectMode.Frosted, SurfaceEffectMode.Glass)) {
            compose.runOnIdle { mode.value = effect }
            compose.waitUntil(5_000) { backdropContrast() > 0.05f }
        }
        compose.runOnIdle { mode.value = SurfaceEffectMode.Solid }
        compose.waitUntil(5_000) { backdropContrast() < 0.01f }
    }

    @Test fun resetButtonInterpolatesMaterialWhenBaseEffectChanges() {
        val mode = mutableStateOf(SurfaceEffectMode.Solid)
        compose.setContent {
            val palette = HarmonicThemeCatalog.resolve("light", false)
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(LocalHazePreferences provides SurfaceEffectPreferences(mode.value)) {
                    HazeHost {
                        val backdrop = currentSharedHazeState()
                        Box(Modifier.size(240.dp, 180.dp).testTag("reset scene")) {
                            Canvas(Modifier.fillMaxSize().sharedHazeSource(backdrop)) {
                                drawRect(Color.Red)
                                drawRect(Color.Blue, Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
                            }
                            SettingsResetButton("Reset surface effects", backdrop, {}, {})
                        }
                    }
                }
            }
        }
        val scene = compose.onNodeWithTag("reset scene")
        fun pixels() = scene.captureToImage().asAndroidBitmap()
        val solid = pixels()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { mode.value = SurfaceEffectMode.Glass }
        compose.mainClock.advanceTimeBy(64)
        val during = pixels()
        compose.mainClock.advanceTimeBy(1_000)
        val glass = pixels()
        assertFalse(solid.sameAs(glass))
        assertFalse(solid.sameAs(during))
        assertFalse(glass.sameAs(during))
    }

    @Test fun mediumStoryWithoutImageUsesButtonsMaterialForMetricsAndCategories() {
        val glass = mutableStateOf(false)
        val model = SettingsStoryPreviewModel.copy(
            previewImageFallback = null, categoryLabels = listOf("Science"),
        )
        val style = StoryRowStyle(
            previewImageMode = StoryPreviewMode.MEDIUM, borderlessLargeImage = false,
            compact = false, showPreviewText = false, showFavicon = false, showPoints = true,
            compactPoints = false, includeTopLevelDomain = true, showCommentCount = true,
            showIndex = true, commentsOnLeft = false, tintCard = false,
            displayStyle = DisplayStyle.STANDARD, useHotnessIcon = false,
            preferredFont = "default", textSize = 16f,
        )
        compose.setContent {
            val palette = HarmonicThemeCatalog.resolve("dark", true)
            HarmonicTheme(palette.colorScheme, palette.dark) {
                CompositionLocalProvider(
                    LocalHazePreferences provides SurfaceEffectPreferences(
                        mode = SurfaceEffectMode.Solid,
                        glass = GlassPreferences(
                            enabled = mapOf(GlassSurface.Buttons to glass.value),
                            presets = mapOf(GlassSurface.Buttons to GlassPreset.Prism),
                        ),
                    ),
                ) {
                    StoryRow(model = model, style = style, listItem = true)
                }
            }
        }
        val badges = mapOf(
            "points" to compose.onNodeWithContentDescription("${model.points} points", useUnmergedTree = true),
            "comments" to compose.onNodeWithContentDescription("${model.commentCount} comments", useUnmergedTree = true),
            "category" to compose.onNodeWithText("Science", useUnmergedTree = true),
        )
        val flat = badges.mapValues { (_, node) -> node.captureToImage().asAndroidBitmap() }
        compose.runOnIdle { glass.value = true }
        for ((name, node) in badges) {
            val before = flat.getValue(name)
            val after = node.captureToImage().asAndroidBitmap()
            assertEquals("$name width", before.width, after.width)
            assertEquals("$name height", before.height, after.height)
            assertFalse("$name should gain glass", before.sameAs(after))
        }
        compose.runOnIdle { glass.value = false }
        for ((name, node) in badges) {
            assertTrue("$name should return to its flat material",
                flat.getValue(name).sameAs(node.captureToImage().asAndroidBitmap()))
        }
    }

    @Test fun markingStoryReadKeepsImageBlurredBehindPointsPill() {
        val dimAlpha = mutableStateOf(1f)
        val stripeWidth = 3 // Physical pixels for a sharp edge at every density.
        compose.setContent {
            CompositionLocalProvider(
                LocalHazePreferences provides SurfaceEffectPreferences(
                    mode = SurfaceEffectMode.Glass,
                    glass = GlassPreferences(presets = mapOf(GlassSurface.Buttons to GlassPreset.Prism)),
                ),
            ) {
                HazeHost {
                    val haze = currentSharedHazeState()
                    Box(Modifier.size(154.dp, 50.dp).testTag("striped-image"), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.matchParentSize().sharedHazeSource(haze)) {
                            drawRect(Color.Black)
                            for (x in 0 until size.width.toInt() step 2 * stripeWidth) {
                                drawRect(Color.Cyan, Offset(x.toFloat(), 0f), Size(stripeWidth.toFloat(), size.height))
                            }
                        }
                        StoryMetricPill(
                            icon = Res.drawable.ic_arrow_drop_up, text = null, contentDescription = "Points",
                            typography = rememberContentTypography("default"), dimAlpha = dimAlpha.value,
                            hazeState = haze, iconSize = 16.dp, animateSize = false,
                            modifier = Modifier.width(96.dp),
                        )
                    }
                }
            }
        }
        // Sample the wide blank region to the right of the icon, alternating bright and dark stripes.
        fun stripeContrast(pixels: PixelMap, y: Int): Double =
            (pixels.width / 2 until pixels.width * 3 / 5).map { x ->
                abs(pixels[x, y].green - pixels[x + stripeWidth, y].green)
            }.average()

        val scene = compose.onNodeWithTag("striped-image")
        val unread = scene.captureToImage().toPixelMap()
        val unreadContrast = stripeContrast(unread, unread.height / 2)
        assertTrue("Exposed image must show sharp stripes", stripeContrast(unread, unread.height / 10) > 0.8)
        assertTrue("Unread pill must diffuse image stripes, contrast=$unreadContrast", unreadContrast < 0.2)
        compose.runOnIdle { dimAlpha.value = 0.55f }
        val read = scene.captureToImage().toPixelMap()
        val readContrast = stripeContrast(read, read.height / 2)
        assertTrue("Read pill let image stripes through, unread=$unreadContrast read=$readContrast",
            readContrast < unreadContrast + 0.07)
    }

    @Test fun frostPresetDiffusesTextBehindCompactSurfaces() {
        compose.setContent {
            Column {
                val surfaces = listOf(
                    HazeGlassAppearance.Subtle to 48.dp,
                    HazeGlassAppearance.FloatingButton to 80.dp,
                    HazeGlassAppearance.Dialog to 220.dp,
                )
                surfaces.forEachIndexed { index, (appearance, height) ->
                    CompositionLocalProvider(LocalHazePreferences provides SurfaceEffectPreferences(
                        mode = SurfaceEffectMode.Glass,
                        glass = GlassPreferences(presets = mapOf(
                            GlassSurface.Buttons to GlassPreset.Frost,
                            GlassSurface.FloatingButtons to GlassPreset.Frost,
                            GlassSurface.Dialogs to GlassPreset.Frost,
                        )),
                    )) {
                        HazeHost {
                            val haze = currentSharedHazeState()
                            Box(Modifier.size(240.dp, height).testTag("glass-$index"), contentAlignment = Alignment.Center) {
                                Canvas(Modifier.size(240.dp, height).sharedHazeSource(haze)) {
                                    drawRect(Color.Black)
                                    drawRect(Color.White, Offset(size.width / 2, 0f), Size(size.width / 2, size.height))
                                }
                                val shape = RoundedCornerShape(16.dp)
                                val base = Modifier.size(240.dp, height)
                                Box(if (appearance == HazeGlassAppearance.Dialog) {
                                    base.sharedHazeDialogBackground(Color.White.copy(alpha = 0f), shape)
                                } else {
                                    base.sharedHazeBackground(haze, Color.White.copy(alpha = 0f), shape, glassAppearance = appearance)
                                })
                            }
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        repeat(3) { index ->
            val pixels = compose.onNodeWithTag("glass-$index").captureToImage().toPixelMap()
            val center = pixels.width / 2
            val y = pixels.height / 2
            val edgeJump = pixels[center + 1, y].red - pixels[center - 1, y].red
            val spread = pixels[center - 10, y].red - pixels[pixels.width / 4, y].red
            assertTrue("Glass $index must blur the backdrop, spread=$spread", spread > 0.05f)
            assertTrue("Glass $index must not retain a sharp edge, jump=$edgeJump", edgeJump < 0.06f)
        }
    }
}
