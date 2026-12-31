package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.SavedItemSnapshot
import com.simon.harmonichackernews.data.SavedItemSnapshots
import com.simon.harmonichackernews.data.SavedItemSource
import com.simon.harmonichackernews.data.SavedItemsRepository
import com.simon.harmonichackernews.data.SavedStorySearchCache
import com.simon.harmonichackernews.data.SavedStorySearchMetadata
import com.simon.harmonichackernews.network.AlgoliaRepository
import com.simon.harmonichackernews.network.HackerNewsApi
import com.simon.harmonichackernews.network.HackerNewsUserItemsLoader
import com.simon.harmonichackernews.network.HackerNewsUserItemsResult
import com.simon.harmonichackernews.network.HackerNewsRepository
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.StoryFeedLoader
import com.simon.harmonichackernews.settings.ContentFilters
import com.simon.harmonichackernews.network.StoryFeedResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

enum class StoryListTarget { MAIN, SEARCH }

sealed interface StoryRequestEvent {
    data class StoryRowLoaded(
        val story: Story,
        val generation: Int,
    ) : StoryRequestEvent
    data class StoryRowRejected(
        val story: Story,
        val generation: Int,
    ) : StoryRequestEvent
    data class StoryRowLoadAttemptFailed(
        val story: Story,
        val generation: Int,
        val attempt: Int,
        val finalAttempt: Boolean,
        val cause: Throwable,
    ) : StoryRequestEvent
    data class UserItemsSynced(
        val source: SavedItemSource,
        val generation: Int,
        val snapshot: SavedItemSnapshot,
    ) : StoryRequestEvent
    data class UserItemsSyncFailed(
        val source: SavedItemSource,
        val generation: Int,
        val summary: String,
        val detail: String? = null,
        val cause: Throwable? = null,
    ) : StoryRequestEvent
}

/**
 * Loads story data for [StoriesFeatureRuntime]. Feed requests return directly to their caller;
 * row retries and saved-item synchronization publish asynchronous results.
 *
 * Feed selection and retained state belong to [StoriesSessionState]; list and search state stay in
 * their own stores. This class owns cancellable requests, not another copy of feature state.
 */
class StoryRequests(
    private val scope: CoroutineScope,
    private val sessionState: StoriesSessionState,
    algoliaRepository: AlgoliaRepository,
    hackerNewsRepository: HackerNewsRepository,
    hackerNewsApi: HackerNewsApi,
    private val userItemsLoader: HackerNewsUserItemsLoader,
    private val savedItemsRepository: SavedItemsRepository,
    private val storyFeedLoader: StoryFeedLoader,
    readStoryIds: () -> List<Int>,
    isStoryRead: (Int) -> Boolean,
    hiddenStoryIds: () -> Set<Int>,
    storyLoadFailurePercent: () -> Int = { 0 },
    private val savedSearchCache: SavedStorySearchCache? = null,
    isOnline: () -> Boolean = { true },
) {
    private val storyVisibilityPolicy = StoryVisibilityPolicy()
    val searchStore = StorySearchStore(
        scope = scope,
        algoliaRepository = algoliaRepository,
        hackerNewsRepository = hackerNewsRepository,
        readStoryIds = readStoryIds,
        bookmarkedStoryIds = { savedItemsRepository.loadItemsByDescendingId(SavedItemSource.BOOKMARKS).map { it.id } },
        isStoryRead = isStoryRead,
        shouldFilterStory = { story ->
            storyVisibilityPolicy.shouldHide(
                story,
                if (sessionState.searching) {
                    sessionState.searchStoryType
                } else {
                    sessionState.mainStoryType
                },
            )
        },
        hiddenStoryIds = hiddenStoryIds,
        savedSearchCache = savedSearchCache,
        isOnline = isOnline,
    )

    private val mutableEffects = MutableSharedFlow<StoryRequestEvent>(extraBufferCapacity = 16)
    val effects: SharedFlow<StoryRequestEvent> = mutableEffects.asSharedFlow()

    internal val hasSavedStoryCache: Boolean get() = savedSearchCache != null

    internal suspend fun loadSavedMetadata(ids: List<Int>) = savedSearchCache?.load(ids).orEmpty()

    fun rememberSavedStories(stories: List<Story>) {
        val cache = savedSearchCache ?: return
        val metadata = stories.mapNotNull { story ->
            if (story.loaded && story.id > 0 && story.title != null) SavedStorySearchMetadata.from(story) else null
        }
        if (metadata.isNotEmpty()) scope.launch { cache.store(metadata) }
    }

    fun configureVisibility(filters: ContentFilters, hideJobs: Boolean, hideDeadPosts: Boolean): Boolean =
        storyVisibilityPolicy.update(filters, hideJobs, hideDeadPosts)

    fun shouldHideStory(story: Story, type: StoryType): Boolean =
        storyVisibilityPolicy.shouldHide(story, type) ||
            sessionState.newStoriesFilter.shouldHide(story, type, sessionState.searching)

    fun canCacheUnloadedStories(type: StoryType): Boolean {
        val filters = storyVisibilityPolicy.config
        return !type.usesCommentRows() && !type.isHistory && !sessionState.searching &&
            !(type == StoryType.NEW_STORIES && sessionState.newStoriesFilter.active) &&
            filters.filteredUsers.isEmpty() && filters.titleRules.isEmpty() &&
            filters.domainRules.isEmpty() && (!filters.hideJobs || type == StoryType.HN_JOBS)
    }
    private var userItemsLoadJob: Job? = null
    private val storyRowLoader = StoryRowLoadOrchestrator(
        scope = scope,
        hackerNewsApi = hackerNewsApi,
        staleLoadMillis = STORY_ROW_STALE_MILLIS,
        shouldSimulateFailure = {
            kotlin.random.Random.nextInt(100) < storyLoadFailurePercent().coerceIn(0, 100)
        },
        nowMillis = { kotlin.time.Clock.System.now().toEpochMilliseconds() },
    )

    init {
        searchStore.restoreOptions(sessionState.searchOptions)
        scope.launch { storyRowLoader.effects.collect(::applyStoryRowLoadEffect) }
    }

    fun loadStoryRow(story: Story, preserveTime: Boolean, generation: Int) {
        storyRowLoader.load(story, preserveTime, generation)
    }

    fun invalidateLoadedStoryRows(stories: List<Story>, freshIds: Set<Int> = emptySet()) =
        storyRowLoader.invalidateLoadedStories(stories.mapNotNull { if (it.loaded && it.id !in freshIds) it.id else null })

    fun storyRowNeedsRefresh(storyId: Int): Boolean = storyRowLoader.needsRefresh(storyId)

    suspend fun loadFeed(storyType: StoryType, frontDay: String?): StoryFeedResult =
        storyFeedLoader.load(storyType, frontDay)

    suspend fun loadNextScrapedPage(storyType: StoryType, nextPageUrl: String): HackerNewsListPage =
        storyFeedLoader.loadNextScrapedPage(storyType, nextPageUrl)

    fun cancelUserItemsLoad() {
        userItemsLoadJob?.cancel()
        userItemsLoadJob = null
    }

    fun syncUserItems(source: SavedItemSource, generation: Int, savedAtMillis: Long) {
        userItemsLoadJob?.cancel()
        val accountRevision = savedItemsRepository.currentAccountRevision
        userItemsLoadJob = scope.launch {
            val upvoted = source == SavedItemSource.UPVOTED
            val path = if (upvoted) "upvoted" else "favorites"
            try {
                val result = userItemsLoader.getUserItems(path, loginRequired = upvoted)
                if (savedItemsRepository.currentAccountRevision != accountRevision) return@launch
                when (result) {
                    is HackerNewsUserItemsResult.Success -> {
                        val snapshot = SavedItemSnapshots.normalize(
                            result.items.itemIds,
                            result.items.commentIds,
                        )
                        if (savedItemsRepository.loadSnapshot(source) != snapshot) {
                            if (!savedItemsRepository.saveSnapshotIfAccountCurrent(
                                source,
                                snapshot,
                                savedAtMillis,
                                accountRevision,
                            )) return@launch
                        }
                        mutableEffects.emit(
                            StoryRequestEvent.UserItemsSynced(
                                source,
                                generation,
                                snapshot,
                            ),
                        )
                    }
                    is HackerNewsUserItemsResult.Failure -> mutableEffects.emit(
                        StoryRequestEvent.UserItemsSyncFailed(
                            source = source,
                            generation = generation,
                            summary = result.summary,
                            detail = result.detail,
                        ),
                    )
                    is HackerNewsUserItemsResult.Captcha -> mutableEffects.emit(
                        StoryRequestEvent.UserItemsSyncFailed(
                            source = source,
                            generation = generation,
                            summary = "Captcha required",
                            detail = "HN asked for a captcha before syncing $path.",
                        ),
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                if (savedItemsRepository.currentAccountRevision != accountRevision) return@launch
                mutableEffects.emit(
                    StoryRequestEvent.UserItemsSyncFailed(
                        source = source,
                        generation = generation,
                        summary = "Couldn't sync $path",
                        detail = error.message,
                        cause = error,
                    ),
                )
            }
        }
    }

    fun beginStoryLoadGeneration(): Int {
        cancelUserItemsLoad()
        return storyRowLoader.beginGeneration()
    }

    val storyLoadGeneration: Int get() = storyRowLoader.generation

    fun isCurrentStoryLoadGeneration(generation: Int): Boolean =
        storyRowLoader.isCurrent(generation)

    fun isStoryRowLoadInProgress(storyId: Int): Boolean =
        storyRowLoader.isInProgress(storyId)

    fun cancelStoryRowLoad(storyId: Int) = storyRowLoader.cancel(storyId)

    fun clearStoryRowLoads() = storyRowLoader.clear()

    private suspend fun applyStoryRowLoadEffect(effect: StoryRowLoadEffect) {
        mutableEffects.emitAsStoriesEffect(effect)
    }

    private suspend fun MutableSharedFlow<StoryRequestEvent>.emitAsStoriesEffect(
        effect: StoryRowLoadEffect,
    ) {
        emit(
            when (effect) {
                is StoryRowLoadEffect.Loaded ->
                    StoryRequestEvent.StoryRowLoaded(effect.story, effect.generation)
                is StoryRowLoadEffect.Rejected ->
                    StoryRequestEvent.StoryRowRejected(effect.story, effect.generation)
                is StoryRowLoadEffect.AttemptFailed ->
                    StoryRequestEvent.StoryRowLoadAttemptFailed(
                        story = effect.story,
                        generation = effect.generation,
                        attempt = effect.attempt,
                        finalAttempt = effect.finalAttempt,
                        cause = effect.cause,
                    )
            },
        )
    }

    private companion object {
        const val STORY_ROW_STALE_MILLIS = 30_000L
    }
}
