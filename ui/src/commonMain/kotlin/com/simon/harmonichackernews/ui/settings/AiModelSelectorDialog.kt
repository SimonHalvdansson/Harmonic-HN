@file:OptIn(
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class,
)

package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.simon.harmonichackernews.ui.common.harmonicTextFieldColors
import com.simon.harmonichackernews.ui.common.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.simon.harmonichackernews.ui.common.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.network.AiModel
import com.simon.harmonichackernews.network.AiModelCatalogRepository
import com.simon.harmonichackernews.network.AiModelCatalogSort
import com.simon.harmonichackernews.network.AiSummaryProviders
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.resources.HarmonicDimens
import com.simon.harmonichackernews.ui.theme.AppTechnicalFontFamily
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToLong

private enum class AiModelFilter { Popular, Free, Price }

private sealed interface AiModelCatalogState {
    data object Loading : AiModelCatalogState
    data class Loaded(val models: List<AiModel>) : AiModelCatalogState
    data class Error(val message: String) : AiModelCatalogState
}

private sealed interface AiModelPriceState {
    data object Empty : AiModelPriceState
    data object Loading : AiModelPriceState
    data class Resolved(val model: AiModel) : AiModelPriceState
    data class Error(val message: String) : AiModelPriceState
}

@Composable
fun AiModelSelectorDialog(
    initialModel: String,
    deepSeekCatalog: Boolean = false,
    provider: AiSummaryProviders.Provider?,
    catalogRepository: AiModelCatalogRepository,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
    providerIcon: @Composable (providerSlug: String) -> Unit,
) {
    var modelInput by rememberSaveable(provider?.id, initialModel) { mutableStateOf(initialModel) }
    var modelError by rememberSaveable(provider?.id) { mutableStateOf<String?>(null) }
    var filterName by rememberSaveable(provider?.id) { mutableStateOf(AiModelFilter.Popular.name) }
    val filter = AiModelFilter.entries.firstOrNull { it.name == filterName } ?: AiModelFilter.Popular
    var searchOpen by rememberSaveable(provider?.id) { mutableStateOf(false) }
    var query by rememberSaveable(provider?.id) { mutableStateOf("") }
    val modelFocus = remember { FocusRequester() }
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val resultsList = rememberLazyListState()
    val popularList = rememberLazyListState()
    val freeList = rememberLazyListState()
    val priceList = rememberLazyListState()
    val catalogListState = if (searchOpen) resultsList else when (filter) {
        AiModelFilter.Popular -> popularList
        AiModelFilter.Free -> freeList
        AiModelFilter.Price -> priceList
    }
    var catalogState by remember {
        mutableStateOf<AiModelCatalogState>(AiModelCatalogState.Loading)
    }
    var catalogReload by remember { mutableIntStateOf(0) }
    var priceState by remember { mutableStateOf<AiModelPriceState>(AiModelPriceState.Empty) }
    val dismissal = remember { SettingsDialogDismissState() }
    var dismissing by remember { mutableStateOf(false) }
    var requestedDismiss by remember { mutableStateOf(false) }
    var mayHideSheet by remember { mutableStateOf(false) }
    val confirmSheetChange = remember {
        { target: SheetValue ->
            if (target == SheetValue.Hidden && !mayHideSheet) {
                requestedDismiss = true
                false
            } else true
        }
    }
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        confirmValueChange = confirmSheetChange,
    )
    val coroutineScope = rememberCoroutineScope()
    val requiredModelMessage = stringResource(Res.string.ai_model_required)

    fun dismissWithAnimation(onHidden: () -> Unit = {}) {
        if (dismissing) return
        dismissing = true
        dismissal.request {
            mayHideSheet = true
            coroutineScope.launch {
                sheetState.hide()
                if (!sheetState.isVisible) {
                    onHidden()
                    onDismiss()
                } else {
                    dismissing = false
                    requestedDismiss = false
                    mayHideSheet = false
                }
            }
        }
    }

    fun finishSearch() {
        manager.clearFocus()
        keyboard?.hide()
        query = ""
        searchOpen = false
    }
    val rows = (catalogState as? AiModelCatalogState.Loaded)?.models
    val matches = remember(rows, query) { rows?.matchingModels(query) }
    LaunchedEffect(searchOpen, query, filter) {
        if (searchOpen) resultsList.scrollToItem(0)
    }

    fun saveAndDismiss() {
        if (dismissing) return
        val selected = if (provider == null) modelInput else modelInput.trim()
        if (selected.isBlank()) {
            modelError = requiredModelMessage
            return
        }
        dismissWithAnimation { onSave(selected) }
    }

    LaunchedEffect(provider, deepSeekCatalog, filter, catalogReload) {
        catalogState = AiModelCatalogState.Loading
        val sort = if (filter == AiModelFilter.Price) {
            AiModelCatalogSort.PRICE_LOW_TO_HIGH
        } else {
            AiModelCatalogSort.POPULAR
        }
        catalogState = try {
            val catalog = catalogRepository.fetchModels(provider, sort)
            val models = if (deepSeekCatalog) catalog.map(AiSummaryProviders::deepSeekCatalogSelection) else catalog
            AiModelCatalogState.Loaded(
                if (filter == AiModelFilter.Free) models.filter(AiModel::isFree) else models,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            // A reload can fail while filtering. Reattach the ID field for the manual fallback.
            if (searchOpen) finishSearch()
            AiModelCatalogState.Error(error.message ?: "Could not load models")
        }
    }

    LaunchedEffect(provider?.id, modelInput, catalogState) {
        val requestedModel = modelInput.trim()
        if (requestedModel.isEmpty()) {
            priceState = AiModelPriceState.Empty
            return@LaunchedEffect
        }
        val resolvedModel = (priceState as? AiModelPriceState.Resolved)?.model
        if (resolvedModel?.requestId == requestedModel) return@LaunchedEffect
        val catalogModel = (catalogState as? AiModelCatalogState.Loaded)
            ?.models
            ?.firstOrNull { it.requestId == requestedModel }
        if (catalogModel != null) {
            priceState = AiModelPriceState.Resolved(catalogModel)
            return@LaunchedEffect
        }
        priceState = AiModelPriceState.Loading
        delay(400)
        priceState = try {
            AiModelPriceState.Resolved(catalogRepository.resolveModel(provider, requestedModel))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            AiModelPriceState.Error(error.message ?: "Price unavailable")
        }
    }

    SettingsModalBottomSheet(
        onDismissRequest = { if (searchOpen) finishSearch() else dismissWithAnimation() },
        sheetState = sheetState,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(top = 10.dp, bottom = 4.dp)
                    .size(width = 32.dp, height = 4.dp)
                    .background(
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        RoundedCornerShape(2.dp),
                    ),
            )
        },
    ) {
        CompleteSettingsDialogDismissal(dismissal)
        LaunchedEffect(requestedDismiss) {
            if (requestedDismiss && searchOpen) {
                requestedDismiss = false
                finishSearch()
            } else if (requestedDismiss) dismissWithAnimation()
        }
        BoxWithConstraints(Modifier.fillMaxWidth().fillMaxHeight(0.92f)) {
            val density = LocalDensity.current
            // Measure the actions before the scrollable body. Reserve a usable slice of the
            // catalog even when the keyboard leaves too little room to fit the editor.
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val minCatalog = minOf(with(density) { 130.dp.roundToPx() }, constraints.maxHeight * 2 / 5)
                    val viewport = constraints.maxHeight
                    androidx.compose.ui.layout.Layout(
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).testTag("ai-model-picker-body"),
                        content = {
                            Column(Modifier.fillMaxWidth().testTag("ai-model-picker-header")) {
                                Text(
                                    text = stringResource(Res.string.ai_model_choose_title),
                                    modifier = Modifier.padding(start = 24.dp, top = 18.dp, end = 24.dp),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = AppUiFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 26.sp,
                                    lineHeight = 32.sp,
                                )
                                Text(
                                    text = stringResource(Res.string.ai_model_catalog_subtitle),
                                    modifier = Modifier.padding(start = 24.dp, top = 2.dp, end = 24.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp,
                                    lineHeight = 17.sp,
                                )
                                Box(Modifier.fillMaxWidth().animateContentSize(tween(190))) {
                                    if (searchOpen) {
                                        LaunchedEffect(Unit) { focus.requestFocus() }
                                        TextField(
                                            value = query,
                                            onValueChange = { query = it },
                                            singleLine = true,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)
                                                .focusRequester(focus).testTag("find-models"),
                                            label = { Text("Filter by name or ID") },
                                            leadingIcon = { Icon(painterResource(Res.drawable.ic_search), null) },
                                            trailingIcon = {
                                                IconButton(onClick = ::finishSearch) {
                                                    Icon(painterResource(Res.drawable.ic_close), "Close search")
                                                }
                                            },
                                            shape = TextFieldDefaults.roundedShape, colors = harmonicTextFieldColors(),
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                            keyboardActions = KeyboardActions(onSearch = { manager.clearFocus(); keyboard?.hide() }),
                                        )
                                    } else {
                                        Column {
                                            TextField(
                                                value = modelInput,
                                                onValueChange = {
                                                    if (!dismissing) {
                                                        modelInput = it
                                                        modelError = null
                                                    }
                                                },
                                                modifier = Modifier
                                                    .testTag("ai-model-input")
                                                    .focusRequester(modelFocus)
                                                    .fillMaxWidth()
                                                    .animateContentSize()
                                                    .padding(start = 24.dp, top = 18.dp, end = 24.dp, bottom = 10.dp)
                                                    .heightIn(min = HarmonicDimens.compose_settings_dialog_single_line_field_height),
                                                label = { Text(stringResource(Res.string.ai_model_id_hint)) },
                                                shape = TextFieldDefaults.roundedShape,
                                                colors = harmonicTextFieldColors(),
                                                isError = modelError != null,
                                                supportingText = modelError?.let { message -> { Text(message) } },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                    fontFamily = AppTechnicalFontFamily,
                                                    fontSize = 14.sp,
                                                ),
                                                keyboardOptions = KeyboardOptions(
                                                    keyboardType = KeyboardType.Ascii,
                                                    imeAction = ImeAction.Done,
                                                ),
                                                keyboardActions = KeyboardActions(onDone = { saveAndDismiss() }),
                                            )
                                            AiModelPrice(priceState)
                                        }
                                    }
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 24.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val count = matches?.size
                                    Text(
                                        text = count?.let {
                                            pluralStringResource(Res.plurals.ai_model_count, it, it)
                                        } ?: stringResource(Res.string.ai_model_suggestions),
                                        modifier = Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontFamily = AppUiFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 17.sp,
                                        lineHeight = 21.sp,
                                    )
                                    if (!searchOpen && rows != null) {
                                        IconButton(onClick = { searchOpen = true }, enabled = !dismissing) {
                                            Icon(painterResource(Res.drawable.ic_search), "Find a model")
                                        }
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(0.dp),
                                ) {
                                    AiModelFilter.entries.forEach { option ->
                                        FilterChip(
                                            modifier = Modifier.testTag("ai-model-filter-${option.name}"),
                                            selected = filter == option,
                                            onClick = { filterName = option.name },
                                            enabled = !dismissing,
                                            label = {
                                                Text(
                                                    when (option) {
                                                        AiModelFilter.Popular ->
                                                            stringResource(Res.string.ai_model_sort_popular)
                                                        AiModelFilter.Free ->
                                                            stringResource(Res.string.ai_model_sort_free)
                                                        AiModelFilter.Price ->
                                                            stringResource(Res.string.ai_model_sort_price)
                                                    },
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth().testTag("ai-model-catalog"),
                                // A one-row loading placeholder would clamp a restored catalog position to zero.
                                state = if (catalogState is AiModelCatalogState.Loaded) catalogListState else rememberLazyListState(),
                            ) {
                                when (val state = catalogState) {
                                    AiModelCatalogState.Loading -> item(key = "loading") {
                                        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            HarmonicLoadingIndicator()
                                            Text("Loading models…", Modifier.padding(top = 12.dp))
                                        }
                                    }
                                    is AiModelCatalogState.Error -> item(key = "error") {
                                        Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text("Model list unavailable", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                                fontFamily = AppUiFontFamily)
                                            Text(state.message, Modifier.padding(top = 6.dp, bottom = 12.dp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                            ) {
                                                OutlinedButton(onClick = { catalogReload++ }, enabled = !dismissing) { Text("Retry") }
                                                TextButton(onClick = { modelFocus.requestFocus() }, enabled = !dismissing) {
                                                    Text("Enter ID")
                                                }
                                            }
                                        }
                                    }
                                    is AiModelCatalogState.Loaded -> {
                                        if (matches.isNullOrEmpty()) item(key = "empty") {
                                            if (searchOpen && query.isNotBlank()) {
                                                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Text("No matching models", fontWeight = FontWeight.Bold)
                                                    OutlinedButton(onClick = { query = "" }) { Text("Clear search") }
                                                }
                                            } else Text(stringResource(Res.string.ai_model_no_free), Modifier.padding(24.dp))
                                        }
                                        items(matches.orEmpty(), key = { it.openRouterId }, contentType = { "model" }) { model ->
                                            AiModelRow(
                                                model = model,
                                                provider = provider,
                                                catalogRepository = catalogRepository,
                                                selected = model.requestId == modelInput.trim(),
                                                enabled = !dismissing,
                                                onClick = {
                                                    if (searchOpen) finishSearch()
                                                    priceState = AiModelPriceState.Resolved(model)
                                                    modelInput = model.requestId
                                                    modelError = null
                                                },
                                                providerIcon = providerIcon,
                                            )
                                        }
                                    }
                                }
                            }

                        },
                    ) { parts, limits ->
                        val loose = limits.copy(minHeight = 0)
                        val header = parts[0].measure(loose)
                        val room = maxOf(minCatalog, viewport - header.height)
                        val rows = parts[1].measure(loose.copy(minHeight = room, maxHeight = room))
                        layout(limits.maxWidth, header.height + rows.height) {
                            header.placeRelative(0, 0)
                            rows.placeRelative(0, header.height)
                        }
                    }
                }
                Column {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingsDialogTextButton(
                            onClick = { if (searchOpen) finishSearch() else dismissWithAnimation() },
                            enabled = !dismissing,
                            modifier = Modifier.height(56.dp).widthIn(min = 94.dp),
                        ) {
                            Text(if (searchOpen) "Done" else stringResource(Res.string.ai_model_cancel))
                        }
                        if (!searchOpen) Spacer(Modifier.width(8.dp))
                        if (!searchOpen) Button(
                            onClick = { saveAndDismiss() },
                            enabled = !dismissing,
                            modifier = Modifier.height(56.dp).widthIn(min = 123.dp),
                        ) {
                            Text(stringResource(Res.string.ai_model_save))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiModelPrice(state: AiModelPriceState) {
    Column(
        modifier = Modifier.fillMaxWidth().animateContentSize().heightIn(min = 54.dp).padding(horizontal = 28.dp),
    ) {
        Text(
            text = stringResource(Res.string.ai_model_price_label),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = AppUiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
            letterSpacing = 0.08.sp,
        )
        AnimatedContent(
            targetState = state,
            transitionSpec = { (fadeIn(tween(115)) togetherWith fadeOut(tween(0))).using(null) },
            label = "model price",
        ) { price ->
            when (price) {
                AiModelPriceState.Empty -> Text(
                    text = "Enter a model ID to see pricing",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 13.sp,
                )
                AiModelPriceState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    HarmonicLoadingIndicator(modifier = Modifier.size(22.dp))
                    Text(
                        text = "Resolving price…",
                        modifier = Modifier.padding(start = 8.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 13.sp,
                    )
                }
                is AiModelPriceState.Error -> Text(
                    text = price.message,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                )
                is AiModelPriceState.Resolved -> FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        modifier = Modifier.alignByBaseline(),
                        text = "${price.model.formattedInputPrice()} / " +
                            price.model.formattedOutputPrice(),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp,
                        lineHeight = 26.sp,
                    )
                    Text(
                        text = stringResource(Res.string.ai_model_price_per_million).replace(' ', '\u00a0'),
                        modifier = Modifier.alignByBaseline(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun AiModelRow(
    model: AiModel,
    provider: AiSummaryProviders.Provider?,
    catalogRepository: AiModelCatalogRepository,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    providerIcon: @Composable (String) -> Unit,
) {
    var uptimeLastDay by remember(provider?.id, model.openRouterId) {
        mutableStateOf<Double?>(null)
    }
    LaunchedEffect(provider?.id, model.openRouterId) {
        uptimeLastDay = try {
            catalogRepository.fetchUptimeLastDay(provider, model.openRouterId)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
    }
    val rowShape = RoundedCornerShape(18.dp)
    val normalContainer = MaterialTheme.colorScheme.surfaceContainerHigh
    val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val priceChipContainer = if (darkSurface) Color(0xFF244C3B) else Color(0xFFD7EBDD)
    val priceChipContent = if (darkSurface) Color(0xFFB8E6CD) else Color(0xFF245B46)
    val containerColor = if (selected) {
        lerp(normalContainer, MaterialTheme.colorScheme.primaryContainer, 0.04f)
    } else {
        normalContainer
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .defaultMinSize(minHeight = 92.dp)
            .then(
                if (selected) {
                    Modifier.border(2.dp, MaterialTheme.colorScheme.primary, rowShape)
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick),
        shape = rowShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(
                start = 16.dp,
                top = 13.dp,
                end = 8.dp,
                bottom = 13.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            providerIcon(model.providerSlug())
            Column(modifier = Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    text = model.displayName(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = model.requestId,
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppTechnicalFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis,
                )
                FlowRow(
                    modifier = Modifier.animateContentSize(tween(195)).padding(top = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (model.isFree) {
                        AiModelMetadataChip(
                            text = stringResource(Res.string.ai_model_free_badge),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    } else {
                        AiModelMetadataChip(
                            text = stringResource(
                                Res.string.ai_model_row_price_format,
                                model.formattedInputPrice(),
                                model.formattedOutputPrice(),
                            ).replace("per 1M tokens", "per\u00a01M\u00a0tokens"),
                            containerColor = priceChipContainer,
                            contentColor = priceChipContent,
                        )
                    }
                    uptimeLastDay?.let { uptime ->
                        AiModelMetadataChip(
                            text = stringResource(
                                Res.string.ai_model_uptime_badge,
                                "${formatUptime(uptime)}%",
                            ),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            SettingsRadioButton(selected = selected)
        }
    }
}

@Composable
private fun AiModelMetadataChip(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Text(
        text = text,
        modifier = Modifier
            .background(containerColor, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        color = contentColor,
        fontFamily = AppUiFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        lineHeight = 15.sp,
    )
}

private fun formatUptime(uptime: Double): String {
    val roundedTenths = (uptime.coerceIn(0.0, 100.0) * 10.0).roundToLong()
    return if (roundedTenths % 10L == 0L) {
        (roundedTenths / 10L).toString()
    } else {
        "${roundedTenths / 10L}.${roundedTenths % 10L}"
    }
}

internal fun List<AiModel>.matchingModels(query: String): List<AiModel> {
    val word = query.trim()
    if (word.isEmpty()) return this
    return filter { model ->
        model.name.contains(word, ignoreCase = true) ||
            model.requestId.contains(word, ignoreCase = true) ||
            model.openRouterId.contains(word, ignoreCase = true)
    }
}
