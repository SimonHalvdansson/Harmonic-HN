package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.ui.common.usesGlass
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
import com.simon.harmonichackernews.ui.common.HazeGlassAppearance
import com.simon.harmonichackernews.ui.common.sharedHazeBackground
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
    ExtendedFloatingActionButton(
        onClick = onReset,
        modifier = Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
            )
            .padding(16.dp)
            .widthIn(min = 140.dp)
            .onSizeChanged { onHeightChanged(with(density) { it.height.toDp() }) }
            .shadow(if (usesGlass(GlassSurface.FloatingButtons)) 2.dp else 6.dp, resetButtonShape, clip = false)
            .sharedHazeBackground(
                glassAppearance = HazeGlassAppearance.FloatingButton,
                hazeState = hazeState,
                surfaceColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.8f),
                shape = resetButtonShape,
            )
            .semantics { contentDescription = description },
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
