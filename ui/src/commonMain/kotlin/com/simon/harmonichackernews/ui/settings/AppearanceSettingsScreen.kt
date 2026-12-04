package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.ExtraSidePadding
import androidx.compose.foundation.layout.*
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.ui.common.TextButton
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_view_agenda
import com.simon.harmonichackernews.resources.ic_design_services
import com.simon.harmonichackernews.resources.ic_font_download
import com.simon.harmonichackernews.resources.ic_layers
import com.simon.harmonichackernews.resources.ic_open_in_new
import com.simon.harmonichackernews.resources.ic_palette
import com.simon.harmonichackernews.resources.ic_style
import com.simon.harmonichackernews.resources.ic_visibility
import com.simon.harmonichackernews.resources.settings_section_appearance
import com.simon.harmonichackernews.settings.AppearanceBooleanPreference
import com.simon.harmonichackernews.settings.StoryListSelector
import com.simon.harmonichackernews.settings.SurfaceEffectMode

data class AppearanceSettingsUiState(
    val themeLabel: String,
    val fontLabel: String,
    val paletteTintSummary: String,
    val paletteTintEnabled: Boolean,
    val showTransparentStatusBar: Boolean,
    val transparentStatusBar: Boolean,
    val compactHeader: Boolean,
    val showExtraSidePadding: Boolean = false,
    val extraSidePadding: ExtraSidePadding = ExtraSidePadding.Standard,
    val storyListSelector: StoryListSelector = StoryListSelector.DROPDOWN,
    val surfaceEffectMode: SurfaceEffectMode = SurfaceEffectMode.Frosted,
)

enum class AppearanceBooleanSetting(internal val preference: AppearanceBooleanPreference) {
    SpecialNighttime(AppearanceBooleanPreference.SPECIAL_NIGHTTIME),
    TransparentStatusBar(AppearanceBooleanPreference.TRANSPARENT_STATUS_BAR),
    CompactHeader(AppearanceBooleanPreference.COMPACT_HEADER),
}

@Composable
fun AppearanceSettingsScreen(
    state: AppearanceSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onNavigate: (SettingsSection) -> Unit,
    onBooleanChanged: (AppearanceBooleanSetting, Boolean) -> Unit,
    onStyleRequested: () -> Unit,
    contentVersion: Int = 0,
    onExtraSidePaddingChanged: (ExtraSidePadding) -> Unit = {},
) {
    if (state.paletteTintEnabled) PreloadPalettePreviewResources()
    SettingsPage(
        title = stringResource(Res.string.settings_section_appearance),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
    ) {
        item {
            SettingsCategory("Colors") {
                SettingRow(
                    title = "Color scheme",
                    summary = state.themeLabel,
                    icon = Res.drawable.ic_style,
                    onClick = { onNavigate(SettingsSection.Theme) },
                )
            }
        }
        item {
            SettingsCategory("Visual") {
                SettingRow(
                    title = "Font",
                    summary = state.fontLabel,
                    icon = Res.drawable.ic_font_download,
                    onClick = { onNavigate(SettingsSection.Font) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Palette tint",
                    summary = state.paletteTintSummary,
                    icon = Res.drawable.ic_palette,
                    enabled = state.paletteTintEnabled,
                    onClick = { onNavigate(SettingsSection.PaletteTint) },
                )
                if (state.showTransparentStatusBar) {
                    SettingsDivider()
                    SwitchSettingRow(
                        title = "Transparent status bar",
                        icon = Res.drawable.ic_visibility,
                        checked = state.transparentStatusBar,
                        onCheckedChange = {
                            onBooleanChanged(AppearanceBooleanSetting.TransparentStatusBar, it)
                        },
                    )
                }
                SettingsDivider()
                SettingRow(
                    title = "Stories header",
                    summary = "Selector, compactness",
                    icon = Res.drawable.ic_view_agenda,
                    onClick = { onNavigate(SettingsSection.StoriesHeader) },
                )
                SettingsDivider()
                SettingRow(
                    title = stringResource(SettingsSection.SurfaceEffect.titleResource),
                    summary = "${state.surfaceEffectMode.displayLabel} base · Glass presets and tints",
                    icon = Res.drawable.ic_layers,
                    onClick = { onNavigate(SettingsSection.SurfaceEffect) },
                )
            }
        }
        if (state.showExtraSidePadding) {
            item {
                SettingsCategory("Two panes") {
                    SegmentedSetting(
                        title = "Extra side padding",
                        options = listOf(
                            ExtraSidePadding.None to "None",
                            ExtraSidePadding.Small to "Small",
                            ExtraSidePadding.Standard to "Standard",
                        ),
                        selected = state.extraSidePadding,
                        onSelected = onExtraSidePaddingChanged,
                    )
                }
            }
        }
        item {
            Column {
                SettingsCategoryHeading("Other")
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    AppearanceShortcut("Preset", Res.drawable.ic_design_services, onStyleRequested)
                    AppearanceShortcut("Stories settings", Res.drawable.ic_open_in_new) { onNavigate(SettingsSection.Stories) }
                    AppearanceShortcut("Comments settings", Res.drawable.ic_open_in_new) { onNavigate(SettingsSection.Comments) }
                    AppearanceShortcut("Post header settings", Res.drawable.ic_open_in_new) { onNavigate(SettingsSection.HeaderDisplay) }
                }
            }
        }
    }
}

@Composable
private fun AppearanceShortcut(title: String, icon: DrawableResource, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.settingsSearchTarget(title)) {
        Icon(painterResource(icon), null, Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(title)
    }
}
