package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.network.HackerNewsActionFailureReason
import com.simon.harmonichackernews.network.HackerNewsActionResult

/** Portable user-facing outcome; the host only renders details, login, and message facilities. */
data class ActionFailurePresentation(
    val result: HackerNewsActionResult,
    val message: String,
    val showDetails: Boolean,
    val requestLoginIfMissing: Boolean = false,
) {
    val requestLogin: Boolean
        get() = requestLoginIfMissing &&
            (result as? HackerNewsActionResult.Failure)?.reason ==
            HackerNewsActionFailureReason.MISSING_CREDENTIALS

    val failureSummary: String
        get() = when (result) {
            is HackerNewsActionResult.Failure -> result.summary
            is HackerNewsActionResult.Captcha -> "Captcha required"
            is HackerNewsActionResult.Success -> "Action failed"
        }

    val failureDetail: String?
        get() = when (result) {
            is HackerNewsActionResult.Failure -> result.detail
            is HackerNewsActionResult.Captcha ->
                "HN requires a captcha for this action. Please try again in a browser."
            is HackerNewsActionResult.Success -> null
        }
}

/** Typed user intents shared by every stories screen implementation. */
enum class StorySearchOption { SORT, DATE, POINTS, COMMENTS, SOURCE, CLEAR_FILTERS }

enum class StoriesMenuAction {
    SETTINGS,
    ACCOUNT,
    PROFILE,
    CACHE,
    SUBMIT,
    CLEAR_HISTORY,
}

/** Typed user intents shared by every comments screen implementation. */
enum class CommentsHeaderAction {
    USER,
    REPLY,
    VOTE,
    UPVOTE,
    DOWNVOTE,
    UNVOTE,
    FAVORITE,
    BOOKMARK,
    SUMMARIZE,
    REFRESH,
}

enum class CommentsShareAction {
    ARTICLE,
    ARTICLE_WITH_TITLE,
    HN,
    HN_WITH_TITLE,
    ARTICLE_AND_HN,
    BOTH_LINKS,
}

enum class CommentsMoreAction {
    REFRESH,
    OPEN_PARENT,
    OPEN_TOP_LEVEL,
    TOGGLE_BOOKMARK,
    SEARCH,
    COMMENTS_BY_OP,
    COMMENTS_BY_ME,
    OPEN_BROWSER,
    DISABLE_AD_BLOCK,
    ARCHIVE_ORG,
    ARCHIVE_IS,
    ARCHIVE_TODAY,
    ARCHIVE_PH,
    ARCHIVE_WALLHOP,
    ARCHIVE_UNWALL,
    FLAG,
    VOUCH,
}

enum class CommentsSheetAction {
    REFRESH,
    EXPAND,
    BROWSER,
    READER,
    INVERT,
}

enum class CommentMenuAction {
    USER,
    SHARE,
    COPY,
    BOOKMARK,
    FAVORITE,
    UPVOTE,
    UNVOTE,
    DOWNVOTE,
    REPLY,
    FLAG,
    VOUCH,
}

enum class VoteDirection(val wireValue: String) {
    UP("up"),
    DOWN("down"),
    REMOVE("un"),

    ;

    val commentMenuAction: CommentMenuAction
        get() = when (this) {
            UP -> CommentMenuAction.UPVOTE
            DOWN -> CommentMenuAction.DOWNVOTE
            REMOVE -> CommentMenuAction.UNVOTE
        }

    companion object {
        fun fromWireValue(value: String): VoteDirection =
            entries.firstOrNull { it.wireValue == value } ?: REMOVE
    }
}
