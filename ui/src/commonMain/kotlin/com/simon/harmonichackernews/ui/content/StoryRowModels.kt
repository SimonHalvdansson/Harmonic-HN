package com.simon.harmonichackernews.ui.content

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.network.FaviconUrlBuilder
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.network.resolvedImageUrl
import com.simon.harmonichackernews.network.StoryResourceTintKind
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.presentation.StoryListResourceRuntime
import com.simon.harmonichackernews.settings.PaletteTintPreferences
import com.simon.harmonichackernews.settings.StoryPreviewTintState
import com.simon.harmonichackernews.utils.DomainNamePolicy
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import kotlin.time.Clock

internal fun StoryListItemSnapshot.linkPreviewDescription(resolved: String?): String? =
    resolved?.takeIf(String::isNotBlank) ?: presentation.linkSummaryDescription
        ?.takeIf { presentation.linkSummaryLoaded && it.isNotBlank() }

data class StoryHeaderTintPresentation(
    val previewImageUrl: String?,
    val previewImageAvailable: Boolean,
    val faviconUrl: String?,
    val paletteMode: String,
    val initialTintArgb: Int?,
    val initialTintKind: StoryResourceTintKind?,
)

// A comment's URL identifies the thread itself. A self post, including Ask HN, still has a site.
internal fun StoryListItemSnapshot.headerSiteDomain(): String? =
    if (isComment) null else DomainNamePolicy.fromUrl(url.orEmpty())

internal fun StoryListItemSnapshot.headerImageUrl(resource: StoryPreviewResourceState?): String? =
    if (isComment) null else resource.resolvedImageUrl(previewImageUrl)

/** Shared tint/source resolution used by every comments-header host. */
fun storyHeaderTintPresentation(
    story: StoryListItemSnapshot,
    previewResource: StoryPreviewResourceState?,
    faviconProvider: String,
    paletteTintMode: String,
    tintBaseColor: Int,
    tintStore: StoryResourceTintStore,
): StoryHeaderTintPresentation {
    val paletteMode = PaletteTintPreferences.normalizeConfigKey(paletteTintMode)
    val faviconUrl = story.headerSiteDomain()?.let { FaviconUrlBuilder.faviconUrlForHost(it, faviconProvider) }
    val previewImageUrl = story.headerImageUrl(previewResource)
    val previewFailed = previewResource?.imageLoadFailed == true
    val previewAvailable = !previewImageUrl.isNullOrBlank() && !previewFailed
    val persistedPreviewTint = previewImageUrl?.takeIf { previewAvailable }?.let { sourceUrl ->
        tintStore.read(
            story.id,
            StoryResourceTintKind.PREVIEW_IMAGE,
            sourceUrl,
            tintBaseColor,
            StoryPreviewTintState.storedMode(paletteMode),
        )?.tintColorArgb
    }
    val resourceTint = previewResource?.previewTint
    val snapshotPreviewTint = story.presentation.previewTint
    val previewTint = when {
        persistedPreviewTint != null -> persistedPreviewTint
        resourceTint != null && resourceTint.sourceUrl == previewImageUrl &&
            resourceTint.baseColorArgb == tintBaseColor &&
            StoryPreviewTintState.isModeCurrent(resourceTint.paletteConfigKey, paletteMode) ->
            resourceTint.tintColorArgb
        snapshotPreviewTint?.loaded == true && snapshotPreviewTint.sourceUrl == previewImageUrl &&
            snapshotPreviewTint.baseColorArgb == tintBaseColor &&
            StoryPreviewTintState.isModeCurrent(snapshotPreviewTint.mode, paletteMode) ->
            snapshotPreviewTint.colorArgb
        else -> null
    }
    val persistedFaviconTint = faviconUrl?.let { sourceUrl ->
        tintStore.read(
            story.id,
            StoryResourceTintKind.FAVICON,
            sourceUrl,
            tintBaseColor,
            StoryPreviewTintState.storedMode(paletteMode),
        )?.tintColorArgb
    }
    val snapshotFaviconTint = story.presentation.faviconTint
    val faviconTint = persistedFaviconTint ?: snapshotFaviconTint?.colorArgb?.takeIf {
        faviconUrl != null && snapshotFaviconTint.loaded && snapshotFaviconTint.baseColorArgb == tintBaseColor &&
            StoryPreviewTintState.isModeCurrent(snapshotFaviconTint.mode, paletteMode) &&
            snapshotFaviconTint.sourceUrl == faviconUrl
    }
    val initialTintKind = when {
        previewAvailable && previewTint != null -> StoryResourceTintKind.PREVIEW_IMAGE
        faviconTint != null -> StoryResourceTintKind.FAVICON
        else -> null
    }
    return StoryHeaderTintPresentation(
        previewImageUrl = previewImageUrl,
        previewImageAvailable = previewAvailable,
        faviconUrl = faviconUrl,
        paletteMode = paletteMode,
        initialTintArgb = when (initialTintKind) {
            StoryResourceTintKind.PREVIEW_IMAGE -> previewTint
            StoryResourceTintKind.FAVICON -> faviconTint
            null -> null
        },
        initialTintKind = initialTintKind,
    )
}

/** Immutable story-row mapping used by the Stories feature boundary. */
fun storyRowModel(
    item: StoryListItemSnapshot,
    position: Int,
    settings: StoryDisplaySettings,
    previewResource: StoryPreviewResourceState?,
    tintBaseColor: Int,
    tintStore: StoryResourceTintStore,
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
): StoryRowModel {
    val domain = item.url?.let(DomainNamePolicy::fromUrl).orEmpty()
    // Background gradients can load a favicon even when the thumbnail itself is hidden.
    if (!settings.automaticPreviewsAllowed) {
        return StoryRowModelFactory.create(item, position, resolvedDomain = domain, nowMillis = nowMillis)
    }
    val favicon = resolvedFaviconUrl(domain, item.url, settings.faviconProvider)
    val paletteMode = PaletteTintPreferences.normalizeConfigKey(settings.paletteTintMode)
    val presentation = item.presentation
    val previewUrl = previewResource.resolvedImageUrl(presentation.previewImage.url)
    val previewTint = presentation.previewTint
    val faviconTint = presentation.faviconTint
    val currentPreviewTint = presentation.previewImage.url == previewUrl &&
        previewTint?.loaded == true && previewTint.baseColorArgb == tintBaseColor &&
        StoryPreviewTintState.isModeCurrent(previewTint.mode, paletteMode) &&
        previewTint.sourceUrl == previewUrl
    val currentFaviconTint = faviconTint?.loaded == true &&
        faviconTint.baseColorArgb == tintBaseColor &&
        StoryPreviewTintState.isModeCurrent(faviconTint.mode, paletteMode) &&
        faviconTint.sourceUrl == favicon
    val persistedPreviewTint = previewUrl?.let { sourceUrl ->
        tintStore.read(
            item.id,
            StoryResourceTintKind.PREVIEW_IMAGE,
            sourceUrl,
            tintBaseColor,
            StoryPreviewTintState.storedMode(paletteMode),
        )?.tintColorArgb
    }
    val persistedFaviconTint = favicon?.let { sourceUrl ->
        tintStore.read(
            item.id,
            StoryResourceTintKind.FAVICON,
            sourceUrl,
            tintBaseColor,
            StoryPreviewTintState.storedMode(paletteMode),
        )?.tintColorArgb
    }
    return StoryRowModelFactory.create(
        item = item,
        position = position,
        resources = StoryRowResourcePresentation(
            faviconUrl = favicon,
            previewText = presentation.linkSummaryDescription,
            previewImageUrl = previewUrl,
            previewImageLoadFailed = previewResource?.imageLoadFailed == true,
            faviconTintArgb = persistedFaviconTint
                ?: faviconTint?.colorArgb?.takeIf { currentFaviconTint },
            previewImageTintArgb = persistedPreviewTint
                ?: previewTint?.colorArgb?.takeIf { currentPreviewTint },
            tintFallbackArgb = tintBaseColor,
        ).withPreviewResource(previewResource, paletteMode, persistedPreviewTint, persistedFaviconTint),
        resolvedDomain = domain,
        nowMillis = nowMillis,
    )
}

private fun resolvedFaviconUrl(
    domain: String,
    pageUrl: String?,
    provider: String?,
): String? = runCatching {
    if (domain.isNotEmpty()) {
        FaviconUrlBuilder.faviconUrlForHost(domain, provider)
    } else {
        // Preserve the network parser's legacy handling for relative, missing, or unusual URLs.
        FaviconUrlBuilder.faviconUrl(pageUrl.orEmpty(), provider)
    }
}.getOrNull()

@Composable
fun rememberSubmissionStoryRowModel(
    story: Story,
    settings: StoryDisplaySettings,
    previewState: StoryPreviewResourceState?,
    previewResources: StoryListResourceRuntime,
    tintBaseColor: Int,
): StoryRowModel {
    DisposableEffect(
        previewResources,
        story.id,
        story.url,
        settings.previewImageMode,
        settings.showPreviewText,
    ) {
        previewResources.request(story)
        onDispose { }
    }
    val currentPreviewState = previewState?.takeIf { it.pageUrl == story.url }
    val previewUrl = currentPreviewState.resolvedImageUrl(story.previewImageUrl)
    val previewText = currentPreviewState?.summary?.description
        ?: story.linkSummaryDescription
        ?: story.aiSummaryText.orEmpty()
    val domainAndFavicon = remember(story.url, settings.faviconProvider) {
        val domain = runCatching { story.getDisplayDomain(true) }.getOrNull().orEmpty()
        domain to resolvedFaviconUrl(domain, story.url, settings.faviconProvider)
    }
    val domain = domainAndFavicon.first
    val faviconUrl = domainAndFavicon.second.takeIf { settings.automaticPreviewsAllowed }
    val nowMillis = rememberTimeOnResume(story.id, story.createdAtEpochSeconds)
    return StoryRowModelFactory.create(
        story = story,
        resources = StoryRowResourcePresentation(
            previewText = previewText,
            faviconUrl = faviconUrl,
            previewImageUrl = previewUrl,
            previewImageLoadFailed = currentPreviewState?.imageLoadFailed == true,
            faviconTintArgb = previewResources.tintFor(
                story,
                StoryResourceTintKind.FAVICON,
                faviconUrl,
                tintBaseColor,
                settings.paletteTintMode,
            ),
            previewImageTintArgb = previewResources.tintFor(
                story,
                StoryResourceTintKind.PREVIEW_IMAGE,
                previewUrl,
                tintBaseColor,
                settings.paletteTintMode,
            ),
            tintFallbackArgb = tintBaseColor,
        ).withPreviewResource(currentPreviewState, settings.paletteTintMode),
        loadingTitle = "",
        failedTitle = "",
        resolvedDomain = domain,
        nowMillis = nowMillis,
    )
}
