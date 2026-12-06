package com.simon.harmonichackernews.settings

enum class SurfaceEffectMode(val storedValue: String) {
    Solid("solid"), Frosted("frosted"), Glass("glass");

    companion object {
        internal const val STORAGE_KEY = "pref_surface_effect"

        fun fromStored(value: String?, default: SurfaceEffectMode = Frosted): SurfaceEffectMode =
            entries.firstOrNull { it.storedValue == value } ?: default
    }
}

enum class PostBackgroundStyle(val label: String) {
    Solid("Solid"), Gradient("Gradient"), RepeatImage("Blurred image");

    fun effective(glass: Boolean, tint: Boolean = true, previewImage: Boolean = true): PostBackgroundStyle = when {
        this == RepeatImage && (!glass || !previewImage) -> Solid
        this == Gradient && !tint -> Solid
        else -> this
    }

    companion object {
        fun fromStored(gradient: Boolean, repeatImage: Boolean) = when {
            gradient -> Gradient
            repeatImage -> RepeatImage
            else -> Solid
        }
    }
}

enum class GlassPreset {
    Clear, Ripple, Prism, Satin, Frost, Milk;

    companion object {
        fun fromStored(value: String?, fallback: GlassPreset): GlassPreset = entries.firstOrNull { it.name == value } ?: fallback
    }
}

enum class GlassSurface(val label: String, internal val enabledKey: String, val defaultPreset: GlassPreset) {
    Dialogs("Dialogs", "pref_glass_dialogs", GlassPreset.Frost),
    FloatingButtons("Floating button", "pref_glass_floating_buttons", GlassPreset.Prism),
    Buttons("Button", "pref_glass_buttons", GlassPreset.Satin),
    Posts("Posts", UserPreferenceKeys.GLASS_POSTS, GlassPreset.Satin),
    Header("Post header", UserPreferenceKeys.GLASS_HEADER, GlassPreset.Prism),
    Comments("Comments", "pref_glass_comments", GlassPreset.Milk),
    Menus("Menus", "pref_glass_menus", GlassPreset.Frost);

    internal val presetKey = "${enabledKey}_preset"
    internal val followsAppearance get() = this == Dialogs || this == FloatingButtons || this == Buttons
}

data class GlassPreferences(
    val enabled: Map<GlassSurface, Boolean> = emptyMap(),
    val presets: Map<GlassSurface, GlassPreset> = emptyMap(),
    val postBlurRadius: Int = DEFAULT_BLUR_RADIUS,
    val headerBlurRadius: Int = DEFAULT_BLUR_RADIUS,
) {
    fun preset(surface: GlassSurface): GlassPreset = presets[surface] ?: surface.defaultPreset

    companion object {
        const val DEFAULT_BLUR_RADIUS = 24
        val BLUR_RADIUS_RANGE = 8..40
    }
}

data class SurfaceEffectPreferences(
    val mode: SurfaceEffectMode = SurfaceEffectMode.Frosted,
    val glass: GlassPreferences = GlassPreferences(),
    val pureBlackDarkMode: Boolean = false,
) {
    fun forcedFlat(surface: GlassSurface): Boolean = pureBlackDarkMode && when (surface) {
        GlassSurface.Posts, GlassSurface.Header, GlassSurface.Comments -> true
        else -> false
    }

    fun modeFor(surface: GlassSurface): SurfaceEffectMode {
        if (forcedFlat(surface)) return SurfaceEffectMode.Solid
        val inherited = if (surface.followsAppearance) mode else SurfaceEffectMode.Solid
        return when (glass.enabled[surface]) {
            true -> SurfaceEffectMode.Glass
            false -> if (inherited == SurfaceEffectMode.Glass) SurfaceEffectMode.Solid else inherited
            null -> inherited
        }
    }
}
