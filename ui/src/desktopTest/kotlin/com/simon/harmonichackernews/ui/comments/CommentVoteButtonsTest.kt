package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.data.StoryPresentationSnapshot
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.presentation.CommentMenuAction
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.settings.AppSettingsRepository
import com.simon.harmonichackernews.settings.CommentsHeaderMetaInfo
import com.simon.harmonichackernews.settings.InMemoryKeyValueStore
import com.simon.harmonichackernews.ui.settings.HeaderPreviewActions
import kotlinx.coroutines.flow.emptyFlow
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommentVoteButtonsTest {
    private fun descendants(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::descendants)

    @Test fun tappingEitherDirectionCanCastSwitchAndRemoveTheVote() = SwingUtilities.invokeAndWait {
        val vote = mutableStateOf<CommentMenuAction?>(null)
        val showDownvote = mutableStateOf(true)
        val scene = ImageComposeScene(160, 64, Density(1f)) {
            Row {
                CommentDialogVoteButtons(
                    upvoted = vote.value == CommentMenuAction.UPVOTE,
                    downvoted = vote.value == CommentMenuAction.DOWNVOTE,
                    loadingAction = null,
                    showDownvote = showDownvote.value,
                ) { vote.value = it }
            }
        }
        var time = 0L
        fun tap(label: String, expected: CommentMenuAction) {
            repeat(20) { scene.render(time.also { time += 16_666_667L }).close() }
            val buttons = scene.semanticsOwners.flatMap { descendants(it.rootSemanticsNode) }
                .filter { it.config.contains(SemanticsActions.OnClick) }
            assertEquals(if (showDownvote.value) 2 else 1, buttons.size)
            val button = buttons.single { label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }
            assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
            assertEquals(expected, vote.value)
        }
        try {
            tap("Upvote", CommentMenuAction.UPVOTE)
            tap("Remove upvote", CommentMenuAction.UNVOTE)
            tap("Downvote", CommentMenuAction.DOWNVOTE)
            tap("Upvote", CommentMenuAction.UPVOTE)
            tap("Downvote", CommentMenuAction.DOWNVOTE)
            tap("Remove downvote", CommentMenuAction.UNVOTE)
            showDownvote.value = false
            tap("Upvote", CommentMenuAction.UPVOTE)
            tap("Remove upvote", CommentMenuAction.UNVOTE)
        } finally {
            scene.close()
        }
    }

    @Test fun commentHeadersToggleBothVotesWithoutAVoteMenu() = SwingUtilities.invokeAndWait {
        val story = StoryListItemSnapshot(StorySnapshot(id = 42, isComment = true), StoryPresentationSnapshot(loaded = true))
        val savedItems = HeaderPreviewActions()
        var lastAction: CommentsHeaderAction? = null
        val listener = object : CommentsScreenController.Listener by savedItems {
            override fun onHeaderAction(action: CommentsHeaderAction) {
                lastAction = action
                savedItems.onHeaderAction(action)
            }
        }
        val controller = CommentsScreenController.create(
            shouldSmoothScroll = { false }, story = story, showWebsite = false, accountUser = "reader",
            savedItemState = savedItems, listener = listener,
        )
        val defaults = CommentDisplaySettings.from(AppSettingsRepository(InMemoryKeyValueStore(), emptyFlow()).snapshot().comments,
            false, false, true, false)
        for (details in listOf(CommentsHeaderMetaInfo.SMALL, CommentsHeaderMetaInfo.BUTTONS)) {
            val settings = defaults.copy(headerMetaInfo = details)
            controller.updateContent(controller.screenState.copy(downvotedCommentIds = emptySet(), canDownvoteHeader = true))
            val scene = ImageComposeScene(640, 600, Density(1f)) {
                if (settings.combineHeaderActions) {
                    CommentsHeaderMetadata(story, settings, textStyle = TextStyle.Default,
                        upvoted = controller.isUpvoted(story.id, true),
                        downvoted = controller.headerDownvoted, showDownvote = controller.showHeaderDownvote,
                        onVoteChoice = listener::onHeaderAction)
                } else {
                    CommentsHeaderActions(controller, settings, controller.contentVersion, bookmarksEnabled = true)
                }
            }
            var time = 0L
            fun nodes(): List<SemanticsNode> {
                repeat(20) { scene.render(time.also { time += 16_666_667L }).close() }
                return scene.semanticsOwners.flatMap { descendants(it.rootSemanticsNode) }
            }
            fun button(label: String) = nodes().single {
                label in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() &&
                    it.config.contains(SemanticsActions.OnClick)
            }
            fun tap(label: String, expected: CommentsHeaderAction) {
                // A long press may show the standard icon tooltip.
                button(label).config.getOrNull(SemanticsActions.OnLongClick)?.action?.invoke()
                assertFalse(nodes().any { node ->
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == "Unvote" }
                }, "$details $label opened the vote menu")
                lastAction = null
                assertTrue(button(label).config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(expected, lastAction)
            }
            try {
                tap("Upvote", CommentsHeaderAction.UPVOTE)
                tap("Remove upvote", CommentsHeaderAction.UNVOTE)
                tap("Downvote", CommentsHeaderAction.DOWNVOTE)
                controller.updateContent(controller.screenState.copy(downvotedCommentIds = setOf(story.id)))
                tap("Remove downvote", CommentsHeaderAction.UNVOTE)
                controller.updateContent(controller.screenState.copy(downvotedCommentIds = emptySet(), canDownvoteHeader = false))
                tap("Upvote", CommentsHeaderAction.UPVOTE)
                tap("Remove upvote", CommentsHeaderAction.UNVOTE)
                assertFalse(nodes().any {
                    "Downvote" in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
                })
            } finally {
                scene.close()
            }
        }
    }
}
