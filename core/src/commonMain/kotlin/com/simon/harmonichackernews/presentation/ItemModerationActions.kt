package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.network.HackerNewsActionFailureReason
import com.simon.harmonichackernews.network.HackerNewsActionResult
import com.simon.harmonichackernews.network.HackerNewsModerationAction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Flag and vouch are the two item moderation actions HN exposes as item-page action links.
 * Vouch restores a dead item to general visibility, so it is only offered there; flag is the
 * action for visible items. Both need the HN session cookies that only a saved login provides.
 */
object ItemModerationPolicy {
    const val DEAD_MARKER: String = "[dead]"

    fun availableActions(
        hasAccount: Boolean,
        isDead: Boolean,
    ): List<HackerNewsModerationAction> = when {
        !hasAccount -> emptyList()
        isDead -> listOf(HackerNewsModerationAction.VOUCH)
        else -> listOf(HackerNewsModerationAction.FLAG)
    }

    fun isAvailable(
        action: HackerNewsModerationAction,
        hasAccount: Boolean,
        isDead: Boolean,
    ): Boolean = action in availableActions(hasAccount, isDead)

    /**
     * API items report the dead bit directly. Scraped comment rows only expose HN's `[dead]`
     * placeholder text, so both signals identify an item whose vouch action applies.
     */
    fun isDead(isDead: Boolean, text: String?): Boolean = isDead || showsDeadMarker(text)

    fun showsDeadMarker(text: String?): Boolean = text?.trim() == DEAD_MARKER
}

sealed interface ItemModerationOutcome {
    data class Completed(val result: HackerNewsActionResult) : ItemModerationOutcome
    /** The same item and action were already dispatched; this request was ignored. */
    data object Duplicate : ItemModerationOutcome
}

/** Serializes flag/vouch requests so one item never receives two moderation actions at once. */
class ItemModerationUseCase(
    private val moderate: suspend (itemId: Int, action: HackerNewsModerationAction) -> HackerNewsActionResult,
) {
    private val mutex = Mutex()
    private val inFlight = mutableSetOf<String>()

    suspend fun execute(
        itemId: Int,
        action: HackerNewsModerationAction,
    ): ItemModerationOutcome {
        val key = "$itemId:${action.name}"
        val started = mutex.withLock { inFlight.add(key) }
        if (!started) return ItemModerationOutcome.Duplicate
        return try {
            ItemModerationOutcome.Completed(moderate(itemId, action))
        } finally {
            mutex.withLock { inFlight.remove(key) }
        }
    }
}

object ItemModerationPresentation {
    /** HN reports no persistent flag state, so a committed action is confirmed with a message. */
    fun successMessage(action: HackerNewsModerationAction): String = when (action) {
        HackerNewsModerationAction.FLAG -> "Flagged"
        HackerNewsModerationAction.VOUCH -> "Vouch sent"
    }

    /** Null for a committed action; the caller only reports failures and indeterminate results. */
    fun failure(
        action: HackerNewsModerationAction,
        result: HackerNewsActionResult,
    ): ActionFailurePresentation? = when (result) {
        is HackerNewsActionResult.Success -> null
        is HackerNewsActionResult.Captcha -> ActionFailurePresentation(
            result = result,
            message = "HN requires a captcha to ${action.verb} this item",
            showDetails = true,
            requestLoginIfMissing = true,
        )
        is HackerNewsActionResult.Failure -> ActionFailurePresentation(
            result = result,
            message = if (result.reason == HackerNewsActionFailureReason.INDETERMINATE) {
                "${action.label} sent, but HN confirmation was interrupted"
            } else {
                "Couldn't ${action.verb} this item"
            },
            showDetails = result.reason == HackerNewsActionFailureReason.INDETERMINATE,
            requestLoginIfMissing = true,
        )
    }
}

private val HackerNewsModerationAction.verb: String
    get() = when (this) {
        HackerNewsModerationAction.FLAG -> "flag"
        HackerNewsModerationAction.VOUCH -> "vouch for"
    }

private val HackerNewsModerationAction.label: String
    get() = when (this) {
        HackerNewsModerationAction.FLAG -> "Flag"
        HackerNewsModerationAction.VOUCH -> "Vouch"
    }
