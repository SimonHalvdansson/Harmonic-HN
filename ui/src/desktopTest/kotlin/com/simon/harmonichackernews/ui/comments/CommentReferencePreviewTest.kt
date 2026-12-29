package com.simon.harmonichackernews.ui.comments

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextStyle
import com.simon.harmonichackernews.network.LinkSummaryCodec
import com.simon.harmonichackernews.network.LinkSummaryParser
import com.simon.harmonichackernews.settings.UserAvatarOptions
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CommentReferencePreviewTest {
    @Test
    fun cachedCommentShowsOneHeadingAndOpensOriginalLinkTargets() = SwingUtilities.invokeAndWait {
        val url = "https://news.ycombinator.com/item?id=42"
        val html = "Read <a href='https://example.org/a?x=1&amp;y=2'>the guide</a> or https://example.org/b."
        val summary = LinkSummaryParser.extractHackerNewsItem(
            """{"id":42,"type":"comment","by":"alice","text":"$html"}""", url, null,
        )!!
        val cached = LinkSummaryCodec.decode(LinkSummaryCodec.encode(summary))
        val opened = mutableListOf<String>()
        val avatarOptions = mutableStateOf<UserAvatarOptions?>(null)
        val scene = ImageComposeScene(400, 600) {
            MaterialTheme {
                ReferenceCardContent(
                    url = url,
                    fallbackTitle = url,
                    summary = ReferenceSummaryUiState(result = cached),
                    preferredFont = "default",
                    commentTextSize = 16f,
                    favicon = null,
                    offline = false,
                    textStyle = TextStyle.Default,
                    referenceImage = { _, _, _, _, _, _, _, _ -> error("Unexpected image placeholder") },
                    commentAvatarOptions = avatarOptions.value,
                    onOpenUrl = { opened += it },
                    onOpen = { opened += url },
                )
            }
        }
        fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
        fun visibleNodes() = scene.semanticsOwners.flatMap { nodes(it.unmergedRootSemanticsNode) }
        fun titleLeft() = visibleNodes().single {
            it.config.getOrNull(SemanticsProperties.Text)?.singleOrNull()?.text == "Comment by alice"
        }.boundsInRoot.left
        var frame = 0L
        fun settle() = repeat(20) { scene.render(frame++ * 16_000_000L).close() }
        try {
            settle()
            val originalLeft = titleLeft()
            avatarOptions.value = UserAvatarOptions()
            settle()
            assertEquals(originalLeft + 32f, titleLeft())
            val texts = visibleNodes()
                .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
            assertEquals(1, texts.count { it.text == "Comment by alice" })
            assertFalse(texts.any { it.text.contains("Hacker News") || it.text.contains("ycombinator") })
            val body = texts.single { it.text.startsWith("Read ") }
            val links = body.getLinkAnnotations(0, body.length)
            assertEquals("the guide", body.text.substring(links.first().start, links.first().end))
            links.forEach { it.item.linkInteractionListener!!.onClick(it.item) }
            assertEquals(listOf("https://example.org/a?x=1&y=2", "https://example.org/b"), opened)
            avatarOptions.value = null
            settle()
            assertEquals(originalLeft, titleLeft())
        } finally {
            scene.close()
        }
    }
}
