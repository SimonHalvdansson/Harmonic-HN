package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.derivedStateOf
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FabPosition
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.resources.HarmonicDimens
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_arrow_forward
import com.simon.harmonichackernews.resources.ic_check
import com.simon.harmonichackernews.resources.palette1
import com.simon.harmonichackernews.settings.CommentDepthPreferences
import com.simon.harmonichackernews.settings.CommentPreferences
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.PreviewTintPolicy
import com.simon.harmonichackernews.settings.StoryPreferences
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.settings.WelcomePreset
import com.simon.harmonichackernews.settings.forPureBlackDarkMode
import com.simon.harmonichackernews.ui.common.HarmonicFilterButton
import com.simon.harmonichackernews.ui.common.HarmonicFilterButtonColors
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.CommentRowModel
import com.simon.harmonichackernews.ui.content.CommentRowStyle
import com.simon.harmonichackernews.ui.content.SettingsStoryPreviewModel
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.content.rememberResourcePreview
import com.simon.harmonichackernews.ui.content.toStoryRowStyle
import com.simon.harmonichackernews.ui.navigation.LocalActivityNavigationForwardExit
import com.simon.harmonichackernews.ui.theme.AppHeadlineFontFamily
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.cardBackground
import kotlin.math.roundToInt
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState
import com.simon.harmonichackernews.ui.common.floatingButtonContentColor
import org.jetbrains.compose.resources.painterResource

@Composable
fun WelcomeScreen(
    styleChooser: Boolean,
    initialPreset: WelcomePreset,
    storyPreferences: StoryPreferences,
    commentPreferences: CommentPreferences,
    onApplyPreset: (WelcomePreset, Boolean?) -> Unit,
    filterButtonColors: HarmonicFilterButtonColors,
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    launcherIcon: @Composable () -> Unit,
) {
    val forwardExit = LocalActivityNavigationForwardExit.current
    WelcomeScreenContent(
        styleChooser = styleChooser,
        initialPreset = initialPreset,
        storyPreferences = storyPreferences,
        commentPreferences = commentPreferences,
        onApplyPreset = { preset, previews ->
            forwardExit()
            onApplyPreset(preset, previews)
        },
        filterButtonColors = filterButtonColors,
        contentWindowInsets = contentWindowInsets,
        launcherIcon = launcherIcon,
    )
}

@Composable
internal fun WelcomeScreenContent(
    styleChooser: Boolean,
    initialPreset: WelcomePreset,
    storyPreferences: StoryPreferences,
    commentPreferences: CommentPreferences,
    onApplyPreset: (WelcomePreset, Boolean?) -> Unit,
    filterButtonColors: HarmonicFilterButtonColors,
    contentWindowInsets: WindowInsets = WindowInsets.safeDrawing,
    entranceTime: State<Double> = rememberWelcomeAnimationTime(),
    launcherIcon: @Composable () -> Unit,
) {
    val reveal = if (!styleChooser) entranceTime else remember(entranceTime) {
        androidx.compose.runtime.derivedStateOf {
            val t = entranceTime.value
            // Speed up only the entrance on a return visit. Continue at normal speed
            // after the first 1440 ms of the illustration, without restarting its clock.
            if (t < 0) t else minOf(t * 1.6, t + 540.0)
        }
    }
    var preset by rememberSaveable(initialPreset) { mutableStateOf(initialPreset) }
    // Keep this local until Get started. The feed is already running behind Welcome.
    val offerPreviews = !styleChooser && storyPreferences.automaticStoryPreviews != null
    var previews by rememberSaveable { mutableStateOf(storyPreferences.automaticStoryPreviews == true) }
    val style = WelcomeStyle(preset, previews.takeIf { offerPreviews })
    val layoutDirection = LocalLayoutDirection.current

    val density = LocalDensity.current
    var actionHeight by remember { mutableStateOf(56.dp) }

    val hazeState = rememberHazeState()
    Scaffold(
        modifier = Modifier.fillMaxSize().testTag("welcome-surface"),
        contentWindowInsets = contentWindowInsets,
        containerColor = Color.Transparent,
        floatingActionButtonPosition = FabPosition.Center,
        floatingActionButton = {
            val active by remember(reveal) {
                androidx.compose.runtime.derivedStateOf {
                    WelcomeHeaderMotion.contentAlpha(reveal.value, 3) >= 0.30f
                }
            }
            if (!styleChooser || active) {
                WelcomeActionButton(
                    preset = preset,
                    styleChooser = styleChooser,
                    hazeState = hazeState,
                    onClick = { onApplyPreset(preset, style.images) },
                    modifier = Modifier.widthIn(min = 180.dp, max = 320.dp)
                        .onSizeChanged { actionHeight = with(density) { it.height.toDp() } }
                        .welcomeEntrance(reveal, order = 3),
                )
            }
        },
    ) { insets ->
        BoxWithConstraints(Modifier.fillMaxSize().sharedHazeSource(hazeState), contentAlignment = Alignment.TopCenter) {
            WelcomeBackground(reveal, Modifier.matchParentSize())
            val topSpacing = when {
                offerPreviews -> 12.dp
                maxWidth >= 600.dp -> 48.dp
                else -> 24.dp
            }
            // On shorter windows keep the disclosure scrollable above the fixed action.
            val actionSpace = insets.calculateBottomPadding() + actionHeight
            LazyColumn(
                modifier = Modifier.fillMaxSize()
                    .then(if (offerPreviews) Modifier.padding(bottom = actionSpace + 24.dp) else Modifier)
                    .consumeWindowInsets(insets).testTag("welcome-content"),
                horizontalAlignment = Alignment.CenterHorizontally,
                contentPadding = PaddingValues(
                    start = insets.calculateStartPadding(layoutDirection),
                    end = insets.calculateEndPadding(layoutDirection),
                    top = insets.calculateTopPadding() + topSpacing,
                    bottom = if (offerPreviews) 0.dp else actionSpace + 40.dp,
                ),
            ) {
                item {
                    Column(Modifier.widthIn(max = 560.dp).fillMaxWidth()
                        .testTag("welcome-content-column").padding(horizontal = 16.dp)) {
                        WelcomeAnimatedHeader(
                            time = reveal,
                            compact = offerPreviews,
                            title = if (styleChooser) "Choose your style" else "Welcome to Harmonic",
                            subtitle = if (styleChooser) {
                                "Preview how stories and comments will look."
                            } else {
                                "Choose a style to get started."
                            },
                            launcherIcon = launcherIcon,
                        )
                    }
                }
                item {
                    WelcomePreviewArea(
                        style = style,
                        storyPreferences = storyPreferences,
                        commentPreferences = commentPreferences,
                        entranceTime = reveal,
                    )
                }
                item {
                    WelcomePresetSelector(
                        preset = preset,
                        colors = filterButtonColors,
                        onSelect = { preset = it },
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                            .padding(horizontal = 16.dp).padding(top = 16.dp)
                            .welcomeEntrance(reveal, order = 2).testTag("welcome-presets"),
                    )
                    // Reserve the tallest caption, including at large text sizes, so switching a
                    // preset never changes the scroll range below the user's finger.
                    Layout(
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 12.dp)
                            .welcomeEntrance(reveal, order = 2),
                        content = {
                            style.choices.forEach { candidate ->
                                val selected = candidate == style
                                val showImages = candidate.images ?: (storyPreferences.automaticStoryPreviews != false)
                                val alpha = animateFloatAsState(
                                    if (selected) 1f else 0f,
                                    animationSpec = if (selected) tween(120, 60) else tween(70),
                                    label = "Style caption",
                                )
                                Text(
                                    text = when (candidate.preset) {
                                        WelcomePreset.Glass -> if (showImages) "Translucent controls and photo backdrops"
                                            else "Translucent controls and glass cards"
                                        WelcomePreset.Expressive -> if (showImages) "Tinted cards and rounded text"
                                            else "Rounded cards and text"
                                        WelcomePreset.Simple -> "A compact list without image previews"
                                    },
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = AppUiFontFamily,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    modifier = (if (selected) Modifier else Modifier.clearAndSetSemantics { })
                                        .graphicsLayer { this.alpha = alpha.value },
                                )
                            }
                        },
                    ) { children, constraints ->
                        val captions = children.map { it.measure(constraints.copy(minHeight = 0)) }
                        layout(constraints.maxWidth, captions.maxOf { it.height }) {
                            captions.forEach { it.placeRelative(0, 0) }
                        }
                    }
                }
                if (offerPreviews) {
                    item {
                        Box(Modifier.widthIn(max = 560.dp).fillMaxWidth().welcomeEntrance(reveal, order = 3)) {
                            SettingsMainToggle(
                                title = AutomaticStoryPreviewsTitle,
                                summary = automaticStoryPreviewsSummary(storyPreferences.faviconProvider),
                                switchSpacing = HarmonicDimens.compose_settings_row_trailing_start_space,
                                checked = previews,
                                enabled = true,
                                onCheckedChange = { previews = it },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WelcomeActionButton(
    preset: WelcomePreset,
    styleChooser: Boolean,
    hazeState: HazeState,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val shape = RoundedCornerShape(16.dp)
    val colors = MaterialTheme.colorScheme
    val contentColor by animateColorAsState(
        if (preset.surfaceMode == SurfaceEffectMode.Solid) colors.onPrimary
        else floatingButtonContentColor(glass = preset.surfaceMode == SurfaceEffectMode.Glass),
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "Welcome action content",
    )
    AnimatedFloatingButtonSurface(
        mode = preset.surfaceMode,
        preset = GlassSurface.FloatingButtons.defaultPreset,
        hazeState = hazeState,
        shape = shape,
        modifier = modifier,
        solidColor = colors.primary,
    ) {
        ExtendedFloatingActionButton(
            onClick = onClick,
            modifier = Modifier.testTag("welcome-action"),
            shape = shape,
            containerColor = Color.Transparent,
            contentColor = contentColor,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
        ) {
            if (styleChooser) {
                Icon(
                    painter = painterResource(Res.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.padding(end = 12.dp).size(24.dp),
                )
            }
            Text(
                text = if (styleChooser) "Apply" else "Get started",
                fontFamily = AppHeadlineFontFamily,
                fontWeight = FontWeight.Bold,
                style = LocalSettingsPlatformStyle.current.textStyle,
            )
            if (!styleChooser) {
                Icon(
                    painter = painterResource(Res.drawable.ic_arrow_forward),
                    contentDescription = null,
                    modifier = Modifier.padding(start = 12.dp).size(24.dp),
                )
            }
        }
    }
}

@Composable
internal fun Modifier.welcomeEntrance(time: State<Double>, order: Int): Modifier {
    val layer = rememberGraphicsLayer()
    return drawWithContent {
        val alpha = WelcomeHeaderMotion.contentAlpha(time.value, order)
        if (alpha <= 0f) return@drawWithContent
        if (alpha >= 1f) {
            drawContent()
        } else {
            // Fade the complete surface, including elevation beyond the button's layout bounds.
            val outset = 16.dp.roundToPx()
            layer.setOutsets(outset, outset, outset, outset)
            layer.record { this@drawWithContent.drawContent() }
            layer.alpha = alpha
            drawLayer(layer)
        }
    }
}

private val LargestPreviewHeight = HorizontalAlignmentLine(::maxOf)

// Measure both image states only when Welcome offers the switch. The controls below
// the sample stay put while the story and comment move to their new positions.
private data class WelcomeStyle(val preset: WelcomePreset, val images: Boolean? = null) {
    val choices get() = if (images == null) presets else presetsWithImagesToggle

    private companion object {
        val presets = WelcomePreset.entries.map { WelcomeStyle(it) }
        val presetsWithImagesToggle = WelcomePreset.entries.flatMap {
            listOf(WelcomeStyle(it, false), WelcomeStyle(it, true))
        }
    }
}

@Composable
private fun WelcomePreviewArea(
    style: WelcomeStyle,
    storyPreferences: StoryPreferences,
    commentPreferences: CommentPreferences,
    entranceTime: State<Double>,
) {
    Layout(
        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 4.dp)
            .padding(top = 16.dp).testTag("welcome-preview"),
        content = {
            Layout(modifier = Modifier.testTag("welcome-preview-content"), content = {
                WelcomePreviewRow(style, Modifier.testTag("welcome-story-preview")
                    .welcomeEntrance(entranceTime, order = 0)) { candidate ->
                    val preferences = candidate.images?.let { enabled ->
                        storyPreferences.copy(automaticStoryPreviews = enabled, showFavicons = enabled)
                    } ?: storyPreferences
                    WelcomeStoryPreview(candidate.preset, preferences)
                }
                WelcomePreviewRow(WelcomeStyle(style.preset), Modifier.testTag("welcome-comment-preview")
                    .welcomeEntrance(entranceTime, order = 1)) { WelcomeCommentPreview(it.preset, commentPreferences) }
            }) { children, constraints ->
                val (story, comment) = children.map { it.measure(constraints.copy(minHeight = 0)) }
                val maxHeight = story[LargestPreviewHeight] + comment[LargestPreviewHeight]
                layout(constraints.maxWidth, story.height + comment.height, mapOf(LargestPreviewHeight to maxHeight)) {
                    story.placeRelative(0, 0)
                    comment.placeRelative(0, story.height)
                }
            }
        },
    ) { children, constraints ->
        val live = children.single().measure(constraints)
        val reserved = live[LargestPreviewHeight]
        layout(live.width, reserved) { live.placeRelative(0, (reserved - live.height) / 2) }
    }
}

/** Measure the real rows at this width. Text can rewrap without moving the chooser or snapping the next row. */
@Composable
private fun WelcomePreviewRow(
    selected: WelcomeStyle,
    modifier: Modifier,
    content: @Composable (WelcomeStyle) -> Unit,
) {
    val transition = updateTransition(selected, label = "Welcome style")
    val weights = selected.choices.map { candidate ->
        transition.animateFloat(transitionSpec = { MaterialTheme.motionScheme.defaultEffectsSpec() }) {
            if (it == candidate) 1f else 0f
        }
    }
    val pureBlack = LocalHazePreferences.current?.pureBlackDarkMode == true
    Layout(
        modifier = modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
        content = {
            selected.choices.forEach { candidate ->
                val glass = candidate.preset == WelcomePreset.Glass
                val effects = remember(candidate.preset, pureBlack) {
                    SurfaceEffectPreferences(candidate.preset.surfaceMode, GlassPreferences(
                        enabled = GlassSurface.entries.associateWith { glass },
                    ), pureBlack)
                }
                Box(if (candidate == selected) Modifier else Modifier.clearAndSetSemantics {}) {
                    CompositionLocalProvider(LocalHazePreferences provides effects) {
                        content(candidate)
                    }
                }
            }
        },
    ) { children, constraints ->
        val rows = children.map { it.measure(constraints.copy(minHeight = 0)) }
        val height = rows.indices.sumOf { (rows[it].height * weights[it].value).toDouble() }.roundToInt()
        layout(constraints.maxWidth, height, mapOf(LargestPreviewHeight to rows.maxOf { it.height })) {
            rows.forEachIndexed { index, row ->
                val weight = weights[index].value
                if (weight > 0f) row.placeRelativeWithLayer(0, (height - row.height) / 2) {
                    alpha = weight
                    blendMode = BlendMode.Plus
                }
            }
        }
    }
}

@Composable
private fun WelcomePresetSelector(
    preset: WelcomePreset,
    colors: HarmonicFilterButtonColors,
    onSelect: (WelcomePreset) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Use the natural label widths (including font scaling) to decide when the group needs to stack.
    val measurer = rememberTextMeasurer()
    val labelStyle = LocalTextStyle.current.copy(
        fontFamily = AppHeadlineFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.sp,
    )
    val widths = WelcomePreset.entries.map { candidate ->
        with(LocalDensity.current) { measurer.measure(candidate.name, labelStyle).size.width.toDp() + 43.dp }
    }
    val button: @Composable (WelcomePreset, Modifier) -> Unit = { candidate, size ->
        HarmonicFilterButton(
            label = candidate.name, selected = preset == candidate, position = candidate.ordinal,
            colors = colors, onClick = { onSelect(candidate) }, modifier = size,
            fontFamily = if (candidate.cards) AppHeadlineFontFamily else AppUiFontFamily,
            icon = Res.drawable.ic_check,
            showIcon = preset == candidate,
            animateSelection = true,
        )
    }
    BoxWithConstraints(modifier.selectableGroup()) {
        val required = widths.fold(4.dp) { sum, width -> sum + width }
        if (required <= maxWidth) {
            val extra = (maxWidth - required) / widths.size
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                WelcomePreset.entries.forEachIndexed { index, candidate ->
                    button(candidate, Modifier.weight((widths[index] + extra).value))
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                WelcomePreset.entries.forEach { button(it, Modifier.fillMaxWidth()) }
            }
        }
    }
}

@Composable
private fun WelcomeStoryPreview(
    preset: WelcomePreset,
    storyPreferences: StoryPreferences,
    modifier: Modifier = Modifier,
) {
    val baseColor = MaterialTheme.colorScheme.cardBackground
    val paletteTintConfigKey = storyPreferences.paletteTintConfigKey
    val art = rememberResourcePreview(Res.drawable.palette1)
    val palette = art?.palette
    val rawTint = remember(palette, paletteTintConfigKey, baseColor) {
        PreviewTintPolicy.calculateCardTint(
            baseColor = baseColor.toArgb(),
            palette = palette,
            modeOrConfigKey = paletteTintConfigKey,
        )
    }
    val model = SettingsStoryPreviewModel.copy(
        title = "Towards More Efficient Long-Context Language Modeling",
        previewText = "",
        previewImageBitmap = art?.image,
        previewImageFallback = Res.drawable.palette1,
        previewImageTintArgb = rawTint,
        tintFallbackArgb = baseColor.toArgb(),
    )
    // Match the preferences changed by applyWelcomePreset, retaining the user's other options.
    val preferences = storyPreferences.copy(
        displayStyle = preset.displayStyle,
        tintCardsFromImages = preset.cards,
        font = preset.font,
        previewImageMode = if (storyPreferences.automaticStoryPreviews == false) StoryPreviewMode.OFF else preset.previewMode,
        glassPosts = preset == WelcomePreset.Glass,
        backgroundStyle = preset.postBackgroundStyle,
    ).forPureBlackDarkMode(LocalHazePreferences.current?.pureBlackDarkMode == true)
    StoryRow(
        model = model,
        style = StoryDisplaySettings.from(preferences).toStoryRowStyle(
            StoryRowStyleContext(
                score = model.points,
                commentCount = model.commentCount,
                isRead = false,
                previewTextAvailable = false,
            ),
        ).copy(transparentNonCardBackground = true),
        modifier = modifier,
        animateChanges = false,
        // Both rows already have an 8dp outer margin; match CommentRow's surface gutter.
        cardPadding = PaddingValues(horizontal = if (preset.cards) 4.dp else 0.dp, vertical = 4.dp),
    )
}

private val WelcomeComment = CommentRowModel(
    author = "alex",
    age = "1h",
    body = "I'd love to see how this performs on a whole codebase. " +
        "Finding the right context is often harder than fitting it into the window.",
    referenceMarker = "",
    referenceUrl = "",
)

@Composable
private fun WelcomeCommentPreview(
    preset: WelcomePreset,
    preferences: CommentPreferences,
    modifier: Modifier = Modifier,
) {
    CommentRow(
        model = WelcomeComment,
        modifier = modifier,
        style = CommentRowStyle(
            displayStyle = if (LocalHazePreferences.current?.pureBlackDarkMode == true) DisplayStyle.FLAT else preset.displayStyle,
            textSize = preferences.textSize,
            collectLinks = false,
            emphasizeMeta = preferences.highlightMetadata,
            depthIndicatorMode = CommentDepthPreferences.NONE,
            showDivider = false,
            preferredFont = preset.font,
            userAvatarsEnabled = preset.cards,
            userAvatarOptions = preferences.userAvatarOptions,
            markNewComments = false,
            animateChanges = false,
            transparentNonCardBackground = true,
        ),
    )
}
