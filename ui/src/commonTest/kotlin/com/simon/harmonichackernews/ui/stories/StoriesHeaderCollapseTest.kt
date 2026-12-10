package com.simon.harmonichackernews.ui.stories

import kotlin.test.Test
import kotlin.test.assertEquals
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import com.simon.harmonichackernews.ui.common.FeedPeekHeaderState
import kotlinx.coroutines.test.runTest

class StoriesHeaderCollapseTest {
    @Test
    fun peekFollowsConsumedDistanceAndDocksAtTheExpandedHeaderEdge() {
        val peek = FeedPeekHeaderState().apply { compactHeightPx = 80f }
        fun scroll(delta: Float) = peek.onPostScroll(Offset(0f, delta), Offset.Zero, NestedScrollSource.UserInput)

        scroll(13f)
        assertEquals(13f, peek.bottomPx(0f))
        scroll(34f)
        assertEquals(47f, peek.bottomPx(0f))
        scroll(-11f)
        assertEquals(36f, peek.bottomPx(0f))
        scroll(200f)
        assertEquals(80f, peek.bottomPx(79f))
        assertEquals(80f, peek.bottomPx(80f))
        assertEquals(81f, peek.bottomPx(81f))
        peek.reset()
        assertEquals(0f, peek.bottomPx(0f))
        assertEquals(200f, peek.bottomPx(200f))
    }

    @Test
    fun peekTracksFlingTravelAndIgnoresUnconsumedOrProgrammaticScroll() = runTest {
        val peek = FeedPeekHeaderState().apply { compactHeightPx = 80f }
        val distance = Offset(0f, 25f)
        peek.onPostScroll(Offset.Zero, distance, NestedScrollSource.UserInput)
        assertEquals(0f, peek.bottomPx(0f))

        peek.onPreFling(Velocity(0f, 400f))
        peek.onPostScroll(distance, Offset.Zero, NestedScrollSource.SideEffect)
        peek.onPostFling(Velocity.Zero, Velocity.Zero)
        assertEquals(25f, peek.bottomPx(0f))
        peek.onPostScroll(distance, Offset.Zero, NestedScrollSource.SideEffect)
        assertEquals(25f, peek.bottomPx(0f))
    }

    @Test
    fun firstItemTransitionKeepsCollapsingHeaderContinuously() {
        val itemHeights = listOf(180, 250)

        assertEquals(
            179,
            calculateStoriesHeaderCollapsePx(
                headerHeightPx = 400,
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = 179,
                precedingItemHeightPx = itemHeights::get,
            ),
        )
        assertEquals(
            180,
            calculateStoriesHeaderCollapsePx(
                headerHeightPx = 400,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 0,
                precedingItemHeightPx = itemHeights::get,
            ),
        )
        assertEquals(
            255,
            calculateStoriesHeaderCollapsePx(
                headerHeightPx = 400,
                firstVisibleItemIndex = 1,
                firstVisibleItemScrollOffset = 75,
                precedingItemHeightPx = itemHeights::get,
            ),
        )
    }

    @Test
    fun collapseIsCappedAtHeaderHeight() {
        assertEquals(
            400,
            calculateStoriesHeaderCollapsePx(
                headerHeightPx = 400,
                firstVisibleItemIndex = 2,
                firstVisibleItemScrollOffset = 30,
                precedingItemHeightPx = listOf(180, 250)::get,
            ),
        )
    }
}
