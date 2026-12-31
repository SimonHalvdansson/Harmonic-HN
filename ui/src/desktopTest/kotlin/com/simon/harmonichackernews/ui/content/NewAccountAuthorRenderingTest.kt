package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.settings.UserAvatarOptions
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals

class NewAccountAuthorRenderingTest {
    @Test
    fun lateNewAccountBadgeCoexistsWithOpButNeverWithYou() = SwingUtilities.invokeAndWait {
        for (dark in listOf(false, true)) {
            val scheme = if (dark) darkColorScheme() else lightColorScheme()
            var newAccount by mutableStateOf(false)
            var byOp by mutableStateOf(false)
            var byUser by mutableStateOf(false)
            val scene = ImageComposeScene(420, 48, Density(1f)) {
                HarmonicTheme(scheme, dark) {
                    Box(Modifier.fillMaxSize().background(scheme.surface)) {
                        CommentMeta(
                            author = "alice", newAccount = newAccount, avatarsEnabled = false,
                            avatarOptions = UserAvatarOptions(), age = "1h", byOp = byOp, byUser = byUser,
                            userTag = null, hiddenPreview = null, subtreeReplyCount = null,
                            showHiddenReplyCount = false, emphasized = false,
                            fontFamily = FontFamily.SansSerif, animateChanges = true,
                        )
                    }
                }
            }
            var frame = 0L
            fun checkBadges(vararg expected: String) {
                repeat(20) { scene.render(frame++ * 16_666_667L).close() }
                val nodes = scene.semanticsOwners.flatMap { descendants(it.rootSemanticsNode) }
                val badges = nodes.flatMap { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
                }.filter { it == "OP" || it == "YOU" }
                val descriptions = nodes.flatMap {
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                }
                assertEquals(expected.toList(), badges + descriptions.filter { it == "New account" })
            }
            try {
                checkBadges()
                newAccount = true
                checkBadges("New account")
                byOp = true
                checkBadges("OP", "New account")
                byUser = true
                checkBadges("OP", "YOU")
                byOp = false
                checkBadges("YOU")
                byUser = false
                newAccount = false
                checkBadges()
            } finally {
                scene.close()
            }
        }
    }

    private fun descendants(node: SemanticsNode): List<SemanticsNode> =
        listOf(node) + node.children.flatMap(::descendants)
}
