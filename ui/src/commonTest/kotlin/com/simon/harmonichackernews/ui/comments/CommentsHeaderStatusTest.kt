package com.simon.harmonichackernews.ui.comments

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommentsHeaderStatusTest {
    @Test
    fun initialLoadShowsLoadingOnceTheQuickCacheReadWindowEnds() {
        assertTrue(
            shouldShowCommentsHeaderLoading(
                loadingFailed = false,
                pullToRefreshInProgress = false,
                headerRefreshInProgress = false,
                commentsLoaded = false,
                awaitingQuickCacheRead = false,
            ),
        )
    }

    @Test
    fun preloadedCommentHidesOnlyTheInitialIndicator() {
        fun showLoading(refresh: Boolean) = shouldShowCommentsHeaderLoading(
            loadingFailed = false,
            pullToRefreshInProgress = false,
            headerRefreshInProgress = refresh,
            commentsLoaded = false,
            awaitingQuickCacheRead = false,
            hasCommentContent = true,
        )

        assertFalse(showLoading(refresh = false))
        assertTrue(showLoading(refresh = true))
    }

    @Test
    fun quickCacheReadsAndBackgroundRefreshesDoNotShowLoading() {
        assertFalse(
            shouldShowCommentsHeaderLoading(
                loadingFailed = false,
                pullToRefreshInProgress = false,
                headerRefreshInProgress = false,
                commentsLoaded = false,
                awaitingQuickCacheRead = true,
            ),
        )
        assertFalse(
            shouldShowCommentsHeaderLoading(
                loadingFailed = false,
                pullToRefreshInProgress = false,
                headerRefreshInProgress = false,
                commentsLoaded = true,
                awaitingQuickCacheRead = false,
            ),
        )
    }

    @Test
    fun userRequestedHeaderRefreshShowsLoadingForCachedAndLoadedThreads() {
        assertTrue(
            shouldShowCommentsHeaderLoading(
                loadingFailed = false,
                pullToRefreshInProgress = false,
                headerRefreshInProgress = true,
                commentsLoaded = true,
                awaitingQuickCacheRead = true,
            ),
        )
    }

    @Test
    fun pullToRefreshUsesOnlyItsOwnIndicator() {
        assertFalse(
            shouldShowCommentsHeaderLoading(
                loadingFailed = false,
                pullToRefreshInProgress = true,
                headerRefreshInProgress = false,
                commentsLoaded = true,
                awaitingQuickCacheRead = false,
            ),
        )
    }
}
