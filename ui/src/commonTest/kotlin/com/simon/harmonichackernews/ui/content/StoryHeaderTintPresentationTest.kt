package com.simon.harmonichackernews.ui.content

import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.data.StoryResourceTintRepository
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import com.simon.harmonichackernews.settings.StoredUserSettings
import kotlinx.coroutines.flow.emptyFlow
import com.simon.harmonichackernews.data.presentationSnapshot
import com.simon.harmonichackernews.data.toSnapshot
import com.simon.harmonichackernews.network.FaviconUrlBuilder
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.network.StoryResourceTintKind
import com.simon.harmonichackernews.network.StoryResourceTintState
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.settings.StoryPreviewTintState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class StoryHeaderTintPresentationTest {
    private val base = 0xffeeeeee.toInt()
    private val faviconTint = 0xffbbddbb.toInt()
    private val imageTint = 0xffbbbbdd.toInt()
    private val imageUrl = "https://example.com/preview.png"
    private val provider = FaviconUrlBuilder.PROVIDER_GOOGLE
    private val mode = "default"

    @Test
    fun optedOutFeedDoesNotExposeImageOrFaviconUrlsToBackgroundPainters() {
        val story = Story("Cached story", 42, true, false).apply {
            url = "http://example.com/story"
            previewImageUrl = imageUrl
        }
        val snapshot = StoryListItemSnapshot(story.toSnapshot(), story.presentationSnapshot())
        val resource = StoryPreviewResourceState(story.id, story.url!!, imageUrl = imageUrl, imageUrlResolved = true)
        fun row(restricted: Boolean) = storyRowModel(
            snapshot, 0, StoryDisplaySettings.from(StoredUserSettings(
                InMemoryKeyValueStore(), emptyFlow(), requireStoryPreviewOptIn = restricted,
            ).story), resource, base, StoryResourceTintStore.None,
        )
        assertNull(row(true).faviconUrl)
        assertNull(row(true).previewImageUrl)
        assertEquals(FaviconUrlBuilder.faviconUrl(story.url!!, provider), row(false).faviconUrl)
        assertEquals(imageUrl, row(false).previewImageUrl)
    }

    @Test
    fun hnPermalinkSuppliesArtworkForASelfPostOnly() {
        val permalink = "https://news.ycombinator.com/item?id=42"
        val favicon = FaviconUrlBuilder.faviconUrl(permalink, provider)
        val story = Story("Ask HN: What are you reading?", 42, true, false).apply { url = permalink }
        StoryPreviewTintState.applyFavicon(story, favicon, base, mode, faviconTint)
        fun header() = storyHeaderTintPresentation(
            StoryListItemSnapshot(story.toSnapshot(), story.presentationSnapshot()),
            null, provider, mode, base, StoryResourceTintStore.None,
        )
        assertEquals(favicon, header().faviconUrl)
        assertEquals(faviconTint, header().initialTintArgb)

        story.isComment = true
        story.previewImageUrl = imageUrl
        val comment = header()
        assertNull(comment.faviconUrl)
        assertNull(comment.previewImageUrl)
        assertNull(comment.initialTintArgb)
    }

    @Test
    fun savedPaletteWinsOverDifferentListAndDetailSamples() {
        val story = Story("BetterWispr", 42, true, false).apply {
            url = "https://example.com/story"
            previewImageUrl = imageUrl
        }
        val snapshot = StoryListItemSnapshot(story.toSnapshot(), story.presentationSnapshot())
        val store = StoryResourceTintRepository(InMemoryKeyValueStore())
        val saved = StoryResourceTintState(imageUrl, base, StoryPreviewTintState.storedMode(mode), imageTint)
        store.write(story.id, StoryResourceTintKind.PREVIEW_IMAGE, saved)
        val settings = StoryDisplaySettings.from(StoredUserSettings(InMemoryKeyValueStore(), emptyFlow()).story)
        for (sample in listOf(0xffddddee.toInt(), 0xffffdddd.toInt())) {
            val resource = StoryPreviewResourceState(
                story.id, story.url!!, imageUrl = imageUrl, imageUrlResolved = true,
                previewTint = saved.copy(tintColorArgb = sample),
            )
            assertEquals(imageTint, storyHeaderTintPresentation(
                snapshot, resource, provider, mode, base, store,
            ).initialTintArgb)
            assertEquals(imageTint, storyRowModel(snapshot, 0, settings, resource, base, store).previewImageTintArgb)
        }
    }

    @Test
    fun headerKeepsFaviconUntilPreviewPaletteArrives() {
        val story = Story("Tint transition", 42, true, false).apply {
            url = "https://example.com/story"
        }
        StoryPreviewTintState.applyFavicon(
            story, FaviconUrlBuilder.faviconUrl(story.url!!, provider), base, mode, faviconTint,
        )
        val pending = StoryPreviewResourceState(
            storyId = story.id,
            pageUrl = story.url!!,
            imageUrl = imageUrl,
            imageUrlResolved = true,
        )
        val ready = pending.copy(previewTint = StoryResourceTintState(
            sourceUrl = imageUrl,
            baseColorArgb = base,
            paletteConfigKey = StoryPreviewTintState.storedMode(mode),
            tintColorArgb = imageTint,
        ))
        val snapshot = StoryListItemSnapshot(story.toSnapshot(), story.presentationSnapshot())
        fun presentation(resource: StoryPreviewResourceState?) = storyHeaderTintPresentation(
            snapshot, resource, provider, mode, base, StoryResourceTintStore.None,
        )
        assertEquals(faviconTint, presentation(null).initialTintArgb)
        assertEquals(faviconTint, presentation(pending).initialTintArgb)
        assertEquals(StoryResourceTintKind.FAVICON, presentation(pending).initialTintKind)
        assertEquals(imageTint, presentation(ready).initialTintArgb)
        assertEquals(StoryResourceTintKind.PREVIEW_IMAGE, presentation(ready).initialTintKind)
        assertEquals(faviconTint, presentation(ready.copy(imageLoadFailed = true)).initialTintArgb)

        // An old preview palette must not displace the favicon while a replacement loads.
        assertEquals(faviconTint, presentation(ready.copy(imageUrl = "$imageUrl?new")).initialTintArgb)
    }

    @Test
    fun pendingPreviewDoesNotReviveFaviconTintFromAnotherTheme() {
        val story = Story("Tint transition", 42, true, false).apply {
            url = "https://example.com/story"
            previewImageUrl = imageUrl
        }
        StoryPreviewTintState.applyFavicon(
            story, FaviconUrlBuilder.faviconUrl(story.url!!, provider), base + 1, mode, faviconTint,
        )
        val snapshot = StoryListItemSnapshot(story.toSnapshot(), story.presentationSnapshot())
        assertNull(storyHeaderTintPresentation(
            snapshot, null, provider, mode, base, StoryResourceTintStore.None,
        ).initialTintArgb)
    }
}
