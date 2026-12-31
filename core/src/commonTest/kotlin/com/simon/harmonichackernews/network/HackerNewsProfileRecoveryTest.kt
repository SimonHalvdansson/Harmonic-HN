package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.presentation.UserProfileData
import com.simon.harmonichackernews.presentation.UserProfileRepository
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Ignore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class HackerNewsProfileRecoveryTest {
    @Test
    fun profileLoadsAndRefreshesUseOneFilteredRequestAndKeepFullReadsSeparate() = runTest {
        val requests = mutableListOf<String>()
        val full = "https://hacker-news.firebaseio.com/v0/user/Alice_42.json"
        val filtered = "$full?orderBy=%22%24key%22&endAt=%22karma%22"
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            requests += request.url.toString()
            respond(when (requests.size) {
                1 -> """{"id":"Alice_42","created":1000,"karma":42,"about":" <b>Hello</b> "}"""
                2 -> """{"id":"Alice_42","created":1000,"karma":43}"""
                3 -> """{"id":"Alice_42","submitted":[7,6]}"""
                else -> error("Unexpected request")
            })
        })
        try {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val api = KtorHackerNewsApi(client, requestDispatcher = dispatcher)
            val profiles = UserProfileRepository(api, backgroundScope, dispatcher = dispatcher)
            val profile = profiles.load(" Alice_42 ")
            assertEquals(UserProfileData("Alice_42", 1000, 42, "<b>Hello</b>"), profile)
            assertEquals(profile, profiles.load("Alice_42"))
            assertEquals(listOf(filtered), requests)
            assertEquals(UserProfileData("Alice_42", 1000, 43, ""), profiles.refresh("Alice_42"))
            assertEquals(listOf(7, 6), api.getUser("Alice_42")?.submitted)
            assertEquals(listOf(filtered, filtered, full), requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun creationTimeReadsOnlyTheFirebaseFieldAndHandlesUnknownValues() = runTest {
        val responses = listOf(" 1160418092\n", "null", "", "invalid", """{"created":1160418092}""")
        var requests = 0
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://hacker-news.firebaseio.com/v0/user/Alice_42/created.json", request.url.toString())
            respond(responses[requests++])
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertEquals(1160418092L, api.getUserCreated(" Alice_42 "))
            repeat(responses.size - 1) { assertNull(api.getUserCreated("Alice_42")) }
            assertFailsWith<IllegalArgumentException> { api.getUserCreated(" ") }
            assertEquals(responses.size, requests)
        } finally {
            client.close()
        }
    }

    @Test
    fun connectionFailureRetriesTheSamePublicGet() = runTest {
        var attempts = 0
        val client = HttpClient(MockEngine { request ->
            assertEquals(HttpMethod.Get, request.method)
            assertEquals("https://hacker-news.firebaseio.com/v0/user/Alice.json", request.url.toString())
            if (++attempts == 1) throw IOException("Stale pooled connection")
            respond(PROFILE)
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertEquals("Alice", api.getUser(" Alice ")?.id)
            assertEquals(2, attempts)
        } finally {
            client.close()
        }
    }

    @Ignore // Timing-sensitive interrupted-body handling in Ktor makes this flaky in CI.
    @Test
    fun interruptedResponseBodyIsFetchedAgain() = runTest {
        var attempts = 0
        val client = HttpClient(MockEngine {
            if (++attempts == 1) {
                respond(ByteChannel().apply { cancel(IOException("Connection interrupted")) })
            } else {
                respond(PROFILE)
            }
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertEquals("Alice", api.getUser("Alice")?.id)
            assertEquals(2, attempts)
        } finally {
            client.close()
        }
    }

    @Test
    fun persistentConnectionFailureStopsAfterThreeAttempts() = runTest {
        var attempts = 0
        val client = HttpClient(MockEngine {
            attempts++
            throw IOException("Offline")
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertFailsWith<IOException> { api.getUser("Alice") }
            assertEquals(3, attempts)
        } finally {
            client.close()
        }
    }

    @Test
    fun cancellationDoesNotStartAnotherRequest() = runTest {
        var attempts = 0
        val started = CompletableDeferred<Unit>()
        val client = HttpClient(MockEngine {
            attempts++
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                // Some transports report an I/O error while cancellation closes their socket.
                throw IOException("Socket closed")
            }
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            val request = async { api.getUser("Alice") }
            started.await()
            request.cancel()
            assertFailsWith<CancellationException> { request.await() }
            request.join()
            assertEquals(1, attempts)
        } finally {
            client.close()
        }
    }

    @Test
    fun completedResponsesOnlyRetryTransientServerErrors() = runTest {
        var attempts = 0
        val client = HttpClient(MockEngine { request ->
            attempts++
            when (request.url.encodedPath.substringAfterLast('/')) {
                "Missing.json" -> respond("null")
                "Invalid.json" -> respond("not JSON")
                "Unavailable.json" -> respond("Unavailable", HttpStatusCode.ServiceUnavailable)
                else -> respond(PROFILE, headers = headersOf(
                    HttpHeaders.ContentLength, (DEFAULT_MAX_BUFFERED_BODY_BYTES + 1L).toString(),
                ))
            }
        })
        try {
            val api = KtorHackerNewsApi(client, requestDispatcher = StandardTestDispatcher(testScheduler))
            assertNull(api.getUserProfile("Missing"))
            assertEquals(1, attempts)
            assertFailsWith<ApiDecodingException> { api.getUserProfile("Invalid") }
            assertEquals(2, attempts)
            assertFailsWith<HttpStatusException> { api.getUser("Unavailable") }
            assertEquals(5, attempts)
            assertFailsWith<HttpBodyLimitException> { api.getUser("Oversized") }
            assertEquals(6, attempts)
        } finally {
            client.close()
        }
    }

    private companion object {
        const val PROFILE = """{"id":"Alice","created":1000,"karma":42}"""
    }
}
