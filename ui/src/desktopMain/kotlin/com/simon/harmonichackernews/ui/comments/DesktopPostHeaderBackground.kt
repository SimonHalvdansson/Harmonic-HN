package com.simon.harmonichackernews.ui.comments

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import com.simon.harmonichackernews.ui.theme.pageBackground

/** Paint the part of the post surface above the list behind the pinned desktop controls. */
@Composable
fun Modifier.desktopPostHeaderBackground(showWebsite: Boolean): Modifier {
    val artwork = checkNotNull(LocalPostHeaderArtwork.current)
    val page = MaterialTheme.colorScheme.pageBackground
    val toolbar = rememberGraphicsLayer()
    DisposableEffect(artwork, toolbar) {
        // Own the captured layer for the lifetime of the toolbar, including when the lazy
        // list disposes the story header. Its top slice stays fixed behind the controls.
        artwork.pinnedHeaderLayer = toolbar
        onDispose { if (artwork.pinnedHeaderLayer === toolbar) artwork.pinnedHeaderLayer = null }
    }
    return onSizeChanged { artwork.toolbarHeightPx = it.height }
        .clipToBounds().drawBehind {
            drawRect(page)
            if (!showWebsite) drawLayer(toolbar)
        }
}
