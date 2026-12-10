package com.simon.harmonichackernews.settings

enum class WelcomePreset(val surfaceMode: SurfaceEffectMode) {
    Glass(SurfaceEffectMode.Glass), Expressive(SurfaceEffectMode.Frosted), Simple(SurfaceEffectMode.Solid);

    val cards get() = this != Simple
    val postBackgroundStyle get() = if (this == Glass) PostBackgroundStyle.RepeatImage else PostBackgroundStyle.Solid
    val displayStyle get() = if (cards) DisplayStyle.STANDARD else DisplayStyle.FLAT
    val font get() = if (cards) "googlesansflexrounded" else "productsans"
    val previewMode get() = if (cards) StoryPreviewMode.MEDIUM else StoryPreviewMode.OFF

    companion object {
        fun current(settings: AppSettings): WelcomePreset = when {
            settings.appearance.surfaceEffectMode == SurfaceEffectMode.Glass -> Glass
            settings.story.displayStyle == DisplayStyle.FLAT -> Simple
            else -> Expressive
        }
    }
}
