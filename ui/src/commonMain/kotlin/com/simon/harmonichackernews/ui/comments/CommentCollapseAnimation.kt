package com.simon.harmonichackernews.ui.comments

import androidx.collection.MutableIntObjectMap
import androidx.collection.MutableIntSet
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import com.simon.harmonichackernews.presentation.PortableVisibleComment
import com.simon.harmonichackernews.ui.content.contentTween
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

internal data class CommentCollapsePlan(
    val rows: List<PortableVisibleComment>,
    val exitingIds: Set<Int> = emptySet(),
    val exitingGroups: List<List<Int>> = emptyList(),
    val collapseAnchorIndex: Int? = null,
)

/** Retain only removed rows already on screen, regardless of the full subtree's size. */
internal fun commentCollapsePlan(
    previous: List<PortableVisibleComment>,
    current: List<PortableVisibleComment>,
    visibleIds: Set<Int>,
): CommentCollapsePlan {
    if (previous === current || visibleIds.isEmpty()) return CommentCollapsePlan(current)
    val currentIds = MutableIntSet(current.size)
    val collapsedIds = MutableIntSet()
    current.forEach { row ->
        currentIds += row.comment.id
        if (!row.comment.expanded) collapsedIds += row.comment.id
    }
    val exitingIds = hashSetOf<Int>()
    val groups = mutableListOf<MutableList<Int>>()
    val exitsAfter = MutableIntObjectMap<MutableList<PortableVisibleComment>>()
    var precedingId = 0
    var hasPreceding = false
    var collapsedDepth: Int? = null
    previous.forEach { row ->
        if (row.comment.id in currentIds) {
            precedingId = row.comment.id
            hasPreceding = true
        }
        if (collapsedDepth != null && row.comment.depth <= collapsedDepth) collapsedDepth = null
        if (row.comment.id in collapsedIds && row.comment.expanded && collapsedDepth == null) {
            collapsedDepth = row.comment.depth
            groups += mutableListOf<Int>()
        } else if (collapsedDepth != null && row.comment.id !in currentIds && row.comment.id in visibleIds) {
            exitingIds += row.comment.id
            groups.last() += row.comment.id
            if (hasPreceding) exitsAfter.getOrPut(precedingId) { mutableListOf() }.add(row)
        }
    }
    if (exitingIds.isEmpty()) return CommentCollapsePlan(current)
    return CommentCollapsePlan(
        buildList(current.size + exitingIds.size) {
            current.forEach { row ->
                add(row)
                exitsAfter[row.comment.id]?.let(::addAll)
            }
        },
        exitingIds,
        groups.filter { it.isNotEmpty() },
    )
}

/** Draw an exiting reply at its share of the shrinking subtree. */
internal fun Modifier.exitingCommentRow(geometry: CollapsingCommentRow, progress: () -> Float): Modifier =
    clipToBounds()
        .layout { measurable, constraints ->
            val placeable = measurable.measure(constraints)
            val clippedTop = geometry.clippedTop(progress()).coerceAtMost(placeable.height)
            layout(placeable.width, placeable.height - clippedTop) {
                placeable.placeRelative(0, -clippedTop)
            }
        }
        .graphicsLayer { alpha = progress() }

/** Bottom-aligned shrink of one subtree: every child travels the same distance. */
internal data class CollapsingCommentRow(val offset: Int, val height: Int, val groupHeight: Int) {
    fun clippedTop(progress: Float): Int =
        ((groupHeight * (1f - progress)).roundToInt() - offset).coerceIn(0, height)
}

internal fun CommentCollapsePlan.rowGeometry(heights: Map<Int, Int>): Map<Int, CollapsingCommentRow> = buildMap {
    exitingGroups.forEach { group ->
        val total = group.sumOf { heights.getValue(it) }
        var offset = 0
        group.forEach { id ->
            val height = heights.getValue(id)
            put(id, CollapsingCommentRow(offset, height, total))
            offset += height
        }
    }
}

/**
 * The body of a comment whose header was above the reading edge. It shrinks while the header moves
 * down to that edge, both driven by [progress], so the two cannot drift apart between frames.
 */
internal class CollapsingCommentBody(
    val id: Int,
    val listIndex: Int,
    val startOffset: Int,
    val startProgress: Float = 1f,
    val collapsing: Boolean = true,
) {
    val progress = Animatable(startProgress)
    private val target = if (collapsing) 0f else 1f
    val settled: Boolean get() = progress.value == target

    /** Set once nothing is left to drive, handing the row back to its own visibility. */
    var released by mutableStateOf(false)

    /** The current progress, kept above zero so that it can start another transition. */
    val fraction: Float get() = progress.value.coerceAtLeast(0.001f)

    suspend fun animate(onFrame: () -> Unit) {
        if (!settled) progress.animateTo(target, contentTween()) { onFrame() }
    }

    /** Where the row's top belongs at the current progress. */
    fun offset(readingTopPx: Int): Int =
        (readingTopPx + (startOffset - readingTopPx) * progress.value / startProgress).roundToInt()
}

internal data class AnimatedCommentRows(
    val rows: List<PortableVisibleComment>,
    val exitingIds: Set<Int>,
    val exitGeometry: Map<Int, CollapsingCommentRow>,
    val collapseAnchorIndex: Int?,
    val exitProgress: () -> Float,
    val collapsingBody: CollapsingCommentBody? = null,
)

private class PlannedCommentRows(
    val plan: CommentCollapsePlan,
    val geometry: Map<Int, CollapsingCommentRow>,
    val current: List<PortableVisibleComment>,
    val body: CollapsingCommentBody?,
)

/** Keep the newly collapsed header at the reading edge, with its next sibling below it. */
internal fun collapsedReadingRowIndex(
    previous: List<PortableVisibleComment>,
    current: List<PortableVisibleComment>,
    readingRowId: Int,
): Int? {
    if (previous === current) return null
    val index = current.indexOfFirst { it.comment.id == readingRowId }
    if (index < 0 || current[index].comment.expanded) return null
    if (previous.firstOrNull { it.comment.id == readingRowId }?.comment?.expanded != true) return null
    return index
}

/** Compare immutable row snapshots without allocating a boxed triple for every comment. */
internal class CommentTreeStructure(
    private val rows: List<PortableVisibleComment>,
    private val idsOnly: Boolean = false,
) {
    fun isNotEmpty(): Boolean = rows.isNotEmpty()

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CommentTreeStructure || idsOnly != other.idsOnly || rows.size != other.rows.size) return false
        return rows.indices.all { index ->
            val before = rows[index].comment
            val after = other.rows[index].comment
            before.id == after.id && (idsOnly ||
                (before.depth == after.depth && before.expanded == after.expanded))
        }
    }

    override fun hashCode(): Int = rows.fold(1) { hash, row ->
        if (idsOnly) 31 * hash + row.comment.id
        else 31 * (31 * (31 * hash + row.comment.id) + row.comment.depth) + row.comment.expanded.hashCode()
    }
}

@Composable
internal fun rememberAnimatedCommentRows(
    current: List<PortableVisibleComment>,
    listState: LazyListState,
    enabled: Boolean,
    collapseParent: Boolean = false,
    readingTopPx: Int = 0,
): AnimatedCommentRows {
    var previous by remember { mutableStateOf(current) }
    // Metadata refreshes must not discard retained children or restart their animation.
    // Only changes to the visible tree begin a new transition.
    val structure = remember(current) {
        CommentTreeStructure(current)
    }
    // Outlives one plan: re-expanding mid-collapse continues from the current body height.
    val bodyHolder = remember { arrayOfNulls<CollapsingCommentBody>(1) }
    val planned = remember(structure, enabled, collapseParent, readingTopPx) {
        val visible = listState.layoutInfo.visibleItemsInfo
        val clippedRow = if (collapseParent) visible.firstOrNull {
            it.offset < readingTopPx && it.offset + it.size > readingTopPx
        } else null
        val clippedRowId = clippedRow?.key as? Int
        val anchorIndex = clippedRowId?.let { collapsedReadingRowIndex(previous, current, it) }
        val running = bodyHolder[0]
        val body = when {
            // With the setting off the body stays visible, so there is nothing to drive.
            !enabled || !collapseParent -> null
            // The story header occupies the first lazy-list item.
            anchorIndex != null -> CollapsingCommentBody(
                id = clippedRowId,
                listIndex = anchorIndex + 1,
                startOffset = clippedRow.offset,
                // Collapsing again mid-expand continues from the current height.
                startProgress = running?.takeIf { it.id == clippedRowId }?.fraction ?: 1f,
            )
            running == null || running.settled -> running?.takeIf { body ->
                !body.released && body.collapsing &&
                    current.any { it.comment.id == body.id && !it.comment.expanded }
            }
            else -> current.indexOfFirst { it.comment.id == running.id }.takeIf { it >= 0 }?.let { index ->
                val collapsing = !current[index].comment.expanded
                CollapsingCommentBody(
                    id = running.id,
                    listIndex = index + 1,
                    startOffset = visible.firstOrNull { it.key == running.id }?.offset ?: readingTopPx,
                    startProgress = running.fraction,
                    collapsing = collapsing,
                )
            }
        }
        // Without animations, apply the final row sizes and the new anchor together.
        if (anchorIndex != null && !enabled) {
            val plan = CommentCollapsePlan(current, collapseAnchorIndex = anchorIndex)
            return@remember PlannedCommentRows(plan, emptyMap(), current, body)
        }
        val heights = visible.mapNotNull {
            (it.key as? Int)?.let { id -> id to it.size }
        }.toMap()
        val plan = if (enabled) commentCollapsePlan(
            previous,
            current,
            heights.keys,
        ) else CommentCollapsePlan(current)
        PlannedCommentRows(plan.copy(collapseAnchorIndex = anchorIndex), plan.rowGeometry(heights), current, body)
    }
    val plan = planned.plan
    val geometry = planned.geometry
    val plannedCurrent = planned.current
    val body = planned.body
    // Stored only once applied, so that an abandoned composition leaves no trace.
    SideEffect {
        previous = current
        bodyHolder[0] = body
    }
    val rows = remember(plan, current) {
        if (plan.exitingIds.isEmpty()) current
        else if (current === plannedCurrent) plan.rows
        else {
            val updated = current.associateBy { it.comment.id }
            plan.rows.map { updated[it.comment.id] ?: it }
        }
    }
    // Exiting replies share the clock of the anchor they collapse under.
    val progress = remember(plan, body) {
        body?.takeIf { it.collapsing && !it.settled && it.startProgress == 1f }?.progress
            ?: Animatable(1f)
    }
    LaunchedEffect(plan, body) {
        if (plan.exitingIds.isNotEmpty() && progress !== body?.progress) {
            launch { progress.animateTo(0f, contentTween()) }
        }
        if (body != null) {
            // A header already on screen stays where it is.
            val drive = body.collapsing && body.startOffset < readingTopPx
            var previousOffset = body.startOffset
            var interrupted = false
            body.animate {
                if (!drive) return@animate
                val offset = body.offset(readingTopPx)
                // Once a gesture starts, compensate only for the shrinking body.
                // An absolute request would cancel the drag and discard its distance.
                if (listState.isScrollInProgress) interrupted = true
                if (!interrupted) {
                    listState.requestScrollToItem(body.listIndex, -offset)
                } else if (listState.layoutInfo.visibleItemsInfo.any { it.key == body.id }) {
                    listState.dispatchRawDelta((previousOffset - offset).toFloat())
                }
                previousOffset = offset
            }
            // Let the hidden body leave composition before its height is no longer held at zero.
            repeat(2) { withFrameNanos {} }
            body.released = true
        }
    }
    val finished by remember(plan, body, progress) {
        derivedStateOf {
            if (plan.exitingIds.isEmpty() && body != null) body.settled else progress.value == 0f
        }
    }
    val heldBody = body?.takeUnless { it.released }
    return if (finished) AnimatedCommentRows(current, emptySet(), emptyMap(), null, { 0f }, heldBody)
    else AnimatedCommentRows(
        rows, plan.exitingIds, geometry, plan.collapseAnchorIndex, { progress.value }, heldBody,
    )
}
