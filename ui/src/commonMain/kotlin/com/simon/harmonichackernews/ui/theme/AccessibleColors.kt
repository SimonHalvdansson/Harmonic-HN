package com.simon.harmonichackernews.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.sqrt

/** Prefer neutral floating-control content, retaining legibility on inverted containers. */
internal val ColorScheme.onFloatingContainer: Color
    get() = if (colorContrast(onSurface, primaryContainer) >= 4.5f) {
        onSurface
    } else {
        onPrimaryContainer
    }

internal fun colorContrast(first: Color, second: Color): Float {
    val a = first.luminance()
    val b = second.luminance()
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

/** Keep a bright accent as a tint of the page surface when it would wash out the label. */
internal fun ColorScheme.glassButtonTint(container: Color, foreground: Color): Color {
    if (colorContrast(container, foreground) >= 4.5f) return container
    val muted = container.copy(alpha = 0.5f).compositeOver(surface)
    return contrastingColor(muted, listOf(foreground), minimum = 5.5f).copy(alpha = container.alpha)
}

/** Minimum tint coverage that keeps the foreground readable over any backdrop. */
internal fun minimumGlassTintAlpha(tint: Color, foreground: Color): Float {
    val ink = foreground.luminance()
    val lightInk = ink > tint.luminance()
    val backdrop = if (lightInk) Color.White else Color.Black
    // Even the brightest possible backdrop must stay dark enough for light ink, and vice versa.
    val limit = if (lightInk) (ink + 0.05f) / 4.5f - 0.05f else (ink + 0.05f) * 4.5f - 0.05f
    var low = 0
    var high = 255
    while (low < high) {
        val middle = (low + high) / 2
        val luminance = tint.copy(alpha = middle / 255f).compositeOver(backdrop).luminance()
        val readable = if (lightInk) luminance <= limit else luminance >= limit
        if (readable) high = middle else low = middle + 1
    }
    return high / 255f
}

/** Smallest neutral blend that clears the contrast floor on every supplied surface. */
internal fun contrastingColor(color: Color, backgrounds: List<Color>, minimum: Float): Color {
    val opaque = color.copy(alpha = 1f)
    if (backgrounds.isEmpty()) return opaque
    fun contrast(first: Float, second: Float) =
        (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
    val opaqueLuminance = opaque.luminance()
    if (backgrounds.all { contrast(opaqueLuminance, it.luminance()) >= minimum }) return opaque
    // The surfaces do not change during the search, and each candidate has one luminance
    // regardless of how many surfaces it must contrast with. Allocate only when correction is needed.
    val backgroundLuminances = FloatArray(backgrounds.size) { backgrounds[it].luminance() }
    fun passes(candidate: Color): Boolean {
        val luminance = candidate.luminance()
        return backgroundLuminances.all { contrast(luminance, it) >= minimum }
    }
    val blackLuminance = Color.Black.luminance()
    val whiteLuminance = Color.White.luminance()
    val blackContrast = backgroundLuminances.minOf { contrast(blackLuminance, it) }
    val whiteContrast = backgroundLuminances.minOf { contrast(whiteLuminance, it) }
    val endpoint = if (blackContrast.compareTo(whiteContrast) < 0) Color.White else Color.Black
    var low = 0f
    var high = 1f
    repeat(16) {
        val middle = (low + high) / 2f
        if (passes(lerp(opaque, endpoint, middle))) high = middle else low = middle
    }
    return lerp(opaque, endpoint, high)
}

/** CIE76 distance guards against near-identical indicator hues as well as tones. */
internal fun perceptualColorDistance(first: Color, second: Color): Float {
    val a = first.convert(ColorSpaces.CieLab)
    val b = second.convert(ColorSpaces.CieLab)
    return perceptualLabDistance(a, b)
}

/** Inputs already converted to CieLab can be reused across palette comparisons. */
internal fun perceptualLabDistance(a: Color, b: Color): Float {
    val dl = a.red - b.red
    val da = a.green - b.green
    val db = a.blue - b.blue
    return sqrt(dl * dl + da * da + db * db)
}
