package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.HackerNewsActionFailureReason
import com.simon.harmonichackernews.network.dto.HackerNewsItemDto
import com.simon.harmonichackernews.network.dto.applyTo
import com.simon.harmonichackernews.network.dto.toComment
import com.simon.harmonichackernews.data.toSnapshot
import com.simon.harmonichackernews.network.HackerNewsActionResult
import com.simon.harmonichackernews.network.HackerNewsCaptchaChallenge
import com.simon.harmonichackernews.network.HackerNewsModerationAction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ItemModerationActionsTest {
    @Test
    fun vouchIsOnlyOfferedForDeadItemsAndBothNeedAnAccount() {
        assertEquals(
            listOf(HackerNewsModerationAction.FLAG),
            ItemModerationPolicy.availableActions(hasAccount = true, isDead = false),
        )
        assertEquals(
            listOf(HackerNewsModerationAction.VOUCH),
            ItemModerationPolicy.availableActions(hasAccount = true, isDead = true),
        )
        assertEquals(
            emptyList(),
            ItemModerationPolicy.availableActions(hasAccount = false, isDead = false),
        )
        assertEquals(
            emptyList(),
            ItemModerationPolicy.availableActions(hasAccount = false, isDead = true),
        )
    }

    @Test
    fun flagAndVouchAreNeverOfferedTogether() {
        for (isDead in listOf(true, false)) {
            val actions = ItemModerationPolicy.availableActions(hasAccount = true, isDead = isDead)
            assertEquals(1, actions.size)
            assertTrue(ItemModerationPolicy.isAvailable(actions.single(), true, isDead))
            val other = actions.single().let {
                if (it == HackerNewsModerationAction.FLAG) HackerNewsModerationAction.VOUCH
                else HackerNewsModerationAction.FLAG
            }
            assertFalse(ItemModerationPolicy.isAvailable(other, true, isDead))
        }
    }

    @Test
    fun theItemEndpointDeadFlagReachesTheStory() {
        val story = Story()
        assertTrue(
            HackerNewsItemDto(id = 1, type = "story", by = "alice", dead = true).applyTo(story),
        )
        assertTrue(story.isDead)
        assertTrue(
            HackerNewsItemDto(id = 2, type = "story", by = "alice").applyTo(story),
        )
        assertFalse(story.isDead)
    }

    @Test
    fun theItemEndpointDeadFlagReachesTheComment() {
        val comment = HackerNewsItemDto(
            id = 3,
            type = "comment",
            by = "bob",
            dead = true,
            text = "ordinary text",
        ).toComment().let(::assertNotNull)

        assertTrue(comment.isDead)
        assertTrue(comment.toSnapshot().isDead)
        assertTrue(ItemModerationPolicy.isDead(comment.isDead, comment.text))
    }

    @Test
    fun deadMarkerNeedsAnExactPlaceholder() {
        assertTrue(ItemModerationPolicy.showsDeadMarker("[dead]"))
        assertTrue(ItemModerationPolicy.showsDeadMarker("  [dead]\n"))
        assertFalse(ItemModerationPolicy.showsDeadMarker("[flagged]"))
        assertFalse(ItemModerationPolicy.showsDeadMarker("Post title [dead]"))
        assertFalse(ItemModerationPolicy.showsDeadMarker("this post is [dead] now"))
        assertFalse(ItemModerationPolicy.showsDeadMarker(null))
    }

    @Test
    fun executeDelegatesOnceForTheRequestedItem() = runTest {
        val calls = mutableListOf<Pair<Int, HackerNewsModerationAction>>()
        val useCase = ItemModerationUseCase { itemId, action ->
            calls += itemId to action
            HackerNewsActionResult.Success(itemId)
        }

        val outcome = useCase.execute(42, HackerNewsModerationAction.FLAG)

        val completed = assertIs<ItemModerationOutcome.Completed>(outcome)
        assertIs<HackerNewsActionResult.Success>(completed.result)
        assertEquals(listOf(42 to HackerNewsModerationAction.FLAG), calls)
    }

    @Test
    fun executeIgnoresASecondRequestWhileTheFirstIsInFlight() = runTest {
        val gate = CompletableDeferred<HackerNewsActionResult>()
        var calls = 0
        val useCase = ItemModerationUseCase { itemId, _ ->
            calls++
            gate.await()
            HackerNewsActionResult.Success(itemId)
        }

        val first = async { useCase.execute(42, HackerNewsModerationAction.FLAG) }
        while (calls == 0) kotlinx.coroutines.yield()
        val second = useCase.execute(42, HackerNewsModerationAction.FLAG)
        gate.complete(HackerNewsActionResult.Success(42))

        assertEquals(ItemModerationOutcome.Duplicate, second)
        assertIs<ItemModerationOutcome.Completed>(first.await())
        assertEquals(1, calls)
    }

    @Test
    fun aFinishedRequestAllowsTheSameActionAgain() = runTest {
        var calls = 0
        val useCase = ItemModerationUseCase { itemId, _ ->
            calls++
            HackerNewsActionResult.Success(itemId)
        }

        useCase.execute(42, HackerNewsModerationAction.FLAG)
        useCase.execute(42, HackerNewsModerationAction.FLAG)

        assertEquals(2, calls)
    }

    @Test
    fun aDifferentItemIsNotBlockedByAnInFlightAction() = runTest {
        val gate = CompletableDeferred<HackerNewsActionResult>()
        var calls = 0
        val useCase = ItemModerationUseCase { itemId, _ ->
            calls++
            gate.await()
            HackerNewsActionResult.Success(itemId)
        }

        val first = async { useCase.execute(42, HackerNewsModerationAction.FLAG) }
        while (calls == 0) kotlinx.coroutines.yield()
        val other = async { useCase.execute(43, HackerNewsModerationAction.FLAG) }
        while (calls == 1) kotlinx.coroutines.yield()
        gate.complete(HackerNewsActionResult.Success(42))

        assertIs<ItemModerationOutcome.Completed>(first.await())
        assertIs<ItemModerationOutcome.Completed>(other.await())
        assertEquals(2, calls)
    }

    @Test
    fun successNeedsNoFailurePresentation() {
        assertNull(
            ItemModerationPresentation.failure(
                HackerNewsModerationAction.FLAG,
                HackerNewsActionResult.Success(42),
            ),
        )
    }

    @Test
    fun indeterminateResultsAreReportedAsSentButUnconfirmed() {
        val presentation = ItemModerationPresentation.failure(
            HackerNewsModerationAction.VOUCH,
            HackerNewsActionResult.Failure(
                summary = "Vouch not confirmed",
                reason = HackerNewsActionFailureReason.INDETERMINATE,
            ),
        )

        val failure = assertIs<ActionFailurePresentation>(presentation)
        assertTrue(failure.message.contains("confirmation was interrupted"))
        assertTrue(failure.showDetails)
    }

    @Test
    fun generalFailuresUseTheActionName() {
        val presentation = ItemModerationPresentation.failure(
            HackerNewsModerationAction.FLAG,
            HackerNewsActionResult.Failure("Flag unavailable"),
        )

        val failure = assertIs<ActionFailurePresentation>(presentation)
        assertEquals("Couldn't flag this item", failure.message)
        assertEquals("Flag unavailable", failure.failureSummary)
        assertTrue(failure.requestLoginIfMissing)
    }

    @Test
    fun captchaResultsAskForAHumanStep() {
        val presentation = ItemModerationPresentation.failure(
            HackerNewsModerationAction.FLAG,
            HackerNewsActionResult.Captcha(
                HackerNewsCaptchaChallenge(
                    actionUrl = "https://news.ycombinator.com/login",
                    siteKey = "site-key",
                    formFields = emptyList(),
                    useCookies = true,
                ),
            ),
        )

        val failure = assertIs<ActionFailurePresentation>(presentation)
        assertTrue(failure.message.contains("captcha"))
        assertTrue(failure.showDetails)
    }
}
