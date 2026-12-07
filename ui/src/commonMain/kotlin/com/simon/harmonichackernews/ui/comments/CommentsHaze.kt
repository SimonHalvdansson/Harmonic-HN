package com.simon.harmonichackernews.ui.comments

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.simon.harmonichackernews.ui.common.HazeHost
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.common.sharedHazeSource
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.rememberHazeState

/** Provides the shared backdrop source used by the comments screen's floating controls. */
@Composable
fun CommentsHazeHost(hazeState: HazeState = rememberHazeState(), content: @Composable () -> Unit) {
    val artwork = LocalPostHeaderArtwork.current ?: remember { PostHeaderArtwork() }
    CompositionLocalProvider(LocalPostHeaderArtwork provides artwork) { HazeHost(hazeState, content) }
}

internal const val CommentsModalHazeSourceZIndex = 1f

@Composable
internal fun currentCommentsHazeState() = currentSharedHazeState()

internal fun Modifier.commentsHazeSource(
    hazeState: HazeState?,
    zIndex: Float = 0f,
): Modifier = sharedHazeSource(hazeState, zIndex)
