@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package com.simon.harmonichackernews.ui.stories

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.SliderState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.NewStoriesFilter
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.ui.settings.SettingsDialogTextButton
import com.simon.harmonichackernews.ui.settings.SettingsDialogTitle
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import org.jetbrains.compose.resources.painterResource
import kotlin.math.roundToInt

@Composable
internal fun NewStoriesFilterDialog(
    initial: NewStoriesFilter,
    onDismiss: () -> Unit,
    onApply: (NewStoriesFilter) -> Unit,
) {
    var points by rememberSaveable(initial) { mutableIntStateOf(initial.minimumPoints) }
    var comments by rememberSaveable(initial) { mutableIntStateOf(initial.minimumComments) }
    var resetting by remember { mutableStateOf(false) }
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        title = { SettingsDialogTitle("Filter new stories") },
        scrollableContent = true,
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Text(
                    "Stories must meet both minimums. These filters last for this session.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = AppUiFontFamily,
                )
                ThresholdSlider("Minimum points", points, resetting, { resetting = false; points = it })
                ThresholdSlider("Minimum comments", comments, resetting, { resetting = false; comments = it })
            }
        },
        neutralButton = {
            TextButton(onClick = { resetting = true; points = 0; comments = 0 }, enabled = points > 0 || comments > 0) {
                Text("Reset", fontFamily = AppUiFontFamily)
            }
        },
        dismissButton = {
            SettingsDialogTextButton(onClick = onDismiss) {
                Text("Cancel", fontFamily = AppUiFontFamily)
            }
        },
        confirmButton = {
            SettingsDialogTextButton(onClick = { onApply(NewStoriesFilter(points, comments)) }) {
                Text("Apply", fontFamily = AppUiFontFamily, fontWeight = FontWeight.Bold)
            }
        },
    )
}

@Composable
private fun ThresholdSlider(label: String, value: Int, resetting: Boolean, onValueChange: (Int) -> Unit) {
    val thresholds = NewStoriesFilter.thresholds
    val valueLabel = if (value == 0) "Any" else "$value+"
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.bodyMedium, fontFamily = AppUiFontFamily,
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = animateColorAsState(
                    if (value > 0) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest,
                    tween(170), label = "Threshold",
                ).value,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Text(
                    valueLabel, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    fontFamily = AppUiFontFamily, fontWeight = FontWeight.Bold,
                )
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val detailed = maxWidth >= 246.dp * LocalDensity.current.fontScale
            val inset = if (detailed) (maxWidth / 16 - 2.dp).coerceAtLeast(0.dp) else 0.dp
            Column {
                val index = thresholds.indexOf(value).coerceAtLeast(0).toFloat()
                val position by animateFloatAsState(
                    index,
                    if (value == 0 && resetting) tween(205) else snap(),
                    label = "Programmatic value",
                )
                val visibleState = remember(thresholds) {
                    SliderState(index, thresholds.size - 2, 0f..thresholds.lastIndex.toFloat()).apply {
                        shouldAutoSnap = false
                    }
                }
                visibleState.value = if (value == 0 && resetting) position else index
                Slider(
                    state = visibleState,
                    onValueChange = { onValueChange(thresholds[it.roundToInt()]) },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        activeTrackColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        activeTickColor = MaterialTheme.colorScheme.surface,
                        inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant,
                        inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = inset).semantics {
                        contentDescription = label
                        stateDescription = if (value == 0) "Any" else "At least $value"
                    },
                )
                if (detailed) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }) {
                    thresholds.forEach { option ->
                        Text(
                            text = if (option == 0) "Any" else option.toString(),
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            textAlign = TextAlign.Center,
                            fontFamily = AppUiFontFamily,
                            fontWeight = if (option == value) FontWeight.ExtraBold else FontWeight.Normal,
                            color = if (option == value) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Any", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${thresholds.last()}+", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
internal fun NewStoriesFilterIndicator(
    filter: NewStoriesFilter,
    onEdit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val summary = buildList {
        if (filter.minimumPoints > 0) add("${filter.minimumPoints}+ points")
        if (filter.minimumComments > 0) add("${filter.minimumComments}+ comments")
    }.joinToString(" · ")
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f, fill = false).clickable(onClickLabel = "Edit filters", onClick = onEdit)
                    .padding(start = 12.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(painterResource(Res.drawable.ic_filter_list), null, Modifier.size(18.dp))
                Text(summary, style = MaterialTheme.typography.labelLarge, fontFamily = AppUiFontFamily)
            }
            IconButton(onClick = onClear) {
                Icon(painterResource(Res.drawable.ic_close), "Clear new story filters", Modifier.size(18.dp))
            }
        }
    }
}
