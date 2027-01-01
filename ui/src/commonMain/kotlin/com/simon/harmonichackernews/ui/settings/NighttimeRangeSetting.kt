@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.ui.layout.layout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_keyboard_arrow_down
import com.simon.harmonichackernews.resources.ic_schedule
import com.simon.harmonichackernews.settings.AppearanceRuntime
import com.simon.harmonichackernews.settings.ThemeSelectionPolicy
import com.simon.harmonichackernews.settings.NighttimeSchedule
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.themeBackground
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun NighttimeRangeSetting(
    appearance: AppearanceRuntime,
    is24Hour: Boolean,
    enabled: Boolean,
    onThemeChanged: () -> Unit,
) {
    val schedule = appearance.schedule
    var expanded by rememberSaveable(enabled) { mutableStateOf(false) }
    // A new opening starts a fresh draft even if the closing animation is still running.
    var editSession by rememberSaveable { mutableIntStateOf(0) }
    var draft by remember(editSession, is24Hour) { mutableStateOf(schedule) }
    val shown = if (expanded) draft else schedule
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, tween(if (expanded) 255 else 195), label = "Timed range caret")
    Column(Modifier.fillMaxWidth().themeBackground { settingsCardBackground }) {
        SettingRow(
            title = "Timed range",
            summary = ThemeSelectionPolicy.formatSchedule(shown, is24Hour).replace(" - ", " – ") +
                if (shown.durationMinutes == 0 && !expanded) " · Never active" else "",
            icon = Res.drawable.ic_schedule,
            enabled = enabled,
            onClick = {
                if (!expanded) editSession++
                expanded = !expanded
            },
            trailing = {
                Icon(
                    painterResource(Res.drawable.ic_keyboard_arrow_down),
                    contentDescription = null,
                    modifier = Modifier.graphicsLayer { rotationZ = rotation }
                        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" },
                    tint = HarmonicTheme.colors.onSurfaceVariant,
                )
            },
        )
        if (enabled) AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(tween(255), expandFrom = Alignment.Top) + fadeIn(tween(145, 60)),
            exit = shrinkVertically(tween(195), shrinkTowards = Alignment.Top) + fadeOut(tween(110)),
        ) {
            key(editSession, is24Hour) {
                NighttimeRangeEditor(
                    schedule, is24Hour,
                    onDraft = { draft = it },
                    onCancel = { expanded = false },
                    onSave = {
                        expanded = false
                        appearance.saveSchedule(it)
                        onThemeChanged()
                    },
                )
            }
        }
    }
}

@Composable
internal fun NighttimeRangeEditor(
    schedule: NighttimeSchedule,
    is24Hour: Boolean,
    onDraft: (NighttimeSchedule) -> Unit,
    onCancel: () -> Unit,
    onSave: (NighttimeSchedule) -> Unit,
) {
    val start = rememberTimePickerState(schedule.fromHour, schedule.fromMinute, is24Hour)
    val end = rememberTimePickerState(schedule.toHour, schedule.toMinute, is24Hour)
    var editingEnd by rememberSaveable { mutableStateOf(false) }
    val selected = NighttimeSchedule(start.hour, start.minute, end.hour, end.minute)
    val active = selected.durationMinutes > 0
    LaunchedEffect(selected) { onDraft(selected) }
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SegmentedSetting(
            options = listOf(false to "Start time", true to "End time"),
            selected = editingEnd,
            contentPadding = PaddingValues(top = 8.dp),
            onSelected = { editingEnd = it },
        )
        Spacer(Modifier.height(12.dp))
        val local = LocalDensity.current
        AnimatedContent(
            targetState = editingEnd,
            transitionSpec = {
                (fadeIn(tween(120, 65)) togetherWith fadeOut(tween(80))).using(null)
            }, contentAlignment = Alignment.Center, label = "Edit range endpoint",
        ) { until ->
            // The Material numeric cells have a fixed height. Keep Android’s
            // non-linear font scaling where the large clock numerals already fit.
            val clock = if (with(local) { 56.sp.toDp() } > 63.dp) {
                Density(local.density, 1.06f)
            } else local
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val target = if (is24Hour) 219f else 284f
                val wanted = (target - maxWidth.value).coerceIn(0f, 28f).dp
                val fit = ((maxWidth + wanted).value / target).coerceIn(0.5f, 1f)
                val measure = Density(clock.density * fit, clock.fontScale)
                Box(Modifier.layout { measurable, constraints ->
                        val allowance = wanted.roundToPx()
                        val content = measurable.measure(constraints.copy(maxWidth = constraints.maxWidth + allowance))
                        layout(constraints.maxWidth, content.height) {
                            content.placeRelative((constraints.maxWidth - content.width) / 2, 0)
                        }
                }) {
                    CompositionLocalProvider(LocalDensity provides measure) {
                        TimeScroll(state = if (until) end else start, shapes = TimePickerDefaults.shapes())
                    }
                }
            }
        }
        @Composable fun duration(modifier: Modifier, align: TextAlign) {
            Text(selected.durationLabel(), modifier,
                color = if (active) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp,
                textAlign = align, fontFamily = AppUiFontFamily)
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            val stack = maxWidth < 318.dp * local.fontScale.coerceAtLeast(1f)
            Column {
                if (stack) duration(Modifier.fillMaxWidth().padding(vertical = 6.dp), TextAlign.Center)
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    if (!stack) duration(Modifier.weight(1f).padding(start = 4.dp), TextAlign.Start)
                    TextButton(onClick = onCancel) { Text("Cancel") }
                    Button(onClick = { if (active) onSave(selected) }, enabled = active) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

internal val NighttimeSchedule.durationMinutes: Int
    get() = (endMinutes - startMinutes + 24 * 60) % (24 * 60)

internal fun NighttimeSchedule.durationLabel(): String {
    val length = durationMinutes
    if (length == 0) return "Choose different times"
    val hours = length / 60
    val minutes = length % 60
    val duration = when {
        hours == 0 -> "${minutes}m"
        minutes == 0 -> "${hours}h"
        else -> "${hours}h ${minutes}m"
    }
    return if (endMinutes < startMinutes) "$duration overnight" else duration
}
