package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simon.harmonichackernews.categorization.ArticleCategorySettings
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.*
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import org.jetbrains.compose.resources.stringResource

@Composable
fun SurfaceEffectSettingsRoute(
    repository: AppSettingsRepository,
    categorySettings: ArticleCategorySettings?,
    onBack: () -> Unit,
) {
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val effects = settings.surfaceEffects
    val parent = LocalSettingsParentSection.current
    val focus = LocalSettingsFocusSetting.current
        ?: GlassSurface.Comments.label.takeIf { parent == SettingsSection.Comments }
    val initialSurface = GlassSurface.entries.firstOrNull { it.label == focus } ?: when (parent) {
        SettingsSection.HeaderDisplay -> GlassSurface.Header
        else -> GlassSurface.Posts
    }
    var previewSurface by rememberSaveable { mutableStateOf(initialSurface) }
    val categories = categorySettings?.updates?.collectAsStateWithLifecycle(initialValue = categorySettings.snapshot())?.value
    val sampleTag = categories.previewTags().let { tags -> tags.firstOrNull { it.id == "history" } ?: tags.firstOrNull() }
    val preview = SurfacePreviewState(previewSurface, settings.story, settings.comments, settings.general.bookmarksEnabled, effects, sampleTag)
    var editing by rememberSaveable { mutableStateOf<GlassSurface?>(null) }
    val backdrop = currentSharedHazeState() ?: rememberSettingsBackdrop(SettingsSection.SurfaceEffect)
    var resetButtonHeight by remember { mutableStateOf(56.dp) }
    Box(Modifier.fillMaxSize()) {
        SettingsPage(
            title = stringResource(Res.string.settings_section_surface_effect),
            showNavigation = true,
            onBack = onBack,
            contentVersion = settings.hashCode(),
            focusSetting = focus,
            backdrop = backdrop,
            extraBottomPadding = resetButtonHeight + 16.dp,
            pinnedContent = {
                SurfaceEffectPreview(preview) { previewSurface = it }
            },
        ) {
            item {
                SettingsCard(Modifier.padding(top = 8.dp)) {
                    SurfaceEffectSelector(effects.mode, repository::setSurfaceEffectMode)
                }
            }
            settingsCategory("Glass presets") {
                GlassSurface.entries.forEach { surface ->
                    row {
                        val enabled = effects.modeFor(surface) == SurfaceEffectMode.Glass
                        val preset = effects.glass.preset(surface).name
                        NavigationSwitchSettingRow(
                            title = surface.label,
                            summary = when {
                                effects.forcedFlat(surface) -> "Off in pure black mode"
                                surface != GlassSurface.Comments -> preset
                                enabled -> "$preset · Subtle tint on comment cards"
                                else -> "Add a subtle tint to comment cards"
                            },
                            enabled = !effects.forcedFlat(surface),
                            icon = when (surface) {
                                GlassSurface.Dialogs -> Res.drawable.ic_web_asset
                                GlassSurface.FloatingButtons -> Res.drawable.ic_arrow_upward
                                GlassSurface.Buttons -> Res.drawable.ic_comment
                                GlassSurface.Posts -> Res.drawable.ic_newspaper
                                GlassSurface.Header -> Res.drawable.ic_title
                                GlassSurface.Comments -> Res.drawable.ic_forum
                                GlassSurface.Menus -> Res.drawable.ic_more_vert
                            },
                            checked = enabled,
                            onClick = {
                                previewSurface = surface
                                editing = surface
                            },
                            onCheckedChange = {
                                previewSurface = surface
                                repository.setGlassEnabled(surface, it)
                            },
                        )
                    }
                }
            }
            item {
                BackgroundStyleSettings(
                    settings,
                    onPostSelected = {
                        previewSurface = GlassSurface.Posts
                        repository.setPostBackgroundStyle(it)
                    },
                    onHeaderSelected = {
                        previewSurface = GlassSurface.Header
                        repository.setHeaderBackgroundStyle(it)
                    },
                    onPostBlurRadiusChanged = {
                        previewSurface = GlassSurface.Posts
                        repository.setPostBlurRadius(it)
                    },
                    onHeaderBlurRadiusChanged = {
                        previewSurface = GlassSurface.Header
                        repository.setHeaderBlurRadius(it)
                    },
                )
            }
        }
        SettingsResetButton(
            description = "Reset surface effects",
            hazeState = backdrop,
            onHeightChanged = { resetButtonHeight = it },
            onReset = repository::resetSurfaceEffects,
        )
    }
    editing?.let { surface ->
        SurfacePresetSheet(
            preview.copy(surface = surface),
            onDismiss = { editing = null },
            onDefault = { repository.resetGlassPreset(surface) },
            onSelect = { repository.setGlassPresetAndEnable(surface, it) },
        )
    }
}
