@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.simon.harmonichackernews.ui.stories



import androidx.compose.material3.MaterialTheme
import com.simon.harmonichackernews.resources.*

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import androidx.compose.material3.Text
import com.simon.harmonichackernews.ui.common.TextButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.presentation.StoryFrontDatePickerRequest
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily

@Composable
internal fun FrontPageDatePickerDialog(
    request: StoryFrontDatePickerRequest,
    onDismiss: () -> Unit,
    onSelected: (Long) -> Unit,
) {
    val selectableDates = remember(request.earliestDay, request.latestDay) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                utcTimeMillis in request.earliestDay..request.latestDay
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = request.initialDay,
        yearRange = request.years,
        selectableDates = selectableDates,
    )
    SettingsAlertDialog(
        edgeToEdgeContent = true,
        scrollableContent = true,
        text = { FrontPageDatePickerContent(state) },
        onDismissRequest = onDismiss,
        neutralButton = if (request.initialDay == request.latestDay) null else {
            { TextButton(onClick = { onSelected(request.latestDay) }) { Text("Latest day") } }
        },
        confirmButton = {
            TextButton(
                onClick = { state.selectedDateMillis?.let(onSelected) },
                enabled = state.selectedDateMillis != null,
            ) {
                Text("Show")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@Composable
private fun FrontPageDatePickerContent(
    state: androidx.compose.material3.DatePickerState,
) {
    DatePicker(
        state = state,
        modifier = Modifier.verticalScroll(rememberScrollState()),
        // The year grid paints over the calendar. It needs its own opaque backdrop.
        colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        title = {
            Text(
                text = "Choose a day",
                modifier = Modifier.padding(start = 24.dp, top = 16.dp),
                fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.Bold,
            )
        },
    )
}
