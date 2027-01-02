package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.PostBackgroundStyle

import com.simon.harmonichackernews.settings.ScrollPastAction
import com.simon.harmonichackernews.settings.OpenPostAction
import com.simon.harmonichackernews.settings.StoryReadBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import com.simon.harmonichackernews.ui.content.LocalAnimatePostBackground
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.ui.layout.LookaheadScope
import com.simon.harmonichackernews.ui.content.StoryRowPlacementAnimation
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.testTag
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.StoryBooleanPreference
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowModel

internal const val AutomaticStoryPreviewsTitle = "Load images automatically"

internal fun automaticStoryPreviewsSummary(provider: String) =
    "$provider gets the site name for each thumbnail. Sites can see your IP address when preview images load, even if you never open a story."

data class StoriesSettingsUiState(
    val previewModel: StoryRowModel,
    val previewImageMode: StoryPreviewMode,
    val borderlessLargeImage: Boolean,
    val compact: Boolean,
    val showPreviewText: Boolean,
    val showFavicons: Boolean,
    val showPoints: Boolean,
    val compactPoints: Boolean,
    val includeTopLevelDomain: Boolean,
    val showComments: Boolean,
    val showIndex: Boolean,
    val commentsButtonOnLeft: Boolean,
    val tint: Boolean,
    val displayStyle: String,
    val textSize: Float,
    val textSizeOffset: Int,
    val minTextSizeOffset: Int,
    val maxTextSizeOffset: Int,
    val hotnessEnabled: Boolean,
    val hotnessLabel: String,
    val preferredFont: String,
    val paletteTintConfigKey: String,
    val startingPage: String,
    val alwaysOpenComments: Boolean,
    val pagination: Boolean,
    val readBehavior: StoryReadBehavior = StoryReadBehavior(),
    val faviconProvider: String,
    val swipeToHide: Boolean = false,
    val showDividers: Boolean = false,
    val spacing: Int = com.simon.harmonichackernews.settings.RowSpacingPreferences.DEFAULT,
    val categoryTagLocation: com.simon.harmonichackernews.settings.CategoryTagLocation = com.simon.harmonichackernews.settings.CategoryTagLocation.TITLE,
    val categorizationEnabled: Boolean = false,
    val canEnableCategorization: Boolean = true,
    val categorizationUnavailableReason: String? = null,
    val glassPosts: Boolean = false,
    val backgroundStyle: PostBackgroundStyle = PostBackgroundStyle.Solid,
    val pureBlackDarkMode: Boolean = false,
    val automaticStoryPreviews: Boolean? = null,
)

enum class StoriesBooleanSetting(internal val preference: StoryBooleanPreference) {
    AutomaticStoryPreviews(StoryBooleanPreference.AUTOMATIC_STORY_PREVIEWS),
    BorderlessLargeImage(StoryBooleanPreference.BORDERLESS_LARGE_IMAGE),
    GlassPosts(StoryBooleanPreference.GLASS_POSTS),
    Tint(StoryBooleanPreference.TINT_CARD_USING_PREVIEW),
    Compact(StoryBooleanPreference.COMPACT_VIEW),
    ShowPreviewText(StoryBooleanPreference.SHOW_SUMMARY),
    ShowFavicons(StoryBooleanPreference.SHOW_THUMBNAILS),
    ShowPoints(StoryBooleanPreference.SHOW_POINTS),
    CompactPoints(StoryBooleanPreference.COMPACT_POINTS),
    IncludeTopLevelDomain(StoryBooleanPreference.INCLUDE_TOP_LEVEL_DOMAIN),
    ShowComments(StoryBooleanPreference.SHOW_COMMENTS_COUNT),
    ShowIndex(StoryBooleanPreference.SHOW_INDEX),
    CommentsButtonOnLeft(StoryBooleanPreference.LEFT_ALIGN),
    AlwaysOpenComments(StoryBooleanPreference.ALWAYS_OPEN_COMMENTS),
    Pagination(StoryBooleanPreference.PAGINATION),
    SwipeToHide(StoryBooleanPreference.SWIPE_TO_HIDE),
}

enum class StoriesStringSetting { DisplayStyle, CategoryTagLocation, OpenPost, ScrollPast }

@Composable
fun StoriesSettingsScreen(
    state: StoriesSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onSpacingRequested: () -> Unit,
    onSurfaceEffectRequested: () -> Unit,
    onBooleanChanged: (StoriesBooleanSetting, Boolean) -> Unit,
    onBackgroundStyleChanged: (PostBackgroundStyle) -> Unit,
    onPreviewImageModeChanged: (StoryPreviewMode) -> Unit,
    onStringChanged: (StoriesStringSetting, String) -> Unit,
    onTextSizeOffsetChanged: (Int) -> Unit,
    onResetLayout: () -> Unit,
    onFaviconProviderChanged: (String) -> Unit,
    onHotnessRequested: () -> Unit,
    onManageFrontpages: () -> Unit,
    onPaletteTintRequested: () -> Unit,
    onClickedPostsRequested: () -> Unit,
    onArticleCategoriesRequested: (() -> Unit)? = {},
    onCategorizationEnabledChanged: (Boolean) -> Unit = {},
    contentVersion: Int = 0,
) {
    var readActionDialog by rememberSaveable { mutableStateOf<StoriesStringSetting?>(null) }
    val previewsAllowed = state.automaticStoryPreviews != false
    // Palette settings remain reachable even when story tint is disabled.
    PreloadPalettePreviewResources()
    SettingsPage(
        title = stringResource(Res.string.settings_section_stories),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
        pinnedContent = {
            LookaheadScope {
                val visibility = com.simon.harmonichackernews.ui.content.rememberStorySettingsVisibility(
                    state.previewModel, state.toPreviewStoryRowStyle().copy(showDivider = false))
                val placementAnimation = remember(this) { StoryRowPlacementAnimation(this, visibility) }
                Box(Modifier.fillMaxWidth().testTag("stories-settings-preview")) {
                    // Let lookahead own layout motion; animating the destination dimensions
                    // as well would give text, tags, and images moving targets and extra lag.
                    CompositionLocalProvider(LocalAnimatePostBackground provides true) {
                        StoryRow(model = visibility.rendered.model, style = visibility.rendered.style,
                            placementAnimation = placementAnimation, animateChanges = false)
                    }
                }
            }
        },
    ) {
        settingsCategory("Layout") {
            state.automaticStoryPreviews?.let { enabled ->
                row {
                    BooleanRow(
                        AutomaticStoryPreviewsTitle, Res.drawable.ic_public, enabled,
                        StoriesBooleanSetting.AutomaticStoryPreviews, onBooleanChanged,
                        summary = automaticStoryPreviewsSummary(state.faviconProvider),
                    )
                }
            }
            row {
                SegmentedSetting(
                    title = "Preview image",
                    options = listOf(
                        StoryPreviewMode.OFF to "Off",
                        StoryPreviewMode.SMALL to "Small",
                        StoryPreviewMode.MEDIUM to "Medium",
                        StoryPreviewMode.LARGE to "Large",
                    ),
                    selected = state.previewImageMode,
                    enabled = previewsAllowed,
                    onSelected = onPreviewImageModeChanged,
                )
            }
            row {
                BooleanRow(
                    "Borderless image",
                    Res.drawable.ic_fullscreen,
                    state.borderlessLargeImage,
                    StoriesBooleanSetting.BorderlessLargeImage,
                    onBooleanChanged,
                    enabled = state.previewImageMode == StoryPreviewMode.MEDIUM ||
                        state.previewImageMode == StoryPreviewMode.LARGE,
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
                    title = "Display style",
                    summary = if (state.pureBlackDarkMode) "Forced to Flat in pure black mode" else null,
                    enabled = !state.pureBlackDarkMode,
                    options = listOf(
                        DisplayStyle.FLAT.storedValue to "Flat",
                        DisplayStyle.STANDARD.storedValue to "Filled",
                        DisplayStyle.RAISED.storedValue to "Raised",
                        DisplayStyle.OUTLINED.storedValue to "Outlined",
                    ),
                    selected = state.displayStyle,
                    disabledOptions = if (state.tint) setOf(DisplayStyle.FLAT.storedValue) else emptySet(),
                    onSelected = { onStringChanged(StoriesStringSetting.DisplayStyle, it) },
                )
            }
            row {
                NavigationSwitchSettingRow(
                    title = "Tint",
                    summary = if (state.pureBlackDarkMode) "Forced to Off in pure black mode" else "Uses preview or favicon",
                    switchEnabled = !state.pureBlackDarkMode,
                    icon = Res.drawable.ic_palette,
                    checked = state.tint,
                    onClick = onPaletteTintRequested,
                    onCheckedChange = { onBooleanChanged(StoriesBooleanSetting.Tint, it) },
                )
            }
            row {
                BackgroundStyleSetting(
                    "Background", state.backgroundStyle, state.pureBlackDarkMode,
                    onBackgroundStyleChanged, tint = state.tint, previewImage = state.previewImageMode != StoryPreviewMode.OFF,
                )
            }
            row {
                NavigationSwitchSettingRow(
                    title = "Glass posts",
                    icon = Res.drawable.ic_layers,
                    checked = state.glassPosts,
                    switchEnabled = !state.pureBlackDarkMode,
                    onClick = onSurfaceEffectRequested,
                    onCheckedChange = { onBooleanChanged(StoriesBooleanSetting.GlassPosts, it) },
                )
            }
            if (onArticleCategoriesRequested != null) {
                row {
                    NavigationSwitchSettingRow(
                        title = "Article category tags",
                        summary = state.categorizationUnavailableReason,
                        icon = Res.drawable.ic_label,
                        checked = state.categorizationEnabled,
                        switchEnabled = state.canEnableCategorization || state.categorizationEnabled,
                        onClick = onArticleCategoriesRequested,
                        onCheckedChange = onCategorizationEnabledChanged,
                    )
                }
                row {
                    SegmentedSetting(
                        title = "Category tag location",
                        options = com.simon.harmonichackernews.settings.CategoryTagLocation.entries.map { it to it.label },
                        selected = state.categoryTagLocation,
                        enabled = state.categorizationEnabled,
                        onSelected = { onStringChanged(StoriesStringSetting.CategoryTagLocation, it.storedValue) },
                    )
                }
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
                BooleanRow("Compact layout", Res.drawable.ic_view_agenda, state.compact, StoriesBooleanSetting.Compact, onBooleanChanged, summary = "Hides points, domain and time")
            }
            row {
                BooleanRow("Summary", Res.drawable.ic_subject, state.showPreviewText, StoriesBooleanSetting.ShowPreviewText, onBooleanChanged, enabled = previewsAllowed)
            }
            row {
                BooleanRow("Thumbnails", Res.drawable.ic_public, state.showFavicons, StoriesBooleanSetting.ShowFavicons, onBooleanChanged, enabled = previewsAllowed && !state.compact)
            }
            row {
                BooleanRow("Points", Res.drawable.ic_thumbs_up_down, state.showPoints, StoriesBooleanSetting.ShowPoints, onBooleanChanged, enabled = !state.compact)
            }
            row {
                BooleanRow(
                    "Compact points",
                    Res.drawable.ic_thumb_up,
                    state.compactPoints,
                    StoriesBooleanSetting.CompactPoints,
                    onBooleanChanged,
                    enabled = !state.compact &&
                        state.showPoints &&
                        state.previewImageMode != StoryPreviewMode.MEDIUM,
                )
            }
            row {
                BooleanRow("Include top level domain", Res.drawable.ic_public, state.includeTopLevelDomain, StoriesBooleanSetting.IncludeTopLevelDomain, onBooleanChanged, enabled = !state.compact)
            }
            row {
                BooleanRow("Comment count", Res.drawable.ic_comment, state.showComments, StoriesBooleanSetting.ShowComments, onBooleanChanged, enabled = !state.compact)
            }
            row {
                BooleanRow("Show story indices", Res.drawable.ic_format_list_numbered, state.showIndex, StoriesBooleanSetting.ShowIndex, onBooleanChanged)
            }
            row {
                BooleanRow(
                    "Left align comments button",
                    Res.drawable.ic_pan_tool,
                    state.commentsButtonOnLeft,
                    StoriesBooleanSetting.CommentsButtonOnLeft,
                    onBooleanChanged,
                    enabled = state.previewImageMode != StoryPreviewMode.MEDIUM,
                )
            }
            row {
                SettingRow(
                    title = "Highlight hot stories",
                    summary = state.hotnessLabel,
                    icon = Res.drawable.ic_whatshot,
                    onClick = onHotnessRequested,
                )
            }
            row {
                SettingRow(
                    title = "Reset",
                    icon = Res.drawable.ic_refresh,
                    onClick = onResetLayout,
                )
            }
        }
        settingsCategory("Behavior") {
            row {
                SettingRow(
                    title = "Manage frontpages",
                    summary = "Default: ${state.startingPage}",
                    icon = Res.drawable.ic_library_books,
                    onClick = onManageFrontpages,
                )
            }
            row {
                BooleanRow("Always open comments", Res.drawable.ic_keyboard_double_arrow_right, state.alwaysOpenComments, StoriesBooleanSetting.AlwaysOpenComments, onBooleanChanged, summary = "Clicking a story takes you directly to the comments view")
            }
            row {
                BooleanRow("Use pagination", Res.drawable.ic_swipe_vertical, state.pagination, StoriesBooleanSetting.Pagination, onBooleanChanged, summary = "Load 30 stories at a time")
            }
            row {
                FaviconProviderSetting(
                    selected = state.faviconProvider,
                    enabled = !state.compact && state.showFavicons,
                    onSelected = onFaviconProviderChanged,
                )
            }
        }
        settingsCategory("Read posts") {
            row {
                SettingRow(
                    title = "When I open a post", summary = state.readBehavior.opening.label,
                    icon = Res.drawable.ic_visibility, onClick = { readActionDialog = StoriesStringSetting.OpenPost },
                )
            }
            row {
                SettingRow(
                    title = "When I scroll past a post", summary = state.readBehavior.scrolling.label,
                    icon = Res.drawable.ic_swipe_vertical, onClick = { readActionDialog = StoriesStringSetting.ScrollPast },
                )
            }
            row {
                SettingRow(
                    title = "Grayed-out appearance", summary = "Opacity and background",
                    icon = Res.drawable.ic_palette, onClick = onClickedPostsRequested,
                )
            }
            row {
                BooleanRow("Swipe to hide", Res.drawable.ic_visibility_off, state.swipeToHide,
                    StoriesBooleanSetting.SwipeToHide, onBooleanChanged,
                    summary = "Swipe left or right to hide posts from frontpages.")
            }
        }
    }
    readActionDialog?.let { setting ->
        val opening = setting == StoriesStringSetting.OpenPost
        SingleChoiceDialog(
            title = if (opening) "When I open a post" else "When I scroll past a post",
            options = if (opening) OpenPostAction.entries.map { it.name to it.label }
                else ScrollPastAction.entries.map { it.name to it.label },
            selected = if (opening) state.readBehavior.opening.name else state.readBehavior.scrolling.name,
            onDismiss = { readActionDialog = null },
            onSelected = {
                onStringChanged(setting, it)
                readActionDialog = null
            },
        )
    }
}

@Composable
private fun BooleanRow(
    title: String,
    icon: org.jetbrains.compose.resources.DrawableResource,
    checked: Boolean,
    setting: StoriesBooleanSetting,
    onChanged: (StoriesBooleanSetting, Boolean) -> Unit,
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
