package com.simon.harmonichackernews.ui.common

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SurfaceFadeTest {
    @Test
    fun contentOnlyAppearsOnTheFullyExpandedSurface() {
        val start = SurfaceFade(0f)
        assertEquals(0f, start.expansion)
        assertEquals(1f, start.sourceAlpha)
        assertEquals(0f, start.contentAlpha)

        val end = SurfaceFade(1f)
        assertEquals(1f, end.expansion)
        assertEquals(0f, end.sourceAlpha)
        assertEquals(1f, end.contentAlpha)

        for (step in 0..100) {
            val frame = SurfaceFade(step / 100f)
            if (frame.contentAlpha > 0f) {
                assertEquals(1f, frame.expansion)
                assertEquals(0f, frame.sourceAlpha)
            }
        }
        val fading = SurfaceFade(0.8f)
        assertTrue(fading.contentAlpha > 0f && fading.contentAlpha < 1f)
    }
}
