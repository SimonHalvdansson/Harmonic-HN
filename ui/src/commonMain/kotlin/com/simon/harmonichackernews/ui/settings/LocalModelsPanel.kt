package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.SizeTransform
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.simon.harmonichackernews.resources.ic_keyboard_arrow_down
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.HarmonicDimens
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_auto_awesome
import com.simon.harmonichackernews.resources.ic_check
import com.simon.harmonichackernews.resources.ic_close
import com.simon.harmonichackernews.resources.ic_delete
import com.simon.harmonichackernews.resources.ic_file_download
import com.simon.harmonichackernews.resources.model_logo_google
import com.simon.harmonichackernews.resources.model_logo_liquid
import com.simon.harmonichackernews.resources.model_logo_qwen
import com.simon.harmonichackernews.resources.model_logo_mistral
import com.simon.harmonichackernews.resources.model_logo_nvidia
import com.simon.harmonichackernews.summary.LocalModelBrand
import com.simon.harmonichackernews.summary.ExternalModelFile
import com.simon.harmonichackernews.summary.LocalRuntimeInstallState
import com.simon.harmonichackernews.summary.LocalModelDefinition
import com.simon.harmonichackernews.summary.LocalModelManagerState
import com.simon.harmonichackernews.summary.LocalModelPresentation
import com.simon.harmonichackernews.summary.LocalModelPresentationAction
import com.simon.harmonichackernews.summary.LocalModelRuntime
import com.simon.harmonichackernews.summary.LocalModelService
import com.simon.harmonichackernews.summary.LocalModelTransferState
import com.simon.harmonichackernews.summary.formatDecimalBytes
import com.simon.harmonichackernews.ui.common.OutlinedButton
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import org.jetbrains.compose.resources.painterResource
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch

data class LocalModelRowUiState(
    val model: LocalModelDefinition,
    val presentation: LocalModelPresentation,
    val baseModelName: String? = null,
    val transferState: LocalModelTransferState? = null,
)

@Composable
fun LocalModelsRoute(
    localModels: LocalModelService,
    managerState: LocalModelManagerState,
    nanoAvailabilityResolved: Boolean,
    nanoAvailable: Boolean,
    nanoBaseModelName: String?,
    models: List<LocalModelDefinition> = localModels.catalog.filter { it.supportsSummarization },
    managedModelStatus: String? = null,
    onChooseModelFile: (() -> Unit)? = null,
    onChanged: () -> Unit = {},
    isOnMobileData: () -> Boolean = { false },
    onMessage: (String) -> Unit,
) {
    val actionScope = rememberCoroutineScope()
    var pendingDownloadId by rememberSaveable { mutableStateOf<String?>(null) }

    fun download(modelId: String) {
        actionScope.launch {
            localModels.requestRuntimeAndModelDownload(modelId)?.takeIf(String::isNotBlank)?.let(onMessage)
            onChanged()
        }
    }

    models.firstOrNull { it.id == pendingDownloadId }?.let { model ->
        MessageActionDialog(
            title = "Download using mobile data?",
            message = "The ${model.displayName} model is ${formatDecimalBytes(model.sizeBytes)}. " +
                "This download may count toward your data plan.",
            positiveLabel = "Download",
            negativeLabel = "Cancel",
            onPositive = {
                pendingDownloadId = null
                download(model.id)
            },
            onNegative = { pendingDownloadId = null },
            onDismiss = { pendingDownloadId = null },
        )
    }
    val rows = models.map { definition ->
        LocalModelRowUiState(
            model = definition,
            presentation = localModels.presentation(
                model = definition,
                nanoAvailabilityResolved = nanoAvailabilityResolved,
                nanoAvailable = nanoAvailable,
                managerState = managerState,
            ).let { presentation ->
                if (!definition.downloadable && managedModelStatus != null) {
                    presentation.copy(summary = managedModelStatus)
                } else presentation
            },
            transferState = managerState.statuses[definition.id]?.state,
            baseModelName = nanoBaseModelName.takeIf {
                !definition.downloadable
            },
        )
    }
    LocalModelsPanel(
        models = rows,
        selectedFileName = managerState.externalFile?.name.takeIf { managerState.selectedModelId == ExternalModelFile.ID },
        externalFileContent = if (onChooseModelFile != null && localModels.supportsExternalFiles) {
            {
                LaunchedEffect(localModels) {
                    if (managerState.externalFile != null) localModels.refresh()
                }
                ExternalModelFileSetting(
                    state = managerState,
                    onChoose = onChooseModelFile,
                    onUse = { file ->
                        actionScope.launch { localModels.useExternalFile(file.location)?.let(onMessage) }
                    },
                    onForget = { actionScope.launch { localModels.forgetExternalFile() } },
                )
            }
        } else null,
        modelIconPainter = { definition ->
            painterResource(
                when (definition.brand) {
                    LocalModelBrand.SYSTEM -> Res.drawable.ic_auto_awesome
                    LocalModelBrand.GOOGLE -> Res.drawable.model_logo_google
                    LocalModelBrand.NVIDIA -> Res.drawable.model_logo_nvidia
                    LocalModelBrand.MISTRAL -> Res.drawable.model_logo_mistral
                    LocalModelBrand.LIQUID -> Res.drawable.model_logo_liquid
                    LocalModelBrand.QWEN -> Res.drawable.model_logo_qwen
                },
            )
        },
        onModelSelected = { modelId ->
            actionScope.launch {
                localModels.select(modelId)
                onChanged()
            }
        },
        onAction = { modelId, action ->
            when (action) {
                LocalModelPresentationAction.DOWNLOAD_MODEL -> {
                    if (isOnMobileData()) pendingDownloadId = modelId else download(modelId)
                }
                LocalModelPresentationAction.CANCEL_DOWNLOAD -> actionScope.launch {
                    localModels.cancel(modelId)
                    onChanged()
                }
                LocalModelPresentationAction.DELETE_MODEL -> actionScope.launch {
                    localModels.remove(modelId)
                    onChanged()
                }
            }
        },
    )
}

/** Shared rendition of the original Android Views model chooser. */
@Composable
fun LocalModelsPanel(
    models: List<LocalModelRowUiState>,
    modelIconPainter: @Composable (LocalModelDefinition) -> Painter,
    onModelSelected: (String) -> Unit,
    onAction: (String, LocalModelPresentationAction) -> Unit,
    selectedFileName: String? = null,
    externalFileContent: (@Composable () -> Unit)? = null,
) {
    val nanoRow = models.firstOrNull {
        !it.model.downloadable &&
            (it.presentation.enabled || it.model.runtime == LocalModelRuntime.APPLE_FOUNDATION_MODELS)
    }
    val downloadableRows = models.filter { it.model.downloadable }
    val initiallyCollapsed = nanoRow?.presentation?.enabled == true ||
        downloadableRows.any { it.presentation.selected }
    // Keep an explicit choice while availability and download progress update.
    var expansionChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val expanded = expansionChoice ?: !initiallyCollapsed
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(itemBackgroundColor()),
    ) {
        nanoRow?.let { row ->
            LocalModelGroup(
                label = "System provided",
                bottomPadding = 10.dp,
            ) {
                LocalModelCard(
                    row = row,
                    iconPainter = modelIconPainter(row.model),
                    onModelSelected = onModelSelected,
                    onAction = onAction,
                )
                Text(
                    text = "System model managed by the operating system. No download required.",
                    modifier = Modifier.padding(top = 7.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
        if (downloadableRows.isNotEmpty()) {
            val caretRotation by animateFloatAsState(
                targetValue = if (expanded) 180f else 0f,
                animationSpec = tween(durationMillis = 240),
                label = "Downloadable models caret rotation",
            )
            val active = downloadableRows.filter {
                it.presentation.action == LocalModelPresentationAction.CANCEL_DOWNLOAD
            }
            val activity = when (active.size) {
                0 -> null
                1 -> active.single().let { row ->
                    listOfNotNull(row.model.displayName, row.visibleStatus()).joinToString(" · ")
                }
                else -> "${active.size} downloads in progress"
            }
            if (nanoRow != null) SettingsDivider()
            SettingRow(
                title = "Downloadable models",
                summary = selectedFileName ?: downloadableRows.firstOrNull { it.presentation.selected }?.model?.displayName,
                icon = Res.drawable.ic_keyboard_arrow_down,
                iconModifier = Modifier.graphicsLayer { rotationZ = caretRotation },
                onClick = { expansionChoice = !expanded },
            )
            // The transfer changes hands between its summary and its card on one clock.
            var lastActivity by remember { mutableStateOf(activity) }
            val fraction = active.singleOrNull()?.presentation?.progress
            var lastFraction by remember { mutableStateOf(fraction) }
            if (activity != null) SideEffect {
                lastActivity = activity
                lastFraction = fraction
            }
            AnimatedContent(
                targetState = when {
                    expanded -> ModelPanelPage.Models
                    activity != null -> ModelPanelPage.Transfer
                    else -> ModelPanelPage.Collapsed
                },
                transitionSpec = {
                    (fadeIn(tween(135, 75)) togetherWith fadeOut(tween(85)))
                        .using(SizeTransform { _, _ -> tween(225) })
                },
                contentAlignment = Alignment.TopStart,
                label = "Transfer summary and model cards",
            ) { page ->
                if (page == ModelPanelPage.Transfer) {
                    Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, bottom = 12.dp)) {
                        val value = if (activity != null) fraction else lastFraction
                        if (value != null) {
                            LinearProgressIndicator(progress = { value }, modifier = Modifier.fillMaxWidth())
                        }
                        Text(
                            activity ?: lastActivity.orEmpty(),
                            modifier = Modifier.padding(top = 5.dp),
                            fontFamily = AppUiFontFamily,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else if (page == ModelPanelPage.Models) {
                    LocalModelGroup(
                        label = null,
                        bottomPadding = 12.dp,
                    ) {
                        downloadableRows.forEach { row ->
                            LocalModelCard(
                                row = row,
                                iconPainter = modelIconPainter(row.model),
                                onModelSelected = onModelSelected,
                                onAction = onAction,
                            )
                        }
                        Text(
                            text = "Downloadable models run in separate runtimes and are not kept in " +
                                "memory so must be loaded before each use.",
                            modifier = Modifier.padding(top = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontFamily = AppUiFontFamily,
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                        )
                        externalFileContent?.invoke()
                    }
                } else Spacer(Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
private fun ExternalModelFileSetting(
    state: LocalModelManagerState,
    onChoose: () -> Unit,
    onUse: (ExternalModelFile) -> Unit,
    onForget: () -> Unit,
) {
    val file = state.externalFile
    OutlinedButton(onClick = onChoose, modifier = Modifier.padding(top = 8.dp)) {
        Text(if (file == null) "Choose .litertlm file" else "Change model file")
    }
    if (file == null) {
        Text("Use a compatible model you already have on this device.", style = MaterialTheme.typography.bodySmall)
        return
    }
    val selected = state.selectedModelId == ExternalModelFile.ID
    val runtime = state.runtimeStatuses[LocalModelRuntime.LITERT_LM]
    val fileError = state.statuses[ExternalModelFile.ID]?.error
    val status = when {
        !fileError.isNullOrEmpty() -> fileError
        runtime?.active == true -> "Installing local AI runtime…"
        runtime?.state == LocalRuntimeInstallState.FAILED && runtime.pendingModelId == ExternalModelFile.ID ->
            runtime.error.ifBlank { "Runtime installation failed. Tap to retry." }
        runtime?.state != LocalRuntimeInstallState.INSTALLED -> "Tap to install the local AI runtime."
        else -> null
    }
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = { onUse(file) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(file.name, style = MaterialTheme.typography.titleSmall)
            Text("LiteRT-LM · ${formatDecimalBytes(file.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
            Text(file.displayPath, style = MaterialTheme.typography.bodySmall)
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
    }
    var checkUnlink by rememberSaveable(file.location) { mutableStateOf(false) }
    TextButton(onClick = { checkUnlink = true }) { Text("Unlink file") }
    if (checkUnlink) {
        MessageActionDialog(
            title = "Unlink model file?",
            message = "Harmonic will stop using ${file.name}. The file stays on your device.",
            positiveLabel = "Unlink",
            negativeLabel = "Cancel",
            onPositive = { checkUnlink = false; onForget() },
            onNegative = { checkUnlink = false },
            onDismiss = { checkUnlink = false },
        )
    }
}

@Composable
private fun LocalModelGroup(
    label: String?,
    bottomPadding: androidx.compose.ui.unit.Dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                start = HarmonicDimens.compose_settings_row_horizontal_padding,
                top = if (label == null) 4.dp else 10.dp,
                end = HarmonicDimens.compose_settings_row_horizontal_padding,
                bottom = bottomPadding,
            ),
    ) {
        label?.let {
            Text(
                text = it,
                modifier = Modifier.padding(start = 2.dp, bottom = 5.dp),
                color = MaterialTheme.colorScheme.primary,
                fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                lineHeight = 15.sp,
            )
        }
        content()
    }
}

/** A system-managed model rendered with the same visual hierarchy as downloadable model cards. */
@Composable
fun ManagedLocalModelPanel(
    title: String,
    status: String,
    available: Boolean,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(itemBackgroundColor())
            .padding(
                start = HarmonicDimens.compose_settings_row_horizontal_padding,
                top = 4.dp,
                end = HarmonicDimens.compose_settings_row_horizontal_padding,
                bottom = 8.dp,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 2.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .alpha(if (available) 1f else 0.38f)
                .padding(start = 12.dp, top = 9.dp, end = 12.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_auto_awesome),
                    contentDescription = null,
                    modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
            Column(modifier = Modifier.padding(start = 10.dp)) {
                Text(
                    text = title,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                )
                Text(
                    text = status,
                    modifier = Modifier.padding(top = 2.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
        Text(
            text = "This model is managed by the operating system and does not require a separate download.",
            modifier = Modifier.padding(top = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = AppUiFontFamily,
            fontSize = 11.sp,
            lineHeight = 14.sp,
        )
    }
}

@Composable
private fun LocalModelCard(
    row: LocalModelRowUiState,
    iconPainter: Painter,
    onModelSelected: (String) -> Unit,
    onAction: (String, LocalModelPresentationAction) -> Unit,
) {
    val presentation = row.presentation
    val resumeAction = if (presentation.enabled &&
        presentation.action == LocalModelPresentationAction.DOWNLOAD_MODEL
    ) when (row.transferState) {
        LocalModelTransferState.PARTIALLY_DOWNLOADED -> "Resume"
        LocalModelTransferState.FAILED -> "Retry"
        else -> null
    } else null
    val canDelete = presentation.enabled &&
        presentation.action == LocalModelPresentationAction.DELETE_MODEL
    var confirming by rememberSaveable(row.model.id, canDelete) { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    val backgroundColor by animateColorAsState(
        targetValue = if (presentation.selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = tween(180),
        label = "local model card background",
    )
    val outlineColor by animateColorAsState(
        targetValue = if (presentation.selected) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(180),
        label = "local model card outline",
    )
    val status = row.visibleStatus()
    val pausedForNetwork = row.transferState == LocalModelTransferState.WAITING &&
        presentation.action == LocalModelPresentationAction.CANCEL_DOWNLOAD &&
        status?.startsWith("Waiting") == true
    val showIndeterminateProgress = !pausedForNetwork && status?.let {
        it.startsWith("Waiting") || it.startsWith("Preparing")
    } == true
    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 2.dp)
        .clip(shape)
        .background(backgroundColor)
        .border(if (presentation.selected) 2.dp else 1.dp, outlineColor, shape)
        .then(
            if (presentation.selectable) {
                Modifier.selectable(
                    selected = presentation.selected,
                    role = Role.RadioButton,
                    onClick = { onModelSelected(row.model.id) },
                )
            } else {
                Modifier
            },
        )
        .alpha(if (presentation.enabled) 1f else 0.38f)

    Column(
        modifier = cardModifier
            .padding(start = 12.dp, top = 7.dp, end = 4.dp, bottom = 7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White)
                    .padding(3.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = iconPainter,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    colorFilter = if (row.model.brand == LocalModelBrand.SYSTEM) {
                        ColorFilter.tint(MaterialTheme.colorScheme.primary)
                    } else null,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
            ) {
                Text(
                    text = row.model.displayName,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                )
                if (!presentation.enabled) {
                    Text(
                        text = presentation.summary,
                        modifier = Modifier.padding(top = 2.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                    )
                } else if (row.model.downloadable) {
                    FlowRow(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        LocalModelTag(
                            text = row.model.quantization,
                            background = MaterialTheme.colorScheme.tertiaryContainer,
                            foreground = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        LocalModelTag(
                            text = formatDecimalBytes(row.model.sizeBytes),
                            background = MaterialTheme.colorScheme.primaryContainer,
                            foreground = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.padding(top = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        LocalModelTag(
                            text = row.baseModelName.orEmpty(),
                            background = MaterialTheme.colorScheme.tertiaryContainer,
                            foreground = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                        LocalModelTag(
                            text = row.model.runtime.displayLabel(),
                            background = MaterialTheme.colorScheme.surfaceContainerHighest,
                            foreground = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = presentation.selected,
                enter = scaleIn(tween(180), initialScale = 0.6f) + fadeIn(tween(115)),
                exit = scaleOut(tween(120), targetScale = 0.72f) + fadeOut(tween(95)),
            ) {
                Icon(
                    painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(21.dp),
                )
            }
            AnimatedContent(
                targetState = resumeAction,
                transitionSpec = {
                    (fadeIn(tween(125, 65)) togetherWith fadeOut(tween(85)))
                        .using(SizeTransform { _, _ -> tween(170) })
                },
                contentAlignment = Alignment.CenterEnd,
                label = "Resume and cancel download",
            ) { caption ->
                if (caption == null) {
                    LocalModelTrailingAction(row = row, enabled = resumeAction == null, onAction = { id, requested ->
                        if (requested == LocalModelPresentationAction.DELETE_MODEL) {
                            if (canDelete) confirming = true
                        } else {
                            onAction(id, requested)
                        }
                    })
                } else {
                    TextButton(
                        modifier = Modifier.semantics { contentDescription = "$caption ${row.model.displayName}" },
                        enabled = resumeAction == caption,
                        onClick = { onAction(row.model.id, LocalModelPresentationAction.DOWNLOAD_MODEL) },
                    ) {
                        Text(caption)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = confirming && canDelete,
            enter = expandVertically(tween(220), expandFrom = Alignment.Top) + fadeIn(tween(140, 50)),
            exit = shrinkVertically(tween(170), shrinkTowards = Alignment.Top) + fadeOut(tween(105)),
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 14.dp, top = 6.dp, end = 6.dp)) {
                Text(
                    "Delete ${row.model.displayName} (${formatDecimalBytes(row.model.sizeBytes)}) from this device?",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(enabled = confirming && canDelete, onClick = { confirming = false }) { Text("Keep") }
                    TextButton(enabled = confirming && canDelete, onClick = {
                        confirming = false
                        onAction(row.model.id, LocalModelPresentationAction.DELETE_MODEL)
                    }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
        val progress = presentation.progress
        val transferVisible = progress != null || showIndeterminateProgress || status != null
        var lastStatus by remember(row.model.id) { mutableStateOf(status) }
        var lastProgress by remember(row.model.id) { mutableStateOf(progress) }
        if (transferVisible) SideEffect {
            lastStatus = status
            lastProgress = progress
        }
        // Keep the outgoing values through the exit. A finished bar must never become a spinner.
        AnimatedVisibility(
            visible = transferVisible,
            enter = expandVertically(tween(210), expandFrom = Alignment.Top) + fadeIn(tween(125, 35)),
            exit = shrinkVertically(tween(175), shrinkTowards = Alignment.Top) + fadeOut(tween(110)),
        ) {
            Column {
                val fraction = if (transferVisible) progress else lastProgress
                if (fraction != null) {
                    val animatedProgress by animateFloatAsState(
                        targetValue = fraction,
                        animationSpec = tween(LocalModelProgressAnimationDurationMillis),
                        label = "local model download progress",
                    )
                    LinearProgressIndicator(
                        progress = { animatedProgress },
                        modifier = Modifier.fillMaxWidth().padding(start = 42.dp, top = 5.dp, end = 6.dp),
                    )
                } else if (showIndeterminateProgress) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().padding(start = 42.dp, top = 5.dp, end = 6.dp),
                    )
                }
                val caption = if (transferVisible) status else lastStatus
                if (caption != null) Text(
                    text = caption,
                    modifier = Modifier.padding(start = 42.dp, top = 2.dp, end = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                )
            }
        }
    }
}

@Composable
internal fun LocalModelTag(
    text: String,
    background: Color,
    foreground: Color,
) {
    if (text.isBlank()) return
    Text(
        text = text,
        modifier = Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(background)
            .padding(horizontal = 5.dp, vertical = 2.dp),
        color = foreground,
        fontFamily = AppUiFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        lineHeight = 10.sp,
        maxLines = 1,
    )
}

@Composable
private fun LocalModelTrailingAction(
    row: LocalModelRowUiState,
    enabled: Boolean,
    onAction: (String, LocalModelPresentationAction) -> Unit,
) {
    val action = row.presentation.action.takeIf { row.presentation.enabled }
    Box(modifier = Modifier.width(40.dp), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = action,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.72f)) togetherWith
                    (fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.72f))
            },
            label = "local model action",
        ) { currentAction ->
            if (currentAction == null) {
                Spacer(modifier = Modifier.size(40.dp))
            } else {
                val icon = when (currentAction) {
                    LocalModelPresentationAction.CANCEL_DOWNLOAD -> Res.drawable.ic_close
                    LocalModelPresentationAction.DELETE_MODEL -> Res.drawable.ic_delete
                    LocalModelPresentationAction.DOWNLOAD_MODEL -> Res.drawable.ic_file_download
                }
                val description = when (currentAction) {
                    LocalModelPresentationAction.CANCEL_DOWNLOAD -> "Cancel ${row.model.displayName} download"
                    LocalModelPresentationAction.DELETE_MODEL -> "Delete ${row.model.displayName}"
                    LocalModelPresentationAction.DOWNLOAD_MODEL -> "Download ${row.model.displayName}"
                }
                IconButton(
                    enabled = enabled && currentAction == action,
                    onClick = { onAction(row.model.id, currentAction) },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        painter = painterResource(icon),
                        contentDescription = description,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun LocalModelRowUiState.visibleStatus(): String? {
    if (!model.downloadable || !presentation.enabled) return null
    val state = presentation.summary.substringAfter('\n', missingDelimiterValue = "").trim()
    return state.takeUnless { it.isBlank() || it == "Not downloaded" || it == "Downloaded" }
}

private fun LocalModelRuntime.displayLabel(): String = when (this) {
    LocalModelRuntime.APPLE_FOUNDATION_MODELS -> "Foundation Models"
    LocalModelRuntime.GEMINI_NANO -> "AI Core"
    LocalModelRuntime.LITERT_LM -> "LiteRT-LM"
}

private const val LocalModelProgressAnimationDurationMillis = 500

private enum class ModelPanelPage { Collapsed, Transfer, Models }
