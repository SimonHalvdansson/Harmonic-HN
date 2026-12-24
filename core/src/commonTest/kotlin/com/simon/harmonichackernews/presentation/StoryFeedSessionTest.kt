package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.settings.ContentFilters
import com.simon.harmonichackernews.settings.TitleFilterMatchMode
import com.simon.harmonichackernews.settings.TitleFilterRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StoryFeedSessionTest {
    @Test
    fun titleRuleBatchesMatchIndividualRulesAcrossModesAndUnicodeBoundaries() {
        val needles = listOf("AI", "machine learning", "C++", "café", "cafe\u0301", "can't", "İ", "ΟΣ",
            "机器学习", "\uD801\uDC00", "", " ", "unrelated")
        val rules = needles.flatMap { needle -> TitleFilterMatchMode.entries.map { TitleFilterRule(needle, it) } }
        val titles = listOf("chair", "AI's tools", "‘AI’", "AI\u203ftools", "🚀AI🚀", "machine  learning",
            "Machine\u00a0Learning: a guide", "machine-learning", "C++Builder", "C++: compiler", "CAFÉ news",
            "cafe\u0301 news", "can't", "can’t", "İSTANBUL", "ΟΣ", "机器学习：入门", "研究机器学习方法",
            "\uD801\uDC28!", "AI\uD800", "Ordinary story", "")
        val policy = StoryVisibilityPolicy()
        val batches = rules.map(::listOf) + listOf(rules, rules.reversed(), rules.takeLast(4))
        for (batch in batches) {
            policy.config = StoryVisibilityConfig(titleRules = batch)
            for (title in titles) {
                assertEquals(batch.any { it.matches(title) }, policy.shouldHide(story(title = title), StoryType.TOP_STORIES),
                    "$batch: $title")
            }
        }
    }

    @Test
    fun visibilityPolicyNormalizesFiltersAndHidesJobsOutsideJobsFeed() {
        val policy = StoryVisibilityPolicy(
            StoryVisibilityConfig(
                filteredWords = listOf("  Crypto  "),
                filteredDomains = listOf("Example.COM"),
                filteredUsers = setOf(" Spammer "),
                hideJobs = true,
            ),
        )

        assertTrue(policy.shouldHide(story(title = "Crypto news"), StoryType.TOP_STORIES))
        assertTrue(
            policy.shouldHide(
                story(title = "Ordinary story", url = "https://news.example.com/post"),
                StoryType.TOP_STORIES,
            ),
        )
        assertTrue(policy.shouldHide(story(title = "Post", by = "Spammer"), StoryType.TOP_STORIES))
        assertFalse(policy.shouldHide(story(title = "Post", by = "SPAMMER"), StoryType.TOP_STORIES))
        assertFalse(policy.shouldHide(story(title = "Post", by = "spammer"), StoryType.TOP_STORIES))
        assertTrue(policy.shouldHide(story(title = "Hiring", isJob = true), StoryType.TOP_STORIES))
        assertFalse(policy.shouldHide(story(title = "Hiring", isJob = true), StoryType.HN_JOBS))
    }

    @Test
    fun visibilityPolicyOnlyAppliesEnabledFiltersAndPreservesHiringRules() {
        val ordinaryStory = story(
            title = "Crypto news",
            by = "Spammer",
            url = "https://news.example.com/post",
        )

        assertFalse(StoryVisibilityPolicy().shouldHide(ordinaryStory, StoryType.TOP_STORIES))
        assertFalse(
            StoryVisibilityPolicy(
                StoryVisibilityConfig(filteredWords = listOf("unrelated")),
            ).shouldHide(ordinaryStory, StoryType.TOP_STORIES),
        )
        assertFalse(
            StoryVisibilityPolicy(
                StoryVisibilityConfig(filteredDomains = listOf("other.example")),
            ).shouldHide(ordinaryStory, StoryType.TOP_STORIES),
        )
        assertFalse(
            StoryVisibilityPolicy(
                StoryVisibilityConfig(filteredUsers = setOf("someone-else")),
            ).shouldHide(ordinaryStory, StoryType.TOP_STORIES),
        )

        val hiring = story(title = "Hiring", by = "whoishiring")
        val hideJobs = StoryVisibilityPolicy(StoryVisibilityConfig(hideJobs = true))
        assertTrue(hideJobs.shouldHide(hiring, StoryType.TOP_STORIES))
        assertFalse(hideJobs.shouldHide(hiring, StoryType.HN_JOBS))
        assertFalse(hideJobs.shouldHide(story(title = "Hiring", by = "WhoIsHiring"), StoryType.TOP_STORIES))
    }

    @Test
    fun deadStoriesAreHiddenUnlessShowDeadIsEnabled() {
        val dead = story(title = "Killed post").apply { isDead = true }
        val live = story(id = 2, title = "Live post")

        val hiding = StoryVisibilityPolicy()
        assertTrue(hiding.shouldHide(dead, StoryType.TOP_STORIES))
        assertFalse(hiding.shouldHide(live, StoryType.TOP_STORIES))

        val showing = StoryVisibilityPolicy(StoryVisibilityConfig(showDead = true))
        assertFalse(showing.shouldHide(dead, StoryType.TOP_STORIES))
        assertFalse(showing.shouldHide(live, StoryType.TOP_STORIES))
    }

    @Test
    fun deadCommentsFollowCommentSettingsInsteadOfTheStoryDeadFilter() {
        val deadComment = story(title = "Comment by someone").apply {
            isDead = true
            isComment = true
        }
        val policy = StoryVisibilityPolicy()

        assertFalse(policy.shouldHide(deadComment, StoryType.HISTORY))
        assertFalse(policy.shouldHide(deadComment, StoryType.TOP_STORIES))
    }

    @Test
    fun deadStoriesStayInTheUsersSavedLists() {
        val dead = story(title = "Killed post").apply { isDead = true }
        val policy = StoryVisibilityPolicy()

        assertTrue(policy.shouldHide(dead, StoryType.TOP_STORIES))
        assertFalse(policy.shouldHide(dead, StoryType.BOOKMARKS))
        assertFalse(policy.shouldHide(dead, StoryType.FAVORITES))
        assertFalse(policy.shouldHide(dead, StoryType.UPVOTED))
    }

    @Test
    fun showDeadFollowsTheOtherVisibilitySettingsOnUpdate() {
        val dead = story(title = "Killed post").apply { isDead = true }
        val policy = StoryVisibilityPolicy()
        val filters = ContentFilters()

        assertTrue(policy.update(filters, hideJobs = false, showDead = true))
        assertFalse(policy.shouldHide(dead, StoryType.TOP_STORIES))
        assertTrue(policy.update(filters, hideJobs = false, showDead = false))
        assertTrue(policy.shouldHide(dead, StoryType.TOP_STORIES))

        val jobDead = story(title = "Killed hiring post", isJob = true).apply { isDead = true }
        assertTrue(policy.shouldHide(jobDead, StoryType.HN_JOBS))
        assertTrue(policy.update(filters, hideJobs = true, showDead = true))
        assertFalse(policy.shouldHide(jobDead, StoryType.HN_JOBS))
    }

    @Test
    fun aNewGenerationInvalidatesLoadsFromTheOldGeneration() {
        val session = StoryFeedLoadSession(staleLoadMillis = 1_000)
        val firstGeneration = session.beginGeneration()
        val startedAt = session.markStoryStarted(storyId = 1, nowMillis = 10)

        assertTrue(session.isCurrent(firstGeneration))
        assertTrue(session.isCurrentStoryLoad(1, startedAt))

        val nextGeneration = session.beginGeneration()

        assertFalse(session.isCurrent(firstGeneration))
        assertTrue(session.isCurrent(nextGeneration))
        assertFalse(session.isCurrentStoryLoad(1, startedAt))
    }

    @Test
    fun staleStoryLoadsCanBeRetried() {
        val session = StoryFeedLoadSession(staleLoadMillis = 1_000)
        session.beginGeneration()
        session.markStoryStarted(storyId = 7, nowMillis = 1_000)

        assertTrue(session.isStoryInProgress(7, nowMillis = 2_000))
        assertFalse(session.isStoryInProgress(7, nowMillis = 2_001))
        assertFalse(session.isStoryInProgress(7, nowMillis = 2_002))
    }

    @Test
    fun prefetchRangeExpandsPastTheViewportButHonoursPagination() {
        val planner = PreviewPrefetchPlanner(batchSize = 3, visibleThreshold = 4)

        assertEquals(5..11, planner.prefetchRange(20, 8, 5, 7, null))
        assertEquals(5..8, planner.prefetchRange(20, 8, 5, 7, 9))
        assertEquals(0..7, planner.prefetchRange(20, 8, -1, -1, null))
        assertNull(planner.prefetchRange(0, 8, 0, 0, null))
    }

    @Test
    fun prefetchCanCompleteAfterSkippingUnloadedRowsBeforeTheViewport() {
        val planner = PreviewPrefetchPlanner(batchSize = 2, visibleThreshold = 0)
        val stories = (1..10).map { story(id = it, loaded = it >= 9) }
        planner.begin(targetIndex = 9, enabled = true, firstIndex = 8)
        assertEquals(listOf(stories[8]), planner.enqueue(stories[8], stories))
        assertTrue(planner.complete)
        assertEquals(listOf(stories[9]), planner.enqueue(stories[9], stories))
        assertFalse(planner.requestNextBatchSchedule())
    }

    @Test
    fun movingViewportDropsPreviouslyQueuedRows() {
        val planner = PreviewPrefetchPlanner(batchSize = 1, visibleThreshold = 0)
        val stories = (1..6).map { story(id = it, loaded = it == 1) }
        planner.begin(5, enabled = true)
        planner.enqueue(stories[0], stories)
        assertTrue(planner.requestNextBatchSchedule())
        stories[1].loaded = true
        planner.enqueue(stories[1], stories)
        planner.begin(5, enabled = true, firstIndex = 4)
        stories[4].loaded = true
        planner.enqueue(stories[4], stories)
        planner.startNextBatch()
        assertEquals(listOf(stories[4]), planner.drain(stories))
    }

    @Test
    fun prefetchPlannerBatchesLoadedStoriesInDisplayOrder() {
        val planner = PreviewPrefetchPlanner(batchSize = 2, visibleThreshold = 4)
        val stories = listOf(
            story(id = 1, loaded = true),
            story(id = 2),
            story(id = 3),
        )
        planner.begin(targetIndex = 2, enabled = true)

        assertEquals(listOf(stories[0]), planner.enqueue(stories[0], stories))
        stories[1].loaded = true
        assertEquals(listOf(stories[1]), planner.enqueue(stories[1], stories))
        assertTrue(planner.requestNextBatchSchedule())
        stories[2].loaded = true
        assertEquals(emptyList(), planner.enqueue(stories[2], stories))

        planner.startNextBatch()

        assertEquals(listOf(stories[2]), planner.drain(stories))
        assertTrue(planner.complete)
    }

    @Test
    fun prefetchPlannerDrainsAQueuedBatchInDisplayOrderAndDropsMissingRows() {
        val planner = PreviewPrefetchPlanner(batchSize = 1, visibleThreshold = 4)
        val stories = listOf(
            story(id = 1, loaded = true),
            story(id = 2),
            story(id = 3),
            story(id = 4),
        )
        planner.begin(targetIndex = stories.lastIndex, enabled = true)
        assertEquals(listOf(stories[0]), planner.enqueue(stories[0], stories))
        assertTrue(planner.requestNextBatchSchedule())

        stories.drop(1).forEach { it.loaded = true }
        assertEquals(emptyList(), planner.enqueue(stories[3], stories))
        assertEquals(emptyList(), planner.enqueue(stories[1], stories))
        assertEquals(emptyList(), planner.enqueue(stories[2], stories))

        planner.startNextBatch()
        assertEquals(listOf(stories[1]), planner.drain(stories))
        assertTrue(planner.requestNextBatchSchedule())
        planner.startNextBatch()
        assertEquals(
            listOf(stories[2]),
            planner.drain(listOf(stories[0], stories[2])),
        )
        assertTrue(planner.requestNextBatchSchedule())
        planner.startNextBatch()
        assertEquals(emptyList(), planner.drain(listOf(stories[0], stories[2])))
        assertTrue(planner.complete)
    }

    @Test
    fun prefetchPlannerKeepsPositiveIdsUniqueButAllowsRepeatedZeroIdRows() {
        val planner = PreviewPrefetchPlanner(batchSize = 1, visibleThreshold = 4)
        val gate = story(id = 1, loaded = true)
        val positive = story(id = 2)
        val zeroId = story(id = 0)
        val stories = listOf(gate, positive, zeroId)
        planner.begin(targetIndex = stories.lastIndex, enabled = true)
        assertEquals(listOf(gate), planner.enqueue(gate, stories))
        assertTrue(planner.requestNextBatchSchedule())

        positive.loaded = true
        zeroId.loaded = true
        assertEquals(emptyList(), planner.enqueue(positive, stories))
        assertEquals(emptyList(), planner.enqueue(positive, stories))
        assertEquals(emptyList(), planner.enqueue(zeroId, stories))
        assertEquals(emptyList(), planner.enqueue(zeroId, stories))

        planner.startNextBatch()
        assertEquals(listOf(positive), planner.drain(stories))
        assertTrue(planner.requestNextBatchSchedule())
        planner.startNextBatch()
        assertEquals(listOf(zeroId), planner.drain(stories))
        assertTrue(planner.requestNextBatchSchedule())
        planner.startNextBatch()
        assertEquals(listOf(zeroId), planner.drain(stories))
        assertTrue(planner.complete)
    }

    private fun story(
        id: Int = 1,
        title: String = "Story",
        by: String? = null,
        url: String? = null,
        isJob: Boolean = false,
        loaded: Boolean = false,
        isDead: Boolean = false,
    ) = Story(title, id, loaded, false).also {
        it.by = by
        it.url = url
        it.isJob = isJob
        it.isDead = isDead
    }
}
