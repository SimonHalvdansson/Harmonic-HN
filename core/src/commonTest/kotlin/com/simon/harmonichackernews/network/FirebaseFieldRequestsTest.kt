package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.data.Comment
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class FirebaseFieldRequestsTest {
    private val base = "https://hacker-news.firebaseio.com/v0"
    private val submitted = "$base/user/Alice_42/submitted.json?orderBy=%22%24key%22&limitToFirst="

    @Test
    fun allScanModesUseTheConfiguredPrefixWithoutRequestingIdentityAgain() = runTest {
        val requests = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            requests += request.url.toString()
            respond(when (requests.last()) {
                "$base/user/Alice_42/id.json" -> "\"Alice_42\""
                "$base/maxitem.json" -> "90"
                "${submitted}1" -> "[7,6]"
                "$base/item/7.json" -> """{"id":7,"type":"story","kids":[101]}"""
                "$base/item/101.json" -> """{"id":101,"type":"comment","by":"other","text":"Hello"}"""
                else -> error(request.url)
            })
        })
        try {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val api = KtorHackerNewsApi(client, requestDispatcher = dispatcher)
            val scanner = DefaultReplyScanner(api, maxSubmissionsPerCheck = 1, dispatcher = dispatcher)
            assertEquals(ReplySubscriptionBaseline("Alice_42", 90), scanner.initialize(" Alice_42 "))
            assertEquals(listOf("$base/user/Alice_42/id.json", "$base/maxitem.json"), requests)
            requests.clear()
            assertEquals(90, scanner.scan("Alice_42", 0).lastSeenItemId)
            assertEquals(listOf("$base/maxitem.json"), requests)
            requests.clear()
            val items = listOf("$base/item/7.json", "$base/item/101.json")
            assertEquals(101, scanner.scan(" Alice_42 ", 80).lastSeenItemId)
            assertEquals(listOf("$base/maxitem.json", "${submitted}1") + items, requests)
            requests.clear()
            assertEquals(101, scanner.findLatestReply("Alice_42").reply?.id)
            assertEquals(listOf("${submitted}1") + items, requests)
            requests.clear()
            assertEquals(101, scanner.recentReplies("Alice_42").replies.single().id)
            assertEquals(listOf("${submitted}1", "$base/maxitem.json") + items, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun nullSubmissionsNeedAnExactIdentityBeforeAdvancingTheCheckpoint() = runTest {
        var identity = "null"
        var submissions = "null"
        var checks = 0
        val client = HttpClient(MockEngine { request ->
            respond(when (request.url.toString()) {
                "$base/user/Alice_42/id.json" -> identity.also { checks++ }
                "$base/maxitem.json" -> "90"
                "${submitted}1000" -> submissions
                else -> error(request.url)
            })
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            val scanner = DefaultReplyScanner(api)
            assertEquals(ReplyScanResult(emptyList(), 80, false), scanner.scan("Alice_42", 80))
            assertFalse(scanner.recentReplies("Alice_42").userFound)
            identity = "\"alice_42\""
            assertNull(scanner.initialize("Alice_42"))
            assertFalse(scanner.findLatestReply("Alice_42").userFound)
            identity = "\"Alice_42\""
            assertEquals(ReplyScanResult(emptyList(), 90), scanner.scan("Alice_42", 80))
            assertEquals(5, checks)
            assertEquals(emptyList(), api.getSubmittedIds("Alice_42", 0))
            assertEquals(6, checks)
            submissions = "[]"
            assertEquals(LatestReplyResult(null, true), scanner.findLatestReply("Alice_42"))
            assertEquals(6, checks)
            submissions = "{"
            assertFailsWith<ApiDecodingException> { scanner.scan("Alice_42", 80) }
            assertEquals(6, checks)
        } finally {
            client.close()
        }
    }

    @Test
    fun transientSubmissionErrorsRetryAndCancellationStopsTheRead() = runTest {
        var attempts = 0
        val pending = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine { request ->
            assertEquals("${submitted}3", request.url.toString())
            when (++attempts) {
                1 -> respond("Unavailable", HttpStatusCode.ServiceUnavailable)
                2 -> respond("[44,12,30]")
                else -> {
                    pending.complete(Unit)
                    awaitCancellation()
                }
            }
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertEquals(listOf(44, 12, 30), api.getSubmittedIds("Alice_42", 3))
            val scan = async { DefaultReplyScanner(api, maxSubmissionsPerCheck = 3).findLatestReply("Alice_42") }
            pending.await()
            scan.cancelAndJoin()
            assertTrue(scan.isCancelled)
            assertEquals(3, attempts)
        } finally {
            client.close()
        }
    }

    @Test
    fun discoveryReadsOnlyPartsAndKeepsTheReturnedOrder() = runTest {
        val responses = listOf("[9,7]", "null", "[]", "[9,0]", "[9,9]", "{}")
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            assertEquals("$base/item/42/parts.json", request.url.toString())
            respond(responses[requests++])
        })
        try {
            val repository = PollOptionsRepository(KtorHackerNewsApi(client))
            assertContentEquals(intArrayOf(9, 7), repository.findOptionIds(42))
            repeat(4) { assertTrue(repository.findOptionIds(42).isEmpty()) }
            assertFailsWith<ApiDecodingException> { repository.findOptionIds(42) }
            assertEquals(responses.size, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun rankingUsesKidsOnlyWhenNeededAndOfficialFallbackStillGetsTheStory() = runTest {
        var ranking = "[2,1]"
        var rankRequests = 0
        var fullRequests = 0
        var fallback = false
        val client = HttpClient(MockEngine { request ->
            when (request.url.toString()) {
                "https://hn.algolia.com/api/v1/items/42" -> if (fallback) respond("", HttpStatusCode.NotFound)
                    else respond("""{"id":42,"children":[{"id":1,"text":"A"},{"id":2,"text":"B"}]}""")
                "$base/item/42/kids.json" -> respond(ranking.also { rankRequests++ })
                "$base/item/42.json" -> {
                    fullRequests++
                    respond("""{"id":42,"by":"alice","title":"Official","parts":[9,7]}""")
                }
                else -> error(request.url)
            }
        })
        try {
            val repository = CommentThreadRepository(
                KtorAlgoliaRepository(client), DefaultHackerNewsRepository(KtorHackerNewsApi(client)),
            )
            suspend fun order(seed: List<Int>, refresh: Boolean = false) = assertIs<CommentThreadLoadResult.Algolia>(
                repository.load(42, true, topLevelCommentIds = seed, refreshTopLevelOrder = refresh),
            ).parsed.comments.map(Comment::id)
            assertEquals(listOf(1, 2), order(listOf(1, 2)))
            assertEquals(0, rankRequests)
            assertEquals(listOf(2, 1), order(emptyList()))
            ranking = "null"
            assertEquals(listOf(1, 2), order(emptyList()))
            ranking = "invalid"
            assertEquals(listOf(2, 1), order(listOf(2, 1), refresh = true))
            assertEquals(3, rankRequests)
            assertEquals(0, fullRequests)
            fallback = true
            val result = assertIs<CommentThreadLoadResult.Official>(
                repository.load(42, true, topLevelCommentIds = listOf(1)),
            )
            assertTrue(result.usedAsFallback)
            assertEquals("Official", result.story.title)
            assertContentEquals(intArrayOf(9, 7), result.story.pollOptionIds)
            assertEquals(1, fullRequests)
            assertEquals(3, rankRequests)
        } finally {
            client.close()
        }
    }
}
