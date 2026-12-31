package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.StoryPresentationSnapshot
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.data.presentationSnapshot
import com.simon.harmonichackernews.data.toSnapshot
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.data.loadedLinkPreviewType
import com.simon.harmonichackernews.utils.DomainNamePolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class StoryLoadFailure {
    GENERAL,
    NOT_FOUND,
    RATE_LIMITED,
}

enum class SavedItemFilter {
    STORIES,
    BOTH,
    COMMENTS,
}

enum class StoryHistorySyncResult {
    UNCHANGED,
    CONTENT_CHANGED,
    ITEMS_REMOVED,
    REFRESH_REQUIRED,
}

data class StoryListItemSnapshot(
    val story: StorySnapshot,
    val presentation: StoryPresentationSnapshot,
) {
    val id: Int get() = story.id
    val author: String? get() = story.author
    val title: String? get() = story.title
    val text: String? get() = story.text
    val url: String? get() = story.url
    val score: Int get() = story.score
    val descendantCount: Int get() = story.descendantCount
    val createdAtEpochSeconds: Int get() = story.createdAtEpochSeconds
    val isComment: Boolean get() = story.isComment
    val isJob: Boolean get() = story.isJob
    val isDead: Boolean get() = story.isDead
    val loaded: Boolean get() = presentation.loaded
    val isRead: Boolean get() = presentation.isRead
    val loadingFailed: Boolean get() = presentation.loadingFailed
    val isLink: Boolean get() = presentation.isLink
    val isFrontpageLink: Boolean get() = presentation.isFrontpageLink
    val by: String? get() = author
    val descendants: Int get() = descendantCount
    val parentId: Int get() = story.parentId
    val rootStoryId: Int get() = presentation.rootStory?.id ?: 0
    val kids: List<Int> get() = story.childIds
    val pdfTitle: String? get() = presentation.pdfTitle
    val videoTitle: String? get() = presentation.videoTitle
    val aiSummaryText: String? get() = presentation.aiSummaryText
    val aiSummarySourceText: String? get() = presentation.aiSummarySourceText
    val aiSummaryTruncated: Boolean get() = presentation.aiSummaryTruncated
    val summaryGeneratedSuccessfully: Boolean
        get() = presentation.summaryGeneratedSuccessfully
    val previewImageUrl: String? get() = presentation.previewImage.url
    val previewImageTintColorLoaded: Boolean get() = presentation.previewTint?.loaded == true
    val previewImageTintColor: Int get() = presentation.previewTint?.colorArgb ?: 0
    val previewImageTintBaseColor: Int get() = presentation.previewTint?.baseColorArgb ?: 0
    val previewImageTintMode: String? get() = presentation.previewTint?.mode
    val faviconTintSourceUrl: String? get() = presentation.faviconTint?.sourceUrl
    val faviconTintColorLoaded: Boolean get() = presentation.faviconTint?.loaded == true
    val faviconTintColor: Int get() = presentation.faviconTint?.colorArgb ?: 0
    val faviconTintBaseColor: Int get() = presentation.faviconTint?.baseColorArgb ?: 0
    val faviconTintMode: String? get() = presentation.faviconTint?.mode
    val pollOptions get() = presentation.pollOptions.takeIf(List<*>::isNotEmpty)
    val gitHubRepoInfo get() = presentation.gitHubRepoInfo
    val gitLabInfo get() = presentation.gitLabInfo
    val huggingFaceInfo get() = presentation.huggingFaceInfo
    val openRouterInfo get() = presentation.openRouterInfo
    val stackExchangeInfo get() = presentation.stackExchangeInfo
    val arxivInfo get() = presentation.arxivInfo
    val wikiInfo get() = presentation.wikiInfo
    val nitterInfo get() = presentation.nitterInfo
    val linkPreviewInfo get() = presentation.linkPreviewInfo
    val linkPreviewLoading: Boolean get() = presentation.linkPreviewLoading
    val timeFormatted: String get() = ItemTimeFormatter.formatNow(createdAtEpochSeconds)

    fun getDisplayDomain(includeTopLevelDomain: Boolean): String? =
        DomainNamePolicy.fromUrl(url.orEmpty())?.let {
            DomainNamePolicy.formatForDisplay(it, includeTopLevelDomain)
        }

    fun loadedLinkPreviewType() = presentation.loadedLinkPreviewType()
}

/** Native-safe list state with no mutable model references. */
data class PortableStoryListState(
    val items: List<StoryListItemSnapshot> = emptyList(),
    val visibleStoryCount: Int = Int.MAX_VALUE,
    val loadedThroughIndex: Int = -1,
    val paginationEnabled: Boolean = false,
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val loadMoreInProgress: Boolean = false,
    val canLoadMore: Boolean = false,
    val showingCached: Boolean = false,
    val failure: StoryLoadFailure? = null,
    val revision: Long = 0,
    val hasCompletedLoad: Boolean = false,
) {
    // Every publication advances the revision. StateFlow can usually decide equality
    // without comparing hundreds of stories and their enrichment snapshots.
    override fun equals(other: Any?): Boolean = this === other ||
        other is PortableStoryListState && revision == other.revision &&
        visibleStoryCount == other.visibleStoryCount && loadedThroughIndex == other.loadedThroughIndex &&
        paginationEnabled == other.paginationEnabled && loading == other.loading &&
        refreshing == other.refreshing && loadMoreInProgress == other.loadMoreInProgress &&
        canLoadMore == other.canLoadMore && showingCached == other.showingCached &&
        failure == other.failure && hasCompletedLoad == other.hasCompletedLoad && items == other.items
}

/**
 * Platform-neutral owner for a story list's loading and paging state.
 *
 * Repository loaders may still enrich [Story] instances in place. Canonical [state] snapshots
 * never expose those mutable objects to UI consumers.
 */
class StoryListStore(
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
) {
    private val mutableStories = mutableListOf<Story>()
    val stories: List<Story> get() = mutableStories
    private val paginationSession = StoryPaginationSession(pageSize)

    private val mutableState = MutableStateFlow(PortableStoryListState())
    val state: StateFlow<PortableStoryListState> = mutableState.asStateFlow()

    /** Source-compatible name retained for native callers that adopted the earlier name. */
    val portableState: StateFlow<PortableStoryListState> get() = state

    val visibleStoryItemCount: Int
        get() = state.value.visibleStoryCount
            .takeIf { state.value.paginationEnabled }
            ?.coerceAtMost(stories.size)
            ?: stories.size

    val hasLoadMore: Boolean
        get() = state.value.loadMoreInProgress || state.value.canLoadMore ||
            (state.value.paginationEnabled && state.value.visibleStoryCount < stories.size)

    fun restore(
        stories: List<Story>,
        visibleStoryCount: Int,
        loadedThroughIndex: Int,
        paginationEnabled: Boolean,
        canLoadMore: Boolean,
        showingCached: Boolean,
        failure: StoryLoadFailure?,
    ) {
        mutableStories.clear()
        mutableStories.addAll(stories)
        publish(
            visibleStoryCount = visibleStoryCount,
            loadedThroughIndex = loadedThroughIndex,
            paginationEnabled = paginationEnabled,
            canLoadMore = canLoadMore,
            showingCached = showingCached,
            failure = failure,
            hasCompletedLoad = stories.isNotEmpty() || showingCached,
            loading = false,
            refreshing = false,
            loadMoreInProgress = false,
        )
    }

    fun beginLoad(refreshing: Boolean, clearItems: Boolean = false) {
        paginationSession.clear()
        if (clearItems) mutableStories.clear()
        publish(
            loading = !refreshing,
            refreshing = refreshing,
            hasCompletedLoad = false,
            canLoadMore = !clearItems && state.value.canLoadMore,
            failure = null,
            showingCached = !clearItems && state.value.showingCached,
            loadedThroughIndex = if (clearItems) -1 else state.value.loadedThroughIndex,
            refreshItems = clearItems,
        )
    }

    fun replace(
        stories: List<Story>,
        canLoadMore: Boolean = false,
        showingCached: Boolean = false,
    ) {
        paginationSession.clear()
        mutableStories.clear()
        mutableStories.addAll(stories)
        val current = state.value
        publish(
            visibleStoryCount = if (current.paginationEnabled) {
                pageSize.coerceAtMost(this.stories.size)
            } else {
                Int.MAX_VALUE
            },
            loadedThroughIndex = -1,
            loading = false,
            refreshing = false,
            loadMoreInProgress = false,
            canLoadMore = canLoadMore,
            showingCached = showingCached,
            failure = null,
            hasCompletedLoad = true,
        )
    }

    fun clear() {
        paginationSession.clear()
        mutableStories.clear()
        publish(
            visibleStoryCount = if (state.value.paginationEnabled) pageSize else Int.MAX_VALUE,
            loadedThroughIndex = -1,
            loadMoreInProgress = false,
            canLoadMore = false,
            hasCompletedLoad = false,
        )
    }

    fun fail(failure: StoryLoadFailure) {
        publish(
            loading = false,
            refreshing = false,
            loadMoreInProgress = false,
            failure = failure,
            refreshItems = false,
        )
    }

    fun clearFailure() {
        publish(failure = null, refreshItems = false)
    }

    fun cancelTransientLoads() {
        paginationSession.clear()
        publish(
            loading = false,
            refreshing = false,
            loadMoreInProgress = false,
            refreshItems = false,
        )
    }

    fun mutateStories(block: MutableList<Story>.() -> Unit) {
        mutableStories.block()
        publish()
    }

    /** Updates a row and its immutable snapshot together. */
    fun updateStory(storyId: Int, update: Story.() -> Unit): Boolean {
        val story = stories.firstOrNull { it.id == storyId } ?: return false
        story.update()
        publish(changedStory = story)
        return true
    }

    fun markRead(storyId: Int, read: Boolean): Boolean =
        updateStory(storyId) { isRead = read }

    fun markRead(storyIds: Set<Int>) {
        val updates = mutableMapOf<Int, StoryListItemSnapshot>()
        stories.forEachIndexed { index, story ->
            if (story.id in storyIds) {
                story.isRead = true
                updates[index] = story.toListItemSnapshot()
            }
        }
        if (updates.isEmpty()) return
        val current = state.value
        val items = current.items as? StoryListItems
        if (items == null || items.size != stories.size || updates.any { (i, row) -> items[i].id != row.id }) {
            publish()
        } else {
            mutableState.value = current.copy(items = items.updated(updates), revision = current.revision + 1)
        }
    }

    fun mergeStoryContent(update: Story): Boolean = updateStory(update.id) {
        StoryRowMergePolicy.mergeSummaryFields(this, update)
    }

    fun removeAt(index: Int): Story? {
        if (index !in stories.indices) return null
        return mutableStories.removeAt(index).also { publish() }
    }

    fun insertAt(index: Int, story: Story) {
        mutableStories.add(index.coerceIn(0, stories.size), story)
        publish()
    }

    fun contentChanged(story: Story? = null) {
        publish(changedStory = story)
    }

    fun syncHistory(
        readStoryIds: Set<Int>,
        searchingOnlyRead: Boolean,
        showingHistory: Boolean,
        hiddenIds: Set<Int> = emptySet(),
        restoreHidden: Boolean = false,
    ): StoryHistorySyncResult {
        if (searchingOnlyRead) {
            val hadRead = stories.any(Story::isRead)
            if (hadRead) {
                stories.forEach { it.isRead = false }
                publish()
                return StoryHistorySyncResult.CONTENT_CHANGED
            }
            return StoryHistorySyncResult.UNCHANGED
        }
        if (showingHistory) return StoryHistorySyncResult.REFRESH_REQUIRED
        if (restoreHidden) return StoryHistorySyncResult.REFRESH_REQUIRED
        val removed = hiddenIds.isNotEmpty() && mutableStories.removeAll { it.id in hiddenIds }

        var changed = false
        stories.forEach { story ->
            val isRead = story.id in readStoryIds
            if (story.isRead != isRead) {
                story.isRead = isRead
                changed = true
            }
        }
        if (changed || removed) publish()
        return when {
            removed -> StoryHistorySyncResult.ITEMS_REMOVED
            changed -> StoryHistorySyncResult.CONTENT_CHANGED
            else -> StoryHistorySyncResult.UNCHANGED
        }
    }

    fun setPaginationEnabled(enabled: Boolean) {
        publish(
            paginationEnabled = enabled,
            visibleStoryCount = if (enabled) {
                state.value.visibleStoryCount
                    .takeIf { it != Int.MAX_VALUE && it > 0 }
                    ?.coerceAtLeast(pageSize)
                    ?: pageSize
            } else {
                Int.MAX_VALUE
            },
            refreshItems = false,
        )
    }

    fun beginLoadMore() {
        publish(loadMoreInProgress = true, failure = null, refreshItems = false)
    }

    fun beginNextPage(requestGeneration: Int): StoryPageLoadPlan? {
        val plan = paginationSession.beginNextPage(
            stories = stories,
            loadedThroughIndex = state.value.loadedThroughIndex,
            visibleStoryCount = state.value.visibleStoryCount,
            requestGeneration = requestGeneration,
        ) ?: return null
        publish(
            visibleStoryCount = plan.nextVisibleCount,
            loadMoreInProgress = true,
            failure = null,
            refreshItems = false,
        )
        return plan
    }

    fun finishNextPageStory(storyId: Int, requestGeneration: Int): Boolean {
        val completed = paginationSession.finishStory(storyId, requestGeneration)
        if (completed) {
            paginationSession.clear()
            publish(loadMoreInProgress = false, refreshItems = false)
        }
        return completed
    }

    fun hasPendingPageStories(): Boolean = paginationSession.hasPendingStories()

    fun clearPendingPage() {
        paginationSession.clear()
        publish(loadMoreInProgress = false, refreshItems = false)
    }

    fun finishLoadMore(canLoadMore: Boolean) {
        publish(
            loadMoreInProgress = false,
            canLoadMore = canLoadMore,
            refreshItems = false,
        )
    }

    fun setCanLoadMore(canLoadMore: Boolean) {
        publish(canLoadMore = canLoadMore, refreshItems = false)
    }

    fun revealNextPage(): Int {
        val current = state.value
        val nextVisibleCount = if (current.paginationEnabled) {
            (current.visibleStoryCount + pageSize).coerceAtMost(stories.size)
        } else {
            Int.MAX_VALUE
        }
        publish(visibleStoryCount = nextVisibleCount, refreshItems = false)
        return nextVisibleCount
    }

    fun setVisibleStoryCount(count: Int) {
        publish(
            visibleStoryCount = if (state.value.paginationEnabled) count.coerceAtLeast(0)
            else Int.MAX_VALUE,
            refreshItems = false,
        )
    }

    fun markLoadedThrough(index: Int) {
        publish(loadedThroughIndex = index.coerceAtLeast(-1), refreshItems = false)
    }

    fun setShowingCached(showingCached: Boolean) {
        publish(showingCached = showingCached, refreshItems = false)
    }

    fun filteredSavedItems(
        source: List<Story>,
        filter: SavedItemFilter,
        keepUnloadedItems: Boolean,
    ): List<Story> = source.filter { story ->
        when {
            keepUnloadedItems && !story.loaded -> true
            filter == SavedItemFilter.STORIES -> !story.isComment
            filter == SavedItemFilter.COMMENTS -> story.isComment
            else -> true
        }
    }

    private fun publish(
        visibleStoryCount: Int = state.value.visibleStoryCount,
        loadedThroughIndex: Int = state.value.loadedThroughIndex,
        paginationEnabled: Boolean = state.value.paginationEnabled,
        loading: Boolean = state.value.loading,
        refreshing: Boolean = state.value.refreshing,
        loadMoreInProgress: Boolean = state.value.loadMoreInProgress,
        canLoadMore: Boolean = state.value.canLoadMore,
        showingCached: Boolean = state.value.showingCached,
        failure: StoryLoadFailure? = state.value.failure,
        hasCompletedLoad: Boolean = state.value.hasCompletedLoad,
        refreshItems: Boolean = true,
        changedStory: Story? = null,
    ) {
        val current = state.value
        val revision = current.revision + 1
        val nextState = PortableStoryListState(
            items = when {
                !refreshItems -> current.items
                changedStory != null -> snapshotsWithChangedStory(current.items, changedStory)
                else -> StoryListItems(stories.map { story -> story.toListItemSnapshot() })
            },
            visibleStoryCount = visibleStoryCount,
            loadedThroughIndex = loadedThroughIndex,
            paginationEnabled = paginationEnabled,
            loading = loading,
            refreshing = refreshing,
            loadMoreInProgress = loadMoreInProgress,
            canLoadMore = canLoadMore,
            showingCached = showingCached,
            failure = failure,
            revision = revision,
            hasCompletedLoad = hasCompletedLoad,
        )
        mutableState.value = nextState
    }

    private fun snapshotsWithChangedStory(
        currentItems: List<StoryListItemSnapshot>,
        changedStory: Story,
    ): List<StoryListItemSnapshot> {
        val changedIndex = stories.indexOf(changedStory)
        if (currentItems.size != stories.size || changedIndex !in currentItems.indices ||
            currentItems[changedIndex].id != changedStory.id
        ) {
            return StoryListItems(stories.map { story -> story.toListItemSnapshot() })
        }
        if (currentItems is StoryListItems) {
            return currentItems.updated(changedIndex, changedStory.toListItemSnapshot())
        }
        return currentItems.toMutableList().apply {
            this[changedIndex] = changedStory.toListItemSnapshot()
        }
    }

    private fun Story.toListItemSnapshot(): StoryListItemSnapshot =
        StoryListItemSnapshot(toSnapshot(), presentationSnapshot())

    companion object {
        const val DEFAULT_PAGE_SIZE = 30
    }
}

/** Owns a freshly built list. Metadata-only copies keep the same immutable ID order. */
internal class StoryListItems private constructor(
    private val items: List<StoryListItemSnapshot>,
    val idOrder: Any,
) : AbstractList<StoryListItemSnapshot>(), RandomAccess {
    constructor(items: List<StoryListItemSnapshot>) : this(items, Any())

    override val size: Int get() = items.size
    override fun get(index: Int): StoryListItemSnapshot = items[index]
    override fun iterator(): Iterator<StoryListItemSnapshot> = items.iterator()
    override fun equals(other: Any?): Boolean = when {
        this === other -> true
        other is StoryListItems -> items == other.items
        else -> super.equals(other)
    }
    override fun hashCode(): Int = items.hashCode()

    fun updated(index: Int, item: StoryListItemSnapshot): StoryListItems {
        check(items[index].id == item.id)
        return StoryListItems(items.toMutableList().apply { this[index] = item }, idOrder)
    }

    fun updated(updates: Map<Int, StoryListItemSnapshot>): StoryListItems =
        StoryListItems(items.toMutableList().apply { updates.forEach { (i, item) -> this[i] = item } }, idOrder)
}
