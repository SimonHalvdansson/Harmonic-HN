package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.network.NitterInstance
import com.simon.harmonichackernews.ui.common.harmonicTextFieldColors

@Composable
fun NitterInstanceDialog(
    initialValue: String,
    onSave: (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var value by rememberSaveable(initialValue) { mutableStateOf(initialValue) }
    var invalid by rememberSaveable { mutableStateOf(false) }
    fun save() {
        invalid = !onSave(value)
        if (!invalid) onDismiss()
    }

    SettingsAlertDialog(
        animateResize = false,
        compactActions = true,
        onDismissRequest = onDismiss,
        scrollableContent = true,
        title = { SettingsDialogTitle("Nitter instance URL") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = "Used for Twitter/X redirects and link previews. Enter an HTTP or HTTPS " +
                        "server URL without a path, query, or fragment.",
                    style = LocalTextStyle.current.copy(
                        fontSize = 15.sp,
                        lineHeight = TextUnit.Unspecified,
                    ),
                )
                TextField(
                    value = value,
                    onValueChange = { value = it; invalid = false },
                    modifier = Modifier.fillMaxWidth().animateContentSize(tween(195)).padding(top = 8.dp),
                    label = { Text("Instance URL") },
                    shape = TextFieldDefaults.roundedShape,
                    colors = harmonicTextFieldColors(),
                    singleLine = true,
                    isError = invalid,
                    supportingText = if (invalid) {
                        { Text(nitterValidationMessage(value)) }
                    } else null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { save() }),
                )
            }
        },
        neutralButton = {
            SettingsDialogTextButton(compact = true, onClick = {
                value = NitterInstance.DEFAULT_URL
                invalid = false
            }) { Text("Default") }
        },
        dismissButton = {
            SettingsDialogTextButton(compact = true, onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            SettingsDialogTextButton(compact = true, onClick = { save() }) { Text("Save") }
        },
    )
}

internal fun nitterValidationMessage(input: String): String {
    val value = input.trim()
    return when {
        value.isEmpty() -> "Enter a server URL or choose Default."
        !value.startsWith("https://", true) && !value.startsWith("http://", true) ->
            "Start with https:// or http://"
        value.substringAfter("://").trimEnd('/').any { it == '/' || it == '?' || it == '#' } ->
            "Remove the path, query or fragment after the server name."
        else -> "Check the server name and port."
    }
}
