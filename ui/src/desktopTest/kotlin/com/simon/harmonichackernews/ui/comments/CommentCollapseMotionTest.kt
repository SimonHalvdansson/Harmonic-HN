package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.app.DesktopHarmonicAppBootstrap
import com.simon.harmonichackernews.data.CommentPresentationSnapshot
import com.simon.harmonichackernews.data.CommentSnapshot
import com.simon.harmonichackernews.presentation.PortableCommentItem
import com.simon.harmonichackernews.presentation.PortableVisibleComment
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.ui.HarmonicUiDependencies
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.CommentRowStyle
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import javax.swing.SwingUtilities
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

private const val READING_TOP = 40

class CommentCollapseMotionTest {
    private data class Row(val id: Int, val depth: Int, val words: Int = 20)

    private val withReply = listOf(Row(1, 0), Row(2, 1, words = 900), Row(3, 2), Row(4, 0, 300))
    private val withoutReply = listOf(Row(1, 0, words = 900), Row(4, 0, 300))
    private val lastComment = listOf(Row(1, 0, 300), Row(2, 0, words = 900))

    @Test
    fun shortDragDuringClippedCollapseKeepsNextCommentVisible() = SwingUtilities.invokeAndWait {
        val rows = listOf(Row(1, 0, words = 900)) + (2..30).map { Row(it, 0) }
        Thread(rows).use { thread ->
            thread.scrollNearBottomOf(1)
            thread.collapse(1)
            thread.frames(5)
            val dragPx = 12
            thread.drag(dragPx)
            thread.frames(40)

            // Only the drag should shift the next comment from its normal landing position.
            assertEquals(READING_TOP - dragPx, thread.top(1))
            assertEquals(READING_TOP - dragPx + thread.height(1), thread.top(2))
        }
    }

    @Test
    fun clippedCollapseMovesHeaderAndNextCommentTogether() = SwingUtilities.invokeAndWait {
        // A nested comment with a visible reply, then a top-level one without replies.
        listOf(withReply to 2, withoutReply to 1).forEach { (rows, id) ->
            Thread(rows).use { thread ->
                thread.scrollNearBottomOf(id)
                val start = thread.top(id)
                val nextStart = thread.top(4)
                assertTrue(start < -700, "The header starts screens above: $start")

                thread.collapse(id)
                val frames = thread.record(id, 4)
                val nextEnd = frames.last().second!!

                assertEquals(READING_TOP, frames.last().first)
                assertEquals(READING_TOP + thread.height(id), nextEnd)
                assertTrue(frames.count { it.first in (start + 1) until READING_TOP } >= 5, "$frames")
                frames.forEach { (top, next) ->
                    val moved = (top!! - start).toFloat() / (READING_TOP - start)
                    val expected = nextStart + (nextEnd - nextStart) * moved
                    assertTrue(abs(next!! - expected) <= 3f, "$next != $expected in $frames")
                }
                assertTrue(frames.zipWithNext().all { (a, b) -> b.first!! >= a.first!! }, "$frames")
            }
        }
    }

    @Test
    fun repeatedTogglesNeverSnapTheBody() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            thread.scrollNearBottomOf(1)
            val full = thread.height(1)
            thread.collapse(1)
            val heights = mutableListOf(full)
            fun run(count: Int) = repeat(count) {
                thread.frames(1)
                heights += thread.height(1)
            }
            run(4)
            thread.expand(1)
            run(2)
            thread.collapse(1)
            run(40)
            assertTrue(thread.height(1) < 100)
            // Eased motion covers under a third of the distance in any one frame.
            assertTrue(heights.zipWithNext().all { (a, b) -> abs(b - a) < full / 3 }, "$heights")
        }
    }

    @Test
    fun collapsedBodyLeavesCompositionOnceSettled() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            val body = "word ".repeat(900).trim()
            fun composed() = listOf(false, true).map { merged -> thread.texts(merged).any { it.trim() == body } }
            thread.scrollNearBottomOf(1)
            thread.collapse(1)
            thread.frames(5)
            assertEquals(listOf(true, true), composed(), "The body is still shrinking")
            thread.frames(40)
            assertEquals(listOf(false, false), composed())
        }
    }

    @Test
    fun turningTheSettingOffShowsASettledCollapsedBody() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            thread.scrollNearBottomOf(1)
            val full = thread.height(1)
            thread.collapse(1)
            thread.frames(40)
            thread.collapseParent = false
            thread.frames(40)
            assertEquals(full, thread.height(1))
        }
    }

    @Test
    fun turningTheSettingOffMidCollapseShowsTheBody() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            thread.scrollNearBottomOf(1)
            val full = thread.height(1)
            thread.collapse(1)
            thread.frames(5)
            thread.collapseParent = false
            thread.frames(40)
            assertEquals(full, thread.height(1))
        }
    }

    @Test
    fun releasingTheSettledBodyNeverFlashesIt() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            thread.scrollNearBottomOf(1)
            thread.collapse(1)
            val heights = List(60) {
                thread.frames(1)
                thread.height(1)
            }
            assertTrue(heights.last() < 100, "$heights")
            assertTrue(heights.zipWithNext().all { (a, b) -> b <= a }, "$heights")
        }
    }

    @Test
    fun animatedCollapseEndsWhereTheInstantOneDoes() = SwingUtilities.invokeAndWait {
        listOf(withReply to 2, withoutReply to 1, lastComment to 2).forEach { (rows, id) ->
            val ends = listOf(true, false).map { animate ->
                Thread(rows, animate).use { thread ->
                    thread.scrollNearBottomOf(id)
                    thread.collapse(id)
                    thread.frames(2)
                    val early = thread.height(id)
                    thread.frames(40)
                    // Without animations the final size applies at once.
                    if (!animate) assertEquals(thread.height(id), early)
                    thread.top(id) to thread.height(id)
                }
            }
            assertEquals(ends[1], ends[0])
        }
    }

    @Test
    fun expandingMidCollapseContinuesAndLaterCollapsesStillAnimate() = SwingUtilities.invokeAndWait {
        Thread(withoutReply).use { thread ->
            thread.scrollNearBottomOf(1)
            val full = thread.height(1)
            thread.collapse(1)
            thread.frames(5)
            val partial = thread.height(1)
            assertTrue(partial < full)

            thread.expand(1)
            thread.frames(1)
            assertTrue(thread.height(1) < full, "Expanding must not snap to full height")
            thread.frames(40)
            assertEquals(full, thread.height(1))

            thread.scrollNearBottomOf(1)
            thread.collapse(1)
            thread.frames(40)
            assertEquals(READING_TOP, thread.top(1))
            assertTrue(thread.height(1) < 100)

            // With the header on screen this is the regular collapse, which ends just as small.
            thread.expand(1)
            thread.frames(40)
            assertEquals(full, thread.height(1))
            thread.collapse(1)
            thread.frames(40)
            assertTrue(thread.height(1) < 100)
        }
    }

    private class Thread(private val rows: List<Row>, private val animate: Boolean = true) : AutoCloseable {
        private val list = LazyListState()
        private var collapsed by mutableStateOf(emptySet<Int>())
        var collapseParent by mutableStateOf(true)
        private var time = 0L
        private val bootstrap = DesktopHarmonicAppBootstrap.inMemory("CommentCollapseMotion")
        private val scene = ImageComposeScene(400, 700, Density(1f)) {
            val palette = HarmonicThemeCatalog.resolve("material_light", false)
            val style = CommentRowStyle(
                DisplayStyle.FLAT, 16f, false, false, "none", false, "devicedefault",
                animateChanges = animate,
            )
            val animated = rememberAnimatedCommentRows(visible(), list, animate, collapseParent, READING_TOP)
            CompositionLocalProvider(
                LocalHarmonicUiDependencies provides HarmonicUiDependencies(bootstrap.app, bootstrap.scene),
            ) {
                HarmonicTheme(palette.colorScheme, palette.dark) {
                    LazyColumn(state = list) {
                        item(key = "header") { Box(Modifier.fillMaxWidth().height(100.dp)) }
                        itemsIndexed(animated.rows, key = { _, row -> row.comment.id }) { _, row ->
                            val id = row.comment.id
                            CommentRow(
                                comment = row.comment, style = style, storyAuthor = null,
                                accountUser = null, userTag = null, age = "1h", subtreeReplyCount = 0,
                                collapseParent = collapseParent, showTopLevelIndicator = false, isThreadRow = true,
                                bodyFraction = animated.collapsingBody?.takeIf { it.id == id }
                                    ?.let { body -> { body.progress.value } },
                                modifier = if (id in animated.exitingIds) Modifier.exitingCommentRow(
                                    animated.exitGeometry.getValue(id), animated.exitProgress,
                                ) else Modifier,
                                onToggleExpanded = {}, onShowActions = {},
                                onLinkLongClick = { _, _, _ -> }, onReferenceLongClick = { _, _, _ -> },
                            )
                        }
                    }
                }
            }
            if (animated.collapseAnchorIndex != null && animated.collapsingBody == null) {
                list.requestScrollToItem(animated.collapseAnchorIndex + 1, -READING_TOP)
            }
        }

        init { frames(5) }

        private fun visible(): List<PortableVisibleComment> {
            var hiddenBelow: Int? = null
            return rows.mapIndexedNotNull { index, row ->
                if (hiddenBelow?.let { row.depth > it } == true) return@mapIndexedNotNull null
                hiddenBelow = row.depth.takeIf { row.id in collapsed }
                val text = "word ".repeat(row.words)
                PortableVisibleComment(
                    row.id,
                    PortableCommentItem(
                        CommentSnapshot(id = row.id, author = "alice", text = text, expandedAnchorText = text),
                        CommentPresentationSnapshot(expanded = row.id !in collapsed, depth = row.depth),
                    ),
                    index,
                )
            }
        }

        fun frames(count: Int) {
            repeat(count) {
                scene.render(time).close()
                time += 16_666_667L
            }
        }

        fun texts(merged: Boolean): List<String> {
            fun all(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::all)
            return scene.semanticsOwners
                .flatMap { all(if (merged) it.rootSemanticsNode else it.unmergedRootSemanticsNode) }
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                .map { it.text }
        }

        private fun item(id: Int) = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
        fun top(id: Int): Int = assertNotNull(item(id)).offset
        fun height(id: Int): Int = assertNotNull(item(id)).size

        /** Put the end of [id] mid-screen, so that its header is far above. */
        fun scrollNearBottomOf(id: Int) {
            val index = visible().indexOfFirst { it.comment.id == id } + 1
            list.requestScrollToItem(index)
            frames(3)
            list.dispatchRawDelta((height(id) - 300).toFloat())
            frames(3)
        }

        fun drag(distancePx: Int) = runBlocking {
            list.scroll(MutatePriority.UserInput) {
                scrollBy(distancePx.toFloat())
                frames(2)
            }
        }

        fun collapse(id: Int) { collapsed = collapsed + id }
        fun expand(id: Int) { collapsed = collapsed - id }

        /** Positions of [id] and [next] on every frame of a transition. */
        fun record(id: Int, next: Int): List<Pair<Int?, Int?>> = List(40) {
            frames(1)
            item(id)?.offset to item(next)?.offset
        }

        override fun close() {
            scene.close()
            bootstrap.close()
        }
    }
}
