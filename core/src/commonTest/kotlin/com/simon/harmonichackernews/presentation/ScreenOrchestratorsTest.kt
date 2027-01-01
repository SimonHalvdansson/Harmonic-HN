package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.CommentSnapshot
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.network.HackerNewsModerationAction
import com.simon.harmonichackernews.utils.AgePolicy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ScreenOrchestratorsTest {
    @Test
    fun storyMenusBecomePlatformEffects() {
        assertEquals(
            StoriesPlatformEffect.OpenSettings,
            StoriesUiOrchestrator.menu(StoriesMenuAction.SETTINGS, null),
        )
        assertEquals(
            StoriesPlatformEffect.OpenSubmitEditor,
            StoriesUiOrchestrator.menu(StoriesMenuAction.SUBMIT, null),
        )
        assertEquals(null, StoriesUiOrchestrator.menu(StoriesMenuAction.CLEAR_HISTORY, null))
        assertEquals(
            StoriesPlatformEffect.RequestLogin,
            StoriesUiOrchestrator.menu(StoriesMenuAction.ACCOUNT, null),
        )
        assertEquals(null, StoriesUiOrchestrator.menu(StoriesMenuAction.ACCOUNT, "simon"))
        assertEquals(
            StoriesPlatformEffect.OpenProfile("simon"),
            StoriesUiOrchestrator.menu(StoriesMenuAction.PROFILE, "simon"),
        )
    }

    @Test
    fun commentsHeaderRoutesModelWorkAndAccountGates() {
        val story = story()
        val loggedIn = CommentsHeaderContext(story, hasAccount = true)

        assertEquals(
            listOf(CommentsAction.ToggleStoryVote(story.id, false)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.VOTE, loggedIn).actions,
        )
        assertEquals(
            listOf(CommentsAction.ToggleBookmark(story.id)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.BOOKMARK, loggedIn).actions,
        )
        assertEquals(
            listOf(CommentsPlatformEffect.RequestLogin),
            CommentsUiOrchestrator.header(
                CommentsHeaderAction.FAVORITE,
                loggedIn.copy(hasAccount = false),
            ).effects,
        )

        val editor = assertIs<CommentsPlatformEffect.OpenEditor>(
            CommentsUiOrchestrator.header(CommentsHeaderAction.REPLY, loggedIn).effects.single(),
        )
        assertEquals(EditorType.TOP_LEVEL_COMMENT, editor.destination.type)
        assertEquals(story.id, editor.destination.itemId)
    }

    @Test
    fun headerOffersDownvotesOnCommentsAndCanUndoThem() {
        val item = story()
        val context = CommentsHeaderContext(item, hasAccount = true)
        assertTrue(CommentsUiOrchestrator.header(CommentsHeaderAction.DOWNVOTE, context).actions.isEmpty())
        assertEquals(listOf(CommentsAction.SetStoryVote(item.id, VoteDirection.UP)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.UPVOTE, context).actions)
        item.isComment = true
        assertEquals(listOf(CommentsAction.VoteComment(item.id, "down", false)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.DOWNVOTE, context).actions)
        val reply = context.copy(canDownvote = false)
        assertTrue(CommentsUiOrchestrator.header(CommentsHeaderAction.DOWNVOTE, reply).actions.isEmpty())
        assertEquals(listOf(CommentsAction.VoteComment(item.id, "up", false)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.UPVOTE, reply).actions)
        assertEquals(listOf(CommentsAction.VoteComment(item.id, "un", true)),
            CommentsUiOrchestrator.header(CommentsHeaderAction.UNVOTE, context.copy(downvoted = true)).actions)
    }

    @Test
    fun commentsMoreFilterPolicyIsShared() {
        val story = story()
        val show = CommentsUiOrchestrator.more(
            CommentsMoreAction.COMMENTS_BY_OP,
            story,
            opThreadFilterEnabled = false,
        )
        val reset = CommentsUiOrchestrator.more(
            CommentsMoreAction.COMMENTS_BY_OP,
            story,
            opThreadFilterEnabled = true,
        )

        assertEquals(listOf(CommentsAction.EnableOpThreadFilter), show.actions)
        assertEquals(listOf(CommentsAction.ResetOpThreadFilter), reset.actions)
        assertTrue(show.refreshState)
        assertTrue(show.refreshNavigation)

        val showMine = CommentsUiOrchestrator.more(
            CommentsMoreAction.COMMENTS_BY_ME, story, opThreadFilterEnabled = false, userThreadFilterEnabled = false,
        )
        val resetMine = CommentsUiOrchestrator.more(
            CommentsMoreAction.COMMENTS_BY_ME, story, opThreadFilterEnabled = false, userThreadFilterEnabled = true,
        )
        assertEquals(listOf(CommentsAction.EnableUserThreadFilter), showMine.actions)
        assertEquals(listOf(CommentsAction.ResetUserThreadFilter), resetMine.actions)
        assertEquals(
            listOf(CommentsAction.ResetOpThreadFilter, CommentsAction.ResetUserThreadFilter),
            CommentsUiOrchestrator.more(CommentsMoreAction.SEARCH, story, opThreadFilterEnabled = false).actions,
        )
    }

    @Test
    fun commentReplyPolicyHandlesLoginAgeAndEditorDestination() {
        val now = 2_000_000_000_000L
        val comment = comment(time = (now / 1_000L).toInt())
        fun context(
            hasAccount: Boolean,
            time: Int = comment.createdAtEpochSeconds,
        ) = CommentActionContext(
            comment = comment.copy(createdAtEpochSeconds = time),
            storyTitle = "Post title",
            hasAccount = hasAccount,
            voteLoading = false,
            upvoted = false,
            downvoted = false,
            nowMillis = now,
        )

        assertEquals(
            listOf(CommentsPlatformEffect.RequestLogin),
            CommentsUiOrchestrator.comment(
                CommentMenuAction.REPLY,
                context(hasAccount = false),
            ).effects,
        )

        val oldTime = ((now - AgePolicy.TWO_WEEKS_MILLIS - 1L) / 1_000L).toInt()
        assertIs<CommentsPlatformEffect.ShowMessage>(
            CommentsUiOrchestrator.comment(
                CommentMenuAction.REPLY,
                context(hasAccount = true, time = oldTime),
            ).effects.single(),
        )

        val editor = assertIs<CommentsPlatformEffect.OpenEditor>(
            CommentsUiOrchestrator.comment(
                CommentMenuAction.REPLY,
                context(hasAccount = true),
            ).effects.single(),
        )
        assertEquals(EditorType.COMMENT_REPLY, editor.destination.type)
        assertEquals(comment.id, editor.destination.itemId)
        assertEquals(comment.text, editor.destination.parentText)
    }

    @Test
    fun commentVotingAndCopyArePortablePolicies() {
        val comment = comment()
        val context = CommentActionContext(
            comment = comment,
            storyTitle = "Post title",
            hasAccount = true,
            voteLoading = false,
            upvoted = false,
            downvoted = true,
            nowMillis = 2_000_000_000_000L,
        )

        val vote = assertIs<CommentsAction.VoteComment>(
            CommentsUiOrchestrator.comment(CommentMenuAction.UPVOTE, context).actions.single(),
        )
        assertEquals(VoteDirection.UP.wireValue, vote.direction)
        assertTrue(vote.previousDownvoted)

        val reply = context.copy(canDownvote = false, downvoted = false)
        assertTrue(CommentsUiOrchestrator.comment(CommentMenuAction.DOWNVOTE, reply).actions.isEmpty())
        assertEquals(listOf(CommentsAction.VoteComment(comment.id, "up", false)),
            CommentsUiOrchestrator.comment(CommentMenuAction.UPVOTE, reply).actions)
        assertEquals(listOf(CommentsAction.VoteComment(comment.id, "un", false)),
            CommentsUiOrchestrator.comment(CommentMenuAction.UNVOTE, reply.copy(upvoted = true)).actions)

        val copy = assertIs<CommentsPlatformEffect.CopyText>(
            CommentsUiOrchestrator.comment(CommentMenuAction.COPY, context).effects.single(),
        )
        assertEquals("Hello & goodbye", copy.text)
    }

    @Test
    fun commentModerationFollowsTheVouchPolicy() {
        val live = CommentActionContext(
            comment = comment(),
            storyTitle = "Post title",
            hasAccount = true,
            voteLoading = false,
            upvoted = false,
            downvoted = false,
            nowMillis = 2_000_000_000_000L,
        )

        assertEquals(
            listOf(CommentsAction.ModerateItem(456, HackerNewsModerationAction.FLAG)),
            CommentsUiOrchestrator.comment(CommentMenuAction.FLAG, live).actions,
        )
        // Vouch belongs to dead items only, so a live item drops the request entirely.
        assertEquals(
            emptyList(),
            CommentsUiOrchestrator.comment(CommentMenuAction.VOUCH, live).actions,
        )
        assertEquals(
            listOf(CommentsPlatformEffect.RequestLogin),
            CommentsUiOrchestrator.comment(
                CommentMenuAction.FLAG,
                live.copy(hasAccount = false),
            ).effects,
        )

        val dead = live.copy(
            comment = comment().copy(text = "[dead]"),
            isDead = true,
        )
        assertEquals(
            listOf(CommentsAction.ModerateItem(456, HackerNewsModerationAction.VOUCH)),
            CommentsUiOrchestrator.comment(CommentMenuAction.VOUCH, dead).actions,
        )
        assertEquals(
            emptyList(),
            CommentsUiOrchestrator.comment(CommentMenuAction.FLAG, dead).actions,
        )
    }

    @Test
    fun storyModerationIsOfferedFromTheMoreMenu() {
        val story = story()

        assertEquals(
            listOf(CommentsPlatformEffect.RequestLogin),
            CommentsUiOrchestrator.more(
                CommentsMoreAction.FLAG,
                story,
                opThreadFilterEnabled = false,
                hasAccount = false,
            ).effects,
        )
        assertEquals(
            listOf(CommentsAction.ModerateItem(story.id, HackerNewsModerationAction.FLAG)),
            CommentsUiOrchestrator.more(
                CommentsMoreAction.FLAG,
                story,
                opThreadFilterEnabled = false,
                hasAccount = true,
            ).actions,
        )
        assertEquals(
            emptyList(),
            CommentsUiOrchestrator.more(
                CommentsMoreAction.VOUCH,
                story,
                opThreadFilterEnabled = false,
                hasAccount = true,
            ).actions,
        )
        assertEquals(
            listOf(CommentsAction.ModerateItem(123, HackerNewsModerationAction.VOUCH)),
            CommentsUiOrchestrator.more(
                CommentsMoreAction.VOUCH,
                story.apply { isDead = true },
                opThreadFilterEnabled = false,
                hasAccount = true,
            ).actions,
        )
    }

    @Test
    fun sharesEveryTargetWithOrWithoutTheTitle() {
        val hn = "https://news.ycombinator.com/item?id=123"
        val url = "https://example.com"
        val values = mapOf(
            CommentsShareAction.ARTICLE to url, CommentsShareAction.HN to hn,
            CommentsShareAction.ARTICLE_WITH_TITLE to "Post title | $url",
            CommentsShareAction.HN_WITH_TITLE to "Post title | $hn",
            CommentsShareAction.BOTH_LINKS to "$url\n$hn",
            CommentsShareAction.ARTICLE_AND_HN to "Post title | $url\n\n---\n\nHacker News Comments | $hn",
        )
        assertEquals(CommentsShareAction.entries.toSet(), values.keys)
        values.forEach { (action, expected) -> assertEquals(expected, CommentsUiOrchestrator.share(action, story()).text) }
    }

    @Test
    fun storyShareTextMatchesExistingAndroidFormatting() {
        val story = story()
        assertEquals(
            "Post title | https://example.com\n\n---\n\n" +
                "Hacker News Comments | https://news.ycombinator.com/item?id=123",
            CommentsUiOrchestrator.share(
                CommentsShareAction.ARTICLE_AND_HN,
                story,
            ).text,
        )
    }

    private fun story() = Story().apply {
        id = 123
        title = "Post title"
        by = "author"
        url = "https://example.com"
        isLink = true
    }

    private fun comment(time: Int = 2_000_000_000) = CommentSnapshot(
        id = 456,
        author = "commenter",
        text = "<p>Hello &amp; <b>goodbye</b></p>",
        createdAtEpochSeconds = time,
    )
}
