package com.simon.harmonichackernews.ui.licenses

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.app.CommonLicenseCatalog
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue

class LicenseIconRenderingTest {
    @Test
    fun darkLogosHaveNoWhiteFringeInRowsOrNotices() = SwingUtilities.invokeAndWait {
        val entries = CommonLicenseCatalog.complete(emptyList(), includeLocalAi = true)
        for (name in listOf("Readability", "LiteRT-LM")) for (size in listOf(36, 76)) {
            val entry = entries.single { it.name == name }
            val scene = ImageComposeScene(size * 2, size * 2, Density(2f)) {
                Box(Modifier.fillMaxSize().background(Color.Black)) { LicenseIcon(entry, size.dp) }
            }
            try {
                scene.render(0L).use { image ->
                    val pixels = image.toComposeImageBitmap().toPixelMap()
                    // Both logos use green artwork on dark backgrounds. White leaks add red.
                    var maxRed = 0f
                    var maxGreen = 0f
                    for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                        val pixel = pixels[x, y]
                        maxRed = maxOf(maxRed, pixel.red)
                        maxGreen = maxOf(maxGreen, pixel.green)
                    }
                    assertTrue(maxGreen > .6f, "Missing artwork for $name at ${size}dp")
                    assertTrue(maxRed < .15f, "White fringe on $name at ${size}dp ($maxRed)")
                }
            } finally {
                scene.close()
            }
        }
    }
}
