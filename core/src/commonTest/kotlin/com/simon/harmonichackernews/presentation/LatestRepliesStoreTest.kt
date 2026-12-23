package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.network.LatestCommentReply
import com.simon.harmonichackernews.network.LatestCommentsPage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LatestRepliesStoreTest {
    @Test
    fun firstPageMapsFlatRepliesIntoPortableItems() = runBlocking {
        val store = LatestRepliesStore { page ->
            assertEquals(1, page)
            LatestCommentsPage(listOf(reply(11, "alice", parent = 10, time = 300), reply(12, null, 0, 200)), nextPage = 2)
        }

        store.loadInitial()

        val state = store.state.value
        assertEquals(listOf(11, 12), state.replies.map { it.id })
        assertEquals("alice", state.replies.first().by)
        assertEquals(10, state.replies.first().comment.parent)
        assertEquals(300, state.replies.first().comment.time)
        assertTrue(state.replies.first().comment.expanded)
        assertEquals(0, state.replies.first().comment.depth)
        assertEquals(0, state.replies.first().comment.sortOrder)
        assertEquals(1, state.loadedPages)
        assertTrue(state.canLoadMore)
        assertFalse(state.failed)
    }

    @Test
    fun laterPagesAppendWithoutDuplicatingShiftedRows() = runBlocking {
        val pages = mapOf(
            1 to LatestCommentsPage(listOf(reply(11), reply(12)), nextPage = 2),
            2 to LatestCommentsPage(listOf(reply(12), reply(13)), nextPage = null),
        )
        val store = LatestRepliesStore { pages.getValue(it) }

        store.loadInitial()
        store.loadMore()

        val state = store.state.value
        assertEquals(listOf(11, 12, 13), state.replies.map { it.id })
        assertEquals(2, state.loadedPages)
        assertTrue(state.endReached)
        assertFalse(state.canLoadMore)
    }

    @Test
    fun blockedAuthorsAreOmittedFromEveryPage() = runBlocking {
        val pages = mapOf(
            1 to LatestCommentsPage(listOf(reply(11, "blocked"), reply(12, "reader")), nextPage = 2),
            2 to LatestCommentsPage(listOf(reply(13, "blocked")), nextPage = null),
        )
        val store = LatestRepliesStore(
            loadPage = { pages.getValue(it) },
            blockedAuthors = setOf("blocked"),
        )

        store.loadInitial()
        store.loadMore()

        assertEquals(listOf(12), store.state.value.replies.map { it.id })
        assertTrue(store.state.value.endReached)
    }

    @Test
    fun failureKeepsExistingRepliesAndRetryResumesPaging() = runBlocking {
        var fail = true
        val store = LatestRepliesStore { page ->
            if (page == 2 && fail) error("offline")
            if (page == 1) LatestCommentsPage(listOf(reply(11)), nextPage = 2)
            else LatestCommentsPage(listOf(reply(12)), nextPage = null)
        }

        store.loadInitial()
        store.loadMore()

        var state = store.state.value
        assertEquals(listOf(11), state.replies.map { it.id })
        assertTrue(state.failed)
        assertFalse(state.loadingMore)
        assertTrue(state.canLoadMore)

        fail = false
        store.retry()

        state = store.state.value
        assertEquals(listOf(11, 12), state.replies.map { it.id })
        assertFalse(state.failed)
        assertTrue(state.endReached)
    }

    @Test
    fun emptyPageStopsPagingAndResetDropsStaleResponses() = runBlocking {
        val gate = CompletableDeferred<LatestCommentsPage>()
        val store = LatestRepliesStore { gate.await() }
        val pending = async { store.loadInitial() }
        yield()

        store.reset()
        gate.complete(LatestCommentsPage(listOf(reply(11)), nextPage = 2))
        pending.await()

        assertEquals(emptyList(), store.state.value.replies)
        assertFalse(store.state.value.loading)

        val empty = LatestRepliesStore { LatestCommentsPage(emptyList(), nextPage = 2) }
        empty.loadInitial()
        assertTrue(empty.state.value.isEmpty)
        assertTrue(empty.state.value.endReached)
        assertFalse(empty.state.value.canLoadMore)
    }

    private fun reply(
        id: Int,
        author: String? = "reader",
        parent: Int = 0,
        time: Int = 100,
    ) = LatestCommentReply(
        id = id,
        author = author,
        parentId = parent,
        createdAtEpochSeconds = time,
        html = "<p>comment $id</p>",
        storyId = 42,
        storyTitle = "Example story",
    )
}
