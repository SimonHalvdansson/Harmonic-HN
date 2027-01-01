package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.utils.civilDateFromEpochDay

data class StoryFrontDatePickerRequest(
    val initialDay: Long,
    val earliestDay: Long,
    val latestDay: Long,
) {
    val years: IntRange get() = civilDateFromEpochDay(earliestDay / 86_400_000L).year.toInt()..
        civilDateFromEpochDay(latestDay / 86_400_000L).year.toInt()
}

data class StoryScrollRequest(val serial: Int, val delta: LayoutDelta) {
    val dy: Int get() = delta.value
}

data class StoryPredictiveBackSettleRequest(val serial: Int, val target: Float)

data class StoryPreviewOverlayState(
    val stories: List<StoryListItemSnapshot>,
    val cardBackgrounds: List<ArgbColor>,
    val initialPage: Int,
    val sessionId: Int,
)

data class StoryPreviewRemovalRequest(
    val serial: Int,
    val remainingStoryIds: Set<Int>,
    val targetStoryId: Int,
)

data class StoryPreviewTarget(val story: StoryListItemSnapshot)

enum class StoryPreviewActionKind { Vote, Read, Bookmark, Favorite }

data class StoriesInteractionState(
    val searching: Boolean = false,
    val searchDraft: String = "",
    val suppressSearchAutoFocus: Boolean = false,
    val predictiveBackActive: Boolean = false,
    val predictiveBackProgress: Float = 0f,
    val predictiveBackSettleRequest: StoryPredictiveBackSettleRequest? = null,
    val frontDatePickerRequest: StoryFrontDatePickerRequest? = null,
    val scrollRequest: StoryScrollRequest? = null,
    val storyPagingAlphas: Map<Int, Float> = emptyMap(),
    val storyPreviewOverlay: StoryPreviewOverlayState? = null,
    val storyPreviewRemovalRequest: StoryPreviewRemovalRequest? = null,
    val storyPreviewDismissRequestVersion: Int = 0,
    val storyPreviewBackGesture: BackGesture = BackGesture(),
    val storyPreviewPredictiveBackSettleRequest: StoryPredictiveBackSettleRequest? = null,
    val storyPreviewVoteLoadingIds: Set<Int> = emptySet(),
    val storyPreviewFavoriteLoadingIds: Set<Int> = emptySet(),
    val visibleStoryPreviewId: Int = -1,
    val suppressedStoryIds: Set<Int> = emptySet(),
) {
    val storyPreviewPredictiveBackProgress: Float get() = storyPreviewBackGesture.progress
    val storyPreviewPredictiveBackEdge: Int
        get() = when (storyPreviewBackGesture.edge) {
            BackGestureEdge.LEFT -> 0
            BackGestureEdge.RIGHT -> 1
            BackGestureEdge.UNKNOWN -> -1
        }
    val storyPreviewPredictiveBackTouchY: Float get() = storyPreviewBackGesture.pointerY
}

/**
 * Platform-neutral interaction state machine for the stories screen and its preview overlay.
 * Platform rendering retains measured source bounds, while request ordering, paging, search/back
 * transitions, and estimated paging distance are shared by every UI shell.
 */
class StoriesInteractionStore(
    private val defaultStoryExtent: LayoutDistance,
) {
    constructor(defaultStoryHeightPx: Int) : this(LayoutDistance(defaultStoryHeightPx))
    var state = StoriesInteractionState()
        private set

    private var requestSerial = 0
    private var mainStories: List<StoryListItemSnapshot> = emptyList()
    private var searchStories: List<StoryListItemSnapshot> = emptyList()
    private val storyItemExtents = mutableMapOf<Int, LayoutDistance>()

    init {
        require(defaultStoryExtent.value > 0) { "A positive default story height is required" }
    }

    fun updateContent(
        mainStories: List<StoryListItemSnapshot>,
        searchStories: List<StoryListItemSnapshot>,
        searching: Boolean,
        lastSearch: String,
    ) {
        val enteringSearch = !state.searching && searching
        val structureChanged = !sameStoryIds(this.mainStories, mainStories) ||
            !sameStoryIds(this.searchStories, searchStories)
        // Feature snapshots are immutable. Retain them; row metadata updates do not change
        // membership and must not rebuild the geometry index or copy both feeds.
        this.mainStories = mainStories
        this.searchStories = searchStories
        if (structureChanged && storyItemExtents.isNotEmpty()) {
            val currentStoryIds = buildSet(mainStories.size + searchStories.size) {
                mainStories.forEach { add(it.id) }
                searchStories.forEach { add(it.id) }
            }
            storyItemExtents.keys.retainAll(currentStoryIds)
        }
        state = state.copy(
            searching = searching,
            searchDraft = when {
                enteringSearch -> lastSearch
                !searching -> ""
                else -> state.searchDraft
            },
            suppressSearchAutoFocus = if (enteringSearch) {
                false
            } else {
                state.suppressSearchAutoFocus
            },
        )
        if (structureChanged) reconcileStoryPreviewContent()
    }

    private fun reconcileStoryPreviewContent() {
        val overlay = state.storyPreviewOverlay ?: return
        if (state.storyPreviewDismissRequestVersion != 0) return
        val availableIds = (if (state.searching) searchStories else mainStories)
            .mapTo(mutableSetOf()) { it.id }
        val remainingIds = overlay.stories.mapNotNullTo(linkedSetOf()) {
            it.id.takeIf(availableIds::contains)
        }
        if (remainingIds.size == overlay.stories.size) {
            // An optimistic favorite removal can be rolled back before paging finishes.
            state = state.copy(storyPreviewRemovalRequest = null)
            return
        }
        if (remainingIds.isEmpty()) {
            state = state.copy(storyPreviewRemovalRequest = null)
            requestDismissStoryPreview()
            return
        }
        if (state.storyPreviewRemovalRequest?.remainingStoryIds == remainingIds) return
        val currentPage = overlay.stories.indexOfFirst { it.id == state.visibleStoryPreviewId }
            .takeIf { it >= 0 } ?: overlay.initialPage
        val target = overlay.stories.drop(currentPage).firstOrNull { it.id in remainingIds }
            ?: overlay.stories.take(currentPage).last { it.id in remainingIds }
        state = state.copy(
            storyPreviewRemovalRequest = StoryPreviewRemovalRequest(
                serial = ++requestSerial,
                remainingStoryIds = remainingIds,
                targetStoryId = target.id,
            ),
        )
    }

    /** Keep the outgoing card until the renderer has paged to a surviving story. */
    fun completeStoryPreviewRemoval(request: StoryPreviewRemovalRequest): Int? {
        if (state.storyPreviewRemovalRequest != request) return null
        val overlay = state.storyPreviewOverlay ?: return null
        val indices = overlay.stories.indices.filter {
            overlay.stories[it].id in request.remainingStoryIds
        }
        val stories = indices.map(overlay.stories::get)
        val page = stories.indexOfFirst { it.id == request.targetStoryId }
        if (page < 0) return null
        state = state.copy(
            storyPreviewOverlay = overlay.copy(
                stories = stories,
                cardBackgrounds = indices.map(overlay.cardBackgrounds::get),
                initialPage = page,
            ),
            storyPreviewRemovalRequest = null,
            visibleStoryPreviewId = request.targetStoryId,
            suppressedStoryIds = setOf(request.targetStoryId),
            storyPagingAlphas = emptyMap(),
            scrollRequest = null,
        )
        return page
    }

    fun updateSearchDraft(value: String) {
        state = state.copy(searchDraft = value)
    }

    fun showFrontDatePicker(initialDay: Long, earliestDay: Long, latestDay: Long) {
        require(earliestDay <= latestDay) { "The earliest day must not follow the latest day" }
        state = state.copy(
            frontDatePickerRequest = StoryFrontDatePickerRequest(
                initialDay = initialDay.coerceIn(earliestDay, latestDay),
                earliestDay = earliestDay,
                latestDay = latestDay,
            ),
        )
    }

    fun dismissFrontDatePicker() {
        state = state.copy(frontDatePickerRequest = null)
    }

    fun selectFrontDate(day: Long): Long? {
        val request = state.frontDatePickerRequest ?: return null
        state = state.copy(frontDatePickerRequest = null)
        return day.coerceIn(request.earliestDay, request.latestDay)
    }

    fun beginPredictiveBack(progress: Float) {
        state = state.copy(
            predictiveBackSettleRequest = null,
            suppressSearchAutoFocus = true,
            predictiveBackActive = true,
            predictiveBackProgress = progress.coerceIn(0f, 1f),
        )
    }

    fun updatePredictiveBack(progress: Float) {
        state = state.copy(predictiveBackProgress = progress.coerceIn(0f, 1f))
    }

    fun settlePredictiveBack(target: Float) {
        state = state.copy(
            predictiveBackSettleRequest = StoryPredictiveBackSettleRequest(
                serial = ++requestSerial,
                target = target.coerceIn(0f, 1f),
            ),
        )
    }

    fun endPredictiveBack(request: StoryPredictiveBackSettleRequest? = null) {
        if (request != null && state.predictiveBackSettleRequest != request) return
        state = state.copy(
            predictiveBackSettleRequest = null,
            predictiveBackActive = false,
            predictiveBackProgress = 0f,
            suppressSearchAutoFocus = if (request?.target == 0f) {
                false
            } else {
                state.suppressSearchAutoFocus
            },
        )
    }

    fun requestScrollBy(dy: Int) {
        requestScrollBy(LayoutDelta(dy))
    }

    fun requestScrollBy(delta: LayoutDelta) {
        if (delta.value == 0) return
        state = state.copy(
            scrollRequest = StoryScrollRequest(
                serial = ++requestSerial,
                delta = LayoutDelta((state.scrollRequest?.dy ?: 0) + delta.value),
            ),
        )
    }

    fun consumeScrollRequest(request: StoryScrollRequest, consumedDy: Int = request.dy) {
        val current = state.scrollRequest ?: return
        if (current.serial < request.serial || consumedDy == 0) return
        val remainingDy = current.dy - consumedDy
        state = state.copy(
            scrollRequest = if (remainingDy == 0) {
                null
            } else {
                StoryScrollRequest(current.serial, LayoutDelta(remainingDy))
            },
        )
    }

    fun showStoryPreview(
        stories: List<StoryListItemSnapshot>,
        cardColors: List<Int>,
        openedStoryId: Int,
    ): Boolean {
        return showStoryPreviewWithBackgrounds(
            stories,
            cardColors.map(::ArgbColor),
            openedStoryId,
        )
    }

    fun showStoryPreviewWithBackgrounds(
        stories: List<StoryListItemSnapshot>,
        cardBackgrounds: List<ArgbColor>,
        openedStoryId: Int,
    ): Boolean {
        if (stories.isEmpty() || stories.size != cardBackgrounds.size) {
            return false
        }
        val initialPage = stories.indexOfFirst { it.id == openedStoryId }.takeIf { it >= 0 } ?: 0
        state = state.copy(
            storyPreviewDismissRequestVersion = 0,
            storyPreviewRemovalRequest = null,
            storyPreviewBackGesture = BackGesture(),
            storyPreviewPredictiveBackSettleRequest = null,
            storyPreviewOverlay = StoryPreviewOverlayState(
                stories = stories.toList(),
                cardBackgrounds = cardBackgrounds.toList(),
                initialPage = initialPage,
                sessionId = ++requestSerial,
            ),
            visibleStoryPreviewId = stories[initialPage].id,
            suppressedStoryIds = setOf(stories[initialPage].id),
        )
        return true
    }

    fun requestDismissStoryPreview() {
        if (state.storyPreviewOverlay == null || state.storyPreviewDismissRequestVersion != 0) {
            return
        }
        state = state.copy(
            storyPreviewDismissRequestVersion = ++requestSerial,
            storyPreviewRemovalRequest = null,
        )
    }

    fun completeStoryPreviewDismiss(): Boolean {
        if (state.storyPreviewOverlay == null) return false
        state = state.copy(
            storyPreviewOverlay = null,
            storyPreviewRemovalRequest = null,
            storyPreviewDismissRequestVersion = 0,
            storyPreviewBackGesture = BackGesture(),
            storyPreviewPredictiveBackSettleRequest = null,
            visibleStoryPreviewId = -1,
            storyPagingAlphas = emptyMap(),
            suppressedStoryIds = emptySet(),
            scrollRequest = null,
        )
        return true
    }

    fun updateStoryPreviewPredictiveBack(progress: Float, edge: Int, touchY: Float) {
        updateStoryPreviewBackGesture(
            BackGesture(
                progress = progress.coerceIn(0f, 1f),
                edge = BackGestureEdge.fromLegacyValue(edge),
                pointerY = touchY,
            ),
        )
    }

    fun updateStoryPreviewBackGesture(gesture: BackGesture) {
        if (state.storyPreviewOverlay == null || state.storyPreviewDismissRequestVersion != 0) {
            return
        }
        state = state.copy(
            storyPreviewPredictiveBackSettleRequest = null,
            storyPreviewBackGesture = gesture,
        )
    }

    fun cancelStoryPreviewPredictiveBack() {
        if (state.storyPreviewOverlay == null || state.storyPreviewPredictiveBackProgress <= 0f) {
            return
        }
        state = state.copy(
            storyPreviewPredictiveBackSettleRequest = StoryPredictiveBackSettleRequest(
                serial = ++requestSerial,
                target = 0f,
            ),
        )
    }

    fun finishStoryPreviewPredictiveBackSettle(request: StoryPredictiveBackSettleRequest) {
        if (state.storyPreviewPredictiveBackSettleRequest != request) return
        state = state.copy(
            storyPreviewBackGesture = state.storyPreviewBackGesture.copy(
                progress = request.target,
            ),
            storyPreviewPredictiveBackSettleRequest = null,
        )
    }

    fun updateStoryPreviewPagePosition(lowerPage: Int, upperPage: Int, offset: Float) {
        val overlay = state.storyPreviewOverlay ?: return
        val lower = overlay.stories.getOrNull(lowerPage) ?: return
        val upper = overlay.stories.getOrNull(upperPage) ?: lower
        val normalizedOffset = offset.coerceIn(0f, 1f)
        state = state.copy(
            suppressedStoryIds = emptySet(),
            storyPagingAlphas = buildMap {
                put(lower.id, if (upperPage == lowerPage) 0f else normalizedOffset)
                if (upperPage != lowerPage) put(upper.id, 1f - normalizedOffset)
            },
        )
    }

    /** Releases the initially covered source row when live pager drawing takes over. */
    fun beginStoryPreviewPaging() {
        if (state.suppressedStoryIds.isEmpty()) return
        state = state.copy(suppressedStoryIds = emptySet())
    }

    fun settleStoryPreviewPage(page: Int) {
        val storyId = state.storyPreviewOverlay?.stories?.getOrNull(page)?.id ?: return
        state = state.copy(visibleStoryPreviewId = storyId)
    }

    fun storyPreviewTarget(page: Int): StoryPreviewTarget? {
        val overlay = state.storyPreviewOverlay ?: return null
        val story = overlay.stories.getOrNull(page) ?: return null
        return StoryPreviewTarget(story)
    }

    fun beginStoryPreviewAction(page: Int, action: StoryPreviewActionKind): StoryPreviewTarget? {
        if (state.storyPreviewRemovalRequest != null || state.storyPreviewDismissRequestVersion != 0) {
            return null
        }
        val target = storyPreviewTarget(page) ?: return null
        state = when (action) {
            StoryPreviewActionKind.Vote -> {
                if (target.story.id in state.storyPreviewVoteLoadingIds) return null
                state.copy(
                    storyPreviewVoteLoadingIds = state.storyPreviewVoteLoadingIds + target.story.id,
                )
            }
            StoryPreviewActionKind.Favorite -> {
                if (target.story.id in state.storyPreviewFavoriteLoadingIds) return null
                state.copy(
                    storyPreviewFavoriteLoadingIds =
                        state.storyPreviewFavoriteLoadingIds + target.story.id,
                )
            }
            StoryPreviewActionKind.Read, StoryPreviewActionKind.Bookmark -> state
        }
        return target
    }

    fun finishStoryPreviewAction(storyId: Int, action: StoryPreviewActionKind) {
        state = when (action) {
            StoryPreviewActionKind.Vote -> state.copy(
                storyPreviewVoteLoadingIds = state.storyPreviewVoteLoadingIds - storyId,
            )
            StoryPreviewActionKind.Favorite -> state.copy(
                storyPreviewFavoriteLoadingIds = state.storyPreviewFavoriteLoadingIds - storyId,
            )
            StoryPreviewActionKind.Read, StoryPreviewActionKind.Bookmark -> state
        }
    }

    fun reconcileStoryPreviewActionLoading(
        voteLoadingIds: Set<Int>,
        favoriteLoadingIds: Set<Int>,
    ) {
        if (
            state.storyPreviewVoteLoadingIds == voteLoadingIds &&
            state.storyPreviewFavoriteLoadingIds == favoriteLoadingIds
        ) return
        state = state.copy(
            storyPreviewVoteLoadingIds = voteLoadingIds,
            storyPreviewFavoriteLoadingIds = favoriteLoadingIds,
        )
    }

    fun clearStoryPagingAlphas() {
        state = state.copy(storyPagingAlphas = emptyMap())
    }

    fun updateStoryItemHeight(storyId: Int, heightPx: Int): Boolean =
        updateStoryItemExtentValue(storyId, heightPx.coerceAtLeast(0))

    private fun updateStoryItemExtentValue(storyId: Int, extentValue: Int): Boolean {
        if (extentValue <= 0 || storyItemExtents[storyId]?.value == extentValue) return false
        storyItemExtents[storyId] = LayoutDistance(extentValue)
        return true
    }

    fun getAdjacentStoryPagingDistance(precedingStoryId: Int): Int {
        return storyItemExtents[precedingStoryId]
            ?.value
            ?.coerceAtLeast(1)
            ?: averageStoryHeight()
    }

    private fun averageStoryHeight(): Int {
        var total = 0
        var count = 0
        for (extent in storyItemExtents.values) {
            if (extent.value > 0) {
                total += extent.value
                count++
            }
        }
        return if (count == 0) defaultStoryExtent.value else total / count
    }
}

/** Key for calculations that depend only on IDs and their order in an immutable feed. */
fun storyIdOrderKey(items: List<StoryListItemSnapshot>): Any =
    if (items is StoryListItems) items.idOrder else items

/** Membership/order comparison that ignores metadata changes in immutable feed snapshots. */
fun sameStoryIds(previous: List<StoryListItemSnapshot>, next: List<StoryListItemSnapshot>): Boolean {
    if (previous === next || storyIdOrderKey(previous) === storyIdOrderKey(next)) return true
    if (previous.size != next.size) return false
    return previous.indices.all { previous[it].id == next[it].id }
}
