package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsDetailTransition(
    navigationState: SettingsNavigationState,
    content: @Composable (SettingsSection) -> Unit,
) {
    val detailTransition = updateTransition(navigationState, label = "Settings detail navigation")
    val navigation = detailTransition.targetState.detailNavigation
    val replacing = navigation == SettingsDetailNavigation.Replace
    val fromIndex = settingsListIndex(detailTransition.currentState.detailStack.firstOrNull())
    val toIndex = settingsListIndex(detailTransition.targetState.detailStack.firstOrNull())
    val direction = if (toIndex < fromIndex) -1f else 1f
    detailTransition.AnimatedContent(
        modifier = Modifier.fillMaxSize().clipToBounds(),
        contentKey = { it.selectedSection },
        transitionSpec = {
            if (replacing) {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(120, easing = LinearEasing)),
                    initialContentExit = fadeOut(tween(85, easing = LinearEasing)),
                    sizeTransform = null,
                )
            } else {
                ContentTransform(
                    targetContentEnter = fadeIn(tween(FadeInMillis, FadeOutMillis)),
                    initialContentExit = fadeOut(tween(FadeOutMillis)),
                    sizeTransform = null,
                )
            }
        },
    ) { currentState ->
        val progress by transition.animateFloat(
            transitionSpec = {
                tween(if (replacing) 150 else FadeOutMillis + FadeInMillis, easing = FastOutSlowInEasing)
            },
            label = "Settings detail motion",
        ) { state ->
            when (state) {
                EnterExitState.PreEnter -> -1f
                EnterExitState.Visible -> 0f
                EnterExitState.PostExit -> 1f
            }
        }
        Box(
            Modifier.fillMaxSize().drawWithContent {
                // Scaling layout coordinates changes recalculated safe-area padding. Transform
                // only the drawing so the pane stays centered and text keeps its line breaks.
                if (replacing) {
                    translate(top = -6.dp.toPx() * progress * direction) { this@drawWithContent.drawContent() }
                } else {
                    val depth = if (navigation == SettingsDetailNavigation.Pop) -progress else progress
                    val scaleFactor = 1f + depth * (if (depth < 0f) 0.2f else 0.1f)
                    scale(scaleFactor) { this@drawWithContent.drawContent() }
                }
            },
        ) {
            content(currentState.selectedSection)
        }
    }
}

private const val FadeOutMillis = 105
private const val FadeInMillis = 195
