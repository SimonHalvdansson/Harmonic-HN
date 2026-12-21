package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.data.StoryPresentationSnapshot
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.settings.AppSettingsRepository
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import com.simon.harmonichackernews.ui.settings.HeaderPreviewActions
import javax.swing.SwingUtilities
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommentsPeekHeaderGeometryTest {
    @Test
    fun compactSurfaceJoinsThePaintedHeaderAcrossItsTrailingNotices() = SwingUtilities.invokeAndWait {
        ThreadScene().use { thread ->
            val peek = thread.peek
            assertFalse(peek.visible, "Only the full header is visible at rest")
            thread.scroll(1000f)
            thread.scroll(-150f)
            assertEquals(100f, peek.visibleBottomPx)
            assertEquals(1f, peek.compactOpacity)

            thread.scroll(-349f)
            // Surface bottom is 99; the end of the lazy item (including notices) is 199.
            assertEquals(100f, peek.visibleBottomPx)
            assertEquals(1f, peek.compactOpacity)
            assertTrue(peek.hasFloatingEdge, "The compact header still owns its shadow above a trailing notice")
            thread.scroll(-1f)
            assertEquals(100f, peek.visibleBottomPx)
            assertEquals(1f, peek.compactOpacity)
            assertFalse(peek.hasFloatingEdge, "Only the full header owns the common edge")

            thread.scroll(-38f)
            assertEquals(138f, peek.visibleBottomPx)
            assertEquals(0.5f, peek.compactOpacity, 0.01f)
            assertEquals(0f, peek.compactContentOpacity)
            assertEquals(0f, peek.expandedContentOpacity)
            thread.scroll(19f)
            assertEquals(119f, peek.visibleBottomPx)
            assertEquals(0.75f, peek.compactOpacity, 0.01f)
            assertEquals(0.5f, peek.compactContentOpacity)
            assertEquals(0f, peek.expandedContentOpacity)
            thread.scroll(-38f)
            assertEquals(157f, peek.visibleBottomPx)
            assertEquals(0.25f, peek.compactOpacity, 0.01f)
            assertEquals(0f, peek.compactContentOpacity)
            assertEquals(0.5f, peek.expandedContentOpacity)
            thread.scroll(-19f)
            assertFalse(peek.visible)
            assertEquals(1f, peek.expandedContentOpacity)
            thread.scroll(-700f)
            assertEquals(1f, peek.headerCoverage)
            assertFalse(peek.visible)
        }
    }

    @Test
    fun shortHeaderCompletesTheFadeByTheTimeItReachesTheTop() = SwingUtilities.invokeAndWait {
        ThreadScene(surfaceHeight = 128).use { thread ->
            thread.scroll(800f)
            thread.scroll(-786f)
            assertEquals(114f, thread.peek.visibleBottomPx)
            assertEquals(0.5f, thread.peek.compactOpacity, 0.01f)
            thread.scroll(-14f)
            assertFalse(thread.peek.visible)
            thread.scroll(14f)
            assertEquals(114f, thread.peek.visibleBottomPx)
            assertEquals(0.5f, thread.peek.compactOpacity, 0.01f)
        }
    }

    @Test
    fun commentJumpExposesItsTargetEvenInsideTheHeaderHandoff() = SwingUtilities.invokeAndWait {
        ThreadScene().use { thread ->
            thread.scroll(1000f)
            thread.scroll(-538f)
            assertTrue(thread.peek.visible)
            thread.peek.dismissForNavigation(toHeader = false)
            assertFalse(thread.peek.visible)
            thread.list.dispatchRawDelta(10f)
            thread.frames()
            assertFalse(thread.peek.visible, "Restoration must keep the compact header out of the way")
            thread.scroll(-2f)
            assertTrue(thread.peek.visible)
            assertEquals(130f, thread.peek.visibleBottomPx)
        }
    }

    @Test
    fun touchDragMovesThePeekByTheSameDistanceAsTheRows() = SwingUtilities.invokeAndWait {
        ThreadScene().use { thread ->
            thread.scroll(1200f)
            thread.pointer(PointerEventType.Press, 200f)
            thread.pointer(PointerEventType.Move, 238f)
            val partial = thread.peek.visibleBottomPx
            assertTrue(partial in 1f..38f, "Consumed drag after touch slop: $partial")
            val rowOffset = thread.list.firstVisibleItemScrollOffset
            val commits = thread.commits
            thread.pointer(PointerEventType.Move, 261f)
            assertEquals(partial + 23f, thread.peek.visibleBottomPx, 1f)
            assertEquals(rowOffset - 23, thread.list.firstVisibleItemScrollOffset)
            thread.pointer(PointerEventType.Move, 256f)
            assertEquals(partial + 18f, thread.peek.visibleBottomPx, 1f)
            thread.frames(20)
            assertEquals(partial + 18f, thread.peek.visibleBottomPx, 1f,
                "Holding a partial drag must hold its position")
            assertEquals(commits, thread.commits, "Pixel changes must not recompose visible content")
            thread.pointer(PointerEventType.Release, 256f)
        }
    }

    @Test
    fun measuredPeekPaintsAtItsMovingEdgeAndFadesIntoTheStory() = SwingUtilities.invokeAndWait {
        val actions = HeaderPreviewActions()
        val controller = CommentsScreenController.create(
            shouldSmoothScroll = { false },
            story = StoryListItemSnapshot(StorySnapshot(42, title = "Hiring", isJob = true), StoryPresentationSnapshot()),
            showWebsite = false, accountUser = null, savedItemState = actions, listener = actions,
        )
        val settings = CommentDisplaySettings.from(
            AppSettingsRepository(InMemoryKeyValueStore(), emptyFlow()).snapshot().comments,
            false, false, false, false,
        ).copy(tintHeader = false, glassHeader = false)
        controller.updateContent(controller.screenState.copy(displaySettings = settings))
        controller.updateStatusBarHeaderColor(Color.Red)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        ThreadScene { state ->
            val artwork = remember { PostHeaderArtwork() }
            CompositionLocalProvider(LocalLifecycleOwner provides owner, LocalPostHeaderArtwork provides artwork) {
                CommentsPeekHeader(state, controller, topInset = 24.dp, reserveUpButtonInset = false, onClick = {})
                PostHeaderStatusBarProtection(24.dp, useArtwork = false) {
                    val tint = requireNotNull(controller.statusBarHeaderColor)
                    Box(Modifier.fillMaxWidth().height(24.dp).background(Brush.verticalGradient(
                        listOf(tint.copy(alpha = 0.9f), tint.copy(alpha = 0f)),
                    )))
                }
            }
        }.use { thread ->
            val height = thread.peek.compactHeightPx
            assertTrue(height > 24, "The compact surface must be measured even when fully hidden")
            assertEquals(Color.Blue, thread.pixel(200, 26))
            thread.scroll(1100f)
            thread.scroll(-14f)
            assertEquals(14f, thread.peek.visibleBottomInWindow())
            assertEquals(Color.Red, thread.pixel(200, 12))
            assertTrue(thread.pixel(200, 16) != Color.Red)

            thread.scroll(-(height - 14f))
            val compact = thread.pixels()
            // Use an actual title glyph so the check works with different font rasterizers.
            val ink = (24 until height).firstNotNullOf { y ->
                (16 until 96).firstOrNull { x -> compact[x, y].red < 0.5f }?.let { x -> IntOffset(x, y) }
            }
            // Navigation retains the thread but skips drawing it while another page covers it.
            thread.covered.value = true
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            thread.frames()
            thread.covered.value = false
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
            thread.frames()
            assertFalse(thread.peek.storyHeaderVisible)
            assertEquals(height.toFloat(), thread.peek.visibleBottomInWindow())
            assertEquals(compact[ink.x, ink.y], thread.pixel(ink.x, ink.y),
                "The full-height peek must still paint its title after returning to the thread")

            val shift = ink.y - 12
            thread.scroll(shift.toFloat())
            val originalInk = compact[ink.x, ink.y]
            val underScrim = thread.pixel(ink.x, 12)
            assertTrue(underScrim.red > originalInk.red && underScrim.red < Color.Red.red,
                "The header tint and the title glyph must both be visible beneath the clock")
            thread.scroll(-13f)
            assertEquals(compact[ink.x, ink.y], thread.pixel(ink.x, 25),
                "The same glyph reaches full contrast below the inset")
            thread.scroll(13f - shift)

            // The real painted surface is 600 px tall. Put its bottom halfway through the fade.
            val edge = height + (height - 24) / 2
            thread.scroll(600f - edge - (1100f - height))
            assertEquals(edge.toFloat(), thread.peek.visibleBottomInWindow())
            val blend = thread.pixel(6, edge - 6)
            assertEquals(0.5f, blend.red, 0.03f)
            assertEquals(0.5f, blend.blue, 0.03f)
            assertEquals(blend, thread.pixel(ink.x, ink.y + edge - height),
                "The compact title finishes fading before the full header content returns")
            thread.scroll(-800f)
            assertEquals(Color.Blue, thread.pixel(200, 26))
        }
    }

    private class ThreadScene(
        surfaceHeight: Int = 600,
        compactHeader: (@Composable (CommentsPeekHeaderState) -> Unit)? = null,
    ) : AutoCloseable {
        val list = LazyListState()
        val peek = CommentsPeekHeaderState(list, topInsetPx = 24).apply {
            if (compactHeader == null) compactHeightPx = 100
        }
        var commits = 0
            private set
        private var time = 0L
        val covered = mutableStateOf(false)
        private val scene = ImageComposeScene(400, 700, Density(1f)) {
            val peekVisible = peek.visible
            SideEffect { commits++ }
            Box(Modifier.drawWithContent { if (!covered.value) drawContent() }) {
                LazyColumn(state = list, modifier = Modifier.nestedScroll(peek)) {
                    item {
                        Column(Modifier.onPlaced { peek.headerCoordinates = it }) {
                            Box(Modifier.fillMaxWidth().height(surfaceHeight.dp).background(Color.Blue)
                                .measureCommentsPeekSurface(peek))
                            Box(Modifier.height(100.dp))
                        }
                    }
                    items(20) { Box(Modifier.fillMaxWidth().height(100.dp)) }
                }
                if (compactHeader != null) compactHeader(peek)
                else if (peekVisible) Box(Modifier.fillMaxWidth().height(1.dp))
            }
        }

        init { frames() }

        fun frames(count: Int = 3) {
            repeat(count) {
                scene.render(time).close()
                time += 16_666_667L
            }
        }

        fun scroll(delta: Float) {
            val consumed = list.dispatchRawDelta(delta)
            peek.onPostScroll(Offset(0f, -consumed), Offset.Zero, NestedScrollSource.UserInput)
            frames()
        }

        fun pointer(type: PointerEventType, y: Float) {
            scene.sendPointerEvent(type, Offset(200f, y), timeMillis = time / 1_000_000L,
                type = PointerType.Touch)
            frames()
        }

        fun pixels() = scene.render(time).use { it.toComposeImageBitmap().toPixelMap() }

        fun pixel(x: Int, y: Int): Color = pixels()[x, y]

        override fun close() = scene.close()
    }
}
