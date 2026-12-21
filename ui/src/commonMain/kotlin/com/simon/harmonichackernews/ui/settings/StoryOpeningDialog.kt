package com.simon.harmonichackernews.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_keyboard_arrow_down
import com.simon.harmonichackernews.resources.ic_play_arrow
import com.simon.harmonichackernews.settings.AppSettings
import com.simon.harmonichackernews.settings.PreviewTintPolicy
import com.simon.harmonichackernews.settings.StoryOpeningMode
import com.simon.harmonichackernews.settings.forPureBlackDarkMode
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.OutlinedButton
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.CommentRowStyleContext
import com.simon.harmonichackernews.ui.content.HarmonicDropdownMenu
import com.simon.harmonichackernews.ui.content.HarmonicMenuText
import com.simon.harmonichackernews.ui.content.HarmonicSelectableMenuItem
import com.simon.harmonichackernews.ui.content.SettingsCommentPreviewModel
import com.simon.harmonichackernews.ui.content.SettingsStoryPreviewModel
import com.simon.harmonichackernews.ui.content.StoryRow
import com.simon.harmonichackernews.ui.content.StoryRowStyleContext
import com.simon.harmonichackernews.ui.content.toCommentRowStyle
import com.simon.harmonichackernews.ui.content.toStoryRowStyle
import com.simon.harmonichackernews.ui.navigation.ActivityNavigationStack
import com.simon.harmonichackernews.ui.navigation.StoryOpeningSpec
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun StoryOpeningDialog(settings: AppSettings, onApply: (StoryOpeningMode) -> Unit, onDismiss: () -> Unit) {
    var selection by rememberSaveable { mutableStateOf(settings.appearance.storyOpeningMode.storedValue) }
    val mode = StoryOpeningMode.fromStored(selection)
    var replay by remember { mutableIntStateOf(0) }
    SettingsAlertDialog(
        title = { SettingsDialogTitle("Story opening") },
        onDismissRequest = onDismiss,
        scrollableContent = true,
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                StoryOpeningPicker(
                    mode = mode,
                    onSelected = {
                        selection = it.storedValue
                        replay++
                    },
                    onReplay = { replay++ },
                )
                Text(
                    when (mode) {
                        StoryOpeningMode.Default -> "The post slides in from the side."
                        StoryOpeningMode.Dissolve -> "The headline and image fade in with a small shift."
                        StoryOpeningMode.Drift -> "The image moves a short way as the post fades in."
                        StoryOpeningMode.Trace -> "The image travels into place. The text fades in."
                        StoryOpeningMode.Bloom -> "The image moves first and finishes resizing as it lands."
                        StoryOpeningMode.Glide -> "The headline and image move into the header together."
                        StoryOpeningMode.Lift -> "The story card rises into the post header."
                        StoryOpeningMode.Expand -> "The post opens out from the selected story."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    minLines = 2,
                    modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
                )
                // Scale the preview's density so that the rows wrap like a phone, even in a narrow dialog.
                BoxWithConstraints(
                    Modifier.align(Alignment.CenterHorizontally).widthIn(max = 320.dp).fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.pageBackground),
                ) {
                    val density = LocalDensity.current
                    val previewDensity = Density(density.density * (maxWidth / 384.dp), density.fontScale)
                    Box(Modifier.fillMaxWidth().height(maxWidth * 1.54f)) {
                        CompositionLocalProvider(LocalDensity provides previewDensity) {
                            key(replay) { StoryOpeningPreview(settings, mode) }
                        }
                        // Keep the sample's link, vote and long-press actions out of the dialog.
                        Box(Modifier.matchParentSize()
                            .semantics { contentDescription = "Replay story opening" }
                            .clickable(role = Role.Button) { replay++ })
                    }
                }
            }
        },
        dismissButton = { SettingsDialogTextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            SettingsDialogTextButton(onClick = {
                onApply(mode)
                onDismiss()
            }) { Text("Apply") }
        },
    )
}

@Composable
private fun StoryOpeningPicker(mode: StoryOpeningMode, onSelected: (StoryOpeningMode) -> Unit, onReplay: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxWidth < 252.dp * LocalDensity.current.fontScale
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                var expanded by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(mode.label, Modifier.weight(1f))
                    Icon(painterResource(Res.drawable.ic_keyboard_arrow_down), null, Modifier.size(20.dp))
                }
                HarmonicDropdownMenu(expanded, onDismiss = { expanded = false }) {
                    StoryOpeningMode.entries.forEach { option ->
                        HarmonicSelectableMenuItem(
                            selected = mode == option,
                            onClick = {
                                expanded = false
                                onSelected(option)
                            },
                            text = { HarmonicMenuText(option.label) },
                        )
                    }
                }
            }
            if (compact) {
                IconButton(onClick = onReplay) {
                    Icon(painterResource(Res.drawable.ic_play_arrow), "Replay")
                }
            } else {
                SettingsDialogTextButton(onClick = onReplay) {
                    Icon(painterResource(Res.drawable.ic_play_arrow), null, Modifier.size(20.dp))
                    Text("Replay")
                }
            }
        }
    }
}

private val OpeningPreviewReplies = listOf(
    SettingsCommentPreviewModel.copy(author = "terran", body = "The diagrams make the algorithm much easier to follow.", referenceMarker = "", referenceUrl = ""),
    SettingsCommentPreviewModel.copy(author = "northwind", body = "The article links to the original paper, too.", referenceMarker = "", referenceUrl = ""),
)

@Composable
internal fun StoryOpeningPreview(settings: AppSettings, mode: StoryOpeningMode) {
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(550)
        opened = true
    }
    val story = SettingsStoryPreviewModel
    val style = remember(settings.story, settings.pureBlackDarkMode) {
        StoryDisplaySettings.from(settings.story.forPureBlackDarkMode(settings.pureBlackDarkMode))
            .toStoryRowStyle(StoryRowStyleContext(story.points, story.commentCount, false))
    }
    val header = remember(settings.comments, settings.pureBlackDarkMode) {
        CommentDisplaySettings.from(
            settings.comments.forPureBlackDarkMode(settings.pureBlackDarkMode),
            showInvert = false, isTablet = false, hasAccountDetails = false, canProvideSummary = false,
        )
    }
    val base = HarmonicTheme.targetColorScheme.cardBackground.toArgb()
    val tint = remember(base, style.paletteTintConfigKey) {
        PreviewTintPolicy.calculateCardTint(base, HeaderPreviewSample.LINK_WITH_IMAGE.tintPalette, style.paletteTintConfigKey)
    }
    HazeHost {
        ActivityNavigationStack(
            entries = if (opened) listOf(HeaderPreviewStoryId) else emptyList(),
            entryKey = { it },
            rootStoryOpening = if (opened && mode != StoryOpeningMode.Default) StoryOpeningSpec(HeaderPreviewStoryId, mode) else null,
            modifier = Modifier.clearAndSetSemantics { },
            hideCoveredRoot = true,
            root = {
                Column(Modifier.fillMaxSize().wrapContentHeight(Alignment.Top, unbounded = true).padding(top = 12.dp)) {
                    StoryRow(PalettePreviewSamples.first().copy(previewImageFallback = null), style, listItem = true)
                    StoryRow(SkylinePreviewStory.copy(previewImageFallback = null), style, listItem = true)
                    StoryRow(story.copy(previewImageTintArgb = tint), style, listItem = true, storyId = HeaderPreviewStoryId)
                    PalettePreviewSamples.drop(2).forEachIndexed { index, sample ->
                        StoryRow(sample.copy(index = "${index + 4}."), style, listItem = true)
                    }
                }
            },
            content = {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.pageBackground)
                    .wrapContentHeight(Alignment.Top, unbounded = true)) {
                    HeaderDisplayPreviewContent(
                        settings = header,
                        bookmarksEnabled = settings.general.bookmarksEnabled,
                        sample = HeaderPreviewSample.LINK_WITH_IMAGE,
                        onHeaderColorChanged = {}, onButtonsOverflowChanged = {},
                        contentWindowInsets = WindowInsets(0), includeStatusBarSpacer = false,
                    )
                    val replyStyle = header.toCommentRowStyle(CommentRowStyleContext.Thread(animateChanges = false))
                    OpeningPreviewReplies.forEach { CommentRow(it, replyStyle) }
                }
            },
        )
    }
}
