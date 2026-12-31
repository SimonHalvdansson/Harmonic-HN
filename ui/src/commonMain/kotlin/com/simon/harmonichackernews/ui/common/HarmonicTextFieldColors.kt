package com.simon.harmonichackernews.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextFieldColors
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/** The default tonal fill matches the light editor canvas and nearly matches dialog surfaces. */
@Composable
internal fun harmonicTextFieldColors(
    container: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
): TextFieldColors {
    val tonal = TextFieldDefaults.tonalColors()
    val primary = MaterialTheme.colorScheme.primary
    return remember(tonal, container, primary) {
        tonal.copy(
            focusedContainerColor = container,
            unfocusedContainerColor = container,
            focusedLabelColor = primary,
        )
    }
}
