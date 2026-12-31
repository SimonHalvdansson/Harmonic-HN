package com.simon.harmonichackernews

import android.app.Application
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewOutlineProvider
import androidx.navigationevent.NavigationEvent
import com.simon.harmonichackernews.ui.comments.WebContentOverlayState
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CommentsWebViewHistoryPreviewTest {
    @Test
    fun aSlowLoadingBackdropStaysInsideTheMovingPage() {
        val context = ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppThemeMaterialFixedLight)
        val host = CommentsWebViewHost(context)
        val browser = View(context)
        host.webPage.addView(browser)
        host.webViewContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        host.webViewContainer.layout(0, 0, 1200, 2400)
        host.webViewBackdrop.alpha = 1f
        val preview = CommentsWebViewHistoryPreview(
            host.webPage, host.overlayState, NavigationEvent.EDGE_LEFT, "example.org",
        )
        preview.update(1f)
        assertSame(browser.parent, host.webViewBackdrop.parent)
        assertEquals(0.9f, host.webPage.scaleY, 0.001f)
        assertEquals(1f, host.webViewContainer.scaleY, 0f)
        assertEquals(120f, host.overlayState.historyPreviewInsetPx, 0.01f)
        preview.reset()
        assertEquals(1f, host.webPage.scaleY, 0f)
    }

    @Test
    fun destinationOmitsCredentialsPathQueryFragmentAndNonWebUrls() {
        assertEquals("example.org", historyPreviewHost("https://user:secret@example.org:8443/a?q=2#abc"))
        assertEquals("example.org", historyPreviewHost("HTTP://example.org"))
        assertNull(historyPreviewHost("file://example.org/local"))
        assertNull(historyPreviewHost("data:text/plain,private"))
        assertNull(historyPreviewHost("https://bad url"))
    }

    @Test
    fun bothEdgesFollowProgressAndRestoreTheViewportOnCancelOrCommit() {
        val page = View(RuntimeEnvironment.getApplication())
        val overlay = WebContentOverlayState()
        page.layout(0, 0, 1200, 2400)
        page.scrollTo(4, 810)
        page.outlineProvider = ViewOutlineProvider.BOUNDS
        val originalClip = page.clipToOutline
        for (edge in listOf(NavigationEvent.EDGE_LEFT, NavigationEvent.EDGE_RIGHT)) {
            val preview = CommentsWebViewHistoryPreview(page, overlay, edge, "example.org")
            preview.update(1f)
            val shift = 60f - 8f * page.resources.displayMetrics.density
            assertEquals(if (edge == NavigationEvent.EDGE_LEFT) shift else -shift, page.translationX, 0.01f)
            assertEquals(0.9f, page.scaleX, 0.001f)
            assertEquals(page.scaleY, page.scaleX, 0f)
            assertTrue(page.clipToOutline)
            assertEquals("example.org", overlay.historyPreviewHost)
            assertEquals(120f, overlay.historyPreviewInsetPx, 0.01f)
            preview.update(0.1f)
            assertTrue(page.scaleX > 0.9f && page.scaleX < 1f)
            assertEquals(1200, page.width)
            assertEquals(2400, page.height)
            preview.finish(committed = edge == NavigationEvent.EDGE_RIGHT)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals(1f, page.scaleX, 0f)
            assertEquals(1f, page.scaleY, 0f)
            assertEquals(0f, page.translationX, 0f)
            assertEquals(originalClip, page.clipToOutline)
            assertSame(ViewOutlineProvider.BOUNDS, page.outlineProvider)
            assertNull(overlay.historyPreviewHost)
            assertEquals(0f, overlay.historyPreviewInsetPx, 0f)
            assertEquals(4, page.scrollX)
            assertEquals(810, page.scrollY)
        }
    }

    @Test
    fun replacingASettlingPreviewCancelsTheOldAnimator() {
        val page = View(RuntimeEnvironment.getApplication())
        page.layout(0, 0, 1200, 2400)
        val overlay = WebContentOverlayState()
        val first = CommentsWebViewHistoryPreview(page, overlay, NavigationEvent.EDGE_LEFT, "first.org")
        first.update(0.5f)
        first.finish(committed = true)
        first.reset()
        val second = CommentsWebViewHistoryPreview(page, overlay, NavigationEvent.EDGE_RIGHT, "second.org")
        second.update(1f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        assertEquals(0.9f, page.scaleX, 0.001f)
        assertEquals("second.org", overlay.historyPreviewHost)
        second.reset()
        assertEquals(1f, page.scaleX, 0f)
        assertNull(overlay.historyPreviewHost)
    }
}
