package com.simon.harmonichackernews

import android.app.Activity
import android.graphics.Color
import androidx.core.view.insets.ProtectionLayout
import androidx.core.graphics.ColorUtils
import com.simon.harmonichackernews.utils.AndroidStatusBarProtection

/** Draws the comments pane's backdrop beneath the transparent status bar. */
internal class CommentsStatusBarAppearance(private val activity: Activity) {
    var paneColor: Int = Color.TRANSPARENT
        private set
    var headerColor: Int = Color.TRANSPARENT
    var headerCoverage: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f) }
    private var appliedProtection: Pair<Boolean, Int>? = null

    fun attach() {
        refreshPaneColor()
        headerColor = paneColor
        appliedProtection = null
    }

    fun refreshPaneColor() {
        paneColor = AndroidStatusBarProtection.getPaneBackgroundColor(activity)
    }

    fun update(root: ProtectionLayout, sheetExpanded: Boolean) {
        val color = ColorUtils.blendARGB(paneColor, headerColor, headerCoverage)
        val protection = sheetExpanded to if (sheetExpanded) color else Color.TRANSPARENT
        if (appliedProtection != protection) {
            AndroidStatusBarProtection.setTopProtection(root, sheetExpanded, color)
            appliedProtection = protection
        }
    }
}
