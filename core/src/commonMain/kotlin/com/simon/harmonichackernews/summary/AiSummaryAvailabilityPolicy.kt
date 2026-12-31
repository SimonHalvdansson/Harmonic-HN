package com.simon.harmonichackernews.summary

object AiSummaryAvailabilityPolicy {
    fun shouldAutomaticallySummarize(
        automaticSummariesEnabled: Boolean,
        requestAlreadyMade: Boolean,
        isArticle: Boolean,
        hasSuccessfulSummary: Boolean,
        canProvideSummary: Boolean,
    ): Boolean = automaticSummariesEnabled && !requestAlreadyMade && isArticle &&
        !hasSuccessfulSummary && canProvideSummary
}
