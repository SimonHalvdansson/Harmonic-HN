package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_animation
import com.simon.harmonichackernews.resources.ic_view_agenda
import com.simon.harmonichackernews.resources.ic_design_services
import com.simon.harmonichackernews.resources.ic_font_download
import com.simon.harmonichackernews.resources.ic_layers
import com.simon.harmonichackernews.resources.ic_chevron_right
import com.simon.harmonichackernews.resources.ic_palette
import com.simon.harmonichackernews.resources.ic_style
import com.simon.harmonichackernews.resources.settings_section_appearance
import com.simon.harmonichackernews.settings.ExtraSidePadding
import com.simon.harmonichackernews.settings.AppearanceBooleanPreference
import com.simon.harmonichackernews.settings.StoryListSelector
import com.simon.harmonichackernews.settings.StoryOpeningMode
import com.simon.harmonichackernews.settings.SurfaceEffectMode

data class AppearanceSettingsUiState(
    val styleLabel: String,
    val themeLabel: String,
    val fontLabel: String,
    val paletteTintSummary: String,
    val paletteTintEnabled: Boolean,
    val compactHeader: Boolean,
    val showExtraSidePadding: Boolean = false,
    val extraSidePadding: ExtraSidePadding = ExtraSidePadding.Standard,
    val storyListSelector: StoryListSelector = StoryListSelector.DROPDOWN,
    val surfaceEffectMode: SurfaceEffectMode = SurfaceEffectMode.Frosted,
    val storyOpeningMode: StoryOpeningMode = StoryOpeningMode.Default,
)

enum class AppearanceBooleanSetting(internal val preference: AppearanceBooleanPreference) {
    SpecialNighttime(AppearanceBooleanPreference.SPECIAL_NIGHTTIME),
    CompactHeader(AppearanceBooleanPreference.COMPACT_HEADER),
}

@Composable
fun AppearanceSettingsScreen(
    state: AppearanceSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onNavigate: (SettingsSection) -> Unit,
    onStyleRequested: () -> Unit,
    contentVersion: Int = 0,
    onExtraSidePaddingChanged: (ExtraSidePadding) -> Unit = {},
    onStoryOpeningRequested: () -> Unit,
) {
    if (state.paletteTintEnabled) PreloadPalettePreviewResources()
    SettingsPage(
        title = stringResource(Res.string.settings_section_appearance),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
    ) {
        item {
            SettingsCard(Modifier.padding(top = 8.dp)) {
                SettingRow(
                    title = "Choose your style",
                    summary = state.styleLabel,
                    icon = Res.drawable.ic_design_services,
                    onClick = onStyleRequested,
                )
            }
        }
        item {
            SettingsCategory("Colors and type") {
                SettingRow(
                    title = "Color scheme",
                    summary = state.themeLabel,
                    icon = Res.drawable.ic_style,
                    onClick = { onNavigate(SettingsSection.Theme) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Palette tint",
                    summary = state.paletteTintSummary,
                    icon = Res.drawable.ic_palette,
                    enabled = state.paletteTintEnabled,
                    onClick = { onNavigate(SettingsSection.PaletteTint) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Font",
                    summary = state.fontLabel,
                    icon = Res.drawable.ic_font_download,
                    onClick = { onNavigate(SettingsSection.Font) },
                )
            }
        }
        item {
            SettingsCategory("Layout and surfaces") {
                SettingRow(
                    title = "Stories header",
                    summary = "Selector, compactness",
                    icon = Res.drawable.ic_view_agenda,
                    onClick = { onNavigate(SettingsSection.StoriesHeader) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Story opening",
                    summary = state.storyOpeningMode.label,
                    icon = Res.drawable.ic_animation,
                    onClick = onStoryOpeningRequested,
                )
                SettingsDivider()
                SettingRow(
                    title = stringResource(SettingsSection.SurfaceEffect.titleResource),
                    summary = "${state.surfaceEffectMode.displayLabel} base · Glass presets and tints",
                    icon = Res.drawable.ic_layers,
                    onClick = { onNavigate(SettingsSection.SurfaceEffect) },
                )
                if (state.showExtraSidePadding) {
                    SettingsDivider()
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
            SettingsCategory("Related settings") {
                RelatedSettingRow(SettingsSection.Stories, onNavigate)
                SettingsDivider()
                RelatedSettingRow(SettingsSection.Comments, onNavigate)
                SettingsDivider()
                RelatedSettingRow(SettingsSection.HeaderDisplay, onNavigate)
            }
        }
    }
}

@Composable
private fun RelatedSettingRow(section: SettingsSection, onNavigate: (SettingsSection) -> Unit) {
    SettingRow(
        title = stringResource(section.titleResource),
        icon = null,
        onClick = { onNavigate(section) },
        trailing = {
            Icon(
                painter = painterResource(Res.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}
