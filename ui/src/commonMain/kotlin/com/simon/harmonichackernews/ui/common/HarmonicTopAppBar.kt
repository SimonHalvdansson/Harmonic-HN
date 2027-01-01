package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_arrow_back
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.themeBackground
import org.jetbrains.compose.resources.painterResource

/** Platform-neutral app bar used by settings and informational screens. */
@Composable
fun HarmonicTopAppBar(
    title: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    navigationContentDescription: String = "Navigate up",
    toolbarHeight: Dp = 64.dp,
    navigationHeight: Dp = 56.dp,
    navigationInset: Dp = 0.dp,
    platformTextStyle: TextStyle = TextStyle.Default,
    navigationContainerColor: Color? = null,
    titleStartPadding: Dp = 16.dp,
    allowTitleWrap: Boolean = false,
) {
    val colors = HarmonicTheme.colors
    val large = allowTitleWrap && LocalDensity.current.fontScale >= 1.3f

    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (allowTitleWrap) Modifier.heightIn(min = toolbarHeight) else Modifier.height(toolbarHeight))
            .semantics { heading() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            val navigationInteractionSource = remember { MutableInteractionSource() }
            Spacer(modifier = Modifier.width(navigationInset + if (large) 4.dp else 16.dp))
            Box(
                modifier = Modifier
                    .width(if (large) 52.dp else 56.dp)
                    .height(navigationHeight)
                    .clickable(
                        interactionSource = navigationInteractionSource,
                        role = Role.Button,
                        indication = null,
                        onClick = onBack,
                    )
                    .clearAndSetSemantics {
                        contentDescription = navigationContentDescription
                        role = Role.Button
                        onClick {
                            onBack()
                            true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Keep the larger touch target, but draw feedback only inside the 40dp disk.
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .themeBackground { navigationContainerColor ?: surfaceContainerHighest }
                        .indication(navigationInteractionSource, ripple(bounded = true)),
                    contentAlignment = Alignment.Center,
                ) {
                    NavigationArrow()
                }
            }
            Spacer(modifier = Modifier.width(if (large) 4.dp else 12.dp))
        } else {
            Spacer(modifier = Modifier.width(titleStartPadding))
        }

        Text(
            text = title,
            modifier = if (allowTitleWrap) Modifier.padding(top = 5.dp, bottom = 4.dp, end = if (large) 6.dp else 14.dp)
                else Modifier.padding(top = 1.dp),
            maxLines = if (allowTitleWrap) 3 else Int.MAX_VALUE,
            overflow = if (allowTitleWrap) TextOverflow.Ellipsis else TextOverflow.Clip,
            color = { colors.onSurface },
            fontFamily = AppUiFontFamily,
            fontSize = 22.sp,
            fontWeight = FontWeight.Normal,
            style = platformTextStyle,
        )
    }
}

@Composable
private fun NavigationArrow() {
    Image(
        painter = painterResource(Res.drawable.ic_arrow_back),
        contentDescription = null,
        modifier = Modifier.size(24.dp),
        colorFilter = ColorFilter.tint(HarmonicTheme.colors.onSurfaceVariant),
    )
}
