package com.simon.harmonichackernews

import android.animation.ValueAnimator
import android.graphics.Outline
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.PathInterpolator
import androidx.core.animation.doOnEnd
import androidx.navigationevent.NavigationEvent
import com.simon.harmonichackernews.ui.comments.WebContentOverlayState
import java.net.URI

internal fun historyPreviewHost(url: String): String? = runCatching {
    URI(url).takeIf { it.scheme.equals("http", true) || it.scheme.equals("https", true) }?.host
}.getOrNull()

/** Move the live browser surface without resizing its viewport or retaining page pixels. */
internal class CommentsWebViewHistoryPreview(
    private val page: View,
    private val overlay: WebContentOverlayState,
    swipeEdge: Int,
    destinationHost: String?,
) : ViewOutlineProvider() {
    private val originalOutline = page.outlineProvider
    private val originalClip = page.clipToOutline
    private val density = page.resources.displayMetrics.density
    private val direction = if (swipeEdge == NavigationEvent.EDGE_RIGHT) -1f else 1f
    private var amount = 0f
    private var settle: ValueAnimator? = null
    val isInProgress: Boolean get() = settle == null && page.outlineProvider === this

    init {
        overlay.historyPreviewHost = destinationHost
        page.outlineProvider = this
        page.clipToOutline = true
    }

    override fun getOutline(view: View, outline: Outline) {
        outline.setRoundRect(0, 0, view.width, view.height, 24f * density * amount)
    }

    fun update(progress: Float) {
        if (isInProgress) {
            drawPreview(gestureEasing.getInterpolation(progress.coerceIn(0f, 1f)))
        }
    }

    private fun drawPreview(fraction: Float) {
        amount = fraction
        // Keep an 8 dp gutter on the far edge at the 90% Android back preview scale.
        val inset = 0.05f * fraction
        page.scaleX = 1f - 2f * inset
        page.scaleY = page.scaleX
        page.translationX = direction * (page.width * 0.05f - 8f * density).coerceAtLeast(0f) * fraction
        page.invalidateOutline()
        overlay.historyPreviewInsetPx = page.height * inset
    }

    fun finish(committed: Boolean) {
        if (!isInProgress) return
        if (amount == 0f || !ValueAnimator.areAnimatorsEnabled()) {
            reset()
            return
        }
        val animator = ValueAnimator.ofFloat(amount, 0f)
        settle = animator
        // On commit give WebView a few frames to swap pages. Navigation itself is immediate.
        animator.startDelay = if (committed) 64L else 0L
        animator.duration = if (committed) 210L else 160L
        animator.interpolator = settleEasing
        animator.addUpdateListener { drawPreview(it.animatedValue as Float) }
        animator.doOnEnd {
            settle = null
            reset()
        }
        animator.start()
    }

    fun reset() {
        settle?.removeAllListeners()
        settle?.cancel()
        settle = null
        if (page.outlineProvider !== this) return
        drawPreview(0f)
        page.clipToOutline = originalClip
        page.outlineProvider = originalOutline
        overlay.historyPreviewHost = null
    }

    private companion object {
        val gestureEasing = PathInterpolator(0.1f, 0.1f, 0f, 1f)
        val settleEasing = PathInterpolator(0.2f, 0f, 0f, 1f)
    }
}
