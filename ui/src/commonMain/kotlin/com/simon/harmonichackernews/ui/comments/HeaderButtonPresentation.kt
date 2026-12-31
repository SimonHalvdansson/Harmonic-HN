package com.simon.harmonichackernews.ui.comments

import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.presentation.CommentMenuAction
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import com.simon.harmonichackernews.settings.CommentsHeaderButton
import org.jetbrains.compose.resources.DrawableResource

internal val CommentsHeaderButton.icon: DrawableResource
    get() = when (this) {
        CommentsHeaderButton.USER -> Res.drawable.ic_account_circle
        CommentsHeaderButton.COMMENT -> Res.drawable.ic_comment
        CommentsHeaderButton.VOTE -> Res.drawable.ic_thumb_up
        CommentsHeaderButton.DOWNVOTE -> Res.drawable.ic_thumb_down
        CommentsHeaderButton.FAVORITE -> Res.drawable.ic_star
        CommentsHeaderButton.BOOKMARK -> Res.drawable.ic_bookmark
        CommentsHeaderButton.SUMMARIZE -> Res.drawable.ic_auto_awesome
        CommentsHeaderButton.SHARE -> Res.drawable.ic_share
        CommentsHeaderButton.REFRESH -> Res.drawable.ic_refresh
        CommentsHeaderButton.SIDE_BY_SIDE -> Res.drawable.ic_chrome_reader_mode
        CommentsHeaderButton.OPEN_PARENT -> Res.drawable.ic_reply
        CommentsHeaderButton.OPEN_TOP_LEVEL -> Res.drawable.ic_arrow_upward
        CommentsHeaderButton.SEARCH -> Res.drawable.ic_search
        CommentsHeaderButton.SORT -> Res.drawable.ic_filter_list
        CommentsHeaderButton.COMMENTS_BY_OP -> Res.drawable.ic_person
        CommentsHeaderButton.COMMENTS_BY_ME -> Res.drawable.ic_rate_review
        CommentsHeaderButton.OPEN_BROWSER -> Res.drawable.ic_open_in_browser
        CommentsHeaderButton.DISABLE_AD_BLOCK -> Res.drawable.ic_block
        CommentsHeaderButton.ARCHIVE -> Res.drawable.ic_history
    }

internal enum class CommentVoteButton(
    val label: String,
    val icon: DrawableResource,
    val action: CommentMenuAction,
    val headerAction: CommentsHeaderAction,
) {
    Upvote("Upvote", Res.drawable.ic_thumb_up, CommentMenuAction.UPVOTE, CommentsHeaderAction.UPVOTE),
    RemoveUpvote("Remove upvote", Res.drawable.ic_thumb_up_filled, CommentMenuAction.UNVOTE, CommentsHeaderAction.UNVOTE),
    Downvote("Downvote", Res.drawable.ic_thumb_down, CommentMenuAction.DOWNVOTE, CommentsHeaderAction.DOWNVOTE),
    RemoveDownvote("Remove downvote", Res.drawable.ic_thumb_down_filled, CommentMenuAction.UNVOTE, CommentsHeaderAction.UNVOTE);

    companion object {
        fun up(upvoted: Boolean) = if (upvoted) RemoveUpvote else Upvote
        fun down(downvoted: Boolean) = if (downvoted) RemoveDownvote else Downvote
        fun choices(upvoted: Boolean, downvoted: Boolean, showDownvote: Boolean) =
            if (showDownvote) listOf(up(upvoted), down(downvoted)) else listOf(up(upvoted))
    }
}
