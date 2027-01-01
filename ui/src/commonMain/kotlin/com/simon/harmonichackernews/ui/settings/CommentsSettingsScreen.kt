package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.CommentTranslationPreferences
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import com.simon.harmonichackernews.settings.QuoteSpacing
import com.simon.harmonichackernews.settings.QuoteHighlightColor
import com.simon.harmonichackernews.settings.QuoteHighlightStyle

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.settings.CollectedLinksMode
import com.simon.harmonichackernews.settings.UserAvatarOptions

import androidx.compose.runtime.Composable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.Modifier
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.settings.CommentIndicatorThickness
import com.simon.harmonichackernews.settings.CommentDepthPreferences
import org.jetbrains.compose.resources.stringResource
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.CommentBooleanPreference
import com.simon.harmonichackernews.settings.CommentSortingPreference
import com.simon.harmonichackernews.settings.CommentVolumeNavigationMode
import com.simon.harmonichackernews.settings.CommentsProvider
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.SettingsCommentPreviewModel
import kotlinx.coroutines.delay

data class CommentsSettingsUiState(
    val displayStyle: DisplayStyle,
    val textSize: Float,
    val textSizeOffset: Int,
    val minTextSizeOffset: Int,
    val maxTextSizeOffset: Int,
    val collectLinks: Boolean,
    val emphasizeMetadata: Boolean,
    val depthMode: String,
    val depthModeLabel: String,
    val showDividers: Boolean,
    val preferredFont: String,
    val topLevelIndicators: Boolean,
    val showScrollbar: Boolean,
    val animateChanges: Boolean,
    val storyTintEnabled: Boolean,
    val showUpButton: Boolean,
    val headerTint: Boolean,
    val storyPreviewEnabled: Boolean,
    val headerPreviewImage: Boolean,
    val collapseParent: Boolean,
    val collapseTopLevel: Boolean,
    val hideDelayedComments: Boolean,
    val hideDeadComments: Boolean,
    val hideFlaggedComments: Boolean,
    val preloadCommentsSummary: String,
    val swapTap: Boolean,
    val sorting: CommentSortingPreference,
    val provider: CommentsProvider,
    val showNavigationButtons: Boolean,
    val volumeNavigation: CommentVolumeNavigationMode,
    val smoothScroll: Boolean,
    val indicatorThickness: CommentIndicatorThickness = CommentIndicatorThickness.STANDARD,
    val highlightQuotes: Boolean = false,
    val scrollMonoBlocks: Boolean = true,
    val tintMonoBlocks: Boolean = false,
    val quoteHighlightColor: QuoteHighlightColor = QuoteHighlightColor.MATERIAL,
    val quoteSpacing: QuoteSpacing = QuoteSpacing.COMFORTABLE,
    val quoteHighlightStyle: QuoteHighlightStyle = QuoteHighlightStyle.BOTH,
    val quotePadding: Boolean = true,
    val roundedDepthIndicators: Boolean = false,
    val continuousDepthIndicators: Boolean = false,
    val expandedReferenceLinks: Boolean = true,
    val userAvatarsEnabled: Boolean = false,
    val userAvatarOptions: UserAvatarOptions = UserAvatarOptions(),
    val markNewComments: Boolean = true,
    val showNewAccountBadges: Boolean = true,
    val swipeBack: Boolean = false,
    val peekStoryHeader: Boolean = true,
    val spacing: Int = com.simon.harmonichackernews.settings.RowSpacingPreferences.DEFAULT,
    val pureBlackDarkMode: Boolean = false,
    val surfaceEffects: SurfaceEffectPreferences = SurfaceEffectPreferences(),
)

enum class CommentsBooleanSetting(internal val preference: CommentBooleanPreference) {
    HighlightQuotes(CommentBooleanPreference.HIGHLIGHT_QUOTES),
    ScrollMonoBlocks(CommentBooleanPreference.SCROLL_MONO_BLOCKS),
    RoundedDepthIndicators(CommentBooleanPreference.ROUNDED_DEPTH_INDICATORS),
    ContinuousDepthIndicators(CommentBooleanPreference.CONTINUOUS_DEPTH_INDICATORS),
    CollectLinks(CommentBooleanPreference.COLLECT_REFERENCE_LINKS),
    EmphasizeMetadata(CommentBooleanPreference.HIGHLIGHT_METADATA),
    Dividers(CommentBooleanPreference.SHOW_DIVIDERS),
    MarkNewComments(CommentBooleanPreference.MARK_NEW_COMMENTS),
    ShowNewAccountBadges(CommentBooleanPreference.SHOW_NEW_ACCOUNT_BADGES),
    TopLevelIndicators(CommentBooleanPreference.TOP_LEVEL_DEPTH_INDICATOR),
    Scrollbar(CommentBooleanPreference.SHOW_SCROLLBAR),
    AnimateChanges(CommentBooleanPreference.ANIMATE_CHANGES),
    ShowUpButton(CommentBooleanPreference.SHOW_UP_BUTTON),
    PeekStoryHeader(CommentBooleanPreference.PEEK_STORY_HEADER),
    HeaderTint(CommentBooleanPreference.HEADER_TINT),
    HeaderPreviewImage(CommentBooleanPreference.HEADER_PREVIEW_IMAGE),
    CollapseParent(CommentBooleanPreference.COLLAPSE_PARENT),
    CollapseTopLevel(CommentBooleanPreference.COLLAPSE_TOP_LEVEL),
    HideDelayedComments(CommentBooleanPreference.HIDE_DELAYED_COMMENTS),
    HideDeadComments(CommentBooleanPreference.HIDE_DEAD_COMMENTS),
    HideFlaggedComments(CommentBooleanPreference.HIDE_FLAGGED_COMMENTS),
    SwapTap(CommentBooleanPreference.SWAP_LONG_PRESS_TAP),
    SwipeBack(CommentBooleanPreference.SWIPE_BACK),
    NavigationButtons(CommentBooleanPreference.SHOW_NAVIGATION_BUTTONS),
    SmoothScroll(CommentBooleanPreference.SMOOTH_SCROLL),
}

enum class CommentsSettingsDialog { Provider, VolumeNavigation, Preload, HiddenComments }

@Composable
fun CommentsSettingsScreen(
    state: CommentsSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onSpacingRequested: () -> Unit,
    onSurfaceEffectRequested: () -> Unit,
    onDisplayStyleChanged: (DisplayStyle) -> Unit,
    onTextSizeOffsetChanged: (Int) -> Unit,
    onBooleanChanged: (CommentsBooleanSetting, Boolean) -> Unit,
    onDialogRequested: (CommentsSettingsDialog) -> Unit,
    onSortingChanged: (CommentSortingPreference) -> Unit,
    onThreadDepthRequested: () -> Unit,
    onThreadDepthEnabledChanged: (Boolean) -> Unit,
    onQuoteHighlightingRequested: () -> Unit,
    onMonoBlocksRequested: () -> Unit,
    onUserAvatarsRequested: () -> Unit,
    onUserAvatarsEnabledChanged: (Boolean) -> Unit,
    onCollectedLinksModeChanged: (CollectedLinksMode) -> Unit,
    contentVersion: Int = 0,
    volumeNavigationSupported: Boolean = true,
    peekStoryHeaderSupported: Boolean = true,
    swipeBackSupported: Boolean = false,
    twoPane: Boolean = false,
    onTranslationRequested: (() -> Unit)? = null,
    translation: CommentTranslationPreferences = CommentTranslationPreferences(),
    onTranslationEnabledChanged: (Boolean) -> Unit = {},
    focusHideComments: Boolean = LocalSettingsFocusHideComments.current,
) {
    val listState = rememberSettingsListState()
    var previewNewAccount by remember { mutableStateOf(false) }
    LaunchedEffect(previewNewAccount) {
        if (previewNewAccount) {
            delay(5_000)
            previewNewAccount = false
        }
    }
    SettingsPage(
        title = stringResource(Res.string.settings_section_comments),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
        listState = listState,
        focusSetting = if (focusHideComments) "Hide comments" else LocalSettingsFocusSetting.current,
        pinnedContent = {
            val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
            AnimatedContent(
                targetState = state.surfaceEffects,
                transitionSpec = { fadeIn(fade) togetherWith ExitTransition.KeepUntilTransitionsFinished },
                label = "Comment preview material",
            ) { effects ->
                CompositionLocalProvider(LocalHazePreferences provides effects) {
                    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.pageBackground)) {
                        CommentRow(
                            model = SettingsCommentPreviewModel.copy(
                                author = "willow",
                                newAccount = previewNewAccount && state.showNewAccountBadges,
                            ),
                            style = state.toPreviewCommentRowStyle(),
                        )
                    }
                }
            }
        },
    ) {
        settingsCategory("Comments display") {
            row {
                SegmentedSetting(
                    title = "Display style",
                    summary = if (state.pureBlackDarkMode) "Forced to Flat in pure black mode" else null,
                    enabled = !state.pureBlackDarkMode,
                    options = listOf(
                        DisplayStyle.FLAT.storedValue to "Flat",
                        DisplayStyle.STANDARD.storedValue to "Filled",
                        DisplayStyle.RAISED.storedValue to "Raised",
                        DisplayStyle.OUTLINED.storedValue to "Outlined",
                    ),
                    selected = state.displayStyle.storedValue,
                    onSelected = { onDisplayStyleChanged(DisplayStyle.fromStored(it)) },
                )
            }
            row {
                TextSizeSetting(
                    title = "Text size",
                    offset = state.textSizeOffset,
                    minOffset = state.minTextSizeOffset,
                    maxOffset = state.maxTextSizeOffset,
                    onOffsetChanged = onTextSizeOffsetChanged,
                )
            }
            row {
                SegmentedSetting(
                    title = "Link formatting",
                    options = CollectedLinksMode.entries.map { it to it.label },
                    selected = CollectedLinksMode.from(state.collectLinks, state.expandedReferenceLinks),
                    onSelected = onCollectedLinksModeChanged,
                )
            }
            row {
                BooleanRow("Highlight author and time", Res.drawable.ic_dropdown_menu, state.emphasizeMetadata, CommentsBooleanSetting.EmphasizeMetadata, onBooleanChanged)
            }
            row {
                NavigationSwitchSettingRow(
                    title = "User profile images",
                    summary = if (!state.userAvatarsEnabled) "Off" else state.userAvatarOptions.summary,
                    icon = Res.drawable.ic_person,
                    onClick = onUserAvatarsRequested,
                    checked = state.userAvatarsEnabled,
                    onCheckedChange = onUserAvatarsEnabledChanged,
                )
            }
            row {
                NavigationSwitchSettingRow(
                    title = "Thread depth indicators",
                    summary = state.depthModeLabel,
                    icon = Res.drawable.ic_palette,
                    onClick = onThreadDepthRequested,
                    checked = CommentDepthPreferences.shouldShowIndicators(state.depthMode),
                    onCheckedChange = onThreadDepthEnabledChanged,
                )
            }
            row {
                NavigationSwitchSettingRow(
                    title = "Quote highlighting",
                    icon = Res.drawable.ic_format_quote,
                    onClick = onQuoteHighlightingRequested,
                    checked = state.highlightQuotes,
                    onCheckedChange = { onBooleanChanged(CommentsBooleanSetting.HighlightQuotes, it) },
                )
            }
            row {
                NavigationSwitchSettingRow(
                    title = stringResource(Res.string.settings_section_mono_blocks),
                    icon = Res.drawable.ic_code_blocks,
                    onClick = onMonoBlocksRequested,
                    checked = state.scrollMonoBlocks,
                    onCheckedChange = { onBooleanChanged(CommentsBooleanSetting.ScrollMonoBlocks, it) },
                )
            }
            row {
                SettingRow(
                    title = "Spacing",
                    summary = "Vertical spacing and dividers",
                    icon = Res.drawable.ic_format_line_spacing,
                    onClick = onSpacingRequested,
                )
            }
            row {
                BooleanRow(
                    "Mark new comments",
                    Res.drawable.ic_fiber_manual_record,
                    state.markNewComments,
                    CommentsBooleanSetting.MarkNewComments,
                    onBooleanChanged,
                    summary = "Highlights newly added comments",
                )
            }
            row {
                BooleanRow(
                    "New account badges",
                    Res.drawable.ic_label,
                    state.showNewAccountBadges,
                    CommentsBooleanSetting.ShowNewAccountBadges,
                    onChanged = { setting, enabled ->
                        previewNewAccount = enabled
                        onBooleanChanged(setting, enabled)
                    },
                    summary = "Show NEW for the first 14 days",
                )
            }
        }
        item(key = "comments-glass-presets") {
            TextButton(
                onClick = onSurfaceEffectRequested,
                modifier = Modifier.padding(horizontal = HarmonicDimens.settings_list_segment_horizontal_margin),
            ) {
                Text("Glass presets for comments", fontFamily = AppUiFontFamily)
                Icon(painterResource(Res.drawable.ic_chevron_right), contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        settingsCategory("Interactions") {
            if (onTranslationRequested != null) row {
                NavigationSwitchSettingRow(
                    title = "Comment translation",
                    summary = if (translation.enabled) translation.mode.label else "Off",
                    icon = Res.drawable.ic_translate,
                    checked = translation.enabled,
                    onClick = onTranslationRequested,
                    onCheckedChange = onTranslationEnabledChanged,
                )
            }
            row {
                BooleanRow("Hide text of collapsed comments", Res.drawable.ic_comment, state.collapseParent, CommentsBooleanSetting.CollapseParent, onBooleanChanged)
            }
            row {
                BooleanRow("Auto-collapse top level comments", Res.drawable.ic_minimize, state.collapseTopLevel, CommentsBooleanSetting.CollapseTopLevel, onBooleanChanged)
            }
            row(key = HideCommentsSettingsRoute) {
                SettingRow(
                    title = "Hide comments",
                    summary = buildList {
                        if (state.hideFlaggedComments) add("[flagged]")
                        if (state.hideDeadComments) add("[dead]")
                        if (state.hideDelayedComments) add("[delayed]")
                    }.joinToString(", ").ifEmpty { "No placeholders hidden" },
                    icon = Res.drawable.ic_visibility_off,
                    onClick = { onDialogRequested(CommentsSettingsDialog.HiddenComments) },
                )
            }
            row {
                SettingRow(
                    title = "Preload comments from stories screen",
                    summary = state.preloadCommentsSummary,
                    icon = Res.drawable.ic_database,
                    onClick = { onDialogRequested(CommentsSettingsDialog.Preload) },
                )
            }
            row {
                SegmentedSetting(
                    title = "Comment tap action",
                    summary = if (state.swapTap) "Long press: Toggle visibility" else "Long press: Details",
                    options = listOf("visibility" to "Toggle visibility", "details" to "Details"),
                    selected = if (state.swapTap) "details" else "visibility",
                    onSelected = {
                        onBooleanChanged(CommentsBooleanSetting.SwapTap, it == "details")
                    },
                )
            }
            row {
                SegmentedSetting(
                    title = "Comment sorting",
                    options = listOf(
                        CommentSortingPreference.DEFAULT to "Default",
                        CommentSortingPreference.NEWEST_FIRST to "Newest",
                        CommentSortingPreference.OLDEST_FIRST to "Oldest",
                        CommentSortingPreference.REPLY_COUNT to "Reply count",
                    ),
                    optionWeights = mapOf(CommentSortingPreference.REPLY_COUNT to 1.3f),
                    selected = state.sorting,
                    onSelected = onSortingChanged,
                )
            }
            row {
                DialogRow("Comments provider", state.provider.label, Res.drawable.ic_api, CommentsSettingsDialog.Provider, onDialogRequested)
            }
        }
        settingsCategory("Navigation") {
            if (peekStoryHeaderSupported) row {
                BooleanRow(
                    "Peek story header",
                    Res.drawable.ic_arrow_upward,
                    state.peekStoryHeader,
                    CommentsBooleanSetting.PeekStoryHeader,
                    onBooleanChanged,
                    summary = "Show the story title when scrolling up",
                )
            }
            if (swipeBackSupported) row {
                BooleanRow(
                    "Swipe back from comments",
                    Res.drawable.ic_arrow_back,
                    state.swipeBack,
                    CommentsBooleanSetting.SwipeBack,
                    onBooleanChanged,
                    summary = if (twoPane) "Unavailable in two-pane layouts" else "Swipe right to return to the previous screen",
                    enabled = !twoPane,
                )
            }
            row {
                BooleanRow(
                    "Show navigation buttons",
                    Res.drawable.ic_explore,
                    state.showNavigationButtons,
                    CommentsBooleanSetting.NavigationButtons,
                    onBooleanChanged,
                    summary = "Navigate between top level comments",
                )
            }
            if (volumeNavigationSupported) row {
                DialogRow(
                    "Volume buttons for navigation",
                    state.volumeNavigation.label,
                    Res.drawable.ic_swipe_vertical,
                    CommentsSettingsDialog.VolumeNavigation,
                    onDialogRequested,
                )
            }
            row {
                BooleanRow("Show scrollbar", Res.drawable.ic_swipe_vertical, state.showScrollbar, CommentsBooleanSetting.Scrollbar, onBooleanChanged)
            }
            row {
                BooleanRow(
                    "Smooth scroll comments",
                    Res.drawable.ic_comments_animation_navigation,
                    state.smoothScroll,
                    CommentsBooleanSetting.SmoothScroll,
                    onBooleanChanged,
                )
            }
            row {
                BooleanRow("Animate comment expand/collapse", Res.drawable.ic_animation, state.animateChanges, CommentsBooleanSetting.AnimateChanges, onBooleanChanged)
            }
        }
    }
}

@Composable
private fun BooleanRow(
    title: String,
    icon: org.jetbrains.compose.resources.DrawableResource,
    checked: Boolean,
    setting: CommentsBooleanSetting,
    onChanged: (CommentsBooleanSetting, Boolean) -> Unit,
    summary: String? = null,
    enabled: Boolean = true,
) = SwitchSettingRow(
    title = title,
    summary = summary,
    icon = icon,
    checked = checked,
    enabled = enabled,
    onCheckedChange = { onChanged(setting, it) },
)

@Composable
private fun DialogRow(
    title: String,
    summary: String,
    icon: org.jetbrains.compose.resources.DrawableResource,
    dialog: CommentsSettingsDialog,
    onDialogRequested: (CommentsSettingsDialog) -> Unit,
) = SettingRow(
    title = title,
    summary = summary,
    icon = icon,
    onClick = { onDialogRequested(dialog) },
)
