package com.simon.harmonichackernews.data

import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.platform.DRAFT_LIFETIME_MILLIS
import com.simon.harmonichackernews.platform.DraftFieldValue
import com.simon.harmonichackernews.platform.EditorDraft
import com.simon.harmonichackernews.platform.EditorDraftField
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.platform.EditorDraftStorage
import com.simon.harmonichackernews.platform.InMemoryEditorDraftStorage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BufferedEditorDraftStorageTest {
    private val reply = EditorDestination(EditorType.COMMENT_REPLY, 42)
    private val key = EditorDraftKey("alice", reply)
    private val disk = InMemoryEditorDraftStorage()
    private var writes = 0
    private var writable = true
    private var time = 1L
    private val files = object : EditorDraftStorage by disk {
        override fun write(key: EditorDraftKey, draft: EditorDraft?) {
            check(writable)
            writes++
            disk.write(key, draft)
        }
    }

    private fun TestScope.storage() = BufferedEditorDraftStorage(
        files, backgroundScope, { time }, StandardTestDispatcher(testScheduler),
    )

    private fun fields(text: String, start: Int = 0) =
        mapOf(EditorDraftField.COMMENT to DraftFieldValue(text, start, 0))

    @Test
    fun coalescesTypingAndFlushesSelectionOnReleaseWithoutRefreshingReads() = runTest {
        val storage = storage()
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        buffer.stage(fields("a"))
        buffer.stage(fields("ab"))
        advanceTimeBy(499)
        assertEquals(0, writes)
        advanceTimeBy(2)
        assertEquals(1, writes)
        time++
        buffer.stage(fields("ab", 1))
        buffer.release()
        runCurrent()
        assertEquals(2, writes)
        assertNull(storage.active(key))
        time++
        val restored = storage.acquire(key)
        restored.awaitRestored()
        assertEquals(EditorDraft(2, fields("ab", 1)), restored.draft)
        restored.stage(fields("ab", 1))
        restored.release()
        runCurrent()
        assertEquals(2, writes)
    }

    @Test
    fun editsDuringAWriteStillCoalesceButDeletionDoesNotWait() = runTest {
        val buffer = storage().acquire(key)
        buffer.awaitRestored()
        buffer.stage(fields("first"))
        buffer.flush()
        // Queue a UI edit after the writer captures its snapshot, before disk dispatch returns.
        backgroundScope.launch { buffer.stage(fields("second")) }
        runCurrent()
        assertEquals(1, writes)
        assertEquals(fields("first"), disk.read(key)?.fields)
        buffer.stage(fields("third"))
        advanceTimeBy(501)
        assertEquals(2, writes)
        assertEquals(fields("third"), disk.read(key)?.fields)
        buffer.stage(fields("fourth"))
        buffer.flush()
        backgroundScope.launch { buffer.discard() }
        runCurrent()
        assertNull(disk.read(key))
        buffer.release()
    }

    @Test
    fun scopesByAuthorTypeAndParentButNotRecipientOrPostId() = runTest {
        val keys = listOf(
            key,
            EditorDraftKey(null, reply),
            EditorDraftKey("bob", reply),
            EditorDraftKey("alice", reply.copy(itemId = 43)),
            EditorDraftKey("alice", reply.copy(type = EditorType.TOP_LEVEL_COMMENT)),
            EditorDraftKey("alice", EditorDestination()),
        )
        val storage = storage()
        keys.forEachIndexed { index, target ->
            val buffer = storage.acquire(target)
            buffer.awaitRestored()
            assertNull(buffer.draft)
            buffer.stage(fields("draft $index"))
            buffer.release()
        }
        runCurrent()
        keys.forEachIndexed { index, target -> assertEquals(fields("draft $index"), disk.read(target)?.fields) }
        assertEquals(key, EditorDraftKey("alice", reply.copy(userName = "different")))
        assertEquals(keys.last(), EditorDraftKey("alice", EditorDestination(itemId = 99)))
    }

    @Test
    fun clearingOrDiscardingWinsOverQueuedAndInFlightSaves() = runTest {
        val storage = storage()
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        buffer.stage(fields("queued"))
        buffer.discard()
        advanceTimeBy(600)
        assertNull(disk.read(key))
        buffer.stage(fields("in flight"))
        buffer.flush()
        buffer.stage(fields(""))
        buffer.release()
        val reopened = storage.acquire(key)
        assertSame(buffer, reopened)
        assertNull(reopened.draft)
        assertTrue(reopened.awaitPersisted())
        assertNull(disk.read(key))
        reopened.release()
    }

    @Test
    fun failedSubmissionAndLateSuccessPreserveNewerEditsButSuccessfulRetryDeletes() = runTest {
        val storage = storage()
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        buffer.stage(fields("original"))
        val failure = buffer.submission()
        buffer.release()
        assertTrue(failure.finish(success = false))
        runCurrent()
        assertEquals(fields("original"), disk.read(key)?.fields)
        val reopened = storage.acquire(key)
        reopened.awaitRestored()
        val late = reopened.submission()
        reopened.release()
        val editing = storage.acquire(key)
        editing.stage(fields("new"))
        assertFalse(late.finish(success = true))
        assertTrue(editing.awaitPersisted())
        assertEquals(fields("new"), disk.read(key)?.fields)
        val retry = editing.submission()
        editing.stage(fields("new", 2))
        assertTrue(retry.finish(success = true))
        assertFalse(retry.finish(success = true))
        assertTrue(editing.awaitPersisted())
        assertNull(disk.read(key))
        editing.release()
    }

    @Test
    fun expiresAtSevenDaysEvenWithoutStartupSweep() = runTest {
        disk.write(key, EditorDraft(time, fields("abandoned")))
        val storage = storage()
        time += DRAFT_LIFETIME_MILLIS - 1
        val before = storage.acquire(key)
        before.awaitRestored()
        assertEquals(fields("abandoned"), before.draft?.fields)
        before.release()
        time++
        val expired = storage.acquire(key)
        expired.awaitRestored()
        assertNull(expired.draft)
        assertNull(disk.read(key))
        expired.release()
    }

    @Test
    fun retainsLastEditOnDiskFailureAndRetriesOnNextFlush() = runTest {
        val storage = storage()
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        writable = false
        buffer.stage(fields("pending"))
        assertFalse(buffer.awaitPersisted())
        assertEquals(1, buffer.failures.value)
        buffer.release()
        runCurrent()
        writable = true
        val reopened = storage.acquire(key)
        assertEquals(fields("pending"), reopened.draft?.fields)
        assertTrue(reopened.awaitPersisted())
        assertEquals(fields("pending"), disk.read(key)?.fields)
        reopened.release()
    }
}
