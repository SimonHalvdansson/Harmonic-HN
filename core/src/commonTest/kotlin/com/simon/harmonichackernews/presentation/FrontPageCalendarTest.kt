package com.simon.harmonichackernews.presentation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FrontPageCalendarTest {
    @Test fun pickerHasNoYearsOutsideArchive() {
        val day = 86_400_000L
        val first = 13_563 * day
        // New Year's Day UTC. The last selectable day is still in December.
        val now = 20_819 * day
        val state = FrontPageDayState(restoredMillis = -1, nowMillis = now)
        val calendar = StoryFrontDatePickerRequest(state.selectedMillis, state.earliestMillis, state.latestMillis)
        assertEquals(2007..2026, calendar.years)
        assertEquals(first, calendar.earliestDay)
        assertEquals("2026-12-31", state.requestParameter)
        assertFalse(state.shift(1))
        state.select(0)
        assertEquals("2007-02-19", state.requestParameter)
        state.select(calendar.latestDay)
        assertEquals("2026-12-31", state.requestParameter)
    }
}
