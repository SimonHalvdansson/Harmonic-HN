package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.simon.harmonichackernews.data.LinkPreviewDetail
import com.simon.harmonichackernews.data.LinkPreviewInfo
import com.simon.harmonichackernews.data.LinkPreviewType
import com.simon.harmonichackernews.data.StoryPresentationSnapshot
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.ui.content.contentFontFamily
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RichPreviewDetailsLayoutTest {
    @Test
    fun issueAuthorSharesDateRowWhenItFitsAndMovesBelowWhenItNeedsMoreSpace() = SwingUtilities.invokeAndWait {
        val author = mutableStateOf("mascarenhas")
        val width = mutableStateOf(420.dp)
        val scene = ImageComposeScene(700, 400) {
            MaterialTheme {
                CommentsPreviewPlatformProvider(CommentsPreviewPlatform(TextStyle.Default, {}, {}, {}, { it })) {
                    val info = LinkPreviewInfo(LinkPreviewType.GITHUB_ISSUE, "Issue", url = "https://example.org",
                        details = listOf(
                            LinkPreviewDetail("State", "Closed"),
                            LinkPreviewDetail("Author", author.value),
                            LinkPreviewDetail("Comments", "37", "37 comments"),
                            LinkPreviewDetail("Updated", "2026-11-29"),
                        ))
                    Column(Modifier.width(width.value)) {
                        CompositionLocalProvider(LocalPreviewFontFamily provides contentFontFamily("jetbrainsmono")) {
                            RichLinkPreview(StoryListItemSnapshot(StorySnapshot(42), StoryPresentationSnapshot(linkPreviewInfo = info)))
                        }
                    }
                }
            }
        }
        fun SemanticsNode.descendants(): List<SemanticsNode> = listOf(this) + children.flatMap { it.descendants() }
        fun bounds(text: String) = scene.semanticsOwners.single().unmergedRootSemanticsNode.descendants().single {
            it.config.getOrNull(SemanticsProperties.Text)?.any { entry -> entry.text == text } == true
        }.boundsInRoot
        fun frame() = scene.render().close()
        try {
            frame()
            val date = "Updated: 2026-11-29"
            assertEquals(bounds("State: Closed").top, bounds("37 comments").top)
            assertEquals(bounds(date).top, bounds(author.value).top)
            assertEquals(bounds("37 comments").left, bounds(author.value).left)

            author.value = "mascarenhas-with-a-longer-username"
            frame()
            assertTrue(bounds(author.value).top >= bounds(date).bottom)
            assertEquals(bounds(date).left, bounds(author.value).left)
            assertTrue(bounds(author.value).width > width.value.value / 2)

            width.value = 680.dp
            frame()
            assertEquals(bounds(date).top, bounds(author.value).top)

            width.value = 300.dp
            frame()
            assertEquals(bounds("State: Closed").left, bounds("37 comments").left)
            assertTrue(bounds(author.value).top >= bounds(date).bottom)
        } finally {
            scene.close()
        }
    }
}
