package com.simon.harmonichackernews.ui.stories

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FirstRowUndoTest {
    @Test fun oneRequestOnlyAfterRemovalAndRestoration() {
        val guard = FirstRowUndo()
        assertFalse(guard.onFirstChanged(1, true))
        guard.hide(1, true)
        assertFalse(guard.onFirstChanged(1, true))
        assertFalse(guard.onFirstChanged(2, true))
        assertTrue(guard.onFirstChanged(1, true))
        assertFalse(guard.onFirstChanged(1, true))
    }

    @Test fun scrollingOrHidingFurtherDownDoesNotResetPosition() {
        val guard = FirstRowUndo()
        guard.hide(1, true)
        assertFalse(guard.onFirstChanged(2, false))
        assertFalse(guard.onFirstChanged(1, true))
        guard.hide(3, false)
        assertFalse(guard.onFirstChanged(2, true))
        assertFalse(guard.onFirstChanged(3, true))
        guard.hide(2, true)
        assertFalse(guard.onFirstChanged(null, true))
        assertFalse(guard.onFirstChanged(2, false))
    }
}
