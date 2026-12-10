package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertTrue

class BlurredPostBackgroundTest {
    @Test
    fun darkArtworkLeavesEnoughContrastForLightThemeText() = SwingUtilities.invokeAndWait {
        val tint = Color(0xFF999999)
        val text = Color(0xFF1D1B20)
        for (glass in listOf(false, true)) for (header in listOf(false, true)) {
            val scene = ImageComposeScene(192, 192, Density(1f)) {
                PostSurfaceBackground(
                    modifier = Modifier.fillMaxSize(),
                    shape = RoundedCornerShape(12.dp),
                    background = { tint },
                    glass = glass,
                    style = PostBackgroundStyle.RepeatImage,
                    imageUrl = null,
                    bundledImage = ColorPainter(Color.Black),
                    baseColorArgb = tint.toArgb(),
                    paletteKey = "",
                    pageBackground = Color.White,
                    tintOpacity = { 1f },
                    hasStoryImage = true,
                    header = header,
                )
            }
            try {
                scene.render().use { image ->
                    val background = image.toComposeImageBitmap().toPixelMap()[96, 96]
                    val contrast = (background.luminance() + 0.05f) / (text.luminance() + 0.05f)
                    assertTrue(contrast >= 4.5f, "Contrast was $contrast for glass=$glass, header=$header")
                    assertTrue(background.luminance() < tint.luminance(), "Artwork should be visible for glass=$glass, header=$header")
                }
            } finally {
                scene.close()
            }
        }
    }
}
