package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeSourceSelection
import com.simon.harmonichackernews.settings.GlassPreset
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.HazeColorEffect
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** Provides the shared backdrop source used by floating translucent controls. */
private val LocalSharedHazeState = compositionLocalOf<HazeState?> { null }

@Composable
internal fun usesGlass(surface: GlassSurface): Boolean =
    LocalHazePreferences.current?.modeFor(surface) == SurfaceEffectMode.Glass

/** Null preserves standalone previews that do not provide an appearance environment. */
internal val LocalHazePreferences = compositionLocalOf<SurfaceEffectPreferences?> { null }

internal enum class HazeGlassAppearance {
    Subtle,
    FloatingButton,
    Dialog,
}

private val LocalAppDialogBackdrop = compositionLocalOf<HazeState?> { null }

/** Haze records the app only while a dialog requests a backdrop outside its screen-local host. */
@Composable
internal fun AppDialogBackdropHost(content: @Composable () -> Unit) {
    val backdrop = rememberHazeState()
    CompositionLocalProvider(LocalAppDialogBackdrop provides backdrop) {
        Box(Modifier.sharedHazeSource(backdrop), propagateMinConstraints = true) { content() }
    }
}

@Composable
internal fun currentDialogBackdrop(): HazeState? = currentSharedHazeState() ?: LocalAppDialogBackdrop.current

/** The selected surface material also follows the dialog's container transform. */
@Composable
internal fun Modifier.sharedHazeDialogBackground(
    surfaceColor: Color,
    shape: RoundedCornerShape,
    revealProgress: Float = 1f,
    sourceSelection: HazeSourceSelection = HazeSourceSelection.Behind,
): Modifier {
    val hazeState = currentSharedHazeState()
    val preferences = LocalHazePreferences.current
    val progress = revealProgress.coerceIn(0f, 1f)
    return if (preferences != null && preferences.modeFor(GlassSurface.Dialogs) != SurfaceEffectMode.Solid && hazeState != null) {
        // Mix the complete material with the source surface, including blur, refraction and
        // lighting. Tint alone cannot hide those effects (especially with tint disabled).
        // Add premultiplied contributions in an isolated layer: SrcOver would apply the source
        // opacity twice and cause a dip halfway through a translucent-to-translucent morph.
        clip(shape)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (progress < 1f) {
                    drawRect(
                        surfaceColor.copy(alpha = surfaceColor.alpha * (1f - progress)),
                        blendMode = BlendMode.Plus,
                    )
                }
            }
            .sharedHazeBackground(
                hazeState = hazeState,
                surfaceColor = surfaceColor,
                shape = shape,
                blurRadius = 16.dp,
                glassAppearance = HazeGlassAppearance.Dialog,
                effectAlpha = progress,
                sourceSelection = sourceSelection,
            )
    } else {
        clip(shape).background(surfaceColor)
    }
}

@Composable
fun HazeHost(hazeState: HazeState? = rememberHazeState(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSharedHazeState provides hazeState) {
        content()
    }
}

@Composable
internal fun currentSharedHazeState(): HazeState? = LocalSharedHazeState.current

internal fun Modifier.sharedHazeSource(
    hazeState: HazeState?,
    zIndex: Float = 0f,
): Modifier = if (hazeState == null) {
    this
} else {
    hazeSource(hazeState, zIndex = zIndex)
}

@Composable
internal fun Modifier.sharedHazeBackground(
    hazeState: HazeState?,
    surfaceColor: Color,
    shape: RoundedCornerShape,
    blurRadius: Dp = 6.dp,
    glassAppearance: HazeGlassAppearance = HazeGlassAppearance.Subtle,
    effectAlpha: Float = 1f,
    sourceSelection: HazeSourceSelection = HazeSourceSelection.Behind,
): Modifier {
    val preferences = LocalHazePreferences.current ?: SurfaceEffectPreferences()
    val surface = when (glassAppearance) {
        HazeGlassAppearance.Dialog -> GlassSurface.Dialogs
        HazeGlassAppearance.FloatingButton -> GlassSurface.FloatingButtons
        HazeGlassAppearance.Subtle -> GlassSurface.Buttons
    }
    return surfaceMaterialBackground(
        preferences.modeFor(surface), preferences.glass.preset(surface), hazeState, surfaceColor, shape,
        blurRadius, effectAlpha, sourceSelection, dialog = surface == GlassSurface.Dialogs,
    )
}

/** Paint on a background-only layer when the surface supplies its own backdrop. */
@Composable
internal fun Modifier.surfaceMaterialBackground(
    mode: SurfaceEffectMode,
    preset: GlassPreset,
    hazeState: HazeState?,
    surfaceColor: Color,
    shape: RoundedCornerShape,
    blurRadius: Dp = 12.dp,
    effectAlpha: Float = 1f,
    sourceSelection: HazeSourceSelection = HazeSourceSelection.Behind,
    dialog: Boolean = false,
): Modifier {
    return clip(shape).then(if (mode == SurfaceEffectMode.Solid) {
        Modifier.background(surfaceColor.copy(alpha = 1f))
    } else if (hazeState == null) {
        Modifier.background(surfaceColor)
    } else if (mode == SurfaceEffectMode.Glass) {
        Modifier.presetGlass(
            preset = preset,
            shape = shape,
            input = HazeInput.Sources(hazeState, selection = sourceSelection),
            surfaceColor = surfaceColor,
            effectAlpha = effectAlpha,
        )
    } else {
        val frostedColor = if (dialog) {
            surfaceColor.copy(alpha = surfaceColor.alpha * 0.82f)
        } else surfaceColor
        Modifier.frostedBackground(hazeState, frostedColor, blurRadius, effectAlpha, sourceSelection)
    })
}

@Composable
internal fun Modifier.frostedBackground(
    hazeState: HazeState,
    tint: Color,
    radius: Dp,
    effectAlpha: Float = 1f,
    sourceSelection: HazeSourceSelection = HazeSourceSelection.Behind,
    base: Color = Color.Transparent,
): Modifier {
    val currentEffectAlpha = rememberUpdatedState(effectAlpha)
    val style = remember(radius, tint, base) {
        HazeBlurStyle {
            alpha(currentEffectAlpha.value)
            backgroundColor(base)
            blurRadius(radius)
            colorEffects(listOf(HazeColorEffect.tint(tint)))
            noiseFactor(0f)
            fallbackColorEffect(HazeColorEffect.tint(tint))
        }
    }
    return hazeBlur(input = HazeInput.Sources(hazeState, selection = sourceSelection), style = style)
}
