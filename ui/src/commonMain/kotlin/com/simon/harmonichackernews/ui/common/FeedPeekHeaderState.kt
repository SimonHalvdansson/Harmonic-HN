package com.simon.harmonichackernews.ui.common

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity

internal class FeedPeekHeaderState : NestedScrollConnection {
    var compactHeightPx by mutableFloatStateOf(0f)
    private var revealedPx by mutableFloatStateOf(0f)
    private var flinging = false

    // The moving edge follows the header until it meets the part revealed by scrolling back.
    fun bottomPx(headerRemainingPx: Float): Float =
        maxOf(headerRemainingPx, revealedPx.coerceAtMost(compactHeightPx))

    fun reset() {
        revealedPx = 0f
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput || flinging) {
            revealedPx = (revealedPx.coerceAtMost(compactHeightPx) + consumed.y).coerceIn(0f, compactHeightPx)
        }
        return Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        flinging = true
        return Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        flinging = false
        return Velocity.Zero
    }
}

@Composable
internal fun rememberFeedPeekHeader(listState: LazyListState, key: Any): FeedPeekHeaderState {
    val peek = remember(listState, key) { FeedPeekHeaderState() }
    LaunchedEffect(peek) {
        snapshotFlow { listState.canScrollBackward }.collect { if (!it) peek.reset() }
    }
    return peek
}
