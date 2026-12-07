package com.simon.harmonichackernews

import android.app.Activity
import android.graphics.Color
import androidx.core.view.insets.ProtectionLayout
import androidx.core.graphics.ColorUtils
import com.simon.harmonichackernews.utils.AndroidStatusBarProtection

/** Owns the comments pane's system-bar colors and restores the host window on disposal. */
internal class CommentsStatusBarAppearance(private val activity: Activity) {
    private var hostColor: Int? = null
    var paneColor: Int = Color.TRANSPARENT
        private set
    var headerColor: Int = Color.TRANSPARENT
    var headerCoverage: Float = 0f
        set(value) { field = value.coerceIn(0f, 1f) }
    private var appliedProtection: Pair<Boolean, Int>? = null

    fun capture() {
        hostColor = activity.window.statusBarColor
        refreshPaneColor()
        headerColor = paneColor
        appliedProtection = null
    }

    fun refreshPaneColor() {
        paneColor = AndroidStatusBarProtection.getPaneBackgroundColor(activity)
    }

    fun updateHostColor(color: Int) {
        // A retained pane may close after the host has switched themes.
        if (hostColor != null) hostColor = color
    }

    fun update(root: ProtectionLayout, sheetExpanded: Boolean, adaptive: Boolean, transparent: Boolean) {
        // The header already interpolates to the pane color as the sheet lowers. Legacy
        // opaque system bars must follow that same color throughout the gesture.
        val color = ColorUtils.blendARGB(paneColor, headerColor, headerCoverage)
        val protection = sheetExpanded to if (sheetExpanded) color else Color.TRANSPARENT
        if (appliedProtection != protection) {
            AndroidStatusBarProtection.setTopProtection(root, sheetExpanded, color)
            appliedProtection = protection
        }
        val windowColor = if (adaptive || transparent) Color.TRANSPARENT else color
        if (activity.window.statusBarColor != windowColor) {
            activity.window.statusBarColor = windowColor
        }
    }

    fun restore() {
        hostColor?.let { activity.window.statusBarColor = it }
        hostColor = null
        appliedProtection = null
    }
}
