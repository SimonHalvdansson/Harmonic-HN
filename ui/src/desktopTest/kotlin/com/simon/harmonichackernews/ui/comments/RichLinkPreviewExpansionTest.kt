package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextStyle
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.app.DesktopHarmonicAppBootstrap
import com.simon.harmonichackernews.data.LinkPreviewInfo
import com.simon.harmonichackernews.data.LinkPreviewType
import com.simon.harmonichackernews.data.StoryPresentationSnapshot
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RichLinkPreviewExpansionTest {
    @Test
    fun fastPreviewKeepsItsHeadingAtTheTopWhileTheCardAppears() = SwingUtilities.invokeAndWait {
        val app = DesktopHarmonicAppBootstrap.inMemory("FastPreviewEntrance")
        val settings = CommentDisplaySettings.from(app.app.userSettings.comments, false, false, false, false)
        val presentation = mutableStateOf(StoryPresentationSnapshot(loaded = true))
        val platform = CommentsPreviewPlatform(TextStyle.Default, {}, {}, {}, { it })
        val scene = ImageComposeScene(400, 900) {
            MaterialTheme {
                CommentsPreviewPlatformProvider(platform) {
                    Column {
                        LinkPreviewContent(StoryListItemSnapshot(StorySnapshot(42), presentation.value), 0, settings)
                    }
                }
            }
        }
        var time = 0L
        fun frame() = scene.render(time.also { time += 16_666_667L }).close()
        try {
            repeat(2) { frame() }
            presentation.value = presentation.value.copy(linkPreviewLoading = true)
            repeat(3) { frame() }
            // The result arrives before the spinner's entrance has finished.
            presentation.value = presentation.value.copy(
                linkPreviewLoading = false,
                linkPreviewInfo = LinkPreviewInfo(
                    LinkPreviewType.SUBSTACK_ARTICLE,
                    "Publication heading",
                    description = "A description long enough to grow beyond the loading card. ".repeat(12),
                    url = "https://example.substack.com/p/geometry",
                ),
            )
            val headingPositions = mutableListOf<Float>()
            repeat(40) {
                frame()
                nodes(scene).singleOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == "PUBLICATION HEADING" } == true
                }?.let { headingPositions += it.positionInRoot.y }
            }
            assertTrue(headingPositions.size > 30, "The loaded heading must be present during the transition")
            val settledTop = headingPositions.last()
            headingPositions.forEach { top ->
                assertEquals(settledTop, top, 1f, "The heading must not slide above the card during a fast load")
            }
        } finally { scene.close(); app.close() }
    }

    @Test
    fun expandAndCollapseMoveTheToggleThroughIntermediateHeights() = SwingUtilities.invokeAndWait {
        val app = DesktopHarmonicAppBootstrap.inMemory("RichPreviewExpansion")
        val settings = CommentDisplaySettings.from(app.app.userSettings.comments, false, false, false, false)
        val story = StoryListItemSnapshot(StorySnapshot(42), StoryPresentationSnapshot(
            loaded = true,
            linkPreviewInfo = LinkPreviewInfo(LinkPreviewType.GITHUB_ISSUE, "A detailed issue",
                description = (1..28).joinToString("\n\n") { "Paragraph $it with **useful details**." },
                url = "https://github.com/example/repo/issues/42"),
        ))
        val platform = CommentsPreviewPlatform(TextStyle.Default, {}, {}, {}, { it })
        val scene = ImageComposeScene(400, 1600) {
            MaterialTheme {
                CommentsPreviewPlatformProvider(platform) {
                    Column { LinkPreviewContent(story, 0, settings) }
                }
            }
        }
        var time = 0L
        fun frames(count: Int) = repeat(count) { scene.render(time.also { time += 16_666_667L }).close() }
        fun toggle(label: String) = nodes(scene).single {
            it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == label } == true
        }.boundsInRoot
        fun tap(label: String) {
            val point = toggle(label).center
            scene.sendPointerEvent(PointerEventType.Press, point, timeMillis = time / 1_000_000, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, point, timeMillis = time / 1_000_000 + 1, type = PointerType.Touch)
        }
        try {
            frames(35)
            val collapsed = toggle("Show more").top
            assertTrue(toggle("Show more").center.x > 280f, "Expansion control belongs on the right")
            tap("Show more")
            frames(6)
            val expanding = toggle("Show less").top
            frames(30)
            val expanded = toggle("Show less").top
            assertTrue(expanding > collapsed && expanding < expanded,
                "The toggle must follow the expanding text: $collapsed / $expanding / $expanded")
            tap("Show less")
            frames(6)
            val collapsing = toggle("Show more").top
            assertTrue(collapsing > collapsed && collapsing < expanded,
                "The toggle must follow the collapsing text: $collapsed / $collapsing / $expanded")
            frames(30)
            assertEquals(collapsed, toggle("Show more").top, 1f)
        } finally { scene.close(); app.close() }
    }

    @Test
    fun releaseControlsAndBodyMoveTogetherInBothDirections() = SwingUtilities.invokeAndWait {
        val platform = CommentsPreviewPlatform(TextStyle.Default, {}, {}, {}, { it })
        val notes = (1..24).joinToString("\n") { "Change $it" }
        val scene = ImageComposeScene(400, 1200) {
            MaterialTheme {
                CommentsPreviewPlatformProvider(platform) {
                    ReleaseMarkdownContent(notes, "https://github.com/example/repo/releases/tag/v1")
                }
            }
        }
        var time = 0L
        fun frame() = scene.render(time.also { time += 16_666_667L }).close()
        fun labels(text: String) = nodes(scene).filter {
            it.config.getOrNull(SemanticsProperties.Text)?.any { value -> value.text == text } == true
        }
        fun tap(node: SemanticsNode) {
            val point = node.boundsInRoot.center
            scene.sendPointerEvent(PointerEventType.Press, point, timeMillis = time / 1_000_000, type = PointerType.Touch)
            scene.sendPointerEvent(PointerEventType.Release, point, timeMillis = time / 1_000_000 + 1, type = PointerType.Touch)
        }
        fun bodyTop() = nodes(scene).single {
            it.config.getOrNull(SemanticsProperties.TestTag) == "release-notes-body"
        }.positionInRoot.y
        try {
            // Parsing runs on Dispatchers.Default, independently of the virtual frame clock.
            val deadline = System.nanoTime() + 5_000_000_000L
            while (labels("Show more").isEmpty() && System.nanoTime() < deadline) {
                frame()
                Thread.sleep(5)
            }
            val collapsed = labels("Show more").single()
            val bottomAtRest = collapsed.positionInRoot.y
            val bodyAtRest = bodyTop()
            tap(collapsed)
            val positions = mutableListOf<Pair<Float, Float>>()
            repeat(60) {
                frame()
                Thread.sleep(2)
                labels("Show less").lastOrNull()?.let { positions += bodyTop() to it.positionInRoot.y }
            }
            val (bodyExpanded, bottomExpanded) = positions.last()
            assertTrue(positions.map { it.first }.distinct().count { it > bodyAtRest && it < bodyExpanded } >= 3)
            assertTrue(positions.map { it.second }.distinct().count { it > bottomAtRest && it < bottomExpanded } >= 3)
            tap(labels("Show less").first())
            positions.clear()
            repeat(35) {
                frame()
                labels("Show more").singleOrNull()?.let { positions += bodyTop() to it.positionInRoot.y }
            }
            assertTrue(positions.map { it.first }.distinct().count { it > bodyAtRest && it < bodyExpanded } >= 3)
            assertTrue(positions.map { it.second }.distinct().count { it > bottomAtRest && it < bottomExpanded } >= 3)
            assertEquals(bottomAtRest, positions.last().second, 1f)
        } finally { scene.close() }
    }

    private fun nodes(scene: ImageComposeScene): List<SemanticsNode> {
        fun walk(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::walk)
        return scene.semanticsOwners.flatMap { walk(it.unmergedRootSemanticsNode) }
    }
}
