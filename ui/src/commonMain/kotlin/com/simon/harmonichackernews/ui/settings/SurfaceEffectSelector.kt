package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.Composable
import com.simon.harmonichackernews.settings.AppSettings
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.SurfaceEffectMode

internal val SurfaceEffectMode.displayLabel: String
    get() = if (this == SurfaceEffectMode.Frosted) "Blur" else name

@Composable
internal fun SurfaceEffectSelector(mode: SurfaceEffectMode, onSelected: (SurfaceEffectMode) -> Unit) {
    SegmentedSetting(
        title = "Base effect",
        options = SurfaceEffectMode.entries.map { it to it.displayLabel },
        selected = mode,
        onSelected = onSelected,
    )
}

@Composable
internal fun BackgroundStyleSettings(
    settings: AppSettings,
    onPostSelected: (PostBackgroundStyle) -> Unit,
    onHeaderSelected: (PostBackgroundStyle) -> Unit,
    headerPreview: (@Composable () -> Unit)? = null,
) {
    SettingsCategory("Backgrounds") {
        BackgroundStyleSetting(
            "Post background", settings.story.backgroundStyle, settings.story.glassPosts,
            settings.pureBlackDarkMode, onPostSelected, tint = settings.story.tintCardsFromImages,
            previewImage = settings.story.previewImageMode != StoryPreviewMode.OFF,
        )
        SettingsDivider()
        BackgroundStyleSetting(
            "Header background", settings.comments.headerTint.backgroundStyle, settings.comments.glassHeader,
            settings.pureBlackDarkMode, onHeaderSelected,
            previewImage = settings.comments.displaysHeaderPreviewImage,
        )
        headerPreview?.invoke()
    }
}

@Composable
internal fun BackgroundStyleSetting(
    title: String,
    style: PostBackgroundStyle,
    glass: Boolean,
    pureBlack: Boolean,
    onSelected: (PostBackgroundStyle) -> Unit,
    tint: Boolean = true,
    previewImage: Boolean,
) {
    SegmentedSetting(
        title = title,
        summary = when {
            pureBlack -> "Solid in pure black mode"
            !previewImage -> "Blurred image requires a preview image"
            !glass -> "Blurred image requires glass"
            else -> null
        },
        options = PostBackgroundStyle.entries.map { it to it.label },
        selected = if (pureBlack) PostBackgroundStyle.Solid else style.effective(glass, tint, previewImage),
        disabledOptions = if (glass && previewImage) emptySet() else setOf(PostBackgroundStyle.RepeatImage),
        optionWeights = mapOf(PostBackgroundStyle.RepeatImage to 1.2f),
        enabled = !pureBlack,
        onSelected = onSelected,
    )
}
