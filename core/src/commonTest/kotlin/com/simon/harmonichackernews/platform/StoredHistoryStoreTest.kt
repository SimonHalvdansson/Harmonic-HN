package com.simon.harmonichackernews.platform

import com.simon.harmonichackernews.settings.StoryReadBehavior
import com.simon.harmonichackernews.settings.ScrollPastAction
import com.simon.harmonichackernews.settings.OpenPostAction
import com.simon.harmonichackernews.data.History
import com.simon.harmonichackernews.data.ReadSource
import com.simon.harmonichackernews.settings.TestKeyValueStore
import com.simon.harmonichackernews.settings.KeyValueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class StoredHistoryStoreTest {
    @Test
    fun duplicateHistoryIdsUseTheirFirstSourceForBothHidePolicies() {
        val snapshot = HistoryStoreSnapshot(listOf(
            History(3, 90, ReadSource.ScrolledPast),
            History(2, 80, ReadSource.Unknown),
            History(1, 70, ReadSource.Opened),
            History(3, 60, ReadSource.Opened),
            History(2, 50, ReadSource.Opened),
            History(1, 40, ReadSource.ScrolledPast),
        ))
        val hideOpened = StoryReadBehavior(opening = OpenPostAction.Hide)

        assertEquals(listOf(3, 2, 1), snapshot.ids.toList())
        assertEquals(listOf(1), snapshot.hiddenIds(hideOpened).toList())
        assertEquals(listOf(2, 1), snapshot.hiddenIds(hideOpened.copy(legacyOpening = OpenPostAction.Hide)).toList())
        assertTrue(snapshot.hiddenIds(StoryReadBehavior()).isEmpty())
    }

    @Test
    fun scrollingPersistsAndPublishesEachBatchOnce() = runTest {
        val values = TestKeyValueStore()
        var writes = 0
        val store = object : KeyValueStore by values {
            override fun putString(key: String, value: String?) {
                writes++
                values.putString(key, value)
            }
        }
        val history = StoredHistoryStore(store, storageDispatcher = StandardTestDispatcher(testScheduler))
        try {
            runCurrent()
            val initial = history.changeVersion
            history.recordScrolledPosts(listOf(1, 2, 1, 3), 500)
            history.recordScrolledPosts(listOf(3, 2), 600)
            assertEquals(1, writes)
            assertEquals(initial + 1, history.changeVersion)
            assertEquals(listOf(1, 2, 3), history.load().map { it.id })
            assertTrue(history.load().all { it.created == 500L })
            assertEquals("1q500s-2q500s-3q500s", values.getString(StoredHistoryKeys.HISTORIES))
        } finally {
            history.close()
        }
    }

    @Test
    fun openingPromotesScrollAndLegacyEntriesAndSurvivesRestart() = runTest {
        val values = TestKeyValueStore(mapOf(StoredHistoryKeys.HISTORIES to "1q100-2q110"))
        val dispatcher = StandardTestDispatcher(testScheduler)
        val mixed = StoryReadBehavior(OpenPostAction.Hide, ScrollPastAction.GrayOut)
        val history = StoredHistoryStore(values, storageDispatcher = dispatcher)
        history.recordScrolledPosts(listOf(1, 3, 4), 120)
        history.recordHistory(2, 130)
        history.recordHistory(3, 140)
        history.recordScrolledPosts(listOf(2, 3), 150)
        history.close()

        val reopened = StoredHistoryStore(values, storageDispatcher = dispatcher)
        try {
            val entries = reopened.awaitHistories()
            assertEquals(4, entries.size)
            val snapshot = reopened.historyState.value
            assertEquals(setOf(2, 3), snapshot.hiddenIds(mixed))
            assertEquals(setOf(1, 2, 3), snapshot.hiddenIds(mixed.copy(legacyOpening = OpenPostAction.Hide)))
            assertEquals(ReadSource.Unknown, snapshot.sources[1])
            assertEquals(ReadSource.ScrolledPast, snapshot.sources[4])
            assertEquals(120L, entries.single { it.id == 3 }.created)
            assertTrue(mixed.dims(snapshot.sources.getValue(4)))
            assertFalse(mixed.copy(scrolling = ScrollPastAction.MarkRead).dims(snapshot.sources.getValue(4)))
        } finally {
            reopened.close()
        }
    }

    @Test
    fun membershipTracksInitializationEvictionRemovalAndClearAtomically() = runTest {
        val history = StoredHistoryStore(
            TestKeyValueStore(mapOf(StoredHistoryKeys.HISTORIES to
                (1..10_000).joinToString("-") { "${it}q$it" })),
            storageDispatcher = StandardTestDispatcher(testScheduler),
        )
        try {
            runCurrent()
            val original = history.historyState.value
            assertTrue(history.contains(1))
            assertTrue(history.contains(10_000))
            history.recordHistory(10_001, 10_001)
            assertFalse(history.contains(1))
            assertTrue(history.contains(10_001))
            assertTrue(1 in original.ids)
            assertFalse(10_001 in original.ids)
            history.removeHistory(10_000)
            assertFalse(history.contains(10_000))
            assertEquals(history.load().map { it.id }.toSet(), history.historyState.value.ids)
            history.clearHistory()
            assertFalse(history.contains(10_001))
            assertTrue(history.historyState.value.ids.isEmpty())
        } finally {
            history.close()
        }
    }

    @Test
    fun initializationIsDeferredAndPublishedFromStorageDispatcher() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val history = StoredHistoryStore(
            store = TestKeyValueStore(mapOf(StoredHistoryKeys.HISTORIES to "1q100-2q200")),
            storageDispatcher = dispatcher,
        )

        assertEquals(emptyList(), history.load())
        runCurrent()
        assertEquals(listOf(2, 1), history.load().map { it.id })
        history.close()
    }

    @Test
    fun concurrentSuspendRecordsDoNotLoseHistoryEntries() = runTest {
        val history = StoredHistoryStore(TestKeyValueStore())

        coroutineScope {
            repeat(100) { index ->
                launch(Dispatchers.Default) {
                    history.recordHistory(index + 1, index.toLong())
                }
            }
        }

        assertEquals(100, history.size)
        assertEquals((1..100).toSet(), history.load().map { it.id }.toSet())
        history.close()
    }
}
