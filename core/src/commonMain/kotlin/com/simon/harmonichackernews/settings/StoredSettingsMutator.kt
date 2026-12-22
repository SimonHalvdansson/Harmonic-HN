package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.StoryTypeMenuPolicy
import com.simon.harmonichackernews.network.NitterInstance
import com.simon.harmonichackernews.data.LinkPreviewType
import com.simon.harmonichackernews.utils.ArchiveRedirectPolicy

/** Writes typed settings without exposing a platform preference API to UI code. */
class StoredSettingsMutator(
    private val store: KeyValueStore,
) {
    fun setStoryBoolean(preference: StoryBooleanPreference, value: Boolean) {
        store.update {
            putBoolean(preference.storageKey, value)
            if (value && preference == StoryBooleanPreference.TINT_CARD_USING_PREVIEW) ensureTintedCardStyle()
        }
    }

    private fun KeyValueStore.Editor.ensureTintedCardStyle() {
        if (DisplayStyle.fromStored(store.getString(UserPreferenceKeys.STORY_DISPLAY_STYLE)) == DisplayStyle.FLAT) {
            putString(UserPreferenceKeys.STORY_DISPLAY_STYLE, DisplayStyle.STANDARD.storedValue)
        }
    }

    fun setPostBackgroundStyle(style: PostBackgroundStyle) {
        store.update { writePostBackgroundStyle(style) }
    }

    private fun KeyValueStore.Editor.writePostBackgroundStyle(
        style: PostBackgroundStyle,
        enableTint: Boolean = style == PostBackgroundStyle.Gradient,
    ) {
        putBoolean(UserPreferenceKeys.GRADIENT_POSTS, style == PostBackgroundStyle.Gradient)
        putBoolean(UserPreferenceKeys.REPEAT_STORY_IMAGE, style == PostBackgroundStyle.RepeatImage)
        if (enableTint) {
            putBoolean(UserPreferenceKeys.TINT_CARD_USING_PREVIEW, true)
            ensureTintedCardStyle()
        }
    }

    fun setHeaderBackgroundStyle(style: PostBackgroundStyle) {
        store.update { writeHeaderBackgroundStyle(style) }
    }

    fun setPostBlurRadius(radius: Int) =
        store.putInt(UserPreferenceKeys.POST_BLUR_RADIUS, radius.coerceIn(GlassPreferences.BLUR_RADIUS_RANGE))

    fun setHeaderBlurRadius(radius: Int) =
        store.putInt(UserPreferenceKeys.HEADER_BLUR_RADIUS, radius.coerceIn(GlassPreferences.BLUR_RADIUS_RANGE))

    private fun KeyValueStore.Editor.writeHeaderBackgroundStyle(style: PostBackgroundStyle) {
        val tint = when (style) {
            PostBackgroundStyle.Gradient -> CommentsHeaderTint.GRADIENT
            PostBackgroundStyle.RepeatImage -> CommentsHeaderTint.REPEAT_IMAGE
            // Off and Theme already produce solid backgrounds. Keep the user's tint source.
            PostBackgroundStyle.Solid -> storedHeaderTint().takeIf { it.backgroundStyle == PostBackgroundStyle.Solid }
                ?: CommentsHeaderTint.IMAGE
        }
        writeHeaderTint(tint)
    }

    private fun storedHeaderTint(): CommentsHeaderTint {
        val legacyEnabled = store.getBoolean(UserPreferenceKeys.COMMENTS_HEADER_TINT, true) &&
            store.getBoolean(UserPreferenceKeys.TINT_CARD_USING_PREVIEW, true)
        return CommentsHeaderTint.fromStored(
            store.getString(UserPreferenceKeys.COMMENTS_HEADER_TINT_SOURCE),
            if (legacyEnabled) CommentsHeaderTint.IMAGE else CommentsHeaderTint.OFF,
        )
    }

    fun setStoryString(preference: StoryStringPreference, value: String) {
        when (preference) {
            StoryStringPreference.OPEN_POST_ACTION -> OpenPostAction.entries.find { it.name == value }?.let {
                store.putString(UserPreferenceKeys.OPEN_POST_ACTION, it.name)
            }
            StoryStringPreference.SCROLL_PAST_ACTION -> ScrollPastAction.entries.find { it.name == value }?.let {
                store.putString(UserPreferenceKeys.SCROLL_PAST_ACTION, it.name)
            }
            StoryStringPreference.CATEGORY_TAG_LOCATION -> store.putString(UserPreferenceKeys.CATEGORY_TAG_LOCATION,
                CategoryTagLocation.fromStored(value).storedValue)
            StoryStringPreference.DISPLAY_STYLE -> store.putString(
                UserPreferenceKeys.STORY_DISPLAY_STYLE,
                DisplayStyle.forStories(
                    value,
                    store.getBoolean(UserPreferenceKeys.TINT_CARD_USING_PREVIEW, true),
                ).storedValue,
            )
        }
    }

    fun setStoryPreviewMode(value: StoryPreviewMode) {
        store.putString(UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE, value.storedValue)
    }

    fun setStorySpacing(value: Int) {
        store.putInt(UserPreferenceKeys.STORY_SPACING, RowSpacingPreferences.sanitize(value))
    }

    fun setCommentSpacing(value: Int) {
        store.putInt(UserPreferenceKeys.COMMENT_SPACING, RowSpacingPreferences.sanitize(value))
    }

    fun setStoryTextSize(value: Float) {
        store.putString(
            UserPreferenceKeys.STORY_TEXT_SIZE,
            serializeFloat(TextPreferences.clampStoryTextSize(value)),
        )
    }

    fun setHotness(value: Int) {
        store.putString(UserPreferenceKeys.HOTNESS, value.toString())
    }

    fun setPreferredStoryType(value: String) {
        store.putString(UserPreferenceKeys.DEFAULT_STORY_TYPE, value)
    }

    fun setAdditionalFrontpages(value: Set<String>) {
        val enabled = AdditionalFrontpagePreferences.sanitize(value)
        val preferred = store.getString(UserPreferenceKeys.DEFAULT_STORY_TYPE)
        store.update {
            putStringSet(UserPreferenceKeys.ADDITIONAL_FRONTPAGES, enabled)
            if (AdditionalFrontpagePreferences.isLabel(preferred) && preferred !in enabled) {
                putString(UserPreferenceKeys.DEFAULT_STORY_TYPE, "Top Stories")
            }
        }
    }

    fun setFrontpageOrder(value: List<String>) {
        store.putString(
            UserPreferenceKeys.FRONTPAGE_ORDER,
            StoryTypeMenuPolicy.sanitizeOrder(value).joinToString(","),
        )
    }

    fun setFaviconProvider(value: String) {
        store.putString(
            UserPreferenceKeys.FAVICON_PROVIDER,
            FaviconPreferences.sanitizeProvider(value),
        )
    }

    fun resetStoryLayout() {
        store.update {
            storyLayoutPreferenceKeys.forEach { remove(it) }
        }
    }

    fun setCommentBoolean(preference: CommentBooleanPreference, value: Boolean) {
        if (preference == CommentBooleanPreference.COMBINE_HEADER_ACTIONS) {
            setCommentsHeaderMetaInfo(if (value) CommentsHeaderMetaInfo.BUTTONS else CommentsHeaderMetaInfo.SMALL)
        } else if (preference == CommentBooleanPreference.HEADER_TINT) {
            setCommentsHeaderTint(if (value) CommentsHeaderTint.IMAGE else CommentsHeaderTint.OFF)
        } else if (preference == CommentBooleanPreference.SWIPE_BACK) {
            store.putBoolean(preference.storageKey, !value)
        } else store.putBoolean(preference.storageKey, value)
    }

    fun resetCommentsHeaderButtons() {
        store.update { CommentsHeaderButton.entries.forEach { remove(it.storageKey) } }
    }

    fun setCommentsHeaderButton(button: CommentsHeaderButton, shown: Boolean) {
        if (button.configurable) store.putBoolean(button.storageKey, shown)
    }

    fun setCommentsHeaderTint(value: CommentsHeaderTint) {
        store.update { writeHeaderTint(value) }
    }

    private fun KeyValueStore.Editor.writeHeaderTint(value: CommentsHeaderTint) {
        putString(UserPreferenceKeys.COMMENTS_HEADER_TINT_SOURCE, value.storedValue)
        putBoolean(UserPreferenceKeys.COMMENTS_HEADER_TINT, value != CommentsHeaderTint.OFF)
    }

    fun setCommentsHeaderImage(value: CommentsHeaderImage) {
        store.update {
            putBoolean(UserPreferenceKeys.COMMENTS_HEADER_PREVIEW_IMAGE, value != CommentsHeaderImage.OFF)
            putString(UserPreferenceKeys.COMMENTS_HEADER_LAYOUT,
                if (value == CommentsHeaderImage.LARGE) CommentsHeaderLayout.STANDARD.storedValue
                else CommentsHeaderLayout.BALANCED.storedValue)
        }
    }

    fun setCommentsHeaderMetaInfo(value: CommentsHeaderMetaInfo) {
        store.update {
            putString(UserPreferenceKeys.COMMENTS_HEADER_META_INFO, value.storedValue)
            putBoolean(UserPreferenceKeys.COMMENTS_COMBINE_HEADER_ACTIONS, value == CommentsHeaderMetaInfo.BUTTONS)
        }
    }

    fun setCommentsHeaderLayout(value: CommentsHeaderLayout) {
        store.putString(UserPreferenceKeys.COMMENTS_HEADER_LAYOUT, value.storedValue)
    }

    fun setCommentsHeaderEdge(value: CommentsHeaderEdge) {
        store.putString(UserPreferenceKeys.COMMENTS_HEADER_EDGE, value.storedValue)
    }

    fun setCollectedLinksMode(mode: CollectedLinksMode) {
        store.update {
            putBoolean(UserPreferenceKeys.COLLECT_LINKS_IN_COMMENTS, mode != CollectedLinksMode.Off)
            putBoolean(UserPreferenceKeys.EXPAND_COLLECTED_LINKS, mode == CollectedLinksMode.Expanded)
        }
    }

    fun setCommentDisplayStyle(value: String) {
        setCommentDisplayStyle(DisplayStyle.fromStored(value))
    }

    fun setCommentDisplayStyle(value: DisplayStyle) {
        store.putString(UserPreferenceKeys.COMMENT_DISPLAY_STYLE, value.storedValue)
    }

    fun setCommentTextSize(value: Float) {
        store.putString(
            UserPreferenceKeys.COMMENT_TEXT_SIZE,
            serializeFloat(TextPreferences.clampCommentTextSize(value)),
        )
    }

    fun setCommentSorting(value: String) {
        setCommentSorting(CommentSortingPreference.fromStored(value))
    }

    fun setCommentSorting(value: CommentSortingPreference) {
        store.putString(UserPreferenceKeys.COMMENT_SORTING, value.storedValue)
    }

    fun setCommentsProvider(value: String) {
        setCommentsProvider(CommentsProvider.fromStored(value))
    }

    fun setCommentsProvider(value: CommentsProvider) {
        store.putString(UserPreferenceKeys.COMMENTS_PROVIDER, value.storedValue)
    }

    fun setCommentsVolumeNavigation(value: String) {
        setCommentsVolumeNavigation(CommentVolumeNavigationMode.fromStored(value))
    }

    fun setCommentsVolumeNavigation(value: CommentVolumeNavigationMode) {
        store.putString(UserPreferenceKeys.COMMENTS_VOLUME_NAVIGATION, value.storedValue)
    }

    fun setReadingBoolean(preference: ReadingBooleanPreference, value: Boolean) {
        store.putBoolean(preference.storageKey, value)
    }

    fun setNitterInstanceUrl(value: String): Boolean {
        val normalized = NitterInstance.normalize(value) ?: return false
        store.putString(UserPreferenceKeys.NITTER_INSTANCE_URL, normalized)
        return true
    }

    fun setLinkPreviewEnabled(type: LinkPreviewType, enabled: Boolean) {
        store.putBoolean(type.preferenceKey, enabled)
        if (type == LinkPreviewType.TWITTER_X && enabled) {
            store.putBoolean(UserPreferenceKeys.REDIRECT_NITTER, true)
        }
    }

    fun setReaderModeLineHeight(value: ReaderLineHeight) {
        store.putString(UserPreferenceKeys.READER_MODE_LINE_HEIGHT, value.storedValue)
    }

    fun setReaderModeFontSize(value: Int) {
        store.putInt(
            UserPreferenceKeys.READER_MODE_FONT_SIZE,
            TextPreferences.clampReaderModeFontSize(value),
        )
    }

    fun setWebViewPreload(mode: String, minimumBattery: Int) {
        setWebViewPreload(WebViewPreloadMode.fromStored(mode), minimumBattery)
    }

    fun setWebViewPreload(mode: WebViewPreloadMode, minimumBattery: Int) {
        store.putString(UserPreferenceKeys.PRELOAD_WEBVIEW, mode.storedValue)
        store.putInt(
            UserPreferenceKeys.PRELOAD_WEBVIEW_MINIMUM_BATTERY,
            WebViewPreferences.clampBatteryPercent(minimumBattery),
        )
    }

    fun setCommentsPreload(mode: WebViewPreloadMode, minimumBattery: Int) {
        store.update {
            putString(UserPreferenceKeys.PRELOAD_COMMENTS_MODE, mode.storedValue)
            putInt(
                UserPreferenceKeys.PRELOAD_COMMENTS_MINIMUM_BATTERY,
                WebViewPreferences.clampBatteryPercent(minimumBattery),
            )
        }
    }

    fun setArchiveRedirectDomains(domains: List<String>) {
        val normalized = ArchiveRedirectPolicy.parseDomains(domains.joinToString(","))
        store.putString(UserPreferenceKeys.ARCHIVE_REDIRECT_DOMAINS, normalized.joinToString(","))
    }

    fun setSplitRatio(orientation: SplitOrientation, value: Float) {
        val ratio = SplitRatioPreferences.sanitize(value) ?: return
        val key = when (orientation) {
            SplitOrientation.Portrait -> UserPreferenceKeys.SPLIT_RATIO_PORTRAIT
            SplitOrientation.Landscape -> UserPreferenceKeys.SPLIT_RATIO_LANDSCAPE
        }
        store.putFloat(key, ratio)
    }

    fun setAppearanceBoolean(preference: AppearanceBooleanPreference, value: Boolean) {
        store.putBoolean(preference.storageKey, value)
    }

    fun setExtraSidePadding(value: ExtraSidePadding) {
        store.putString(UserPreferenceKeys.EXTRA_SIDE_PADDING, value.storedValue)
    }

    fun setStoryOpeningMode(value: StoryOpeningMode) {
        store.putString(UserPreferenceKeys.STORY_OPENING_MODE, value.storedValue)
    }

    fun setStoryListSelector(value: StoryListSelector) {
        store.putString(UserPreferenceKeys.STORY_LIST_SELECTOR, value.storedValue)
    }

    fun setColorScheme(value: String) {
        val current = ColorSchemePreferences.read(store)
        val scheme = ColorSchemePreferences.sanitize(value)
        ColorSchemePreferences.write(store, current.copy(light = scheme, dark = scheme, coupled = true))
    }

    fun setColorStyle(value: ColorSchemeStyle) {
        val current = ColorSchemePreferences.read(store)
        ColorSchemePreferences.write(store, current.copy(lightStyle = value, darkStyle = value, coupled = true))
    }

    fun setPureBlackTint(value: String, nighttime: Boolean) {
        val key = if (nighttime) ColorSchemePreferences.NIGHTTIME_PURE_BLACK_TINT_KEY else ColorSchemePreferences.PURE_BLACK_TINT_KEY
        store.putString(key, ColorSchemePreferences.sanitizeTint(value))
    }

    fun setNighttimeColorStyle(value: ColorSchemeStyle) = ColorSchemePreferences.write(
        store, ColorSchemePreferences.read(store).copy(nighttimeStyle = value),
    )

    fun setNighttimeColorScheme(value: String) = ColorSchemePreferences.write(
        store, ColorSchemePreferences.read(store).copy(nighttime = ColorSchemePreferences.sanitize(value)),
    )

    fun setFollowSystem(value: Boolean) =
        store.putBoolean(ThemePreferences.FOLLOW_SYSTEM_KEY, value)

    fun setManualDark(value: Boolean) = store.putBoolean(ThemePreferences.MANUAL_DARK_KEY, value)

    fun setGeneralBoolean(preference: GeneralBooleanPreference, value: Boolean) {
        store.putBoolean(preference.storageKey, value)
    }

    fun setDebugBoolean(preference: DebugBooleanPreference, value: Boolean) {
        store.putBoolean(preference.storageKey, value)
    }

    fun setStoryLoadFailurePercent(value: Int) {
        store.putInt(UserPreferenceKeys.STORY_LOAD_FAILURE_PERCENT, value.coerceIn(0, 100))
    }

    fun setSurfaceEffectMode(value: SurfaceEffectMode) {
        store.update { applySurfaceEffectMode(value) }
    }

    private fun KeyValueStore.Editor.applySurfaceEffectMode(value: SurfaceEffectMode) {
        writeSurfaceEffectMode(value)
        val background = when (value) {
            SurfaceEffectMode.Solid -> PostBackgroundStyle.Solid
            SurfaceEffectMode.Frosted -> PostBackgroundStyle.Gradient
            SurfaceEffectMode.Glass -> PostBackgroundStyle.RepeatImage
        }
        writePostBackgroundStyle(background, enableTint = value != SurfaceEffectMode.Solid)
        writeHeaderBackgroundStyle(background)
    }

    private fun KeyValueStore.Editor.writeSurfaceEffectMode(value: SurfaceEffectMode) {
        putString(SurfaceEffectMode.STORAGE_KEY, value.storedValue)
        for (surface in GlassSurface.entries) {
            if (value == SurfaceEffectMode.Glass && !surface.followsAppearance) {
                putBoolean(surface.enabledKey, true)
            } else {
                remove(surface.enabledKey)
            }
        }
    }

    fun setGlassEnabled(surface: GlassSurface, enabled: Boolean) = store.putBoolean(surface.enabledKey, enabled)

    fun setGlassPreset(surface: GlassSurface, preset: GlassPreset) = store.putString(surface.presetKey, preset.name)

    fun setGlassPresetAndEnable(surface: GlassSurface, preset: GlassPreset) {
        store.update {
            putString(surface.presetKey, preset.name)
            putBoolean(surface.enabledKey, true)
        }
    }

    fun resetGlassPreset(surface: GlassSurface) = store.remove(surface.presetKey)

    private fun KeyValueStore.Editor.clearBackgroundStyles() {
        remove(UserPreferenceKeys.GRADIENT_POSTS)
        remove(UserPreferenceKeys.REPEAT_STORY_IMAGE)
        val tint = storedHeaderTint()
        if (tint != CommentsHeaderTint.OFF && tint != CommentsHeaderTint.THEME) {
            remove(UserPreferenceKeys.COMMENTS_HEADER_TINT_SOURCE)
            remove(UserPreferenceKeys.COMMENTS_HEADER_TINT)
        }
    }

    fun resetSurfaceEffects() {
        store.update {
            if (store.getString(SurfaceEffectMode.STORAGE_KEY) == SurfaceEffectMode.Glass.storedValue) {
                applySurfaceEffectMode(SurfaceEffectMode.Glass)
            } else {
                remove(SurfaceEffectMode.STORAGE_KEY)
                clearBackgroundStyles()
                GlassSurface.entries.forEach { remove(it.enabledKey) }
            }
            GlassSurface.entries.forEach { remove(it.presetKey) }
            remove(UserPreferenceKeys.POST_BLUR_RADIUS)
            remove(UserPreferenceKeys.HEADER_BLUR_RADIUS)
        }
    }

    fun applyWelcomePreset(preset: WelcomePreset) {
        store.update {
            writeSurfaceEffectMode(preset.surfaceMode)
            writePostBackgroundStyle(preset.postBackgroundStyle)
            if (preset == WelcomePreset.Glass) {
                writeHeaderBackgroundStyle(preset.postBackgroundStyle)
                GlassSurface.entries.forEach { remove(it.presetKey) }
            }
            putString(UserPreferenceKeys.STORY_DISPLAY_STYLE, preset.displayStyle.storedValue)
            putString(UserPreferenceKeys.COMMENT_DISPLAY_STYLE, preset.displayStyle.storedValue)
            putBoolean(UserPreferenceKeys.USER_AVATARS_ENABLED, preset.cards)
            putBoolean(UserPreferenceKeys.TINT_CARD_USING_PREVIEW, preset.cards)
            putString(UserPreferenceKeys.FONT, preset.font)
            putString(UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE, preset.previewMode.storedValue)
        }
    }

    fun setFont(font: String) {
        setFont(AppFont.fromStored(font))
    }

    fun setFont(font: AppFont) {
        store.putString(UserPreferenceKeys.FONT, font.storedValue)
    }

    fun setReaderModeFont(font: String) {
        setReaderModeFont(AppFont.fromStored(font))
    }

    fun setReaderModeFont(font: AppFont) {
        store.putString(UserPreferenceKeys.READER_MODE_FONT, font.storedValue)
    }

    fun setCommentDepthIndicatorMode(mode: String) {
        val sanitized = CommentDepthPreferences.sanitizeMode(mode)
        store.putString(UserPreferenceKeys.COMMENT_DEPTH_INDICATORS, sanitized)
        store.putBoolean(
            UserPreferenceKeys.MONOCHROME_COMMENT_DEPTH,
            sanitized == CommentDepthPreferences.MONOCHROME,
        )
    }

    fun setCommentDepthIndicatorsEnabled(enabled: Boolean, currentMode: String) {
        if (enabled == CommentDepthPreferences.shouldShowIndicators(currentMode)) return
        if (enabled) {
            val previousMode = CommentDepthPreferences.sanitizeMode(
                store.getString(UserPreferenceKeys.LAST_ENABLED_COMMENT_DEPTH_INDICATORS)
                    ?: CommentDepthPreferences.THEME_DEFAULT,
            )
            setCommentDepthIndicatorMode(
                previousMode.takeUnless { it == CommentDepthPreferences.NONE }
                    ?: CommentDepthPreferences.THEME_DEFAULT,
            )
        } else {
            store.putString(UserPreferenceKeys.LAST_ENABLED_COMMENT_DEPTH_INDICATORS, currentMode)
            setCommentDepthIndicatorMode(CommentDepthPreferences.NONE)
        }
    }

    fun setQuoteSpacing(value: QuoteSpacing) {
        store.putString(UserPreferenceKeys.QUOTE_SPACING, value.storedValue)
    }

    fun setQuoteHighlightColor(value: QuoteHighlightColor) {
        store.putString(UserPreferenceKeys.QUOTE_HIGHLIGHT_COLOR, value.storedValue)
    }

    fun setQuoteHighlightStyle(value: QuoteHighlightStyle) {
        store.putString(UserPreferenceKeys.QUOTE_HIGHLIGHT_STYLE, value.storedValue)
    }

    fun setCommentIndicatorThickness(value: CommentIndicatorThickness) {
        store.putString(UserPreferenceKeys.COMMENT_INDICATOR_THICKNESS, value.storedValue)
    }

    fun setUserAvatarOptions(value: UserAvatarOptions) {
        store.putString(UserPreferenceKeys.USER_AVATAR_OPTIONS, value.encode())
    }

    fun setClickedOpacity(value: Int) {
        store.putInt(UserPreferenceKeys.CLICKED_OPACITY, value.coerceIn(-100, 100))
    }

    fun setDimClickedBackground(value: Boolean) {
        store.putBoolean(UserPreferenceKeys.DIM_CLICKED_BACKGROUND, value)
    }

    fun setTranslationMode(mode: CommentTranslationMode) = store.putString(UserPreferenceKeys.TRANSLATION_MODE, mode.name)

    fun setTranslationLanguage(language: String) = store.putString(UserPreferenceKeys.TRANSLATION_LANGUAGE, language)

    fun setTranslationProvider(provider: CommentTranslationProvider) =
        store.putString(UserPreferenceKeys.TRANSLATION_PROVIDER, provider.name)

    fun setTranslationApiKey(apiKey: String) =
        store.putString(UserPreferenceKeys.TRANSLATION_API_KEY, apiKey.trim())

    fun setTranslationBaseUrl(baseUrl: String) =
        store.putString(UserPreferenceKeys.TRANSLATION_BASE_URL, baseUrl.trim())

    fun setTranslationModel(model: String) =
        store.putString(UserPreferenceKeys.TRANSLATION_MODEL, model.trim())

    fun setUserAvatarsEnabled(value: Boolean) {
        store.putBoolean(UserPreferenceKeys.USER_AVATARS_ENABLED, value)
    }

    /** Returns true when palette-derived caches must be invalidated. */
    fun setPaletteTint(
        mode: String?,
        strength: Int,
        colorfulness: Int,
        tone: Int,
        avoidBackgroundColor: Boolean = PaletteTintPreferences.DEFAULT_AVOID_BACKGROUND_COLOR,
    ): Boolean {
        val previous = paletteTintConfigKey()
        val sanitizedMode = PaletteTintPreferences.sanitizeMode(mode)
        val sanitizedStrength = PaletteTintPreferences.clampStrength(strength)
        val sanitizedColorfulness = PaletteTintPreferences.clampColorfulness(colorfulness)
        val sanitizedTone = PaletteTintPreferences.clampTone(tone)
        store.putString(UserPreferenceKeys.PALETTE_TINT_MODE, sanitizedMode)
        store.putInt(UserPreferenceKeys.PALETTE_TINT_STRENGTH, sanitizedStrength)
        store.putInt(UserPreferenceKeys.PALETTE_TINT_COLORFULNESS, sanitizedColorfulness)
        store.putInt(UserPreferenceKeys.PALETTE_TINT_TONE, sanitizedTone)
        store.putBoolean(UserPreferenceKeys.PALETTE_TINT_AVOID_BACKGROUND_COLOR, avoidBackgroundColor)
        return previous != PaletteTintPreferences.configKey(
            sanitizedMode,
            sanitizedStrength,
            sanitizedColorfulness,
            sanitizedTone,
            avoidBackgroundColor,
        )
    }

    /** Returns true when palette-derived caches must be invalidated. */
    fun clearPaletteTint(): Boolean {
        val previous = paletteTintConfigKey()
        store.update {
            clearBackgroundStyles()
            remove(UserPreferenceKeys.PALETTE_TINT_MODE)
            remove(UserPreferenceKeys.PALETTE_TINT_STRENGTH)
            remove(UserPreferenceKeys.PALETTE_TINT_COLORFULNESS)
            remove(UserPreferenceKeys.PALETTE_TINT_TONE)
            remove(UserPreferenceKeys.PALETTE_TINT_AVOID_BACKGROUND_COLOR)
        }
        return previous != defaultPaletteTintConfigKey()
    }

    private fun paletteTintConfigKey(): String = PaletteTintPreferences.configKey(
        store.getString(UserPreferenceKeys.PALETTE_TINT_MODE, PaletteTintPreferences.DEFAULT),
        store.getInt(
            UserPreferenceKeys.PALETTE_TINT_STRENGTH,
            PaletteTintPreferences.DEFAULT_STRENGTH,
        ),
        store.getInt(
            UserPreferenceKeys.PALETTE_TINT_COLORFULNESS,
            PaletteTintPreferences.DEFAULT_COLORFULNESS,
        ),
        store.getInt(
            UserPreferenceKeys.PALETTE_TINT_TONE,
            PaletteTintPreferences.DEFAULT_TONE,
        ),
        store.getBoolean(
            UserPreferenceKeys.PALETTE_TINT_AVOID_BACKGROUND_COLOR,
            PaletteTintPreferences.DEFAULT_AVOID_BACKGROUND_COLOR,
        ),
    )

    private fun defaultPaletteTintConfigKey(): String = PaletteTintPreferences.configKey(
        PaletteTintPreferences.DEFAULT,
        PaletteTintPreferences.DEFAULT_STRENGTH,
        PaletteTintPreferences.DEFAULT_COLORFULNESS,
        PaletteTintPreferences.DEFAULT_TONE,
    )

    private fun serializeFloat(value: Float): String =
        if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()

    private companion object {
        val storyLayoutPreferenceKeys = setOf(
            UserPreferenceKeys.STORY_SPACING,
            UserPreferenceKeys.STORY_DIVIDERS,
            UserPreferenceKeys.CATEGORY_TAG_LOCATION,
            UserPreferenceKeys.STORY_PREVIEW_IMAGE_MODE,
            UserPreferenceKeys.STORY_PREVIEW_IMAGE_BORDERLESS,
            UserPreferenceKeys.STORY_TEXT_SIZE,
            UserPreferenceKeys.STORY_DISPLAY_STYLE,
            UserPreferenceKeys.GLASS_POSTS,
            UserPreferenceKeys.GRADIENT_POSTS,
            UserPreferenceKeys.REPEAT_STORY_IMAGE,
            UserPreferenceKeys.TINT_CARD_USING_PREVIEW,
            UserPreferenceKeys.COMPACT_VIEW,
            UserPreferenceKeys.SHOW_STORY_SUMMARY,
            UserPreferenceKeys.THUMBNAILS,
            UserPreferenceKeys.SHOW_POINTS,
            UserPreferenceKeys.COMPACT_POINTS,
            UserPreferenceKeys.INCLUDE_TOP_LEVEL_DOMAIN,
            UserPreferenceKeys.SHOW_COMMENTS_COUNT,
            UserPreferenceKeys.SHOW_INDEX,
            UserPreferenceKeys.LEFT_ALIGN,
            UserPreferenceKeys.HOTNESS,
        )
    }
}
