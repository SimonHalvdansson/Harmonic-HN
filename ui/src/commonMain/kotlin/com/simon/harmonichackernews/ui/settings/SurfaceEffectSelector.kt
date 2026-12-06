package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import com.simon.harmonichackernews.settings.AppSettings
import com.simon.harmonichackernews.settings.GlassPreferences
import com.simon.harmonichackernews.settings.PostBackgroundStyle
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.settings.SurfaceEffectMode
import kotlin.math.roundToInt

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
    onPostBlurRadiusChanged: ((Int) -> Unit)? = null,
    onHeaderBlurRadiusChanged: ((Int) -> Unit)? = null,
    headerPreview: (@Composable () -> Unit)? = null,
) {
    val postPreviewImage = settings.story.previewImageMode != StoryPreviewMode.OFF
    val headerPreviewImage = settings.comments.displaysHeaderPreviewImage
    SettingsCategory("Backgrounds") {
        BackgroundStyleSetting(
            "Post background", settings.story.backgroundStyle, settings.story.glassPosts,
            settings.pureBlackDarkMode, onPostSelected, tint = settings.story.tintCardsFromImages,
            previewImage = postPreviewImage,
        )
        if (onPostBlurRadiusChanged != null) {
            BlurRadiusSetting(
                title = "Post blur radius",
                radius = settings.appearance.glass.postBlurRadius,
                visible = !settings.pureBlackDarkMode && settings.story.glassPosts && postPreviewImage &&
                    settings.story.backgroundStyle == PostBackgroundStyle.RepeatImage,
                onRadiusChanged = onPostBlurRadiusChanged,
            )
        }
        SettingsDivider()
        BackgroundStyleSetting(
            "Header background", settings.comments.headerTint.backgroundStyle, settings.comments.glassHeader,
            settings.pureBlackDarkMode, onHeaderSelected,
            previewImage = headerPreviewImage,
        )
        if (onHeaderBlurRadiusChanged != null) {
            BlurRadiusSetting(
                title = "Header blur radius",
                radius = settings.appearance.glass.headerBlurRadius,
                visible = !settings.pureBlackDarkMode && settings.comments.glassHeader && headerPreviewImage &&
                    settings.comments.headerTint.backgroundStyle == PostBackgroundStyle.RepeatImage,
                onRadiusChanged = onHeaderBlurRadiusChanged,
            )
        }
        headerPreview?.invoke()
    }
}

@Composable
private fun BlurRadiusSetting(title: String, radius: Int, visible: Boolean, onRadiusChanged: (Int) -> Unit) {
    val range = GlassPreferences.BLUR_RADIUS_RANGE
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(240), expandFrom = Alignment.Top) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(240), shrinkTowards = Alignment.Top) + fadeOut(tween(180)),
    ) {
        Column {
            SettingsDivider()
            SliderSetting(
                title = title,
                valueLabel = "$radius dp",
                value = radius.toFloat(),
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = (range.last - range.first) / 2 - 1,
                onValueChange = { if (visible) onRadiusChanged(it.roundToInt()) },
            )
        }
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
