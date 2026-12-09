package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.GlassPreset
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.glass.GlassOptics
import dev.chrisbanes.haze.glass.GlassStyle
import dev.chrisbanes.haze.glass.RefractionProfile
import dev.chrisbanes.haze.glass.OpticalSizeValue
import dev.chrisbanes.haze.glass.hazeGlass

/** Artwork supplies its own opaque base. Floating surfaces need a tint over the live backdrop. */
@Composable
internal fun Modifier.presetGlass(
    preset: GlassPreset,
    shape: RoundedCornerShape,
    input: HazeInput,
    surfaceColor: Color,
    effectAlpha: Float = 1f,
    artwork: Boolean = false,
    compactBadge: Boolean = false,
    minimumTintAlpha: Float? = null,
): Modifier {
    val dark = HarmonicTheme.isDark
    val color = rememberUpdatedState(surfaceColor)
    val opacity = rememberUpdatedState(effectAlpha)
    val style = remember(preset, shape, dark, artwork, compactBadge, minimumTintAlpha) {
        val tintStrength = when (preset) {
            GlassPreset.Frost -> 0.74f
            GlassPreset.Clear -> 0.48f
            GlassPreset.Ripple -> 0.57f
            GlassPreset.Satin -> 0.52f
            GlassPreset.Milk -> 0.90f
            GlassPreset.Prism -> 0.57f
        }
        fun blur(radius: Dp) = OpticalSizeValue.Fixed(if (compactBadge) radius.coerceAtLeast(14.dp) else radius)
        val optics = when (preset) {
            GlassPreset.Frost -> GlassOptics.regular.copy(
                depth = OpticalSizeValue.Fixed(1f), blurRadius = blur(20.dp),
            )
            GlassPreset.Clear -> GlassOptics.clear.copy(blurRadius = blur(4.dp))
            GlassPreset.Ripple -> GlassOptics.clear.copy(
                blurRadius = blur(7.dp), refractionStrength = 0.9f,
                refractionDisplacement = 40.dp, refractionFoldStrength = 0.55f,
            )
            GlassPreset.Satin -> GlassOptics.regular.copy(blurRadius = blur(10.dp), refractionStrength = 0.12f)
            GlassPreset.Milk -> GlassOptics.regular.copy(blurRadius = blur(36.dp), refractionStrength = 0f)
            GlassPreset.Prism -> GlassOptics.clear.copy(
                blurRadius = blur(9.dp), refractionStrength = 1f,
                refractionDisplacement = 60.dp, refractionFoldStrength = 0.45f,
            )
        }
        val floatingButton = minimumTintAlpha != null
        val surfaceOptics = if (floatingButton) optics.copy(
            refractionProfile = RefractionProfile.Edge(2.dp),
            refractionDisplacement = 3.dp,
            refractionFoldStrength = 0f,
            refractionDetailIntensity = 0f,
        ) else if (compactBadge) optics.copy(
            refractionProfile = RefractionProfile.Edge(3.dp),
            refractionDisplacement = 4.dp,
        ) else optics
        GlassStyle.regular.then {
            shape(shape)
            optics(surfaceOptics)
            val base = color.value
            backgroundColor(base.copy(alpha = 1f))
            val tintOpacity = when {
                artwork -> 0f
                compactBadge -> (0.40f + 0.60f * tintStrength) * base.alpha
                else -> tintStrength * base.alpha
            }
            tint(base.copy(alpha = maxOf(tintOpacity, minimumTintAlpha ?: 0f)))
            fallbackColor(base.copy(alpha = maxOf(0.88f, minimumTintAlpha ?: 0f)))
            alpha(opacity.value)
            whitePoint(if (artwork) 0f else if (dark) -0.12f else 0.04f)
            contrast(0f)
            chromaMultiplier(1f)
            ambientResponse(if (floatingButton) 0f else if (dark) 0.04f else 0.10f)
            val highlight = when (preset) {
                GlassPreset.Milk -> 0.08f
                GlassPreset.Satin -> 0.18f
                GlassPreset.Frost -> 0.30f
                GlassPreset.Clear -> 0.48f
                GlassPreset.Ripple -> 0.62f
                GlassPreset.Prism -> 0.72f
            }
            // A white rim reads much brighter on a dark surface. Use a small shadow
            // to make the same edge legible against a pale backdrop.
            specularIntensity(highlight * if (dark) 0.50f else 1f)
            edgeShadow(Color.Black.copy(alpha = highlight * if (dark) 0.12f else 0.38f))
            edgeOutline(Color.Black.copy(alpha = highlight * if (dark) 0.12f else 0.45f), 0.7.dp, 0.35f)
            rimHighlight(highlight * if (dark) 0.32f else 0.85f,
                if (compactBadge) 0.75.dp else 1.dp, 0.18f)
            if (floatingButton) {
                edgeSoftness(1.dp)
                edgeShadow(Color.Transparent)
            } else if (preset == GlassPreset.Prism) chromaticAberrationStrength(0.24f)
        }
    }
    return hazeGlass(input, style, expandLayerBounds = input != HazeInput.Content)
}

/** A separate layer keeps popup text sharp, including on hosts without a captured backdrop. */
@Composable
internal fun BoxScope.GlassPopupBackground(
    surface: GlassSurface,
    shape: RoundedCornerShape,
    color: Color,
    hazeState: HazeState?,
) {
    val effects = LocalHazePreferences.current ?: return
    if (effects.modeFor(surface) != SurfaceEffectMode.Glass) return
    val input = hazeState?.let { HazeInput.Sources(it, HazeSourceSelection.All) } ?: HazeInput.Content
    Spacer(Modifier.matchParentSize().presetGlass(effects.glass.preset(surface), shape, input, color)
        .then(if (hazeState == null) Modifier.background(color) else Modifier))
}
