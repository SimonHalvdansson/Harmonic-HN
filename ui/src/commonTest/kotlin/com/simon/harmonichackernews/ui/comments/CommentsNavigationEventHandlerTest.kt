package com.simon.harmonichackernews.ui.comments

import androidx.navigationevent.NavigationEvent
import com.simon.harmonichackernews.presentation.CommentsBackTarget
import kotlin.test.Test
import kotlin.test.assertEquals

class CommentsNavigationEventHandlerTest {
    @Test fun historyOnlyNavigatesOnCommitAndStaysLockedAcrossABrowserChange() {
        var target = CommentsBackTarget.WEB_HISTORY
        val calls = mutableListOf<String>()
        val handler = CommentsNavigationEventHandler(
            target = { target }, controller = { null },
            onWebsiteGestureProgress = { _, _ -> error("Unexpected close preview") },
            onWebsiteGestureFinished = { error("Unexpected close") },
            onHideCustomView = {}, onDisableReaderMode = {},
            onWebHistoryGestureProgress = { event, started ->
                calls += if (started) "start" else "progress:${event.progress}"
            },
            onWebHistoryGestureCancelled = { calls += "cancel" },
            onWebHistoryBack = { calls += "back" }, onCloseStory = {},
        )
        handler.onBackStarted(event(0f))
        handler.onBackProgressed(event(0.8f))
        handler.onBackProgressed(event(0.1f))
        handler.onBackCancelled()
        assertEquals(listOf("start", "progress:0.8", "progress:0.1", "cancel"), calls)
        calls.clear()
        handler.onBackStarted(event(0f))
        target = CommentsBackTarget.CLOSE_WEBSITE
        handler.onBackProgressed(event(0.6f))
        handler.onBackCompleted()
        assertEquals(listOf("start", "progress:0.6", "back"), calls)
        calls.clear()
        target = CommentsBackTarget.WEB_HISTORY
        handler.onBackCompleted()
        assertEquals(listOf("back"), calls, "A hardware back has no gesture")
    }

    @Test fun browserChangesDuringAGestureDoNotChangeItsDestination() {
        var target = CommentsBackTarget.CLOSE_WEBSITE
        val calls = mutableListOf<String>()
        val handler = CommentsNavigationEventHandler(
            target = { target }, controller = { null },
            onWebsiteGestureProgress = { progress, _ -> calls += "preview:$progress" },
            onWebsiteGestureFinished = { calls += "cancel" },
            onHideCustomView = {}, onDisableReaderMode = {},
            onWebHistoryBack = { calls += "history" }, onCloseStory = {},
        )
        handler.onBackStarted(event(0f))
        target = CommentsBackTarget.WEB_HISTORY
        handler.onBackProgressed(event(0.6f))
        handler.onBackCancelled()
        handler.onBackCompleted()
        assertEquals(listOf("preview:0.0", "preview:0.6", "cancel", "history"), calls)
    }

    private fun event(progress: Float) = NavigationEvent(
        touchX = 100f * progress, touchY = 400f, progress = progress,
        swipeEdge = NavigationEvent.EDGE_LEFT,
    )
}
