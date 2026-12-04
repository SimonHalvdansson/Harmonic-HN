package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.Composable
import com.simon.harmonichackernews.settings.AppSettings
import com.simon.harmonichackernews.settings.PostBackgroundStyle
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
        )
        SettingsDivider()
        BackgroundStyleSetting(
            "Header background", settings.comments.headerTint.backgroundStyle, settings.comments.glassHeader,
            settings.pureBlackDarkMode, onHeaderSelected,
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
) {
    SegmentedSetting(
        title = title,
        summary = when {
            pureBlack -> "Solid in pure black mode"
            !glass && style == PostBackgroundStyle.RepeatImage -> "Uses solid until glass is on"
            !glass -> "Repeat image requires glass"
            else -> null
        },
        options = PostBackgroundStyle.entries.map { it to it.label },
        selected = when {
            pureBlack || (style == PostBackgroundStyle.Gradient && !tint) -> PostBackgroundStyle.Solid
            else -> style
        },
        disabledOptions = if (glass) emptySet() else setOf(PostBackgroundStyle.RepeatImage),
        optionWeights = mapOf(PostBackgroundStyle.RepeatImage to 1.2f),
        enabled = !pureBlack,
        onSelected = onSelected,
    )
}
