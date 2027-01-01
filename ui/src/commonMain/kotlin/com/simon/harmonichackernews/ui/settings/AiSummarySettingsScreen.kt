package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.stringResource
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.AiSummaryMode
import com.simon.harmonichackernews.settings.GeminiNanoSummaryMode

enum class AiSummarySettingsDialog { BaseUrl, ApiKey, Model, SystemPrompt, DiscussionPrompt }

enum class ModelLookup { Idle, Loading, Failed }

data class AiSummarySettingsUiState(
    val enabled: Boolean,
    val canToggle: Boolean,
    val modelLookup: ModelLookup,
    val localSummarizationSupported: Boolean,
    val mode: AiSummaryMode,
    val baseUrl: String,
    val apiKeyPreview: String,
    val model: String,
    val systemPrompt: String,
    val discussionSystemPrompt: String,
    val streamResponses: Boolean,
    val autoSummarizeArticles: Boolean,
    val enableBoldFormatting: Boolean,
    val showAdditionalInfo: Boolean,
    val geminiNanoSelected: Boolean,
    val geminiNanoSummaryMode: GeminiNanoSummaryMode,
    val setupHint: String? = null,
    val localUnavailableReason: String? = null,
    val cloudAiSupported: Boolean = true,
)

@Composable
fun AiSummarySettingsScreen(
    state: AiSummarySettingsUiState,
    showNavigation: Boolean,
    contentVersion: Int,
    onBack: () -> Unit,
    onEnabledChanged: (Boolean) -> Unit,
    onModeSelected: (AiSummaryMode) -> Unit,
    onGeminiNanoSummaryModeSelected: (GeminiNanoSummaryMode) -> Unit,
    onStreamChanged: (Boolean) -> Unit,
    onAutoSummarizeChanged: (Boolean) -> Unit,
    onEnableBoldFormattingChanged: (Boolean) -> Unit,
    onShowAdditionalInfoChanged: (Boolean) -> Unit,
    onDialogRequested: (AiSummarySettingsDialog) -> Unit,
    localModelsContent: @Composable () -> Unit,
    onArticleCategoriesRequested: (() -> Unit)? = null,
) {
    SettingsPage(
        title = stringResource(Res.string.settings_section_ai_summary),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
    ) {
        item {
            SettingsMainToggle(
                title = "Enable AI features",
                checked = state.enabled,
                enabled = state.canToggle,
                onCheckedChange = onEnabledChanged,
                summary = state.setupHint,
            )
            Text(
                text = if (state.mode == AiSummaryMode.CLOUD) {
                    "Summarize articles and discussions or ask questions. Cloud AI uses OpenRouter for model names and prices."
                } else {
                    "Summarize articles or discussions, or use Ask about an article or comment."
                },
                modifier = Modifier.fillMaxWidth().animateContentSize(tween(215)).padding(horizontal = 24.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = AppUiFontFamily,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        }

        item {
            SettingsCategory("Large language model") {
                state.localUnavailableReason?.let { reason ->
                    Text(
                        text = reason,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontSize = 14.sp,
                    )
                }
                if (!state.cloudAiSupported) {
                    localModelsContent()
                } else if (state.localSummarizationSupported) {
                    SegmentedSetting(
                        options = listOf(
                            AiSummaryMode.LOCAL.storedValue to "Local",
                            AiSummaryMode.CLOUD.storedValue to "Cloud",
                        ),
                        optionIcons = mapOf(
                            AiSummaryMode.LOCAL.storedValue to Res.drawable.ic_smartphone,
                            AiSummaryMode.CLOUD.storedValue to Res.drawable.ic_cloud,
                        ),
                        selected = state.mode.storedValue,
                        onSelected = { onModeSelected(AiSummaryMode.fromStored(it)) },
                    )
                    AiSummaryModeTransition(mode = state.mode) { mode ->
                        if (mode == AiSummaryMode.LOCAL) {
                            Column(Modifier.fillMaxWidth()) {
                                SettingsDivider()
                                localModelsContent()
                            }
                        } else {
                            CloudAiModelSettingsContent(
                                state = state,
                                showTopDivider = true,
                                onDialogRequested = onDialogRequested,
                            )
                        }
                    }
                } else {
                    CloudAiModelSettingsContent(
                        state = state,
                        showTopDivider = false,
                        onDialogRequested = onDialogRequested,
                    )
                }
            }
        }
        if (onArticleCategoriesRequested != null) item {
            SettingsCard(Modifier.padding(top = 16.dp)) {
                ArticleCategoryNavigationSetting(onClick = onArticleCategoriesRequested)
            }
        }
        item {
            SettingsCategory("Summarization") {
                if (state.mode == AiSummaryMode.LOCAL && state.geminiNanoSelected) {
                    SegmentedSetting(
                        title = "Gemini Nano summarizer",
                        summary = when (state.geminiNanoSummaryMode) {
                            GeminiNanoSummaryMode.THREE_BULLETS ->
                                "Built in 3-bullet summarization LoRA"
                            GeminiNanoSummaryMode.SYSTEM_PROMPT ->
                                "System prompt selected below"
                        },
                        options = listOf(
                            GeminiNanoSummaryMode.THREE_BULLETS.storedValue to "3 bullets",
                            GeminiNanoSummaryMode.SYSTEM_PROMPT.storedValue to "System prompt",
                        ),
                        selected = state.geminiNanoSummaryMode.storedValue,
                        onSelected = {
                            onGeminiNanoSummaryModeSelected(GeminiNanoSummaryMode.fromStored(it))
                        },
                    )
                    SettingsDivider()
                }
                val systemPromptEnabled = !(
                    state.mode == AiSummaryMode.LOCAL &&
                        state.geminiNanoSelected &&
                        state.geminiNanoSummaryMode == GeminiNanoSummaryMode.THREE_BULLETS
                    )
                SettingRow(
                    title = "Article summary system prompt",
                    summary = state.systemPrompt,
                    icon = Res.drawable.ic_subject,
                    summaryFontSizeSp = 13f,
                    summaryLineHeightSp = 17f,
                    summaryMaxLines = 10,
                    enabled = systemPromptEnabled,
                    onClick = { onDialogRequested(AiSummarySettingsDialog.SystemPrompt) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Discussion summary system prompt",
                    summary = state.discussionSystemPrompt,
                    icon = Res.drawable.ic_subject,
                    summaryFontSizeSp = 13f,
                    summaryLineHeightSp = 17f,
                    summaryMaxLines = 3,
                    onClick = { onDialogRequested(AiSummarySettingsDialog.DiscussionPrompt) },
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Stream responses",
                    summary = "Show each token as it is generated",
                    icon = Res.drawable.ic_stream,
                    checked = state.streamResponses,
                    onCheckedChange = onStreamChanged,
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Automatically summarize articles",
                    summary = "Start summarizing when an article is opened",
                    icon = Res.drawable.ic_auto_awesome,
                    checked = state.autoSummarizeArticles,
                    onCheckedChange = onAutoSummarizeChanged,
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Enable bold formatting",
                    icon = Res.drawable.ic_format_bold,
                    checked = state.enableBoldFormatting,
                    onCheckedChange = onEnableBoldFormattingChanged,
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Show generation details",
                    icon = Res.drawable.ic_info,
                    checked = state.showAdditionalInfo,
                    onCheckedChange = onShowAdditionalInfoChanged,
                )
            }
        }

    }
}

@Composable
private fun CloudAiModelSettingsContent(
    state: AiSummarySettingsUiState,
    showTopDivider: Boolean,
    onDialogRequested: (AiSummarySettingsDialog) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        if (showTopDivider) SettingsDivider()
        SettingRow(
            title = "Base URL",
            summary = state.baseUrl,
            icon = Res.drawable.ic_link,
            onClick = { onDialogRequested(AiSummarySettingsDialog.BaseUrl) },
        )
        SettingsDivider()
        SettingRow(
            title = "API Key",
            summary = state.apiKeyPreview,
            icon = Res.drawable.ic_key,
            onClick = { onDialogRequested(AiSummarySettingsDialog.ApiKey) },
        )
        SettingsDivider()
        val cloudEnabled = state.enabled && state.mode == AiSummaryMode.CLOUD
        val loading = cloudEnabled && state.modelLookup == ModelLookup.Loading
        val failed = cloudEnabled && state.modelLookup == ModelLookup.Failed && state.model.isBlank()
        Column(Modifier.fillMaxWidth().animateContentSize(tween(185))) {
            SettingRow(
                title = "Model",
                summary = when {
                    state.model.isNotBlank() -> state.model
                    !cloudEnabled -> "Enable cloud AI to load models"
                    loading -> "Loading models from OpenRouter…"
                    failed -> "Couldn’t load models. Tap to retry or enter a model ID."
                    else -> "Choose a model or enter a model ID"
                },
                icon = Res.drawable.ic_hard_drive,
                enabled = cloudEnabled,
                summaryColor = if (failed) MaterialTheme.colorScheme.error else null,
                trailing = if (loading) {
                    { HarmonicLoadingIndicator(Modifier.size(28.dp)) }
                } else null,
                onClick = if (loading) null else { { onDialogRequested(AiSummarySettingsDialog.Model) } },
            )
        }
    }
}
