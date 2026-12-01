package com.simon.harmonichackernews.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import com.simon.harmonichackernews.settings.CommentDepthPreferences
import kotlin.concurrent.Volatile
import kotlin.math.absoluteValue

/** Canonical thread-depth colors and selection policy for every Compose host. */
object CommentDepthPaletteCatalog {
    const val colorCount = 7
    private val colors = listOf(
        Color(0xFF5E97F6), Color(0xFF9CCC65), Color(0xFFFFB74D), Color(0xFFBA68C8),
        Color(0xFF4DD0E1), Color(0xFFEF5350), Color(0xFFFFD54F),
    )
    private fun material(scheme: ColorScheme): List<Color> {
        val backgrounds = listOf(scheme.pageBackground, scheme.cardBackground)
        val roles = listOf(scheme.primary, scheme.secondary, scheme.tertiary,
            scheme.primaryContainer, scheme.tertiaryContainer)
        val palette = mutableListOf<MaterialColor>()
        val alternatives by lazy {
            (0 until 36).flatMap { hue ->
                listOf(0.45f, 0.65f).map { saturation ->
                    MaterialColor(contrastingColor(Color.hsl(hue * 10f, saturation, 0.5f), backgrounds, 3f))
                }
            }
        }
        roles.forEach { role ->
            val preferred = MaterialColor(contrastingColor(role, backgrounds, 3f))
            val distinct = { color: MaterialColor -> palette.all { perceptualLabDistance(it.lab, color.lab) >= 22f } }
            palette += if (distinct(preferred)) preferred else {
                // Preserve a theme role whenever it remains distinguishable. Only colliding
                // roles need a nearby alternative; do not repeat pale container colors.
                var nearest: MaterialColor? = null
                var nearestDistance = 0f
                for (candidate in alternatives) {
                    if (!distinct(candidate)) continue
                    val distance = perceptualLabDistance(candidate.lab, preferred.lab)
                    if (nearest == null || nearestDistance.compareTo(distance) > 0) {
                        nearest = candidate
                        nearestDistance = distance
                    }
                }
                nearest ?: alternatives.maxBy { candidate -> palette.minOf { perceptualLabDistance(it.lab, candidate.lab) } }
            }
        }
        return palette.map { it.color }
    }
    // Each color participates in many distance comparisons; convert it to CieLab only once.
    private class MaterialColor(val color: Color) {
        val lab = color.convert(ColorSpaces.CieLab)
    }
    private val monochrome = List(colorCount) { Color(0xFF808080) }
    // Recycled comment rows share the same Material scheme. Theme animations supply a new
    // immutable scheme at each step, so only the most recent palette needs to be retained.
    @Volatile private var lastRowPalette: Pair<ColorScheme, List<Color>>? = null

    private fun materialForRows(scheme: ColorScheme): List<Color> {
        lastRowPalette?.let { if (it.first === scheme) return it.second }
        return material(scheme).also { lastRowPalette = scheme to it }
    }

    private fun fixedColors(mode: String): List<Color>? = when (mode) {
        CommentDepthPreferences.MONOCHROME -> monochrome
        CommentDepthPreferences.COLORS -> colors
        CommentDepthPreferences.NONE -> emptyList()
        else -> null
    }

    fun colors(
        mode: String,
        theme: String?,
        darkTheme: Boolean,
        scheme: ColorScheme = HarmonicThemeCatalog.scheme(theme ?: "dynamic", darkTheme).colorScheme,
    ): List<Color> = if (mode == CommentDepthPreferences.AUTHOR) {
        previewColors(mode, theme, darkTheme, scheme)
    } else {
        fixedColors(mode) ?: material(scheme)
    }

    fun color(
        mode: String,
        theme: String?,
        darkTheme: Boolean,
        depth: Int,
        author: String = "",
        scheme: ColorScheme = HarmonicThemeCatalog.scheme(theme ?: "dynamic", darkTheme).colorScheme,
    ): Color = rowColor(mode, depth, author, scheme)

    internal fun rowColor(mode: String, depth: Int, author: String, scheme: ColorScheme): Color {
        if (mode == CommentDepthPreferences.AUTHOR) return authorColor(author)
        val palette = fixedColors(mode) ?: materialForRows(scheme)
        return if (palette.isEmpty()) Color.Transparent
        else palette[(depth % palette.size).absoluteValue]
    }

    private fun authorColor(author: String): Color {
        val hash = authorHash(author)
        // 360 hues × 21 saturation levels × 17 lightness levels = 128,520 choices.
        // Bound saturation to 50–70% and lightness to 46–62% to avoid muddy,
        // neon, near-white, and near-black colors while keeping the mapping theme-independent.
        return Color.hsl(
            hue = (hash % 360u).toFloat(),
            saturation = 0.50f + ((hash / 360u) % 21u).toFloat() / 100f,
            lightness = 0.46f + ((hash / (360u * 21u)) % 17u).toFloat() / 100f,
        )
    }

    // Fixed words keep the examples stable across recompositions and dialog openings.
    private val previewAuthors = listOf("willow", "lantern", "pebble", "pixel", "atlas", "robin", "compass")

    fun previewColors(
        mode: String,
        theme: String?,
        darkTheme: Boolean,
        scheme: ColorScheme = HarmonicThemeCatalog.scheme(theme ?: "dynamic", darkTheme).colorScheme,
    ): List<Color> =
        previewAuthors.mapIndexed { depth, author -> color(mode, theme, darkTheme, depth, author, scheme) }

    // Explicit FNV-1a over UTF-16 code units keeps the mapping identical on every host.
    // Unsigned arithmetic also handles overflow without negative palette indices.
    private fun authorHash(author: String): UInt = author.fold(2166136261u) { hash, character ->
        (hash xor character.code.toUInt()) * 16777619u
    }

}
