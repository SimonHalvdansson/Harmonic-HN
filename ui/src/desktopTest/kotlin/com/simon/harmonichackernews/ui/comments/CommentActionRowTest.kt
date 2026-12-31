package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CommentActionRowTest {
    @Test
    fun sevenActionsAndOptionalTranslationFitOneRow() = SwingUtilities.invokeAndWait {
        for (count in 7..8) {
            val buttons = Array(count) { Rect.Zero }
            val scene = ImageComposeScene(334, 120, Density(1f)) {
                CommentActionRow {
                    repeat(count) { i ->
                        Box(Modifier.size(48.dp).onGloballyPositioned { buttons[i] = it.boundsInRoot() })
                    }
                }
            }
            try {
                scene.render(0L).close()
                assertEquals(1, buttons.map { it.top }.distinct().size)
                assertTrue(buttons.all { it.height == 48f && it.width >= 40f })
                assertTrue(buttons.toList().zipWithNext().all { (a, b) -> a.right <= b.left })
            } finally {
                scene.close()
            }
        }
    }
}
