@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simon.harmonichackernews.ui.stories

import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.ui.common.harmonicFilterButtonColors
import com.simon.harmonichackernews.ui.common.usesGlass
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.simon.harmonichackernews.StorySearchSource
import com.simon.harmonichackernews.ui.common.HarmonicFilterButton
import com.simon.harmonichackernews.ui.common.HazeGlassAppearance
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeBackground
import com.simon.harmonichackernews.ui.content.HarmonicDropdownMenu
import com.simon.harmonichackernews.ui.content.HarmonicMenuText
import com.simon.harmonichackernews.ui.content.HarmonicSelectableMenuItem
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.ui.settings.SettingsDialogTextButton
import com.simon.harmonichackernews.ui.settings.SettingsDialogTitle
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_arrow_back
import com.simon.harmonichackernews.resources.ic_check
import com.simon.harmonichackernews.resources.ic_close
import com.simon.harmonichackernews.resources.ic_filter_list
import com.simon.harmonichackernews.resources.ic_keyboard_arrow_down
import com.simon.harmonichackernews.presentation.StorySearchOption
import org.jetbrains.compose.resources.painterResource

data class StorySearchPresentationState(
    val active: Boolean,
    val draft: String,
    val suppressAutoFocus: Boolean,
    val sortLabel: String,
    val dateLabel: String,
    val pointsLabel: String,
    val commentsLabel: String,
    val sortLabels: List<String>,
    val dateLabels: List<String>,
    val pointsLabels: List<String>,
    val commentsLabels: List<String>,
    val source: StorySearchSource,
)

@Composable
fun StorySearchHeader(
    state: StorySearchPresentationState,
    sideStart: Dp,
    sideEnd: Dp,
    iconColor: Color,
    menuColor: Color,
    menuTextColor: Color,
    fontFamily: FontFamily,
    onDraftChanged: (String) -> Unit,
    onSearch: (String) -> Unit,
    onClose: () -> Unit,
    consumeFocusRequest: () -> Boolean,
    onOptionSelected: (kind: StorySearchOption, index: Int) -> Unit,
    onApplyFilters: (Int, Int, Int) -> Unit = { _, _, _ -> },
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }
    val chipListState = rememberLazyListState()
    var editing by rememberSaveable { mutableStateOf(false) }
    val date = state.dateLabels.indexOf(state.dateLabel).coerceAtLeast(0)
    val points = state.pointsLabels.indexOf(state.pointsLabel).coerceAtLeast(0)
    val comments = state.commentsLabels.indexOf(state.commentsLabel).coerceAtLeast(0)
    val filterCount = listOf(date, points, comments).count { it > 0 }
    if (editing) {
        StorySearchFilters(
            state, date, points, comments,
            onDismiss = { editing = false },
            onApply = { dateIndex, pointsIndex, commentsIndex ->
                editing = false
                onApplyFilters(dateIndex, pointsIndex, commentsIndex)
            },
        )
    }
    val submission = remember(state.active) { SearchQuerySubmission(state.draft) }
    SideEffect { submission.synchronizeDraft(state.draft) }
    val colorScheme = MaterialTheme.colorScheme
    val searchContainerColor = if (colorScheme.surface.luminance() > 0.5f) {
        colorScheme.onSurface.copy(alpha = 0.04f).compositeOver(colorScheme.surfaceContainerHighest)
    } else {
        colorScheme.surfaceContainerHighest
    }
    LaunchedEffect(state.active, state.suppressAutoFocus) {
        if (state.active && !state.suppressAutoFocus) {
            if (consumeFocusRequest()) {
                focusRequester.requestFocus()
                keyboard?.show()
            }
        } else {
            keyboard?.hide()
            focusManager.clearFocus(force = true)
        }
    }

    Column {
        TextField(
            value = state.draft,
            onValueChange = { value ->
                val correctedQuery = submission.updateDraft(value)
                onDraftChanged(value)
                correctedQuery?.let(onSearch)
            },
            placeholder = {
                AnimatedContent(
                    targetState = state.source,
                    transitionSpec = {
                        (fadeIn(tween(110, 70)) togetherWith fadeOut(tween(80))).using(null)
                    },
                    label = "Search scope",
                ) { source ->
                    Text(when (source) {
                        StorySearchSource.ALL -> "Search posts"
                        StorySearchSource.BOOKMARKS -> "Search bookmarks"
                        StorySearchSource.HISTORY -> "Search history"
                    })
                }
            },
            leadingIcon = {
                IconButton(
                    onClick = {
                        submission.startEditing()
                        keyboard?.hide()
                        focusManager.clearFocus()
                        onClose()
                    },
                ) {
                    Icon(painterResource(Res.drawable.ic_arrow_back), "Back", tint = iconColor)
                }
            },
            trailingIcon = {
                AnimatedVisibility(
                    visible = state.draft.isNotEmpty(),
                    enter = fadeIn(tween(100)),
                    exit = fadeOut(tween(100)),
                    label = "clear search button",
                ) {
                    IconButton(
                        onClick = {
                            submission.startEditing()
                            submission.updateDraft("")
                            onDraftChanged("")
                            focusRequester.requestFocus()
                            keyboard?.show()
                        },
                    ) {
                        Icon(painterResource(Res.drawable.ic_close), "Clear search", tint = iconColor)
                    }
                }
            },
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                // IME text updates can arrive before recomposition or after this action when
                // focus is cleared. Submit the current draft and follow any final correction.
                onSearch(submission.submit())
                keyboard?.hide()
                focusManager.clearFocus()
            }),
            shape = RoundedCornerShape(32.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = searchContainerColor,
                unfocusedContainerColor = searchContainerColor,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = sideStart, end = sideEnd)
                .focusRequester(focusRequester)
                .onFocusChanged { if (it.isFocused) submission.startEditing() },
        )
        HeaderChipRow(
            state = chipListState,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            contentPadding = PaddingValues(start = sideStart + 4.dp, end = sideEnd),
        ) {
            item {
                val labels = StorySearchSource.entries.map { if (it == StorySearchSource.ALL) "All posts" else it.label }
                SearchOptionChip(
                    labels[state.source.ordinal], labels, iconColor, menuColor, menuTextColor, fontFamily, arrow = true,
                ) { onOptionSelected(StorySearchOption.SOURCE, it) }
            }
            item {
                SearchOptionChip(
                    state.sortLabel, state.sortLabels, iconColor, menuColor, menuTextColor, fontFamily, arrow = true,
                ) { onOptionSelected(StorySearchOption.SORT, it) }
            }
            item {
                SearchOptionChip(
                    if (filterCount > 0) "Filters · $filterCount" else "Filters",
                    listOf("Filters"), iconColor, menuColor, menuTextColor, fontFamily,
                    onEditFilters = { editing = true },
                ) { }
            }
        }
    }
}

@Composable
private fun SearchOptionChip(
    label: String,
    labels: List<String>,
    iconColor: Color,
    menuColor: Color,
    menuTextColor: Color,
    fontFamily: FontFamily,
    arrow: Boolean = false,
    onEditFilters: (() -> Unit)? = null,
    onSelected: (Int) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    // Keep the outgoing menu's checkmark in place while the chip adopts its new label.
    var checkedLabelAtOpen by remember { mutableStateOf(label) }
    val colors = MaterialTheme.colorScheme
    val selected = label != labels.firstOrNull()
    val glass = usesGlass(GlassSurface.Buttons)
    val shape = RoundedCornerShape(12.dp)
    val tint = if (expanded || selected) {
        colors.secondaryContainer.copy(alpha = 0.84f)
    } else {
        colors.surfaceContainerLow.copy(alpha = 0.56f)
    }
    val border = when {
        expanded -> BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f))
        glass -> null
        else -> BorderStroke(1.dp, colors.outlineVariant)
    }
    Box(Modifier.minimumInteractiveComponentSize()) {
        // Reserve the touch target outside the glass so the material follows the visible chip.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
            FilterChip(
                selected = selected,
                onClick = {
                    if (onEditFilters != null) onEditFilters() else {
                        checkedLabelAtOpen = label
                        expanded = true
                    }
                },
                shape = shape,
                modifier = Modifier
                    .sharedHazeBackground(
                        currentSharedHazeState(), tint, shape,
                        glassAppearance = HazeGlassAppearance.Subtle,
                    )
                    .then(
                        if (glass) Modifier.graphiteGlass(shape, colors.surface.luminance() < 0.5f, expanded || selected)
                        else Modifier,
                    )
                    .heightIn(min = FilterChipDefaults.Height + 4.dp),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = Color.Transparent,
                    labelColor = if (expanded) colors.onSecondaryContainer else iconColor,
                    selectedContainerColor = Color.Transparent,
                    selectedLabelColor = colors.onSecondaryContainer,
                ),
                elevation = FilterChipDefaults.filterChipElevation(hoveredElevation = 0.dp),
                label = {
                    // Resize the label inside the chip so its border follows every frame. Resizing
                    // an outer box instead clips a fully sized chip at the old trailing edge.
                    AnimatedContent(
                        targetState = label,
                        transitionSpec = {
                            (fadeIn(tween(95, delayMillis = 73)) togetherWith fadeOut(tween(75)))
                                .using(SizeTransform(clip = true) { initialSize, targetSize ->
                                    if (targetSize.width < initialSize.width) tween(110, delayMillis = 30)
                                    else tween(120)
                                })
                        },
                        contentAlignment = Alignment.CenterStart,
                        label = "search filter label",
                    ) { visibleLabel ->
                        Text(visibleLabel, maxLines = 1, softWrap = false)
                    }
                },
                leadingIcon = if (onEditFilters != null) {
                    { Icon(painterResource(Res.drawable.ic_filter_list), null, Modifier.size(17.dp)) }
                } else null,
                trailingIcon = if (arrow) {
                    { Icon(painterResource(Res.drawable.ic_keyboard_arrow_down), null, Modifier.size(16.dp)) }
                } else null,
                border = border,
            )
        }
        if (onEditFilters == null) HarmonicDropdownMenu(
            expanded = expanded,
            onDismiss = { expanded = false },
            modifier = Modifier.width(196.dp),
            containerColor = menuColor,
        ) {
            labels.forEachIndexed { index, option ->
                HarmonicSelectableMenuItem(
                    selected = option == checkedLabelAtOpen,
                    text = {
                        Text(
                            text = option,
                            color = menuTextColor,
                            fontFamily = fontFamily,
                            fontSize = 16.sp,
                        )
                    },
                    onClick = {
                        expanded = false
                        onSelected(index)
                    },
                    leadingIcon = { Spacer(Modifier.size(18.dp)) },
                    selectedLeadingIcon = {
                        Icon(painterResource(Res.drawable.ic_check), null, Modifier.size(18.dp), tint = colors.primary)
                    },
                )
            }
        }
    }
}

private fun Modifier.graphiteGlass(shape: RoundedCornerShape, dark: Boolean, active: Boolean): Modifier {
    val tintAlpha = if (dark) 0.10f else 0.085f
    val tint = Color(0xFF8793A1).copy(alpha = if (active) tintAlpha * 0.55f else tintAlpha)
    val edge = if (dark) Color(0xFFC7CFD7).copy(alpha = 0.42f) else Color(0xFF485360).copy(alpha = 0.43f)
    return background(tint).border(1.dp, edge, shape)
}

@Composable
private fun StorySearchFilters(
    state: StorySearchPresentationState,
    date: Int, points: Int, comments: Int,
    onDismiss: () -> Unit,
    onApply: (Int, Int, Int) -> Unit,
) {
    var dateIndex by rememberSaveable { mutableIntStateOf(date) }
    var pointsIndex by rememberSaveable { mutableIntStateOf(points) }
    var commentsIndex by rememberSaveable { mutableIntStateOf(comments) }
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        title = { SettingsDialogTitle("Search filters") },
        scrollableContent = true,
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = 22.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val periods = state.dateLabels.map { label ->
                    if (label == "All time") "Any" else label.removePrefix("Past ").replaceFirstChar { it.uppercase() }
                }
                SearchFilterGroup("Time range", periods, dateIndex) { dateIndex = it }
                SearchFilterGroup("Minimum points", state.pointsLabels.map { it.substringBefore(" ") }, pointsIndex) { pointsIndex = it }
                SearchFilterGroup("Minimum comments", state.commentsLabels.map { it.substringBefore(" ") }, commentsIndex) { commentsIndex = it }
            }
        },
        neutralButton = {
            SettingsDialogTextButton(
                enabled = dateIndex > 0 || pointsIndex > 0 || commentsIndex > 0,
                onClick = {
                    dateIndex = 0
                    pointsIndex = 0
                    commentsIndex = 0
                },
            ) { Text("Reset") }
        },
        dismissButton = { SettingsDialogTextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = { SettingsDialogTextButton(onClick = { onApply(dateIndex, pointsIndex, commentsIndex) }) { Text("Apply") } },
    )
}

@Composable
private fun SearchFilterGroup(title: String, labels: List<String>, selected: Int, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        HarmonicMenuText(title, fontWeight = FontWeight.Medium, fontSize = 15.sp)
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp).selectableGroup()) {
            val density = LocalDensity.current
            val measurer = rememberTextMeasurer()
            val minimums = labels.map { label ->
                val width = measurer.measure(
                    label, TextStyle(fontFamily = AppUiFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp),
                    maxLines = 1,
                ).size.width
                with(density) { (width.toDp() + 19.dp).coerceAtLeast(48.dp) }
            }
            val remaining = maxWidth - 2.dp * (labels.size - 1) - minimums.fold(0.dp) { sum, item -> sum + item }
            if (remaining >= 0.dp) {
                val fitEqual = minimums.maxOrNull()!! * labels.size <= maxWidth - 2.dp * (labels.size - 1)
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    labels.forEachIndexed { index, label ->
                        HarmonicFilterButton(
                            label = label, selected = index == selected, position = index,
                            lastPosition = labels.lastIndex, colors = harmonicFilterButtonColors(),
                            onClick = { onChange(index) },
                            modifier = Modifier.weight(
                                if (fitEqual) 1f else (minimums[index] + remaining / labels.size).value,
                            ),
                            animateSelection = true,
                        )
                    }
                }
            } else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                labels.forEachIndexed { index, label ->
                    FilterChip(
                        selected = index == selected, onClick = { onChange(index) },
                        label = { Text(label) },
                    )
                }
            }
        }
    }
}
