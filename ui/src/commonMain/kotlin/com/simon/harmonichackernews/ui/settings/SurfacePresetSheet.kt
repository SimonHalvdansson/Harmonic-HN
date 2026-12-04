package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.settings.GlassPreset
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.ui.common.DialogScrimColor
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_refresh
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SurfacePresetSheet(
    preview: SurfacePreviewState,
    onDismiss: () -> Unit,
    onDefault: () -> Unit,
    onSelect: (GlassPreset) -> Unit,
) {
    val surface = preview.surface
    val effects = preview.effects
    val enabled = effects.modeFor(surface) == SurfaceEffectMode.Glass
    val title = remember(surface) {
        if (enabled) "${surface.label} preset" else "Enable glass for ${surface.label.lowercase()}"
    }
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }

    fun finish(change: () -> Unit) {
        if (closing) return
        closing = true
        change()
        scope.launch {
            try {
                sheet.hide()
            } finally {
                if (!sheet.isVisible) onDismiss() else closing = false
            }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, scrimColor = DialogScrimColor) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(if (LocalDensity.current.fontScale > 1.4f) 224.dp else 150.dp),
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    title,
                    Modifier.padding(bottom = 4.dp).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall, fontFamily = AppUiFontFamily,
                )
            }
            items(GlassPreset.entries, key = { it.name }) { preset ->
                val candidate = remember(preview, preset) {
                    val glass = effects.glass.copy(
                        enabled = effects.glass.enabled + (surface to true),
                        presets = effects.glass.presets + (surface to preset),
                    )
                    preview.copy(effects = effects.copy(glass = glass))
                }
                PresetOption(candidate, preset, selected = enabled && effects.glass.preset(surface) == preset) {
                    finish { onSelect(preset) }
                }
            }
        }
        FilledTonalButton(
            shapes = ButtonDefaults.shapes(),
            onClick = { finish(onDefault) },
            modifier = Modifier.align(Alignment.End).padding(end = 16.dp, bottom = 8.dp),
        ) {
            Icon(painterResource(Res.drawable.ic_refresh), null, Modifier.size(ButtonDefaults.IconSize))
            Spacer(Modifier.width(ButtonDefaults.IconSpacing))
            Text("Default")
        }
    }
}

@Composable
private fun PresetOption(preview: SurfacePreviewState, preset: GlassPreset, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.large
    Box(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainerLow)
            .border(if (selected) 2.dp else 1.dp, if (selected) colors.primary else colors.outlineVariant, shape),
    ) {
        // A sample is an illustration. The overlay owns touch, keyboard and accessibility selection.
        Column(
            Modifier.clearAndSetSemantics { }
                .focusProperties { onEnter = { cancelFocusChange() } }.focusGroup().padding(8.dp),
        ) {
            BoxWithConstraints(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.pageBackground)
                    .heightIn(min = 82.dp).padding(4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val density = LocalDensity.current
                val width = when (preview.surface) {
                    GlassSurface.Dialogs -> 276.dp
                    GlassSurface.Menus -> 216.dp
                    else -> 330.dp
                }
                val scale = (maxWidth / width).coerceAtMost(1f)
                val miniature = remember(density, scale) { Density(density.density * scale, density.fontScale) }
                CompositionLocalProvider(LocalDensity provides miniature) { SurfaceSample(preview) }
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                    Text(preset.description, fontFamily = AppUiFontFamily,
                        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                RadioButton(selected = selected, onClick = null, modifier = Modifier.size(20.dp))
            }
        }
        Box(Modifier.matchParentSize().selectable(selected, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "${preset.name}, ${preset.description}" })
    }
}

private val GlassPreset.description: String get() = when (this) {
    GlassPreset.Clear -> "Light tint"
    GlassPreset.Ripple -> "Wavy edges"
    GlassPreset.Prism -> "Bright refraction"
    GlassPreset.Satin -> "Matte finish"
    GlassPreset.Frost -> "Soft blur"
    GlassPreset.Milk -> "Dense tint"
}
