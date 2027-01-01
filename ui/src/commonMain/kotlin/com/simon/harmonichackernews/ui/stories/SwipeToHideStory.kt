package com.simon.harmonichackernews.ui.stories

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_visibility_off
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlin.math.abs
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun SwipeToHideStory(
    enabled: Boolean,
    onHide: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    // Dismissal is transient. Saving this state would restore a dismissed offset after Undo.
    val state = remember { SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold = { it * 0.4f }) }
    var width by remember { mutableIntStateOf(0) }
    SwipeToDismissBox(
        state = state,
        modifier = Modifier.fillMaxWidth().semantics {
            customActions = listOf(CustomAccessibilityAction("Hide post") { onHide(); true })
        },
        onDismiss = { onHide() },
        backgroundContent = {
            if (state.dismissDirection != SwipeToDismissBoxValue.Settled) {
                val armed by remember(state) {
                    derivedStateOf { width > 0 && abs(state.requireOffset()) >= width * .4f }
                }
                val colors = MaterialTheme.colorScheme
                val container by animateColorAsState(
                    if (armed) colors.primary else colors.secondaryContainer,
                    animationSpec = tween(120), label = "Hide threshold background",
                )
                val textColor by animateColorAsState(
                    if (armed) colors.onPrimary else colors.onSecondaryContainer,
                    animationSpec = tween(120), label = "Hide threshold foreground",
                )
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageBackground).onSizeChanged { width = it.width },
                    contentAlignment = if (state.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                        Alignment.CenterStart
                    } else Alignment.CenterEnd,
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp)
                            .background(container, MaterialTheme.shapes.large)
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {

                        Icon(painterResource(Res.drawable.ic_visibility_off), null,
                            Modifier.size(30.dp).drawBehind {
                                if (width <= 0) return@drawBehind
                                val fraction = (abs(state.requireOffset()) / (width * .4f)).coerceIn(0f, 1f)
                                val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                val inset = stroke.width / 2
                                val bounds = Size(size.width - 2 * inset, size.height - 2 * inset)
                                drawArc(textColor.copy(alpha = .17f), 0f, 360f, false,
                                    topLeft = Offset(inset, inset), size = bounds, style = stroke)
                                drawArc(textColor, -90f, 360f * fraction, false,
                                    topLeft = Offset(inset, inset), size = bounds, style = stroke)
                            }.padding(6.dp), tint = textColor)
                        Spacer(Modifier.size(5.dp))
                        Text("Hide", color = textColor, fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        },
    ) {
        // The row paints its own surface. Keep its outer padding transparent while it moves.
        Box(Modifier.fillMaxWidth()) { content() }
    }
}
