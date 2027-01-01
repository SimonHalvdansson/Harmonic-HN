package com.simon.harmonichackernews.ui.stories

import com.simon.harmonichackernews.presentation.NewStoriesFilter

import com.simon.harmonichackernews.presentation.SavedItemFilter
import com.simon.harmonichackernews.presentation.StoriesIntent
import com.simon.harmonichackernews.presentation.StoriesMenuAction
import com.simon.harmonichackernews.presentation.StoriesFeatureStore
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.presentation.StoryPreviewActionKind
import com.simon.harmonichackernews.presentation.StorySearchOption

/** Common UI-to-feature binding. Hosts implement only operations that need platform facilities. */
class StoriesFeatureListener(
    private val store: StoriesFeatureStore,
    private val platform: PlatformCallbacks,
) : StoriesScreenController.Listener {
    override fun onTypeSelected(index: Int) {
        store.accept(StoriesIntent.SelectType(index))
        activeListChanged(searching = false)
    }

    override fun onOpenSearch() {
        store.accept(StoriesIntent.OpenSearch)
        activeListChanged(searching = true)
    }

    override fun onCloseSearch() {
        store.accept(StoriesIntent.CloseSearch)
        activeListChanged(searching = false)
    }

    override fun consumeSearchFocusRequest(): Boolean = store.consumeSearchFocusRequest()

    override fun onSearch(query: String) = store.accept(StoriesIntent.Search(query))
    override fun onClearSearch() = store.accept(StoriesIntent.ClearSearch)
    override fun onApplySearchFilters(date: Int, points: Int, comments: Int) =
        store.accept(StoriesIntent.ApplySearchFilters(date, points, comments))
    override fun onSearchOption(kind: StorySearchOption, index: Int) =
        store.accept(StoriesIntent.SelectSearchOption(kind, index))
    override fun onRefresh(showMainLoadingIndicator: Boolean) = store.accept(
        StoriesIntent.Refresh(showMainLoadingIndicator),
    )
    override fun onShowCached() = store.accept(StoriesIntent.ShowCached)
    override fun onLoadMore() = store.accept(StoriesIntent.LoadMore)
    override fun onNewStoriesFilterChanged(filter: NewStoriesFilter) =
        store.accept(StoriesIntent.SetNewStoriesFilter(filter))
    override fun onSavedFilterSelected(filter: SavedItemFilter) =
        store.accept(StoriesIntent.SelectSavedFilter(filter))

    override fun onShiftFrontDate(days: Int) = store.accept(StoriesIntent.ShiftFrontDate(days))
    override fun onPickFrontDate() = platform.showFrontDatePicker()
    override fun onFrontDateSelected(day: Long) =
        store.accept(StoriesIntent.SelectFrontDate(day))
    override fun onMoreAction(action: StoriesMenuAction) =
        store.accept(StoriesIntent.More(action))
    override fun availableStoriesToCache(): Int = store.availableStoriesToCache()
    override fun onCacheStoriesConfirmed(storyCount: Int, downloadWebViewContents: Boolean) =
        store.accept(StoriesIntent.CacheStories(storyCount, downloadWebViewContents))
    override fun onHidePost(story: StoryListItemSnapshot) =
        store.accept(StoriesIntent.HidePost(story.id))

    override fun onLinkClick(story: StoryListItemSnapshot) =
        store.accept(StoriesIntent.OpenLink(story.id))
    override fun onCommentClick(story: StoryListItemSnapshot) =
        store.accept(StoriesIntent.OpenComments(story.id))
    override fun onCommentStoryClick(story: StoryListItemSnapshot) =
        store.accept(StoriesIntent.OpenCommentStory(story.id))
    override fun onCommentRepliesClick(story: StoryListItemSnapshot) =
        store.accept(StoriesIntent.OpenComments(story.id))
    override fun onStoryLongClick(
        story: StoryListItemSnapshot,
        tintBaseColorArgb: Int,
    ) = store.previewDeck(story.id, tintBaseColorArgb)
    override fun onStoryPreviewImageLoaded(
        storyId: Int,
        pageUrl: String,
        imageUrl: String,
    ) {
        store.accept(StoriesIntent.CompletePreviewImage(storyId, pageUrl, imageUrl, true))
    }

    override fun onStoryPreviewImageLoadFailed(
        storyId: Int,
        pageUrl: String,
        imageUrl: String,
    ) {
        store.accept(StoriesIntent.CompletePreviewImage(storyId, pageUrl, imageUrl, false))
    }

    override fun onStoryTintExtracted(
        story: StoryListItemSnapshot,
        sourceUrl: String,
        baseColorArgb: Int,
        paletteConfigKey: String,
        tintColorArgb: Int,
        favicon: Boolean,
    ) {
        store.accept(
            StoriesIntent.RecordTint(
                story.id,
                sourceUrl,
                baseColorArgb,
                paletteConfigKey,
                tintColorArgb,
                favicon,
            ),
        )
    }

    override fun onStoriesScrolledPast(storyIds: List<Int>) {
        store.accept(StoriesIntent.ScrolledPast(storyIds))
    }

    override fun onVisibleStoryRange(firstVisibleIndex: Int, lastVisibleIndex: Int) {
        store.accept(StoriesIntent.VisibleRange(lastVisibleIndex, firstVisibleIndex))
    }

    override fun onStoryPreviewStopScroll() = Unit
    override fun onStoryPreviewVisibilityChanged(showing: Boolean) {
        if (!showing) store.accept(StoriesIntent.ClosePreview)
        platform.onStoryPreviewVisibilityChanged(showing)
    }

    override fun onStoryPreviewPageChanged(storyId: Int) =
        store.accept(StoriesIntent.PreviewPage(storyId))

    override fun onStoryPreviewNavigate(
        story: StoryListItemSnapshot,
        showWebsite: Boolean,
    ): Boolean {
        store.accept(StoriesIntent.OpenPreviewStory(story.id, showWebsite))
        return platform.isSplitLayout()
    }

    override fun onStoryPreviewAction(
        story: StoryListItemSnapshot,
        action: StoryPreviewActionKind,
    ) {
        store.accept(StoriesIntent.PreviewAction(story.id, action))
    }

    private fun activeListChanged(searching: Boolean) {
        platform.onSearchStateChanged(searching)
    }

    interface PlatformCallbacks {
        fun onSearchStateChanged(searching: Boolean)
        fun showFrontDatePicker()
        fun onStoryPreviewVisibilityChanged(showing: Boolean)
        fun isSplitLayout(): Boolean
    }
}
