package com.simon.harmonichackernews.summary

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiSummaryAvailabilityPolicyTest {
    @Test
    fun automaticSummariesRequireAnUnsummarizedArticleAndReadyProvider() {
        assertTrue(
            AiSummaryAvailabilityPolicy.shouldAutomaticallySummarize(
                automaticSummariesEnabled = true,
                requestAlreadyMade = false,
                isArticle = true,
                hasSuccessfulSummary = false,
                canProvideSummary = true,
            ),
        )
        assertFalse(
            AiSummaryAvailabilityPolicy.shouldAutomaticallySummarize(
                automaticSummariesEnabled = true,
                requestAlreadyMade = false,
                isArticle = true,
                hasSuccessfulSummary = true,
                canProvideSummary = true,
            ),
        )
        assertFalse(
            AiSummaryAvailabilityPolicy.shouldAutomaticallySummarize(
                automaticSummariesEnabled = true,
                requestAlreadyMade = false,
                isArticle = true,
                hasSuccessfulSummary = false,
                canProvideSummary = false,
            ),
        )
    }
}
