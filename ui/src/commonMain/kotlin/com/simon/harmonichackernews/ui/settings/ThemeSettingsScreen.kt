package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.ui.theme.themeBackground
import androidx.compose.ui.draw.drawBehind

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.AppearancePreferences
import com.simon.harmonichackernews.settings.ColorSchemeSelection
import com.simon.harmonichackernews.settings.ColorSchemeStyle
import com.simon.harmonichackernews.settings.ColorSchemePreferences
import com.simon.harmonichackernews.settings.ThemeSelectionPolicy
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.ui.comments.CommentNavigationButtons
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.CommentRowStyle
import com.simon.harmonichackernews.ui.content.SettingsCommentPreviewModel
import com.simon.harmonichackernews.ui.content.SettingsStoryPreviewModel
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowModel
import com.simon.harmonichackernews.ui.content.StoryRowStyle
import com.simon.harmonichackernews.ui.content.rememberPainterPaletteTint
import com.simon.harmonichackernews.ui.theme.*
import org.jetbrains.compose.resources.painterResource

data class ThemeSettingsUiState(
    val followSystem: Boolean,
    val manualDark: Boolean,
    val schemes: ColorSchemeSelection,
    val activeDark: Boolean,
    val specialNighttime: Boolean,
    val dynamicColorAvailable: Boolean,
)

fun themeSettingsSummary(appearance: AppearancePreferences): String {
    if (!appearance.followSystem && appearance.manualDark && appearance.colorSchemes.pureBlackDarkMode) {
        return "Black"
    }
    val scheme = ColorSchemeCatalog.label(appearance.colorSchemes.light)
    val mode = if (appearance.followSystem) "System" else if (appearance.manualDark) "Dark" else "Light"
    return "$mode · $scheme"
}

@Composable
fun ThemeSettingsScreen(
    state: ThemeSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onFollowSystemChanged: (Boolean) -> Unit,
    onManualDarkChanged: (Boolean) -> Unit,
    onColorSchemeSelected: (String) -> Unit,
    onColorStyleSelected: (ColorSchemeStyle) -> Unit,
    onNighttimeColorSchemeSelected: (String) -> Unit,
    onNighttimeColorStyleSelected: (ColorSchemeStyle) -> Unit,
    onSpecialNighttimeChanged: (Boolean) -> Unit,
    nighttimeRangeSetting: @Composable (enabled: Boolean) -> Unit,
    resolvePreviewScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
    previewStyle: StoryRowStyle,
    commentPreviewStyle: CommentRowStyle,
    contentVersion: Int = 0,
    onPureBlackTintSelected: (String, Boolean) -> Unit,
    onPureBlackDarkModeChanged: (Boolean) -> Unit = {},
    onNighttimePureBlackDarkModeChanged: (Boolean) -> Unit = {},
) {
    SettingsPage(
        title = "Color scheme",
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
        pinnedContent = { ThemeLivePreview(state, previewStyle, commentPreviewStyle, resolvePreviewScheme) },
    ) {
        item {
            SettingsCategory("Appearance") {
                SegmentedSetting(
                    options = listOf("light" to "Light", "system" to "System", "dark" to "Dark"),
                    optionIcons = mapOf("light" to Res.drawable.ic_light_mode,
                        "system" to Res.drawable.ic_routine, "dark" to Res.drawable.ic_dark_mode),
                    buttonHeight = 48.dp,
                    optionWeights = mapOf("light" to 3f, "system" to 4f, "dark" to 3f),
                    selected = if (state.followSystem) "system" else if (state.manualDark) "dark" else "light",
                    onSelected = { mode ->
                        if (mode == "system") onFollowSystemChanged(true) else {
                            onManualDarkChanged(mode == "dark")
                            onFollowSystemChanged(false)
                        }
                    },
                )
            }
        }
        item(key = "color-scheme-picker") {
            SettingsCategory("Color scheme") {
                ColorSchemePicker(
                    selected = state.schemes.light,
                    enabled = !state.schemes.pureBlackDarkMode || state.followSystem || !state.manualDark,
                    dynamicColorAvailable = state.dynamicColorAvailable,
                    dark = state.activeDark && !state.schemes.pureBlackDarkMode,
                    style = state.schemes.lightStyle,
                    tag = "Color scheme",
                    resolveScheme = resolvePreviewScheme,
                    onSelected = onColorSchemeSelected,
                    onStyleSelected = onColorStyleSelected,
                )
                PureBlackSetting("Color scheme", state.schemes.pureBlackDarkMode, state.followSystem || state.manualDark,
                    onPureBlackDarkModeChanged)
                PureBlackTintSetting(
                    tint = state.schemes.pureBlackTint,
                    enabled = state.schemes.pureBlackDarkMode && (state.followSystem || state.manualDark),
                    dynamicColorAvailable = state.dynamicColorAvailable,
                    resolveScheme = resolvePreviewScheme,
                    onSelected = { onPureBlackTintSelected(it, false) },
                )
            }
        }
        item {
            SettingsCategory("Night schedule") {
                SwitchSettingRow(
                    title = "Use a nighttime color scheme",
                    summary = "Temporarily use a dark color scheme on a schedule",
                    icon = Res.drawable.ic_nights_stay,
                    checked = state.specialNighttime,
                    onCheckedChange = onSpecialNighttimeChanged,
                )
                SettingsDivider()
                nighttimeRangeSetting(state.specialNighttime)
                SettingsDivider()
                ColorSchemePicker(
                    selected = state.schemes.nighttime,
                    enabled = state.specialNighttime && !state.schemes.nighttimePureBlackDarkMode,
                    dynamicColorAvailable = state.dynamicColorAvailable,
                    dark = true,
                    style = state.schemes.nighttimeStyle,
                    tag = "Nighttime color scheme",
                    resolveScheme = resolvePreviewScheme,
                    onSelected = onNighttimeColorSchemeSelected,
                    onStyleSelected = onNighttimeColorStyleSelected,
                )
                PureBlackSetting(
                    tag = "Nighttime color scheme",
                    checked = state.schemes.nighttimePureBlackDarkMode,
                    enabled = state.specialNighttime && (state.followSystem || state.manualDark),
                    onCheckedChange = onNighttimePureBlackDarkModeChanged,
                    title = "Pure black",
                    summary = null,
                )
                PureBlackTintSetting(
                    tint = state.schemes.nighttimePureBlackTint,
                    enabled = state.specialNighttime && state.schemes.nighttimePureBlackDarkMode &&
                        (state.followSystem || state.manualDark),
                    dynamicColorAvailable = state.dynamicColorAvailable,
                    resolveScheme = resolvePreviewScheme,
                    onSelected = { onPureBlackTintSelected(it, true) },
                )
            }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun PureBlackSetting(
    tag: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String = "Pure black dark mode",
    summary: String? = "Overrides dark mode to pure black",
) {
    Column(Modifier.testTag("$tag pure black")) {
        SettingsDivider()
        SwitchSettingRow(
            title = title,
            summary = summary,
            icon = Res.drawable.ic_dark_mode,
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}

@Composable
private fun PureBlackTintSetting(
    tint: String,
    enabled: Boolean,
    dynamicColorAvailable: Boolean,
    resolveScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
    onSelected: (String) -> Unit,
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    val title = "Pure black tint"
    SettingsDivider()
    SettingRow(
        title = title,
        summary = ColorSchemeCatalog.tintOptions.first { it.value == tint }.label,
        icon = Res.drawable.ic_palette,
        enabled = enabled,
        onClick = { showDialog = true },
    )
    if (showDialog && enabled) {
        SettingsAlertDialog(
            onDismissRequest = { showDialog = false },
            title = { SettingsDialogTitle(title) },
            edgeToEdgeContent = true,
            scrollableContent = true,
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    ColorSchemeGrid(
                        selected = tint, enabled = true, dynamicColorAvailable = dynamicColorAvailable,
                        dark = true, style = ColorSchemeStyle.NeutralSurfaces, tag = title,
                        resolveScheme = { id, _, _ -> HarmonicThemeCatalog.pureBlack(id, resolveScheme) },
                        choices = ColorSchemeCatalog.tintOptions,
                        onSelected = {
                            showDialog = false
                            onSelected(it)
                        },
                    )
                }
            },
            confirmButton = { SettingsDialogTextButton(onClick = { showDialog = false }) { Text("Cancel") } },
        )
    }
}

private val ColorSchemeSwatchWidth = 66.dp

/** Minimize the difference between full and final rows without adding or removing a row. */
internal fun balancedSwatchesPerRow(itemCount: Int, capacity: Int): Int {
    if (itemCount == 0) return 1
    val rows = (itemCount - 1) / capacity.coerceAtLeast(1) + 1
    return (itemCount - 1) / rows + 1
}

@Composable
private fun ColorSchemePicker(
    selected: String,
    enabled: Boolean,
    dynamicColorAvailable: Boolean,
    dark: Boolean,
    style: ColorSchemeStyle,
    tag: String,
    resolveScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
    onSelected: (String) -> Unit,
    onStyleSelected: (ColorSchemeStyle) -> Unit,
) {
    val colors = HarmonicTheme.colors
    ColorSchemeGrid(
        selected, enabled, dynamicColorAvailable, dark, style, tag, resolveScheme, onSelected,
        modifier = Modifier.themeBackground { settingsCardBackground },
    )
    Box(Modifier.testTag("$tag style")) {
        SegmentedSetting(
            title = "Style",
            options = listOf(ColorSchemeStyle.NeutralSurfaces to "Neutral",
                ColorSchemeStyle.Balanced to "Balanced", ColorSchemeStyle.Vibrant to "Vibrant"),
            selected = style,
            enabled = enabled && ColorSchemePreferences.supportsStyle(selected),
            optionContent = { value, checked ->
                Text(
                    when (value) {
                        ColorSchemeStyle.NeutralSurfaces -> "Neutral"
                        ColorSchemeStyle.Balanced -> "Balanced"
                        ColorSchemeStyle.Vibrant -> "Vibrant"
                    },
                    modifier = Modifier.padding(horizontal = 8.dp),
                    color = { if (checked) colors.onSecondaryContainer else colors.onSurface },
                    fontFamily = AppUiFontFamily, fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                )
            },
            onSelected = onStyleSelected,
        )
    }
}

@Composable
private fun ColorSchemeGrid(
    selected: String,
    enabled: Boolean,
    dynamicColorAvailable: Boolean,
    dark: Boolean,
    style: ColorSchemeStyle,
    tag: String,
    resolveScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    choices: List<ColorSchemeOption> = ColorSchemeCatalog.options,
) {
    val options = remember(choices, dynamicColorAvailable) {
        choices.filter {
            dynamicColorAvailable || it.value != ColorSchemePreferences.DYNAMIC
        }
    }
    val swatchWidthPx = with(LocalDensity.current) { ColorSchemeSwatchWidth.roundToPx() }
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth()
            .testTag(tag).selectableGroup()
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        val capacity = (constraints.maxWidth / swatchWidthPx).coerceAtLeast(1)
        FlowRow(
            modifier = Modifier.fillMaxWidth().alpha(if (enabled) 1f else 0.38f),
            maxItemsInEachRow = balancedSwatchesPerRow(options.size, capacity),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            options.forEach { option ->
                ColorSchemeSwatch(
                    value = option.value,
                    label = option.label,
                    checked = selected == option.value,
                    enabled = enabled,
                    dark = dark,
                    style = style,
                    tag = tag,
                    resolveScheme = resolveScheme,
                    onSelected = onSelected,
                )
            }
        }
    }
}

@Composable
private fun ColorSchemeSwatch(
    value: String,
    enabled: Boolean,
    label: String,
    checked: Boolean,
    dark: Boolean,
    style: ColorSchemeStyle,
    tag: String,
    resolveScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
    onSelected: (String) -> Unit,
) {
    val colors = HarmonicTheme.colors
    val target = remember(value, dark, style, resolveScheme) { resolveScheme(value, dark, style).colorScheme }
    // Read animated swatch colors while drawing; they do not change its text or layout.
    val primary = animateColorAsState(if (dark) target.primary else target.primaryContainer, tween(250))
    val secondary = animateColorAsState(if (dark) target.secondary else target.tertiaryContainer, tween(250))
    val tertiary = animateColorAsState(if (dark) target.tertiary else target.secondaryContainer, tween(250))
    val onPrimary = animateColorAsState(if (dark) target.onPrimary else target.onPrimaryContainer, tween(250))
    Column(
        modifier = Modifier.width(ColorSchemeSwatchWidth).clip(RoundedCornerShape(16.dp))
            .selectable(selected = checked, enabled = enabled, role = Role.RadioButton, onClick = { onSelected(value) })
            .semantics { contentDescription = "$label color scheme" }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(60.dp)
            .drawBehind {
                if (checked) {
                    val width = 2.dp.toPx()
                    drawCircle(colors.primary, radius = size.minDimension / 2 - width / 2,
                        style = Stroke(width))
                }
            }
            .padding(5.dp)) {
            // The top half represents reading. In light mode, the lower sectors show tools and app settings.
            Canvas(Modifier.fillMaxSize().testTag("Swatch-$tag-$value")) {
                drawArc(primary.value, 180f, 180f, useCenter = true)
                drawArc(secondary.value, 0f, 90f, useCenter = true)
                drawArc(tertiary.value, 90f, 90f, useCenter = true)
            }
            if (checked) SwatchCheck(onPrimary,
                Modifier.align(Alignment.TopCenter).padding(top = 5.dp).size(20.dp))
        }
        Text(label, modifier = Modifier.fillMaxWidth().heightIn(min = 28.dp).padding(top = 2.dp),
            color = { colors.onSurface },
            fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 16.sp,
            textAlign = TextAlign.Center,
            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun SwatchCheck(color: State<Color>, modifier: Modifier) {
    Icon(painterResource(Res.drawable.ic_check), null, modifier, tint = color.value)
}

@Composable
private fun ThemeLivePreview(
    state: ThemeSettingsUiState,
    style: StoryRowStyle,
    commentStyle: CommentRowStyle,
    resolveScheme: (String, Boolean, ColorSchemeStyle) -> HarmonicThemePalette,
) {
    val lightFraction by animateFloatAsState(
        targetValue = if (state.followSystem) 0.5f else if (state.manualDark) 0f else 1f,
        animationSpec = tween(250), label = "scheme preview split",
    )
    val lightPalette = remember(state.schemes.light, state.schemes.lightStyle, resolveScheme) {
        resolveScheme(state.schemes.light, false, state.schemes.lightStyle)
    }
    val pureBlack = state.schemes.pureBlackDarkMode
    val darkPalette = remember(state.schemes, resolveScheme) {
        HarmonicThemeCatalog.scheme(ThemeSelectionPolicy.forMode(state.schemes, dark = true), resolveScheme)
    }
    // Both halves have identical content and typography, so their natural heights match.
    // Let Box measure them normally instead of walking both text trees for intrinsic height.
    Box(Modifier.fillMaxWidth()) {
        StoryThemePreview(lightPalette, style, commentStyle,
            Modifier.clip(GenericShape { size, _ ->
                lineTo(size.width * lightFraction, 0f); lineTo(size.width * lightFraction, size.height)
                lineTo(0f, size.height); close()
            }).then(if (state.manualDark && !state.followSystem) Modifier.clearAndSetSemantics {} else Modifier))
        StoryThemePreview(darkPalette,
            if (pureBlack) style.copy(tintCard = false) else style,
            commentStyle,
            Modifier.clip(GenericShape { size, _ ->
                moveTo(size.width * lightFraction, 0f); lineTo(size.width, 0f)
                lineTo(size.width, size.height); lineTo(size.width * lightFraction, size.height); close()
            }).then(if (state.followSystem || !state.manualDark) Modifier.clearAndSetSemantics {} else Modifier),
            pureBlack = pureBlack)
    }
}

@Composable
private fun StoryThemePreview(
    palette: HarmonicThemePalette,
    style: StoryRowStyle,
    commentStyle: CommentRowStyle,
    modifier: Modifier = Modifier,
    pureBlack: Boolean = false,
) {
    // Extract against the destination palette, not every intermediate animation color. Keep the
    // existing sample tint visible while extraction runs; unchanged tints need no transition.
    val tintBase = palette.colorScheme.cardBackground.toArgb()
    val faviconTint = rememberPainterPaletteTint(
        painter = painterResource(SettingsStoryPreviewModel.faviconFallback),
        baseColorArgb = tintBase,
        paletteTintConfigKey = style.paletteTintConfigKey,
        enabled = style.tintCard,
    )
    var retainedFaviconTint by remember(style.paletteTintConfigKey) { mutableStateOf<Int?>(null) }
    LaunchedEffect(faviconTint) {
        faviconTint?.let { retainedFaviconTint = it }
    }
    val resolvedTint = faviconTint ?: retainedFaviconTint ?: tintBase
    val storyModel = remember(resolvedTint) {
        SettingsStoryPreviewModel.copy(title = "A faster algorithm", faviconTintArgb = resolvedTint)
    }
    val storyStyle = remember(style) {
        style.copy(previewImageMode = StoryPreviewMode.OFF, showPreviewText = false)
    }
    val commentModel = remember {
        SettingsCommentPreviewModel.copy(body = "A neat result.", referenceMarker = "", referenceUrl = "")
    }
    // Retain the saved row geometry in both halves, including Raised/Outlined padding.
    // Only row surfaces change: palette pills and navigation retain the real theme colors.
    val rowColors = remember(palette.colorScheme, pureBlack) {
        if (pureBlack) palette.colorScheme.copy(surfaceContainer = Color.Black, outlineVariant = Color.Black)
        else palette.colorScheme
    }
    HarmonicTheme(palette.colorScheme, palette.dark) {
        HazeHost {
            val hazeState = currentSharedHazeState()
            Box(
                modifier = modifier.fillMaxWidth().themeBackground { pageBackground },
            ) {
                Column(
                    Modifier.fillMaxWidth().sharedHazeSource(hazeState)
                        .padding(top = 6.dp, bottom = 32.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        ThemePreviewPalettePills()
                        ThemePreviewPalettePills()
                    }
                    HarmonicTheme(rowColors, palette.dark) {
                        ThemePreviewStory(storyModel, storyStyle)
                        CommentRow(
                            model = commentModel,
                            style = commentStyle,
                            verticalPadding = 2.dp,
                        )
                    }
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp)
                        .clearAndSetSemantics { contentDescription = "Comment navigation preview" },
                ) {
                    CommentNavigationButtons(onPrevious = {}, onNext = {}, onFirst = {}, onLast = {})
                }
            }
        }
    }
}

@Composable
private fun ThemePreviewStory(model: StoryRowModel, style: StoryRowStyle) {
    val cardPadding = remember(style.hasBackground, style.tintCard) {
        PaddingValues(
            start = if (style.hasBackground || style.tintCard) 12.dp else 8.dp,
            top = 4.dp,
            end = if (style.hasBackground || style.tintCard) 12.dp else 8.dp,
            bottom = 0.dp,
        )
    }
    StoryRow(model = model, style = style, pageBackground = HarmonicTheme.colors.pageBackground,
        animateChanges = false, cardPadding = cardPadding)
}

@Composable
private fun ThemePreviewPalettePills() {
    val colors = HarmonicTheme.colors
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = "Primary, secondary, and tertiary colors"
        },
    ) {
        repeat(3) { role ->
            Box(Modifier.size(width = 24.dp, height = 12.dp).drawBehind {
                drawRoundRect(
                    when (role) { 0 -> colors.primary; 1 -> colors.secondary; else -> colors.tertiary },
                    cornerRadius = CornerRadius(size.minDimension / 2),
                )
            })
        }
    }
}
