package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.navigation.EditorType
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EditorPresentationTest {
    @Test
    fun blankTextIsADraftButCannotBePosted() {
        for (space in listOf(" ", "\t\n", "\u00a0", "\u2003", "   ")) {
            for (submission in listOf(
                EditorSubmission(title = space, url = "https://example.org"),
                EditorSubmission(title = "A title", text = space),
                EditorSubmission(title = "A title", url = space),
            )) {
                assertFalse(submission.validate(EditorType.POST).canSubmit)
                assertTrue(submission.hasDraft(EditorType.POST))
            }
            for (type in listOf(EditorType.COMMENT_REPLY, EditorType.TOP_LEVEL_COMMENT)) {
                assertFalse(EditorSubmission(comment = space).validate(type).canSubmit)
                assertTrue(EditorSubmission(comment = space).hasDraft(type))
                assertTrue(EditorSubmission(comment = space + "code").validate(type).canSubmit)
            }
        }
        assertTrue(EditorSubmission(title = "A", text = "  val i = 4").validate(EditorType.POST).canSubmit)
    }

    @Test
    fun incompleteAndInvalidPostsStillContainADraft() {
        for (submission in listOf(
            EditorSubmission(title = "Unfinished title"),
            EditorSubmission(url = "https://example.com"),
            EditorSubmission(text = "A body without a title"),
            EditorSubmission(title = "x".repeat(81), text = "Body"),
        )) {
            assertFalse(submission.validate(EditorType.POST).canSubmit)
            assertTrue(submission.hasDraft(EditorType.POST))
        }
        assertFalse(EditorSubmission().hasDraft(EditorType.POST))
        assertTrue(EditorSubmission(comment = "Reply").hasDraft(EditorType.COMMENT_REPLY))
        assertFalse(EditorSubmission(title = "Context title").hasDraft(EditorType.COMMENT_REPLY))
    }

    @Test
    fun postNeedsATitleAndEitherUrlOrText() {
        assertFalse(EditorSubmission().validate(EditorType.POST, 80).canSubmit)
        assertFalse(
            EditorSubmission(title = "Title").validate(EditorType.POST, 80).canSubmit,
        )
        assertTrue(
            EditorSubmission(title = "Title", url = "https://example.com")
                .validate(EditorType.POST, 80).canSubmit,
        )
        assertTrue(
            EditorSubmission(title = "Ask HN", text = "Question")
                .validate(EditorType.POST, 80).canSubmit,
        )
    }

    @Test
    fun titleLengthIsReportedSeparatelyFromSubmissionValidity() {
        val validation = EditorSubmission(title = "123456", text = "body")
            .validate(EditorType.POST, titleMaxLength = 5)

        assertTrue(validation.titleTooLong)
        assertFalse(validation.canSubmit)
    }

    @Test
    fun commentAndReplyOnlyRequireCommentText() {
        assertFalse(
            EditorSubmission().validate(EditorType.TOP_LEVEL_COMMENT, 80).canSubmit,
        )
        assertTrue(
            EditorSubmission(comment = "Reply")
                .validate(EditorType.COMMENT_REPLY, 80).canSubmit,
        )
    }
}
