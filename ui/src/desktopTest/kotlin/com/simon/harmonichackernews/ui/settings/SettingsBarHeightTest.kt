package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.ui.common.HarmonicTopAppBar
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SettingsBarHeightTest {
    @Test
    fun longerTitlesFitWhenTextIsEnlargedAndBackRemainsReachable() = SwingUtilities.invokeAndWait {
        val titles = listOf("Manage frontpages", "Thread depth indicators", "Comments",
            "Scrollable code blocks", "Grayed-out appearance")
        for ((width, scale) in listOf(320 to 1f, 360 to 1.3f, 320 to 1.6f, 320 to 2f, 412 to 2f)) {
            val title = mutableStateOf(titles.first())
            var backs = 0
            val bar = ImageComposeScene(width, 240, Density(1f, scale)) {
                val colors = HarmonicThemeCatalog.resolve("dark", true)
                HarmonicTheme(colors.colorScheme, true) {
                    Column { HarmonicTopAppBar(title.value, { backs++ }, allowTitleWrap = true) }
                }
            }
            fun descendants(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::descendants)
            try {
                var time = 0L
                for (value in titles) {
                    title.value = value
                    repeat(7) { time += 16_666_667; bar.render(time).close() }
                    val nodes = bar.semanticsOwners.flatMap { descendants(it.unmergedRootSemanticsNode) }
                    val result = nodes.flatMap { n ->
                        mutableListOf<TextLayoutResult>().also {
                            n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(it)
                        }
                    }.single { it.layoutInput.text.text == value }
                    assertTrue(result.multiParagraph.height <= result.size.height + .5f, value)
                    assertTrue((0 until result.lineCount).none(result::isLineEllipsized), value)
                    val back = nodes.first {
                        it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() == "Navigate up"
                    }
                    assertTrue(back.touchBoundsInRoot.height >= 48f && back.touchBoundsInRoot.width >= 48f)
                    assertTrue(back.config[SemanticsActions.OnClick].action!!.invoke())
                }
                assertEquals(titles.size, backs)
            } finally { bar.close() }
        }
    }
}
