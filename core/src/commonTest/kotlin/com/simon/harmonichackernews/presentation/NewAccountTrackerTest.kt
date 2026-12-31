package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.data.AccountCreationCache
import com.simon.harmonichackernews.data.CommentPresentationSnapshot
import com.simon.harmonichackernews.data.CommentSnapshot
import com.simon.harmonichackernews.data.InMemoryStoryCacheFileStore
import com.simon.harmonichackernews.network.HackerNewsApi
import com.simon.harmonichackernews.network.dto.HackerNewsItemDto
import com.simon.harmonichackernews.network.dto.HackerNewsUserDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NewAccountTrackerTest {
    @Test
    fun scrollingSkipsIneligibleAuthorsEvenOnACacheHit() = runTest {
        val now = 1_800_000_000
        val tracker = NewAccountTracker(loader = { profile(it, now.toLong()) }, nowMillis = { now * 1_000L })
        assertEquals(true, tracker.resolve("alice"))
        fun author(time: Int, own: Boolean = false, enabled: Boolean = true) = tracker.authorForBadge(
            PortableCommentItem(CommentSnapshot(1, "alice", createdAtEpochSeconds = time), CommentPresentationSnapshot()),
            accountUser = if (own) "alice" else null,
            enabled = enabled,
        )
        val cutoff = now - NewAccountPolicy.WINDOW_SECONDS.toInt()
        assertNull(author(cutoff - 1))
        assertNull(author(cutoff))
        assertEquals("alice", author(cutoff + 1))
        assertEquals("alice", author(0))
        assertNull(author(now, own = true))
        assertNull(author(now, enabled = false))
    }

    @Test
    fun policyUsesTheTwoWeekWindowExclusively() {
        val now = 1_800_000_000_000L
        val window = NewAccountPolicy.WINDOW_SECONDS * 1_000L
        assertTrue(NewAccountPolicy.isNewAccount((now - window + 1_000L) / 1_000L, now))
        assertFalse(NewAccountPolicy.isNewAccount((now - window) / 1_000L, now), "exactly 14 days is not new")
        assertFalse(NewAccountPolicy.isNewAccount((now - window - 1_000L) / 1_000L, now))
        assertFalse(NewAccountPolicy.isNewAccount(0L, now), "missing timestamps never badge")
        assertFalse(NewAccountPolicy.isNewAccount(-5L, now))
        assertFalse(NewAccountPolicy.isNewAccount(Long.MAX_VALUE, now))
        assertFalse(NewAccountPolicy.isNewAccount((now + 60_000L) / 1_000L, now), "future timestamps never badge")
        assertFalse(NewAccountPolicy.isNewAccount(now / 1_000L, 0L))
    }

    @Test
    fun verdictsAreCachedPerUsernameAndCase() = runTest {
        var now = 1_000_000L
        val created = now / 1_000L
        val requests = mutableListOf<String>()
        val tracker = NewAccountTracker(
            loader = { name ->
                requests += name
                profile(name, created)
            },
            nowMillis = { now },
        )
        assertNull(tracker.cached("alice"))
        assertTrue(tracker.resolve("alice") == true)
        assertTrue(tracker.resolve(" alice ") == true)
        assertEquals(listOf("alice"), requests)
        assertEquals(true, tracker.cached("alice"))

        now += NewAccountPolicy.WINDOW_SECONDS * 1_000L
        assertFalse(tracker.resolve("Alice") == true)
        assertEquals(listOf("alice", "Alice"), requests)
        assertEquals(false, tracker.cached("Alice"))
        // The retained creation time ages out of the window without another request.
        assertTrue(tracker.resolve("alice") == false)
        assertEquals(listOf("alice", "Alice"), requests)
    }

    @Test
    fun restartOfflineRestoresCreationTimesAndRechecksAgeWithoutNetworkOrBudget() = runTest {
        val files = InMemoryStoryCacheFileStore()
        var now = 1_800_000_000_000L
        val created = now / 1_000L
        val online = NewAccountTracker(
            loader = object : UserProfileLoader {
                override fun cached(username: String) =
                    if (username == "Alice") profile(username, created) else null

                override suspend fun load(username: String) =
                    profile(username, if (username == "alice") 1L else created)
            },
            nowMillis = { now },
            creationCache = AccountCreationCache(files),
        )
        assertEquals(true, online.resolve("Alice"))
        assertEquals(false, online.resolve("alice"))
        assertEquals(true, online.resolve("new_user"))

        var attempts = 0
        fun restart() = NewAccountTracker(
            loader = { attempts++; null },
            nowMillis = { now },
            creationCache = AccountCreationCache(files),
            isOnline = { false },
        )
        val offline = restart()
        assertEquals(true, offline.resolve(" Alice "))
        assertEquals(false, offline.resolve("alice"))
        assertEquals(true, offline.resolve("new_user"))
        assertNull(offline.resolve("unknown"))
        assertEquals(0, attempts)
        now += NewAccountPolicy.WINDOW_SECONDS * 1_000L
        assertEquals(false, restart().resolve("new_user"))
    }

    @Test
    fun failedAndInvalidLookupsDoNotSurviveRestartOrConsumeBudgetOnCacheHits() = runTest {
        val files = InMemoryStoryCacheFileStore()
        val tracker = NewAccountTracker(
            loader = { name ->
                when (name) {
                    "failed" -> null
                    "future" -> profile(name, 2_001L)
                    "missing" -> profile(name, 0L)
                    else -> profile(name, 1_999L)
                }
            },
            nowMillis = { 2_000_000L },
            creationCache = AccountCreationCache(files),
        )
        for (name in listOf("failed", "future", "missing")) assertNull(tracker.resolve(name))
        assertEquals(true, tracker.resolve("known"))
        val requests = mutableListOf<String>()
        val restarted = NewAccountTracker(
            loader = { requests += it; profile(it, 1_999L) },
            nowMillis = { 2_000_000L },
            creationCache = AccountCreationCache(files),
            maxLookups = 3,
        )
        for (name in listOf("known", "failed", "future", "missing")) assertEquals(true, restarted.resolve(name))
        assertEquals(listOf("failed", "future", "missing"), requests)
    }

    @Test
    fun concurrentRowsShareOneLookupAndCapParallelism() = runTest {
        var inFlight = 0
        var peak = 0
        var requests = 0
        val tracker = NewAccountTracker(
            loader = {
                requests++
                inFlight++
                peak = maxOf(peak, inFlight)
                try {
                    kotlinx.coroutines.delay(10)
                    profile(it, 1_000L)
                } finally {
                    inFlight--
                }
            },
            nowMillis = { 2_000_000L },
            maxConcurrentLookups = 2,
        )
        val rows = listOf("a", "a", "a", "b", "c", "d").map { async { tracker.resolve(it) } }
        val verdicts = rows.awaitAll()
        assertTrue(verdicts.all { it == true })
        assertEquals(4, requests, "three calls for the same author share one request")
        assertEquals(2, peak)
    }

    @Test
    fun failuresStayQuietForTheRetryWindowAndThenRetry() = runTest {
        var now = 1_000_000L
        var requests = 0
        var offline = true
        val tracker = NewAccountTracker(
            loader = {
                requests++
                if (offline) error("Offline") else profile(it, now / 1_000L)
            },
            nowMillis = { now },
            failureRetryMillis = 60_000L,
        )
        assertNull(tracker.resolve("alice"), "offline rows stay plain")
        assertNull(tracker.resolve("alice"))
        assertNull(tracker.resolve("alice"))
        assertEquals(1, requests)
        assertNull(tracker.cached("alice"))

        offline = false
        now += 60_001L
        assertEquals(true, tracker.resolve("alice"))
        assertEquals(2, requests)
    }

    @Test
    fun cacheAndLookupBudgetAreBounded() = runTest {
        var requests = 0
        val tracker = NewAccountTracker(
            loader = { requests++; profile(it, 1_000L) },
            nowMillis = { 2_000_000L },
            maxEntries = 2,
            maxLookups = 3,
        )
        assertTrue(tracker.resolve("a") == true)
        assertTrue(tracker.resolve("b") == true)
        assertTrue(tracker.resolve("c") == true)
        assertNull(tracker.resolve("d"), "the request budget is exhausted")
        assertEquals(3, requests)
        assertNull(tracker.cached("a"), "the oldest verdict is evicted")
        assertTrue(tracker.resolve("c") == true)
        assertEquals(3, requests)
    }

    @Test
    fun blankUsernamesNeverReachTheNetwork() = runTest {
        var requests = 0
        val tracker = NewAccountTracker(
            loader = { requests++; profile(it, 1_000L) },
            nowMillis = { 2_000_000L },
        )
        assertNull(tracker.resolve(""))
        assertNull(tracker.resolve("   "))
        assertEquals(0, requests)
    }

    @Test
    fun anAlreadyCachedProfileAnswersWithoutNetworkOrBudget() = runTest {
        var loads = 0
        val tracker = NewAccountTracker(
            loader = object : UserProfileLoader {
                override suspend fun load(username: String): UserProfileData? {
                    loads++
                    return null
                }

                override fun cached(username: String) =
                    if (username == "bob") profile("bob", 1_000L) else null
            },
            nowMillis = { 1_500_000L },
        )

        assertTrue(tracker.resolve("bob") == true)
        assertEquals(0, loads)
    }

    @Test
    fun aCancelledLookupDoesNotPoisonTheAuthorForLaterLookups() = runTest {
        var loads = 0
        val gate = CompletableDeferred<UserProfileData?>()
        val tracker = NewAccountTracker(
            loader = { name ->
                loads++
                if (loads == 1) gate.await() else profile(name, 1_000L)
            },
            nowMillis = { 1_500_000L },
        )

        val job = launch { tracker.resolve("alice") }
        runCurrent()
        job.cancelAndJoin()

        assertNull(tracker.cached("alice"))
        assertTrue(tracker.resolve("alice") == true)
        assertEquals(2, loads)
    }

    @Test
    fun creationTimeLookupsNeverDownloadTheFullProfile() = runTest {
        var fullProfiles = 0
        var creationTimes = 0
        val api = object : HackerNewsApi {
            override suspend fun getItem(id: Int): HackerNewsItemDto? = null
            override suspend fun getUser(username: String): HackerNewsUserDto? {
                fullProfiles++
                return HackerNewsUserDto(id = username)
            }
            override suspend fun getUserCreated(username: String): Long? {
                creationTimes++
                return 1_234L
            }
            override suspend fun getMaxItemId(): Int = 0
            override suspend fun getStoryIds(type: StoryType): List<Int> = emptyList()
        }
        val profiles = object : UserProfileLoader {
            override suspend fun load(username: String): UserProfileData? = null
            override fun cached(username: String) = profile("bob", 5_678L).takeIf { username == "bob" }
        }
        val loader = NewAccountCreationTimeLoader(api, profiles)

        assertEquals(5_678L, loader.cached("bob")?.created)
        assertEquals(1_234L, loader.load("alice")?.created)
        assertEquals(0, fullProfiles)
        assertEquals(1, creationTimes)
    }

    private fun profile(name: String, created: Long) = UserProfileData(
        id = name,
        created = created,
        karma = 1,
        about = "",
        hasSubmissions = false,
    )
}
