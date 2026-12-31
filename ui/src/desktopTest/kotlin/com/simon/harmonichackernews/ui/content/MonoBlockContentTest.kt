package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class MonoBlockContentTest {
    @Test
    fun tintCoversOnlyOverflowingBlocksAndDoesNotChangeWhichBlocksFit() = SwingUtilities.invokeAndWait {
        val text = prepareCommentHtml("Before<pre><code>block</code></pre>After")
        val scrolling = mutableStateOf(true)
        val tint = mutableStateOf(false)
        val blockWidth = mutableStateOf(224.dp)
        val scene = ImageComposeScene(240, 120, Density(1f)) {
            Box(Modifier.fillMaxSize().background(Color.White).padding(8.dp)) {
                MonoBlockContent(text, scrolling.value, tint.value) { part, modifier ->
                    // Fixed sizes make the 224px viewport independent of the system font.
                    val width = if (part.text == "block") blockWidth.value else 40.dp
                    Spacer(modifier.size(width, 20.dp))
                }
            }
        }
        try {
            var time = 0L
            fun render(): IntArray {
                repeat(4) { scene.render(time.also { time += 16_666_667L }).close() }
                return scene.render(time.also { time += 16_666_667L }).use { image ->
                    IntArray(240 * 120).also { image.toComposeImageBitmap().readPixels(it) }
                }
            }
            val fits = render()
            tint.value = true
            assertContentEquals(fits, render())
            blockWidth.value = 225.dp
            val tinted = render()
            tint.value = false
            val plain = render()
            for (x in listOf(10, 120, 229)) {
                assertNotEquals(plain[46 * 240 + x], tinted[46 * 240 + x], "Tint spans the viewport")
                assertEquals(plain[18 * 240 + x], tinted[18 * 240 + x], "Prose stays plain")
                assertEquals(plain[65 * 240 + x], tinted[65 * 240 + x], "Scrollbar stays in place")
            }
            scrolling.value = false
            val wrapped = render()
            tint.value = true
            assertContentEquals(wrapped, render())
        } finally {
            scene.close()
        }
    }
}
