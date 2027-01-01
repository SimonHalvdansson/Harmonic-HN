package com.simon.harmonichackernews.ui.settings

import com.simon.harmonichackernews.settings.NighttimeSchedule
import kotlin.test.Test
import kotlin.test.assertEquals

class NighttimeDurationTest {
    @Test fun durationsMatchTheThemeSelectionPolicy() {
        for (start in listOf(0, 1, 360, 733, 1260, 1439)) for (end in 0..1439 step 11) {
            val range = NighttimeSchedule(start / 60, start % 60, end / 60, end % 60)
            assertEquals((0..1439).count { range.containsMinutes(it) }, range.durationMinutes)
        }
        assertEquals(0, NighttimeSchedule(21, 0, 21, 0).durationMinutes)
        assertEquals("Choose different times", NighttimeSchedule(21, 0, 21, 0).durationLabel())
        assertEquals("9h overnight", NighttimeSchedule().durationLabel())
        assertEquals("1m overnight", NighttimeSchedule(23, 59, 0, 0).durationLabel())
        assertEquals("21h overnight", NighttimeSchedule(21, 0, 18, 0).durationLabel())
        assertEquals("1h 1m", NighttimeSchedule(9, 0, 10, 1).durationLabel())
    }
}
