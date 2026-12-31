package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.presentation.EditorPolicy
import com.simon.harmonichackernews.settings.TitleFilterMatchMode
import com.simon.harmonichackernews.ui.editor.EditorScreen
import com.simon.harmonichackernews.ui.settings.TitleFilterRuleEditorContent
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class FilledTextFieldTest {
    @Test
    fun dialogFieldStandsOutOnBothDialogSurfacesEvenInCompactLayout() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) for (height in listOf(68, 320)) {
            val colors = HarmonicThemeCatalog.scheme("dynamic", dark).colorScheme
            val scene = ImageComposeScene(360, height, Density(1f)) {
                HarmonicTheme(colors, dark) {
                    Box(Modifier.background(colors.surfaceContainerHigh)) {
                        TitleFilterRuleEditorContent(
                            rememberTextFieldState("Example"), TitleFilterMatchMode.WORDS_PHRASE,
                            {}, true, FocusRequester(), {},
                        )
                    }
                }
            }
            try {
                scene.assertFill("title-filter-rule-input", colors.surfaceContainerLowest, colors.surfaceContainerHigh)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun editorFillSurvivesFocusAndShowsAndClearsTitleValidation() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) {
            val colors = HarmonicThemeCatalog.scheme("dynamic", dark).colorScheme
            val scene = ImageComposeScene(400, 800, Density(1f)) {
                HarmonicTheme(colors, dark) {
                    EditorScreen(EditorType.POST, null, null, null, false, onClose = {}, onSubmit = {})
                }
            }
            try {
                val tag = "compose_editor_title"
                scene.assertFill(tag, colors.cardBackground, colors.pageBackground)
                val field = scene.field(tag)
                assertTrue(field.config[SemanticsActions.RequestFocus].action!!.invoke())
                val text = "A".repeat(EditorPolicy.TITLE_MAX_LENGTH + 1)
                assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(text)))
                scene.assertFill(tag, colors.errorContainer, colors.pageBackground, startFrame = 32)
                assertTrue(scene.field(tag).config.contains(SemanticsProperties.Error))
                assertTrue(scene.field(tag).config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("Short")))
                scene.assertFill(tag, colors.cardBackground, colors.pageBackground, startFrame = 64)
                assertTrue(scene.field(tag).config[SemanticsProperties.Focused])
                assertEquals("Short", scene.field(tag).config[SemanticsProperties.EditableText].text)
            } finally {
                scene.close()
            }
        }
    }

    private fun ImageComposeScene.field(tag: String): SemanticsNode {
        fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
        return semanticsOwners.flatMap { nodes(it.rootSemanticsNode) }.single {
            it.config.getOrNull(SemanticsProperties.TestTag) == tag
        }
    }

    private fun ImageComposeScene.assertFill(tag: String, fill: Color, surface: Color, startFrame: Int = 0) {
        assertNotEquals(surface, fill)
        repeat(30) { render((startFrame + it) * 16_666_667L).close() }
        val bounds = field(tag).boundsInRoot
        val x = bounds.right.toInt() - 2
        val y = bounds.top.toInt() + 1
        render((startFrame + 30) * 16_666_667L).use {
            val pixels = it.toComposeImageBitmap().toPixelMap()
            assertEquals(surface, pixels[x, y], "The field should have rounded corners")
            assertEquals(fill, pixels[x - 6, y + 20], "The fill should extend into the end padding")
        }
    }
}
