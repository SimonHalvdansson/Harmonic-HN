package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.ui.stories.StoryTypeMenuItems
import com.simon.harmonichackernews.categorization.ArticleCategory
import androidx.compose.animation.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.CommentPreferences
import com.simon.harmonichackernews.settings.CommentsHeaderLayout
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.settings.PreviewTintPolicy
import com.simon.harmonichackernews.settings.StoryPreferences
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import com.simon.harmonichackernews.settings.SurfaceEffectPreferences
import com.simon.harmonichackernews.settings.forPureBlackDarkMode
import com.simon.harmonichackernews.ui.comments.CommentNavigationButtons
import com.simon.harmonichackernews.ui.comments.HeaderImageMetric
import com.simon.harmonichackernews.ui.common.GlassPopupBackground
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeDialogBackground
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import com.simon.harmonichackernews.ui.content.*
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.menuBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import org.jetbrains.compose.resources.painterResource

private val previewComments = listOf(
    SettingsCommentPreviewModel.copy(author = "willow", body = "The old station photographs show how much the skyline has changed.", referenceMarker = "", referenceUrl = ""),
    SettingsCommentPreviewModel.copy(author = "rowan", body = "I walk past this corner every day. The original stonework is still there.", referenceMarker = "", referenceUrl = ""),
)

internal data class SurfacePreviewState(
    val surface: GlassSurface,
    val story: StoryPreferences,
    val comments: CommentPreferences,
    val bookmarksEnabled: Boolean,
    val effects: SurfaceEffectPreferences,
    val sampleTag: ArticleCategory?,
)

@Composable
internal fun SurfaceEffectPreview(
    preview: SurfacePreviewState,
    onSurfaceChange: (GlassSurface) -> Unit,
) {
    val surfaces = GlassSurface.entries
    val surface = preview.surface
    var commentIndex by rememberSaveable { mutableIntStateOf(0) }
    var menuIndex by rememberSaveable { mutableIntStateOf(0) }
    val motion = MaterialTheme.motionScheme
    val fade = motion.defaultEffectsSpec<Float>()
    val slide = motion.defaultSpatialSpec<IntOffset>()
    val resize = motion.defaultSpatialSpec<IntSize>()
    val layoutSign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.pageBackground)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onSurfaceChange(surfaces[(surface.ordinal + surfaces.size - 1) % surfaces.size]) }) {
                Icon(painterResource(Res.drawable.ic_chevron_left), "Previous surface preview")
            }
            Crossfade(surface, Modifier.weight(1f), animationSpec = fade, label = "Surface preview title") { shown ->
                Text(
                    "${shown.label} preview", Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall, fontFamily = AppUiFontFamily,
                )
            }
            IconButton(onClick = { onSurfaceChange(surfaces[(surface.ordinal + 1) % surfaces.size]) }) {
                Icon(painterResource(Res.drawable.ic_chevron_right), "Next surface preview")
            }
        }
        AnimatedContent(
            targetState = preview,
            contentKey = {
                // The artwork animates these values within the current preview.
                it.copy(
                    story = if (it.surface == GlassSurface.Posts) it.story.copy(backgroundStyle = PostBackgroundStyle.Solid) else it.story,
                    effects = it.effects.copy(glass = it.effects.glass.copy(
                        postBlurRadius = GlassPreferences.DEFAULT_BLUR_RADIUS,
                        headerBlurRadius = GlassPreferences.DEFAULT_BLUR_RADIUS,
                    )),
                )
            },
            modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).clipToBounds(),
            contentAlignment = Alignment.Center,
            transitionSpec = {
                val steps = (targetState.surface.ordinal - initialState.surface.ordinal + surfaces.size) % surfaces.size
                val transition = if (steps == 0) {
                    // Fade an opaque frame over its predecessor so unchanged text stays at full contrast.
                    fadeIn(fade) togetherWith ExitTransition.KeepUntilTransitionsFinished
                } else {
                    val direction = if (steps <= surfaces.size / 2) layoutSign else -layoutSign
                    (slideInHorizontally(slide) { direction * it / 5 } + fadeIn(fade)) togetherWith
                        (slideOutHorizontally(slide) { -direction * it / 5 } + fadeOut(fade))
                }
                transition.using(SizeTransform { _, _ -> resize })
            },
            label = "Surface preview",
        ) { shown ->
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.pageBackground)) {
                CompositionLocalProvider(LocalAnimatePostBackground provides (shown.surface == GlassSurface.Posts || shown.surface == GlassSurface.Header)) {
                    SurfaceSample(shown, commentIndex, { commentIndex = it }, menuIndex, { menuIndex = it })
                }
            }
        }
    }
}

@Composable
internal fun SurfaceSample(
    preview: SurfacePreviewState,
    commentIndex: Int = 0,
    onCommentChange: (Int) -> Unit = {},
    menuIndex: Int = 0,
    onMenuChange: (Int) -> Unit = {},
) {
    val surface = preview.surface
    val effects = preview.effects
    CompositionLocalProvider(
        LocalHazePreferences provides effects,
    ) {
        HazeHost {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 122.dp),
                contentAlignment = Alignment.Center,
            ) {
                val glassHeader = effects.modeFor(GlassSurface.Header) == SurfaceEffectMode.Glass
                val comments = remember(preview.comments, effects.pureBlackDarkMode, glassHeader) {
                    CommentDisplaySettings.from(
                        preview.comments.copy(glassHeader = glassHeader).forPureBlackDarkMode(effects.pureBlackDarkMode),
                        showInvert = false, isTablet = false, hasAccountDetails = false, canProvideSummary = false,
                    )
                }
                when (surface) {
                    GlassSurface.Posts -> SurfaceStorySample(preview)
                    GlassSurface.Header -> HeaderDisplayPreviewContent(
                        settings = comments.copy(
                            headerLayout = CommentsHeaderLayout.BALANCED, minimalisticHeader = true,
                            showUpButton = false, showHeaderSummary = false,
                        ),
                        bookmarksEnabled = preview.bookmarksEnabled,
                        sample = HeaderPreviewSample.LINK_WITH_IMAGE,
                        linkTitle = "A faster solver",
                        onHeaderColorChanged = {}, onButtonsOverflowChanged = {},
                        contentWindowInsets = WindowInsets(0), includeStatusBarSpacer = false,
                    )
                    GlassSurface.Buttons -> InlineButtonSample(comments)
                    GlassSurface.Comments, GlassSurface.FloatingButtons -> {
                        val withButtons = surface == GlassSurface.FloatingButtons
                        Column(
                            Modifier.fillMaxWidth().sharedHazeSource(currentSharedHazeState())
                                .padding(bottom = if (withButtons) 30.dp else 0.dp),
                        ) {
                            CommentRow(
                                model = previewComments[if (withButtons) commentIndex else 0],
                                style = comments.toCommentRowStyle(CommentRowStyleContext.Thread(animateChanges = false)),
                            )
                        }
                        if (withButtons) {
                            Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp)) {
                                CommentNavigationButtons(
                                    onPrevious = { onCommentChange(1 - commentIndex) },
                                    onNext = { onCommentChange(1 - commentIndex) },
                                    onFirst = { onCommentChange(0) }, onLast = { onCommentChange(previewComments.lastIndex) },
                                )
                            }
                        }
                    }
                    GlassSurface.Dialogs, GlassSurface.Menus -> {
                        Image(painterResource(requireNotNull(SkylinePreviewStory.previewImageFallback)), null,
                            Modifier.matchParentSize().clip(RoundedCornerShape(14.dp)).sharedHazeSource(currentSharedHazeState()),
                            contentScale = ContentScale.Crop)
                        if (surface == GlassSurface.Menus) SurfaceMenuSample(menuIndex, onMenuChange) else {
                            Box(
                                Modifier.padding(8.dp).widthIn(max = 292.dp).fillMaxWidth()
                                    .sharedHazeDialogBackground(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(28.dp)),
                            ) {
                                UserProfileDialogContent(
                                    userName = "willow",
                                    state = UserDialogUiState.Loaded(UserInfoUi("willow", "1,284 karma · Joined 4 years ago",
                                        "I collect old photos of New York.", hasSubmissions = false)),
                                    tag = "", ownProfile = true, userAvatarsEnabled = preview.comments.userAvatarsEnabled,
                                    userAvatarOptions = preview.comments.userAvatarOptions,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InlineButtonSample(settings: CommentDisplaySettings) {
    val story = SkylinePreviewStory
    val backdrop = currentSharedHazeState()
    Box(Modifier.size(width = 180.dp, height = 96.dp).clip(RoundedCornerShape(12.dp))) {
        Image(painterResource(requireNotNull(story.previewImageFallback)), null,
            Modifier.matchParentSize().sharedHazeSource(backdrop), contentScale = ContentScale.Crop)
        Row(Modifier.align(Alignment.BottomEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HeaderImageMetric(Res.drawable.ic_thumb_up, story.points, "${story.points} points",
                settings, backdrop, TextStyle.Default, MaterialTheme.colorScheme.surface, compact = true)
            HeaderImageMetric(Res.drawable.ic_comment, story.commentCount, "${story.commentCount} comments",
                settings, backdrop, TextStyle.Default, MaterialTheme.colorScheme.surface, compact = true)
        }
    }
}

@Composable
private fun SurfaceStorySample(preview: SurfacePreviewState) {
    val sample = SkylinePreviewStory
    val art = rememberResourcePreview(requireNotNull(sample.previewImageFallback))
    val base = HarmonicTheme.targetColorScheme.cardBackground.toArgb()
    val glass = preview.effects.modeFor(GlassSurface.Posts) == SurfaceEffectMode.Glass
    val style = remember(preview.story, preview.effects.pureBlackDarkMode, glass) {
        StoryDisplaySettings.from(preview.story.forPureBlackDarkMode(preview.effects.pureBlackDarkMode))
            .toStoryRowStyle(StoryRowStyleContext(sample.points, sample.commentCount, false))
            .copy(
                previewImageMode = if (preview.story.previewImageMode == StoryPreviewMode.OFF) StoryPreviewMode.OFF else StoryPreviewMode.MEDIUM,
                showPreviewText = false,
                glassPosts = glass,
            )
    }
    val model = remember(art, style.paletteTintConfigKey, base, preview.sampleTag) {
        sample.copy(
            previewImageBitmap = art?.image,
            previewImageTintArgb = PreviewTintPolicy.calculateCardTint(base, art?.palette, style.paletteTintConfigKey),
            categoryLabels = listOfNotNull(preview.sampleTag?.name),
            categoryIds = listOfNotNull(preview.sampleTag?.id),
        )
    }
    StoryRow(model = model, style = style, listItem = true, animateChanges = false, cardPadding = PaddingValues(4.dp))
}

@Composable
private fun SurfaceMenuSample(selected: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val color = MaterialTheme.colorScheme.menuBackground
    Surface(Modifier.padding(8.dp).widthIn(max = 186.dp).fillMaxWidth(), shape = shape, color = color, shadowElevation = 3.dp) {
        Box {
            GlassPopupBackground(GlassSurface.Menus, shape, color, currentSharedHazeState())
            Column(Modifier.padding(vertical = 4.dp)) {
                val types = listOf(StoryType.TOP_STORIES, StoryType.NEW_STORIES)
                StoryTypeMenuItems(types, types[selected], { onSelect(types.indexOf(it)) })
            }
        }
    }
}
