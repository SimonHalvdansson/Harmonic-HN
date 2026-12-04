package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.GlassSurface
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.ui.common.surfaceMaterialBackground
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.onFloatingContainer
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
    val material = (effects?.modeFor(surface) ?: SurfaceEffectMode.Frosted) to
        (effects?.glass?.preset(surface) ?: surface.defaultPreset)
    val elevation by animateDpAsState(
        if (material.first == SurfaceEffectMode.Glass) 2.dp else 6.dp,
        MaterialTheme.motionScheme.defaultSpatialSpec(), label = "Reset elevation",
    )
    Box(
        modifier = Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
            )
            .padding(16.dp)
            .widthIn(min = 140.dp)
            .onSizeChanged { onHeightChanged(with(density) { it.height.toDp() }) }
            .shadow(elevation, resetButtonShape, clip = false),
        propagateMinConstraints = true,
    ) {
        Crossfade(material, Modifier.matchParentSize(), MaterialTheme.motionScheme.defaultEffectsSpec(),
            label = "Reset surface") { (mode, preset) ->
            Spacer(Modifier.fillMaxSize().surfaceMaterialBackground(
                mode, preset, hazeState, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                resetButtonShape, blurRadius = 6.dp,
            ))
        }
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
            contentColor = MaterialTheme.colorScheme.onFloatingContainer,
            icon = { Icon(painterResource(Res.drawable.ic_refresh), contentDescription = null) },
            text = { Text("Reset", fontFamily = AppUiFontFamily, fontWeight = FontWeight.SemiBold) },
        )
    }
}
