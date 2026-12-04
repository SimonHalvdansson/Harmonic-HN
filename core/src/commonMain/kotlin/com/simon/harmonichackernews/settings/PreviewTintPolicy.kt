package com.simon.harmonichackernews.settings

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

data class PreviewTintSwatch(
    val hue: Float,
    val saturation: Float,
)

data class PreviewTintPalette(
    val vibrant: PreviewTintSwatch? = null,
    val lightVibrant: PreviewTintSwatch? = null,
    val darkVibrant: PreviewTintSwatch? = null,
    val dominant: PreviewTintSwatch? = null,
    val muted: PreviewTintSwatch? = null,
    val lightMuted: PreviewTintSwatch? = null,
    val darkMuted: PreviewTintSwatch? = null,
)

/** Platform-neutral color policy applied after a platform has extracted palette swatches. */
object PreviewTintPolicy {
    // Retain the existing cache tag: the replacement extractor produces the same tint values.
    internal const val RESULT_VERSION = "worker-v4-kmpalette"
    private const val MIN_CHROMATIC_SOURCE_SATURATION = 0.05f
    private const val CARD_TINT_ALPHA_LIGHT = 0.24f
    private const val CARD_TINT_ALPHA_DARK = 0.34f

    fun calculateCardTint(
        baseColor: Int,
        palette: PreviewTintPalette?,
        modeOrConfigKey: String?,
    ): Int {
        if (palette == null) return baseColor
        val config = PaletteTintPreferences.config(modeOrConfigKey)
        val swatch = chooseSwatch(palette, config.mode) ?: return baseColor
        return tintSwatch(baseColor, swatch, config)
    }

    /** Choose the most distinct rendered endpoint among swatches from this same image. */
    fun calculateGradientEnd(baseColor: Int, palette: PreviewTintPalette, modeOrConfigKey: String?): Int {
        val config = PaletteTintPreferences.config(modeOrConfigKey)
        val first = calculateCardTint(baseColor, palette, modeOrConfigKey)
        return listOfNotNull(palette.dominant, palette.vibrant, palette.lightVibrant,
            palette.darkVibrant, palette.muted, palette.lightMuted, palette.darkMuted)
            .map { tintSwatch(baseColor, it, config) }
            .maxByOrNull { candidate ->
                val r = (first ushr 16 and 255) - (candidate ushr 16 and 255)
                val g = (first ushr 8 and 255) - (candidate ushr 8 and 255)
                val b = (first and 255) - (candidate and 255)
                r * r + g * g + b * b
            } ?: first
    }

    private fun tintSwatch(baseColor: Int, swatch: PreviewTintSwatch, config: PaletteTintPreferences.Config): Int {
        val darkBase = luminance(baseColor) < 0.5
        val tintAlpha = clamp01(
            (if (darkBase) CARD_TINT_ALPHA_DARK else CARD_TINT_ALPHA_LIGHT) *
                config.strengthMultiplier,
        )
        var targetSaturation = clamp01(
            swatch.saturation * config.colorfulnessMultiplier,
        )
        if (
            swatch.saturation >= MIN_CHROMATIC_SOURCE_SATURATION &&
            config.colorfulness >= PaletteTintPreferences.DEFAULT_COLORFULNESS
        ) {
            targetSaturation = max(0.25f, targetSaturation)
        }
        val targetLightness = (
            (if (darkBase) 0.42f else 0.66f) + config.toneOffset
        ).coerceIn(0.05f, 0.95f)
        val tintColor = hslToColor(swatch.hue, targetSaturation, targetLightness)
        return blendArgb(baseColor, tintColor, tintAlpha)
    }

    fun storedMode(modeOrConfigKey: String?): String =
        PaletteTintPreferences.config(modeOrConfigKey).storedMode

    /**
     * Separates an opaque, already-blended card tint from its actual surrounding background.
     * Apply at presentation time: the page background can differ from the cached tint's base.
     * 1.2:1 is a subtle surface distinction, not a text-accessibility contrast requirement.
     * Reduce the floor below default strength so zero strength still removes the tint.
     */
    fun ensureCardTintContrast(tint: Int, background: Int, modeOrConfigKey: String?): Int {
        val config = PaletteTintPreferences.config(modeOrConfigKey)
        if (!config.avoidBackgroundColor) return tint
        val strength = config.strengthMultiplier.coerceAtMost(1f)
        if (strength == 0f) return tint
        val minimumContrast = 1.0 + 0.2 * strength
        val backgroundLuminance = luminance(background)
        fun contrast(color: Int): Double {
            val foregroundLuminance = luminance(color)
            return (max(foregroundLuminance, backgroundLuminance) + 0.05) /
                (min(foregroundLuminance, backgroundLuminance) + 0.05)
        }
        if (contrast(tint) >= minimumContrast) return tint

        // Lift dark-theme surfaces and darken light-theme surfaces. Blending toward a neutral
        // endpoint retains the tint's hue; search for the smallest sufficient adjustment.
        val endpoint = if (backgroundLuminance < 0.5) 0xffffffff.toInt() else 0xff000000.toInt()
        var low = 0f
        var high = 1f
        var result = endpoint
        repeat(12) {
            val amount = (low + high) / 2f
            val candidate = blendArgb(tint, endpoint, amount)
            if (contrast(candidate) >= minimumContrast) {
                high = amount
                result = candidate
            } else {
                low = amount
            }
        }
        return result
    }

    private fun chooseSwatch(
        palette: PreviewTintPalette,
        mode: String,
    ): PreviewTintSwatch? {
        return when (mode) {
            PaletteTintPreferences.VIBRANT -> firstOf(
                palette.vibrant,
                palette.lightVibrant,
                palette.darkVibrant,
                palette.dominant,
                palette.muted,
                palette.lightMuted,
                palette.darkMuted,
            )

            PaletteTintPreferences.DOMINANT -> firstOf(
                palette.dominant,
                palette.muted,
                palette.vibrant,
                palette.lightMuted,
                palette.lightVibrant,
                palette.darkMuted,
                palette.darkVibrant,
            )

            else -> firstOf(
                palette.muted,
                palette.lightMuted,
                palette.darkMuted,
                palette.vibrant,
                palette.lightVibrant,
                palette.darkVibrant,
                palette.dominant,
            )
        }
    }

    private fun firstOf(vararg swatches: PreviewTintSwatch?): PreviewTintSwatch? =
        swatches.firstOrNull { it != null }

    // Decode each 8-bit sRGB channel once; contrast correction probes up to 12 candidate colors.
    private object Srgb {
        val linear = DoubleArray(256) { channel ->
            val value = channel / 255.0
            if (value < 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
    }

    private fun luminance(color: Int): Double {
        val channels = Srgb.linear
        return 0.2126 * channels[color ushr 16 and 0xff] +
            0.7152 * channels[color ushr 8 and 0xff] + 0.0722 * channels[color and 0xff]
    }

    private fun hslToColor(hue: Float, saturation: Float, lightness: Float): Int {
        val chroma = (1f - kotlin.math.abs(2f * lightness - 1f)) * saturation
        val normalizedHue = ((hue % 360f) + 360f) % 360f
        val hueSegment = normalizedHue / 60f
        val secondary = chroma * (1f - kotlin.math.abs(hueSegment % 2f - 1f))
        val (red, green, blue) = when (hueSegment.toInt()) {
            0 -> Triple(chroma, secondary, 0f)
            1 -> Triple(secondary, chroma, 0f)
            2 -> Triple(0f, chroma, secondary)
            3 -> Triple(0f, secondary, chroma)
            4 -> Triple(secondary, 0f, chroma)
            else -> Triple(chroma, 0f, secondary)
        }
        val match = lightness - chroma / 2f
        return argb(
            alpha = 255,
            red = ((red + match) * 255f).roundToInt(),
            green = ((green + match) * 255f).roundToInt(),
            blue = ((blue + match) * 255f).roundToInt(),
        )
    }

    private fun blendArgb(base: Int, tint: Int, ratio: Float): Int {
        val inverse = 1f - ratio
        return argb(
            alpha = ((base ushr 24 and 0xff) * inverse + (tint ushr 24 and 0xff) * ratio).roundToInt(),
            red = ((base ushr 16 and 0xff) * inverse + (tint ushr 16 and 0xff) * ratio).roundToInt(),
            green = ((base ushr 8 and 0xff) * inverse + (tint ushr 8 and 0xff) * ratio).roundToInt(),
            blue = ((base and 0xff) * inverse + (tint and 0xff) * ratio).roundToInt(),
        )
    }

    private fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or
            (red.coerceIn(0, 255) shl 16) or
            (green.coerceIn(0, 255) shl 8) or
            blue.coerceIn(0, 255)

    private fun clamp01(value: Float): Float = min(1f, max(0f, value))
}
