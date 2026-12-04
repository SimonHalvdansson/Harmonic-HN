package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simon.harmonichackernews.categorization.ArticleCategorySettings
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.*
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

@Composable
fun SurfaceEffectSettingsRoute(
    repository: AppSettingsRepository,
    categorySettings: ArticleCategorySettings?,
    onBack: () -> Unit,
) {
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val effects = settings.surfaceEffects
    val initialSurface = when (LocalSettingsParentSection.current) {
        SettingsSection.Comments -> GlassSurface.Comments
        SettingsSection.HeaderDisplay -> GlassSurface.Header
        else -> GlassSurface.Posts
    }
    var previewSurface by rememberSaveable { mutableStateOf(initialSurface) }
    val categories = categorySettings?.updates?.collectAsStateWithLifecycle(initialValue = categorySettings.snapshot())?.value
    val sampleTag = categories.previewTags().let { tags -> tags.firstOrNull { it.id == "history" } ?: tags.firstOrNull() }
    val preview = SurfacePreviewState(previewSurface, settings.story, settings.comments, settings.general.bookmarksEnabled, effects, sampleTag)
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var editing by rememberSaveable { mutableStateOf<GlassSurface?>(null) }
    val backdrop = currentSharedHazeState() ?: rememberSettingsBackdrop(SettingsSection.SurfaceEffect)
    var resetButtonHeight by remember { mutableStateOf(56.dp) }
    Box(Modifier.fillMaxSize()) {
        SettingsPage(
            title = stringResource(Res.string.settings_section_surface_effect),
            showNavigation = true,
            onBack = onBack,
            contentVersion = settings.hashCode(),
            backdrop = backdrop,
            extraBottomPadding = resetButtonHeight + 16.dp,
            pinnedContent = {
                SurfaceEffectPreview(preview) { previewSurface = it }
            },
            topOverlay = {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = resetButtonHeight + 28.dp))
                }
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
                        NavigationSwitchSettingRow(
                            title = surface.label,
                            summary = if (effects.forcedFlat(surface)) "Off in pure black mode" else effects.glass.preset(surface).name,
                            enabled = !effects.forcedFlat(surface),
                            icon = when (surface) {
                                GlassSurface.Dialogs -> Res.drawable.ic_web_asset
                                GlassSurface.Buttons -> Res.drawable.ic_arrow_back
                                GlassSurface.Posts -> Res.drawable.ic_newspaper
                                GlassSurface.Header -> Res.drawable.ic_title
                                GlassSurface.Comments -> Res.drawable.ic_forum
                                GlassSurface.Menus -> Res.drawable.ic_more_vert
                            },
                            checked = effects.modeFor(surface) == SurfaceEffectMode.Glass,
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
                )
            }
        }
        SettingsResetButton(
            description = "Reset surface effects",
            hazeState = backdrop,
            onHeightChanged = { resetButtonHeight = it },
            onReset = {
                repository.resetSurfaceEffects()
                scope.launch {
                    snackbar.currentSnackbarData?.dismiss()
                    snackbar.showSnackbar("Surface defaults restored")
                }
            },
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
