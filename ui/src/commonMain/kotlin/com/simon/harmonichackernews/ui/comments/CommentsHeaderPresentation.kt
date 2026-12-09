package com.simon.harmonichackernews.ui.comments

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.platform.PresentationCopy
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.settings.CommentsHeaderTint
import com.simon.harmonichackernews.settings.UserTagColor
import com.simon.harmonichackernews.settings.UserTagsRepository
import com.simon.harmonichackernews.ui.content.StoryHeaderTintPresentation
import com.simon.harmonichackernews.ui.content.storyHeaderTintPresentation
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.ui.theme.rememberStoryTintColor

data class CommentsHeaderPresentation(
    val posterTag: String,
    val tint: StoryHeaderTintPresentation,
    val lastRefreshedText: String?,
    val posterTagColor: UserTagColor = UserTagColor.Theme,
)

/** Canonical comments-header mapping; hosts inject only locale-aware clock text. */
object CommentsHeaderPresentationFactory {
    fun create(
        story: StoryListItemSnapshot,
        previewResource: StoryPreviewResourceState?,
        faviconProvider: String,
        paletteTintMode: String,
        tintBaseColor: Int,
        tintStore: StoryResourceTintStore,
        userTags: UserTagsRepository,
        lastRefreshedMillis: Long,
        formatTime: (Long) -> String,
    ): CommentsHeaderPresentation = CommentsHeaderPresentation(
        posterTag = userTags.tagFor(story.by),
        posterTagColor = userTags.colorFor(story.by),
        tint = storyHeaderTintPresentation(
            story = story,
            previewResource = previewResource,
            faviconProvider = faviconProvider,
            paletteTintMode = paletteTintMode,
            tintBaseColor = tintBaseColor,
            tintStore = tintStore,
        ),
        lastRefreshedText = lastRefreshedMillis.takeIf { it > 0L }?.let {
            PresentationCopy.lastRefreshed(formatTime(it))
        },
    )
}

internal class CommentsHeaderColors(
    val visible: () -> Color,
    val progress: () -> Float,
    val onTintLoaded: (Int) -> Unit,
)

internal val LocalCommentsHeaderColors = staticCompositionLocalOf<CommentsHeaderColors?> { null }

// The route owns the colors so theme changes also reach a peek shown after the lazy header is recycled.
@Composable
internal fun rememberCommentsHeaderColors(
    controller: CommentsScreenController,
    settings: CommentDisplaySettings,
    contentVersion: Int,
    tintBaseColor: Int,
    initialTint: Int?,
    progress: () -> Float,
): CommentsHeaderColors {
    val colors = MaterialTheme.colorScheme
    val loadedTint = remember(controller.story.id, contentVersion, tintBaseColor, initialTint) {
        mutableStateOf(initialTint)
    }
    val normalBackground = colors.pageBackground
    val correctedTint = rememberStoryTintColor(loadedTint.value, settings.paletteTintMode)
    val story = controller.story
    val showHeaderShimmer = !story.loaded && story.title.isNullOrBlank() && !controller.loadingFailed
    val targetBackground = if (settings.tintHeader && !showHeaderShimmer) {
        if (settings.headerTint == CommentsHeaderTint.THEME) colors.secondaryContainer
        else correctedTint ?: Color(tintBaseColor)
    } else {
        normalBackground
    }
    val headerBackground = androidx.compose.animation.animateColorAsState(
        targetValue = targetBackground,
        label = "comments header tint",
    )
    val visibleHeaderBackground = {
        lerpCommentsColor(normalBackground, headerBackground.value, progress())
    }
    val currentHeaderColor by rememberUpdatedState(visibleHeaderBackground)
    LaunchedEffect(controller, headerBackground) {
        snapshotFlow { currentHeaderColor() to headerBackground.value }.collect { (visible, background) ->
            controller.updateStatusBarHeaderColor(visible, background)
            controller.listener.onHeaderColorChanged(visible.toArgb())
        }
    }
    return remember(visibleHeaderBackground, progress, loadedTint) {
        CommentsHeaderColors(visibleHeaderBackground, progress) { loadedTint.value = it }
    }
}
