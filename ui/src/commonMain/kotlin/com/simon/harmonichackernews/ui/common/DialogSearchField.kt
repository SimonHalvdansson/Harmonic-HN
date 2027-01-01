package com.simon.harmonichackernews.ui.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_close
import com.simon.harmonichackernews.resources.ic_search
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import org.jetbrains.compose.resources.painterResource

/** Shared filled, rounded search input for comment search and selection dialogs. */
@Composable
internal fun DialogSearchField(state: TextFieldState,
    placeholder: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val background = if (HarmonicTheme.isDark) MaterialTheme.colorScheme.surfaceContainerHigh
        else MaterialTheme.colorScheme.surfaceContainerHighest
    TextField(state = state, modifier = modifier.focusRequester(focus), enabled = enabled,
        placeholder = { Text(placeholder, fontFamily = AppUiFontFamily) },
        textStyle = TextStyle(fontFamily = AppUiFontFamily, fontSize = 16.sp),
        leadingIcon = { Icon(painterResource(Res.drawable.ic_search), null) },
        trailingIcon = {
            androidx.compose.animation.AnimatedVisibility(
                visible = state.text.isNotEmpty(),
                enter = fadeIn(tween(110)) + scaleIn(tween(150), initialScale = 0.76f),
                exit = fadeOut(tween(85)) + scaleOut(tween(105), targetScale = 0.86f),
            ) {
                IconButton(
                    enabled = enabled,
                    onClick = {
                        state.clearText()
                        focus.requestFocus()
                        keyboard?.show()
                    },
                ) {
                    Icon(painterResource(Res.drawable.ic_close), "Clear search")
                }
            }
        },
        shape = RoundedCornerShape(32.dp),
        colors = TextFieldDefaults.colors(focusedContainerColor = background, unfocusedContainerColor = background,
            disabledContainerColor = background, focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Search),
        onKeyboardAction = { keyboard?.hide() }, lineLimits = TextFieldLineLimits.SingleLine)
}
