package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.SearchBarValue
import androidx.compose.material3.rememberSearchBarState
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simon.harmonichackernews.platform.accountOrNull
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.resources.ic_chevron_right
import com.simon.harmonichackernews.settings.AiSummaryMode
import com.simon.harmonichackernews.settings.SettingsSearchEntry
import com.simon.harmonichackernews.settings.SettingsSearchIndex
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import com.simon.harmonichackernews.summary.LocalModelCatalog
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun rememberSettingsSearchEntries(capabilities: SettingsSearchCapabilities): List<SettingsSearchEntry> {
    val dependencies = LocalHarmonicUiDependencies.current
    val account by dependencies.platform.accounts.accountState.collectAsStateWithLifecycle()
    val debugAccount by dependencies.debugAccountIdentity.state.collectAsStateWithLifecycle()
    val aiSettings = dependencies.aiSummarySettings
    val mode by aiSettings.modeUpdates.collectAsStateWithLifecycle(
        initialValue = remember(aiSettings) { aiSettings.mode },
    )
    val labels = SettingsSection.entries.associateWith { stringResource(it.titleResource) }
    val localModel by dependencies.localModels?.cachedState?.collectAsStateWithLifecycle()
        ?: remember { mutableStateOf(null) }
    val localAi = mode == AiSummaryMode.LOCAL && dependencies.localSummaryEngine?.canAttempt() == true
    val availability = SettingsSearchAvailability(
        capabilities = capabilities,
        loggedIn = account.accountOrNull != null,
        accountPreview = debugAccount.username != null,
        debug = dependencies.metadata.debugSettingsEnabled,
        cloudAiSupported = dependencies.aiSummarySettings.cloudAiSupported,
        cloudAi = !localAi,
        geminiNano = localAi && localModel?.selectedModelId == LocalModelCatalog.MODEL_GEMINI_NANO,
        localAi = localAi,
    )
    return remember(labels, availability) { settingsSearchCatalog(labels, availability) }
}

@Composable
internal fun SettingsSearchButton(onClick: () -> Unit) {
    val motion = LocalSettingsSearchTransition.current
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(SettingsSearchBarHeight / 2),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth().onGloballyPositioned {
            motion?.sourceBounds = it.boundsInWindow(clipBounds = false)
            motion?.sourceVisibleBounds = it.boundsInWindow()
        },
    ) {
        SettingsSearchPillContent()
    }
}

@Composable
private fun SettingsSearchPillContent(modifier: Modifier = Modifier, showIcon: Boolean = true) {
    Row(
        modifier.fillMaxWidth().height(SettingsSearchBarHeight).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showIcon) Icon(painterResource(Res.drawable.ic_search), null, Modifier.size(24.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else Spacer(Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(stringResource(Res.string.settings_search_title), fontFamily = AppUiFontFamily, fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsSearchDetailPlaceholder() {
    Box(Modifier.fillMaxSize()
        .consumeSettingsPaneBounds()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
        .padding(top = SettingsSearchBarHeight)
        .imePadding()
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
        .padding(32.dp).testTag("settings-search-detail-empty"), contentAlignment = Alignment.Center) {
        Text(
            stringResource(Res.string.settings_search_choose_result),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = AppUiFontFamily,
            fontSize = 18.sp,
            textAlign = TextAlign.Center,
        )
    }
}

/** Search has its own retained entry. A result pushes a normal Settings page above it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSearchScreen(
    navigation: SettingsNavigationStore,
    entries: List<SettingsSearchEntry>,
    onBack: () -> Unit,
) {
    val state by navigation.state.collectAsStateWithLifecycle()
    val index = remember(entries) { SettingsSearchIndex(entries) }
    val results = remember(index, state.searchQuery) { index.search(state.searchQuery) }
    val recent = remember(entries, state.recentSearchResultIds) {
        state.recentSearchResultIds.mapNotNull { id -> entries.firstOrNull { it.id == id } }
    }
    val queryEmpty = state.searchQuery.isBlank()
    val displayed = if (queryEmpty) recent else results
    val listState = rememberSettingsListState()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val textFieldState = rememberTextFieldState(initialText = state.searchQuery)
    val searchBarState = rememberSearchBarState(initialValue = SearchBarValue.Expanded)
    val searchLabel = stringResource(Res.string.settings_search_title)
    val motion = navigation.searchTransition
    val colorScheme = MaterialTheme.colorScheme
    val backLabel = stringResource(Res.string.settings_search_back)
    val topInset = WindowInsets.safeDrawing.getTop(LocalDensity.current)
    LaunchedEffect(textFieldState) {
        snapshotFlow { textFieldState.text.toString() }.distinctUntilChanged().collect { query ->
            if (query != navigation.state.value.searchQuery) {
                navigation.updateSearchQuery(query)
                // Empty states have no lazy list. Do not suspend query collection
                // waiting for a first layout that only a later query can produce.
                listState.requestScrollToItem(0)
            }
        }
    }
    var requestedFocus by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Returning from a result must not reopen the keyboard or reset the results' scroll.
        if (!requestedFocus) {
            requestedFocus = true
            // Let the morph settle before the IME changes the available result area.
            snapshotFlow { motion.expansion() }.first { it >= 1f }
            focusRequester.requestFocus()
        }
    }

    fun changeQuery(query: String) {
        textFieldState.edit { replace(0, length, query) }
        navigation.updateSearchQuery(query)
        listState.requestScrollToItem(0)
    }
    fun hideKeyboard() {
        focusManager.clearFocus()
        keyboard?.hide()
    }

    Column(
        Modifier.fillMaxSize().drawBehind {
            drawRect(lerp(colorScheme.surfaceContainerHighest, colorScheme.pageBackground, motion.expansion()))
        }
            .consumeSettingsPaneBounds()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .imePadding()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)),
    ) {
        Box(Modifier.fillMaxWidth().height(SettingsSearchBarHeight).settingsSearchHeaderMotion(motion, topInset)) {
            SearchBarDefaults.InputField(
                textFieldState = textFieldState,
                searchBarState = searchBarState,
                onSearch = { hideKeyboard() },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = AppUiFontFamily),
                colors = SearchBarDefaults.inputFieldColors().copy(
                    focusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                ),
                placeholder = { Text(stringResource(Res.string.settings_search_title)) },
                // Keep the field's layout, but draw one persistent icon above both text layers.
                leadingIcon = { Spacer(Modifier.size(48.dp)) },
                trailingIcon = {
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.searchQuery.isNotEmpty(),
                        enter = fadeIn(tween(110)) + scaleIn(tween(150), initialScale = 0.76f),
                        exit = fadeOut(tween(85)) + scaleOut(tween(105), targetScale = 0.86f),
                    ) {
                        IconButton(onClick = { changeQuery(""); focusRequester.requestFocus() }) {
                            Icon(painterResource(Res.drawable.ic_close), stringResource(Res.string.settings_search_clear))
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth().height(SettingsSearchBarHeight)
                    .graphicsLayer { alpha = (motion.expansion() / 0.4f).coerceIn(0f, 1f) }
                    .focusRequester(focusRequester)
                    .semantics { contentDescription = searchLabel },
            )
            SettingsSearchPillContent(Modifier.graphicsLayer {
                alpha = 1f - (motion.expansion() / 0.4f).coerceIn(0f, 1f)
            }.clearAndSetSemantics { }, showIcon = false)
            Box(
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 4.dp)
                    .graphicsLayer {
                        // Pill icon center: 32dp. Expanded field icon center: 28dp.
                        translationX = 4.dp.toPx() * (1f - motion.expansion())
                    }
                    .size(48.dp),
                contentAlignment = Alignment.Center,
            ) {
                // Fade press feedback with the expanded control, while the icon keeps
                // morphing into the source pill without a ripple disappearing at handoff.
                IconButton(
                    onClick = { hideKeyboard(); onBack() },
                    modifier = Modifier.fillMaxSize()
                        .graphicsLayer { alpha = motion.expansion() }
                        .semantics { contentDescription = backLabel },
                ) { }
                SettingsSearchNavigationIcon(
                    progress = motion.expansion,
                    tint = { colorScheme.onSurfaceVariant },
                )
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().graphicsLayer {
            alpha = ((motion.expansion() - 0.2f) / 0.8f).coerceIn(0f, 1f)
            translationY = (((motion.sourceInViewport()?.top ?: topInset.toFloat()) - topInset) +
                12.dp.toPx()) * (1f - motion.expansion())
        }) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            SettingsSearchResults(
                queryEmpty, displayed, listState,
                examples = if (queryEmpty && displayed.isEmpty()) remember(index) {
                    listOf("Font", "Dark mode", "Glass", "Hidden comments").filter { index.search(it).isNotEmpty() }
                } else emptyList(),
                fallbackQuery = if (!queryEmpty && displayed.isEmpty()) remember(index, state.searchQuery) {
                    index.shorterQuery(state.searchQuery)
                } else null,
                onSuggestion = { changeQuery(it); focusRequester.requestFocus() },
            ) { entry ->
                hideKeyboard()
                navigation.openSearchResult(entry)
            }
        }
    }
}

private data class SearchResultsContent(
    val queryEmpty: Boolean,
    val entries: List<SettingsSearchEntry>,
    val examples: List<String>,
    val fallbackQuery: String?,
) {
    // Keep one lazy list alive while filtering, so stable entry keys can animate placement.
    val kind: Int get() = when {
        entries.isNotEmpty() -> if (queryEmpty) 3 else 0
        queryEmpty -> 1
        else -> 2
    }
}

private fun LazyItemScope.searchResultMotion() = Modifier.animateItem(
    fadeInSpec = tween(120),
    placementSpec = null,
    fadeOutSpec = null,
)

@Composable
internal fun SettingsSearchResults(
    queryEmpty: Boolean,
    entries: List<SettingsSearchEntry>,
    listState: LazyListState,
    examples: List<String> = emptyList(),
    fallbackQuery: String? = null,
    onSuggestion: ((String) -> Unit)? = null,
    onResultClick: (SettingsSearchEntry) -> Unit,
) {
    val recentTitle = stringResource(Res.string.settings_search_recent)
    val enterOffset = with(LocalDensity.current) { 12.dp.roundToPx() }
    AnimatedContent(
        targetState = SearchResultsContent(queryEmpty, entries, examples, fallbackQuery),
        contentKey = { it.kind },
        modifier = Modifier.fillMaxSize(),
        transitionSpec = {
            (fadeIn(tween(220, delayMillis = 60)) +
                slideInVertically(tween(280, easing = FastOutSlowInEasing)) { enterOffset })
                .togetherWith(fadeOut(tween(120)))
                .using(null)
        },
        label = "settings search results",
    ) { content ->
        if (content.entries.isEmpty()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 20.dp).testTag("settings-search-list-empty"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_search), null, Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(if (content.queryEmpty) Res.string.settings_search_hint else Res.string.settings_search_empty),
                    fontFamily = AppUiFontFamily, fontSize = 20.sp, fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                if (content.queryEmpty && content.examples.isNotEmpty() && onSuggestion != null) {
                    Text(
                        "Search by name or try an example",
                        Modifier.padding(top = 8.dp, bottom = 12.dp),
                        fontFamily = AppUiFontFamily, fontSize = 14.sp,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    ) {
                        content.examples.forEach { word ->
                            SuggestionChip(label = { Text(word) }, onClick = { onSuggestion(word) })
                        }
                    }
                } else {
                    Text(
                        stringResource(if (content.queryEmpty) Res.string.settings_search_hint_detail else Res.string.settings_search_empty_detail),
                        Modifier.padding(top = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 20.sp,
                        textAlign = TextAlign.Center,
                    )
                    val fallbackQuery = content.fallbackQuery
                    if (!content.queryEmpty && onSuggestion != null) {
                        val label = if (fallbackQuery != null) "Search for “$fallbackQuery”"
                        else stringResource(Res.string.settings_search_clear)
                        OutlinedButton(
                            onClick = { onSuggestion(fallbackQuery.orEmpty()) },
                            modifier = Modifier.padding(top = 16.dp),
                        ) {
                            AnimatedContent(
                                targetState = label,
                                transitionSpec = {
                                    (fadeIn(tween(95, 70)) togetherWith fadeOut(tween(70)))
                                        .using(SizeTransform { _, _ -> tween(165) })
                                },
                                contentAlignment = Alignment.Center,
                                label = "Search recovery",
                            ) { text -> Text(text, textAlign = TextAlign.Center) }
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize(), state = if (content.queryEmpty) rememberLazyListState() else listState,
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                if (!content.queryEmpty) item(key = "search-result-count") {
                    Text(
                        stringResource(
                            if (content.entries.size == 1) Res.string.settings_search_one_result else Res.string.settings_search_results,
                            content.entries.size,
                        ),
                        searchResultMotion().padding(start = 24.dp, top = 16.dp, end = 24.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily, fontSize = 13.sp,
                    )
                }
                val groups = if (content.queryEmpty) mapOf(recentTitle to content.entries)
                    else content.entries.groupBy { it.path.first() }
                groups.forEach { (heading, group) ->
                    settingsCategory(heading, itemModifier = { searchResultMotion() }) {
                        group.forEach { entry ->
                            row(key = entry.id) {
                                SettingRow(
                                    title = entry.title,
                                    summary = settingsSearchLocation(entry, recent = content.queryEmpty),
                                    trailing = if (entry.settingTitle == null) {
                                        {
                                            Icon(
                                                painterResource(Res.drawable.ic_chevron_right), null,
                                                Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    } else null,
                                    icon = null,
                                    onClick = { onResultClick(entry) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

internal fun settingsSearchLocation(entry: SettingsSearchEntry, recent: Boolean): String? {
    val trail = entry.path
        .filterIndexed { index, label -> index == 0 || label != entry.path[index - 1] }
        .drop(if (recent) 0 else 1)
        .dropLastWhile { it == entry.title }
    return trail.takeIf { it.isNotEmpty() }?.joinToString(" › ")
}

internal fun SettingsSearchIndex.shorterQuery(query: String): String? {
    val text = query.trim()
    val boundary = text.indexOfLast { it.isWhitespace() }
    if (boundary < 0) return null
    val shorter = text.take(boundary).trimEnd()
    return shorter.takeIf { it.length in 1..24 && search(it).isNotEmpty() }
}
