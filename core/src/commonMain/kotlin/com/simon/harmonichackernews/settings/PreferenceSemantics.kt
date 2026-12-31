package com.simon.harmonichackernews.settings

import kotlin.concurrent.Volatile

object ThemePreferences {
    const val KEY = "pref_theme"
    const val NIGHTTIME_KEY = "pref_theme_nighttime"
    const val FOLLOW_SYSTEM_KEY = "pref_theme_follow_system"
    const val MANUAL_DARK_KEY = "pref_theme_manual_dark"
    const val LIGHT_KEY = "pref_theme_light"
    const val DARK_KEY = "pref_theme_dark"
    // Keep the storage key/value for existing installations.
    const val COLOR_KEY = "pref_theme_accent"
    const val DEFAULT = "material_daynight"
    const val DEFAULT_NIGHTTIME = "dark"
    const val DEFAULT_LIGHT = "material_light"
    const val DEFAULT_DARK = "material_dark"
    const val MATERIAL_FIXED_AUTO = "material_fixed_daynight"
    const val MATERIAL_FIXED_LIGHT = "material_fixed_light"
    const val MATERIAL_FIXED_DARK = "material_fixed_dark"

    const val COLOR_SYSTEM = "default"
    const val COLOR_ORANGE = "orange"
    const val COLOR_BLUE = "blue"
    const val COLOR_VIOLET = "violet"
    const val COLOR_TEAL = "teal"
    const val COLOR_ROSE = "rose"

    fun isAutomatic(theme: String?): Boolean = when (theme) {
        DEFAULT,
        MATERIAL_FIXED_AUTO,
        "darklight_daynight",
        "amoledwhite_daynight" -> true
        else -> false
    }

    fun isDark(theme: String?): Boolean = when (theme) {
        "material_dark",
        MATERIAL_FIXED_DARK,
        "dark",
        "hacker",
        "amoled",
        "gray" -> true
        else -> false
    }

    fun selectableNighttimeTheme(theme: String?): String =
        canonicalTheme(theme).takeIf(::isDark) ?: DEFAULT_NIGHTTIME

    fun selectableLightTheme(theme: String?): String = when (val canonical = canonicalTheme(theme)) {
        "material_light", "light", "hacker_news", "white" -> canonical
        else -> pairedLightTheme(theme)
    }

    fun selectableDarkTheme(theme: String?): String = when (val canonical = canonicalTheme(theme)) {
        "material_dark", "dark", "hacker", "amoled", "gray" -> canonical
        else -> pairedDarkTheme(theme)
    }

    fun pairedLightTheme(theme: String?): String = when (theme) {
        MATERIAL_FIXED_AUTO, MATERIAL_FIXED_LIGHT, MATERIAL_FIXED_DARK -> DEFAULT_LIGHT
        "darklight_daynight", "light", "dark", "gray" -> "light"
        "amoledwhite_daynight", "amoled", "white" -> "white"
        "hacker", "hacker_news" -> "hacker_news"
        else -> DEFAULT_LIGHT
    }

    fun pairedDarkTheme(theme: String?): String = when (theme) {
        MATERIAL_FIXED_AUTO, MATERIAL_FIXED_LIGHT, MATERIAL_FIXED_DARK -> DEFAULT_DARK
        "darklight_daynight", "light", "dark" -> "dark"
        "amoledwhite_daynight", "amoled", "white" -> "amoled"
        "hacker", "hacker_news" -> "hacker"
        "gray" -> "gray"
        else -> DEFAULT_DARK
    }

    fun sanitizeMaterialColor(value: String?): String = when (value) {
        COLOR_ORANGE, COLOR_BLUE, COLOR_VIOLET, COLOR_TEAL, COLOR_ROSE -> value
        else -> COLOR_SYSTEM
    }

    /** Old fixed/You choices now identify the same Material theme. */
    fun canonicalTheme(theme: String?): String = when (theme) {
        MATERIAL_FIXED_AUTO -> DEFAULT
        MATERIAL_FIXED_LIGHT -> DEFAULT_LIGHT
        MATERIAL_FIXED_DARK -> DEFAULT_DARK
        else -> theme ?: DEFAULT
    }

    fun isMaterial(theme: String?): Boolean = canonicalTheme(theme) in
        setOf(DEFAULT, DEFAULT_LIGHT, DEFAULT_DARK)
}

object PaletteTintPreferences {
    // Preserve the stored value for existing Muted selections.
    const val MUTED = "default"
    const val VIBRANT = "vibrant"
    const val DOMINANT = "dominant"
    const val DEFAULT = MUTED
    const val MIN_STRENGTH = 0
    const val MAX_STRENGTH = 200
    const val MIN_COLORFULNESS = 0
    const val MAX_COLORFULNESS = 200
    const val MIN_TONE = -20
    const val MAX_TONE = 20
    const val DEFAULT_STRENGTH = 100
    const val DEFAULT_COLORFULNESS = 110
    const val DEFAULT_TONE = 0
    const val DEFAULT_AVOID_BACKGROUND_COLOR = true

    internal class Config(
        val mode: String,
        val strength: Int,
        val colorfulness: Int,
        val tone: Int,
        val avoidBackgroundColor: Boolean,
    ) {
        // Preserve legacy four-part keys when background avoidance is enabled.
        val key = "$mode|$strength|$colorfulness|$tone" + if (avoidBackgroundColor) "" else "|false"
        val storedMode = "$key:${PreviewTintPolicy.RESULT_VERSION}"
        val strengthMultiplier: Float get() = strength / 100f
        val colorfulnessMultiplier: Float get() = colorfulness / 100f
        val toneOffset: Float get() = tone / 100f
    }

    private val defaults = Config(
        DEFAULT, DEFAULT_STRENGTH, DEFAULT_COLORFULNESS, DEFAULT_TONE, DEFAULT_AVOID_BACKGROUND_COLOR,
    )

    // Feed rows and image workers share the current preference. A racing change only replaces
    // this immutable entry, and never changes the result returned for another caller's key.
    @Volatile private var recent = defaults

    fun sanitizeMode(modeOrConfigKey: String?): String = when (modePart(modeOrConfigKey)) {
        MUTED -> MUTED
        VIBRANT -> VIBRANT
        DOMINANT -> DOMINANT
        else -> DEFAULT
    }

    fun configKey(
        mode: String?,
        strength: Int,
        colorfulness: Int,
        tone: Int,
        avoidBackgroundColor: Boolean = DEFAULT_AVOID_BACKGROUND_COLOR,
    ): String = config(
        sanitizeMode(mode),
        clampStrength(strength),
        clampColorfulness(colorfulness),
        clampTone(tone),
        avoidBackgroundColor,
    ).key

    fun normalizeConfigKey(modeOrConfigKey: String?): String = config(modeOrConfigKey).key

    internal fun config(value: String?): Config {
        if (value == null || value == DEFAULT || value == defaults.key) return defaults
        val cached = recent
        if (value == cached.key) return cached
        val parts = value.split('|', limit = 6)
        return config(
            sanitizeMode(parts[0]),
            clampStrength(parts.getOrNull(1)?.toIntOrNull() ?: DEFAULT_STRENGTH),
            clampColorfulness(parts.getOrNull(2)?.toIntOrNull() ?: DEFAULT_COLORFULNESS),
            clampTone(parts.getOrNull(3)?.toIntOrNull() ?: DEFAULT_TONE),
            parts.getOrNull(4)?.toBooleanStrictOrNull() ?: DEFAULT_AVOID_BACKGROUND_COLOR,
        )
    }

    private fun config(
        mode: String,
        strength: Int,
        colorfulness: Int,
        tone: Int,
        avoidBackgroundColor: Boolean,
    ): Config {
        val cached = recent
        if (mode == cached.mode && strength == cached.strength && colorfulness == cached.colorfulness &&
            tone == cached.tone && avoidBackgroundColor == cached.avoidBackgroundColor) return cached
        return Config(mode, strength, colorfulness, tone, avoidBackgroundColor).also { recent = it }
    }

    fun strength(value: String?): Int = config(value).strength
    fun colorfulness(value: String?): Int = config(value).colorfulness
    fun avoidBackgroundColor(value: String?): Boolean = config(value).avoidBackgroundColor
    fun tone(value: String?): Int = config(value).tone
    fun strengthMultiplier(value: String?): Float = config(value).strengthMultiplier
    fun colorfulnessMultiplier(value: String?): Float = config(value).colorfulnessMultiplier
    fun toneOffset(value: String?): Float = config(value).toneOffset
    fun modeLabel(value: String?): String = when (sanitizeMode(value)) {
        VIBRANT -> "Vibrant"
        DOMINANT -> "Dominant"
        else -> "Muted"
    }

    fun summary(value: String?): String {
        val label = modeLabel(value)
        return if (
            strength(value) == DEFAULT_STRENGTH &&
            colorfulness(value) == DEFAULT_COLORFULNESS &&
            tone(value) == DEFAULT_TONE &&
            avoidBackgroundColor(value) == DEFAULT_AVOID_BACKGROUND_COLOR
        ) {
            label
        } else {
            "$label, adjusted"
        }
    }

    fun clampStrength(value: Int): Int = value.coerceIn(MIN_STRENGTH, MAX_STRENGTH)
    fun clampColorfulness(value: Int): Int =
        value.coerceIn(MIN_COLORFULNESS, MAX_COLORFULNESS)

    fun clampTone(value: Int): Int = value.coerceIn(MIN_TONE, MAX_TONE)

    private fun modePart(value: String?): String = value.orEmpty().substringBefore('|')
}

object DisplayStylePreferences {
    const val FLAT = "flat"
    const val STANDARD = "standard"
    const val RAISED = "raised"
    const val OUTLINED = "outlined"
    /** Legacy stored value, read as Raised. */
    const val CARD = "card"
}

enum class DisplayStyle(val storedValue: String) {
    FLAT(DisplayStylePreferences.FLAT),
    STANDARD(DisplayStylePreferences.STANDARD),
    RAISED(DisplayStylePreferences.RAISED),
    OUTLINED(DisplayStylePreferences.OUTLINED);

    companion object {
        fun fromStored(value: String?): DisplayStyle =
            if (value == DisplayStylePreferences.CARD) RAISED
            else entries.firstOrNull { it.storedValue == value } ?: STANDARD

        fun forStories(value: String?, tintEnabled: Boolean): DisplayStyle =
            fromStored(value).let { if (it == FLAT && tintEnabled) STANDARD else it }
    }
}

enum class CommentSortingPreference(val storedValue: String, val label: String) {
    DEFAULT("Default", "Default"),
    NEWEST_FIRST("Newest first", "Newest first"),
    OLDEST_FIRST("Oldest first", "Oldest first"),
    REPLY_COUNT("Reply count", "Reply count");

    companion object {
        fun fromStored(value: String?): CommentSortingPreference =
            entries.firstOrNull { it.storedValue == value } ?: DEFAULT
    }
}

enum class CommentsProvider(val storedValue: String, val label: String) {
    ALGOLIA("algolia", "Algolia API"),
    OFFICIAL("official", "Official Hacker News API");

    companion object {
        fun fromStored(value: String?): CommentsProvider =
            entries.firstOrNull { it.storedValue == value } ?: ALGOLIA
    }
}

enum class CommentVolumeNavigationMode(val storedValue: String, val label: String) {
    DISABLED("disabled", "Disabled"),
    TOP_LEVEL("top_level", "Top level comments"),
    ALL("all", "All comments");

    companion object {
        fun fromStored(value: String?): CommentVolumeNavigationMode =
            entries.firstOrNull { it.storedValue == value } ?: DISABLED
    }
}

object CommentNavigationPreferences {
    const val DISABLED = "disabled"
    const val TOP_LEVEL = "top_level"
}

enum class CommentIndicatorThickness(val storedValue: String, val label: String, val widthDp: Float) {
    THIN("thin", "Thin", 1.5f),
    STANDARD("standard", "Standard", 3f),
    WIDE("wide", "Wide", 5f);

    companion object {
        fun fromStored(value: String?): CommentIndicatorThickness =
            entries.firstOrNull { it.storedValue == value } ?: STANDARD
    }
}

object CommentDepthPreferences {
    const val THEME_DEFAULT = "theme_default"
    const val MATERIAL_YOU = "material_you"
    const val COLORS = "colors"
    const val AUTHOR = "author"
    const val MONOCHROME = "monochrome"
    const val NONE = "none"

    fun sanitizeMode(mode: String): String = when (mode) {
        MATERIAL_YOU, COLORS, AUTHOR, MONOCHROME, NONE -> mode
        else -> THEME_DEFAULT
    }

    fun shouldShowIndicators(mode: String): Boolean = sanitizeMode(mode) != NONE

    fun modeLabel(mode: String): String = when (sanitizeMode(mode)) {
        MATERIAL_YOU -> "Theme colors"
        COLORS -> "Colorful"
        AUTHOR -> "Author"
        MONOCHROME -> "Monochrome"
        NONE -> "None"
        else -> "Theme colors"
    }
}

object FaviconPreferences {
    const val GOOGLE = "Google"
    const val DUCK_DUCK_GO = "DuckDuckGo"
    const val TWENTY = "Twenty icons"

    fun sanitizeProvider(provider: String?): String = when (provider) {
        DUCK_DUCK_GO, TWENTY -> provider
        else -> GOOGLE
    }
}

object WebViewPreferences {
    const val DEFAULT_MINIMUM_BATTERY = 0
    const val PRELOAD_ALWAYS = "always"
    const val PRELOAD_WIFI_ONLY = "onlywifi"
    const val PRELOAD_NEVER = "never"

    fun sanitizePreloadMode(mode: String?): String = when (mode) {
        PRELOAD_ALWAYS, PRELOAD_WIFI_ONLY -> mode
        else -> PRELOAD_NEVER
    }

    fun clampBatteryPercent(value: Int): Int = value.coerceIn(0, 100)
}

enum class WebViewPreloadMode(val storedValue: String, val label: String) {
    ALWAYS(WebViewPreferences.PRELOAD_ALWAYS, "Always"),
    WIFI_ONLY(WebViewPreferences.PRELOAD_WIFI_ONLY, "Only on WiFi"),
    NEVER(WebViewPreferences.PRELOAD_NEVER, "Never");

    fun summary(minimumBattery: Int): String {
        if (this == NEVER) return label
        val battery = WebViewPreferences.clampBatteryPercent(minimumBattery)
        return if (battery == 0) "$label, any battery level" else {
            "$label, battery at least $battery%"
        }
    }

    companion object {
        fun fromStored(value: String?): WebViewPreloadMode =
            entries.firstOrNull { it.storedValue == value } ?: NEVER
    }
}

enum class StoryPreviewMode(val storedValue: String) {
    OFF("off"),
    SMALL("small"),
    MEDIUM("medium"),
    LARGE("large");

    companion object {
        fun fromStored(value: String?): StoryPreviewMode =
            entries.firstOrNull { it.storedValue == value } ?: MEDIUM
    }
}

object StoryCachePreferences {
    const val DEFAULT_COUNT = 20
    const val MIN_COUNT = 5
    const val MAX_COUNT = 200
    const val STEP = 5

    fun sanitizeCount(value: Int): Int {
        val clamped = value.coerceIn(MIN_COUNT, MAX_COUNT)
        return ((clamped + STEP / 2) / STEP) * STEP
    }
}

object AdditionalFrontpagePreferences {
    const val CLASSIC = "Classic"
    const val BEST_COMMENTS = "Best Comments"
    const val HIGHLIGHTS = "Highlights"
    const val ACTIVE = "Active"
    const val POOL = "Pool"
    const val ASKNEW = "New Ask HN"
    const val INVITED = "Invited reposts"
    const val LAUNCHES = "Launch HN"
    const val SHOWNEW = "New Show HN"
    const val OVER_POINTS = "100+ Points"
    const val FRONT = "Front"
    const val UNSLOP = "unslop.news"
    val labels = listOf(
        CLASSIC, BEST_COMMENTS, HIGHLIGHTS, ACTIVE, POOL, ASKNEW,
        INVITED, LAUNCHES, SHOWNEW, OVER_POINTS, FRONT, UNSLOP,
    )

    fun isLabel(value: String?): Boolean = value in labels

    fun sanitize(enabled: Set<String>?): Set<String> =
        labels.filterTo(linkedSetOf()) { it in enabled.orEmpty() }

    fun summary(enabled: Set<String>?): String =
        sanitize(enabled).takeIf(Set<String>::isNotEmpty)?.joinToString(", ") ?: "Off"
}
