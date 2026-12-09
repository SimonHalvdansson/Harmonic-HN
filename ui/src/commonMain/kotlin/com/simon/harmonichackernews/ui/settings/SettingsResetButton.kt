package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.GlassPreset
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.ui.common.surfaceMaterialBackground
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.common.floatingButtonContentColor
import dev.chrisbanes.haze.HazeState
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun BoxScope.SettingsResetButton(
    description: String,
    hazeState: HazeState?,
    onHeightChanged: (Dp) -> Unit,
    onReset: () -> Unit,
) {
    val resetButtonShape = RoundedCornerShape(16.dp)
    val density = LocalDensity.current
    val surface = GlassSurface.FloatingButtons
    val effects = LocalHazePreferences.current
    AnimatedFloatingButtonSurface(
        mode = effects?.modeFor(surface) ?: SurfaceEffectMode.Frosted,
        preset = effects?.glass?.preset(surface) ?: surface.defaultPreset,
        hazeState = hazeState,
        shape = resetButtonShape,
        modifier = Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
            )
            .padding(16.dp)
            .widthIn(min = 140.dp)
            .onSizeChanged { onHeightChanged(with(density) { it.height.toDp() }) },
    ) {
        ExtendedFloatingActionButton(
            onClick = onReset,
            modifier = Modifier.semantics { contentDescription = description },
            shape = resetButtonShape,
            containerColor = Color.Transparent,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 0.dp,
                pressedElevation = 0.dp,
                focusedElevation = 0.dp,
                hoveredElevation = 0.dp,
            ),
            contentColor = floatingButtonContentColor(),
            icon = { Icon(painterResource(Res.drawable.ic_refresh), contentDescription = null) },
            text = { Text("Reset", fontFamily = AppUiFontFamily, fontWeight = FontWeight.SemiBold) },
        )
    }
}

@Composable
internal fun AnimatedFloatingButtonSurface(
    mode: SurfaceEffectMode,
    preset: GlassPreset,
    hazeState: HazeState?,
    shape: RoundedCornerShape,
    modifier: Modifier,
    solidColor: Color = MaterialTheme.colorScheme.primaryContainer,
    content: @Composable () -> Unit,
) {
    val transition = updateTransition(mode, label = "Floating button material")
    val glass by transition.animateFloat({ tween(360) }, label = "Glass finish") {
        if (it == SurfaceEffectMode.Glass) 1f else 0f
    }
    val solid by transition.animateFloat({ MaterialTheme.motionScheme.defaultEffectsSpec() }, label = "Solid fill") {
        if (it == SurfaceEffectMode.Solid) 1f else 0f
    }
    val tint = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f)
    Box(modifier.graphicsLayer {
        this.shape = shape
        shadowElevation = lerp(6.dp, 2.dp, glass).toPx()
    }, propagateMinConstraints = true) {
        // Keep the frosted backdrop filled while the glass tint, refraction and rim appear over it.
        // Fading both translucent layers exposes the page and produces a flash halfway through.
        if (mode != SurfaceEffectMode.Solid || solid < 1f) {
            Spacer(Modifier.matchParentSize().surfaceMaterialBackground(
                SurfaceEffectMode.Frosted, preset, hazeState, tint, shape, blurRadius = 6.dp,
            ))
            Crossfade(preset, Modifier.matchParentSize().graphicsLayer { alpha = glass },
                MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Glass preset") { layerPreset ->
                Spacer(Modifier.fillMaxSize().surfaceMaterialBackground(
                    SurfaceEffectMode.Glass, layerPreset, hazeState, tint, shape,
                    glassContentColor = floatingButtonContentColor(glass = true),
                ))
            }
        }
        Spacer(Modifier.matchParentSize().graphicsLayer { alpha = solid }.background(solidColor, shape))
        content()
    }
}
