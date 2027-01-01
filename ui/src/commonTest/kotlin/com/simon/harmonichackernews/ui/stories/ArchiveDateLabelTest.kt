package com.simon.harmonichackernews.ui.stories

import com.simon.harmonichackernews.StoryType
import kotlin.test.Test
import kotlin.test.assertEquals

class ArchiveDateLabelTest {
    @Test fun compactHumanLabelsDoNotChangeStoredFront() {
        assertEquals("Past front pages", StoryType.FRONT.menuLabel)
        assertEquals(StoryType.FRONT, StoryType.fromLabel("Front"))
        assertEquals("Front", StoryType.FRONT.label)
        StoryType.entries.filterNot { it.isFront }.forEach { assertEquals(it.label, it.menuLabel) }
    }
    @Test fun localDisplayMapsTheExactUtcDay() {
        val day = 86_400_000L
        val latest = 20817L * day
        assertEquals("Yesterday · 30 Dec", archiveDateLabel("2026-12-30", latest, latest))
        assertEquals("Tue, 29 Dec 2026", archiveDateLabel("2026-12-29", latest - day, latest))
        assertEquals("Thu, 29 Feb 2024", archiveDateLabel("2024-02-29", 19782L * day, latest))
        assertEquals("Mon, 19 Feb 2007", archiveDateLabel("2007-02-19", 13563L * day, latest))
        assertEquals("", archiveDateLabel("", 0, 0))
    }
}
