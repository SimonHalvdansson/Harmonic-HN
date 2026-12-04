package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.ui.common.presetGlass
import com.simon.harmonichackernews.ui.common.sharedHazeBackground
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState

internal val LocalStoryBadgeBackdrop = compositionLocalOf<HazeState?> { null }

/** Only the material is filtered. Counts, icons, and tag text draw above the glass. */
@Composable
internal fun StoryBadgeSurface(
    shape: RoundedCornerShape,
    color: Color,
    modifier: Modifier = Modifier,
    imageBackdrop: HazeState? = null,
    flatBorder: BorderStroke? = null,
    content: @Composable () -> Unit,
) {
    val effects = LocalHazePreferences.current
    val glass = effects?.modeFor(GlassSurface.Buttons) == SurfaceEffectMode.Glass
    val decoration = when {
        glass -> Modifier
        imageBackdrop != null -> Modifier.sharedHazeBackground(imageBackdrop, color, shape, 4.dp)
        flatBorder != null -> Modifier.background(color, shape).border(flatBorder, shape)
        else -> Modifier.background(color, shape)
    }
    Box(modifier.then(decoration), propagateMinConstraints = true) {
        if (glass && effects != null) {
            val backdrop = imageBackdrop ?: LocalStoryBadgeBackdrop.current
            val input = if (backdrop == null) HazeInput.Content else HazeInput.Sources(backdrop)
            // Over a photo the preset supplies the translucency. Multiplying it by the frosted
            // material's alpha here lets sharp, high-contrast artwork compete with the count.
            val glassColor = if (imageBackdrop != null) color.copy(alpha = 1f) else color
            Spacer(
                Modifier.matchParentSize().clip(shape)
                    .presetGlass(effects.glass.preset(GlassSurface.Buttons), shape, input, glassColor, compactBadge = true)
                    .then(if (backdrop == null) Modifier.background(color) else Modifier),
            )
        }
        content()
    }
}
