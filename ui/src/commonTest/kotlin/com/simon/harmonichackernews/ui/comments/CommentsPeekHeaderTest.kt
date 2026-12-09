package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommentsPeekHeaderTest {
    @Test fun dragAndReversalTrackEachConsumedPixelAndClampAtBothEnds() {
        val state = CommentsPeekHeaderState(LazyListState(20), 24).apply { compactHeightPx = 100 }
        assertFalse(state.visible)
        state.scroll(3.5f)
        assertEquals(3.5f, state.visibleBottomPx)
        state.scroll(26.5f)
        assertEquals(30f, state.visibleBottomPx)
        state.scroll(-2f)
        assertEquals(28f, state.visibleBottomPx)
        state.scroll(200f)
        assertEquals(100f, state.visibleBottomPx)
        state.scroll(-1f)
        assertEquals(99f, state.visibleBottomPx)
        state.scroll(-200f)
        assertFalse(state.visible)
        state.scroll(1f)
        assertEquals(1f, state.visibleBottomPx)
    }

    @Test fun onlyListConsumptionAndItsUserFlingChangeThePeek() = runTest {
        val state = CommentsPeekHeaderState(LazyListState(20), 24).apply { compactHeightPx = 100 }
        state.onPreScroll(Offset(0f, 100f), NestedScrollSource.UserInput)
        state.onPostScroll(Offset.Zero, Offset(0f, 100f), NestedScrollSource.UserInput)
        state.scroll(60f, NestedScrollSource.SideEffect)
        assertFalse(state.visible)

        state.scroll(12f)
        state.onPreFling(Velocity(0f, 600f))
        state.scroll(17f, NestedScrollSource.SideEffect)
        assertEquals(29f, state.visibleBottomPx)
        state.onPostFling(Velocity(0f, 600f), Velocity.Zero)
        state.scroll(20f, NestedScrollSource.SideEffect)
        assertEquals(29f, state.visibleBottomPx)

        state.dismissForNavigation(toHeader = true)
        assertEquals(29f, state.visibleBottomPx, "Going to the story must preserve the approaching edge")
        state.dismissForNavigation(toHeader = false)
        state.scroll(70f, NestedScrollSource.SideEffect)
        assertFalse(state.visible, "A restored comment must be visible immediately")
        state.scroll(2f)
        assertTrue(state.visible)
        assertEquals(2f, state.visibleBottomPx)
    }

    private fun CommentsPeekHeaderState.scroll(
        y: Float,
        source: NestedScrollSource = NestedScrollSource.UserInput,
    ) {
        assertEquals(Offset.Zero, onPostScroll(Offset(0f, y), Offset.Zero, source))
    }
}
