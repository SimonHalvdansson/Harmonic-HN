package com.simon.harmonichackernews.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoryCacheIndexTest {
    @Test
    fun removalPreservesNormalizationDeduplicationAndInsertionOrder() {
        val encoded = linkedSetOf(
            "9-100", "+7-+12", "0008-00013", "8-13", "9-200", "9-100",
            "2147483647-9223372036854775807", "0-1", "-1-1", "2147483648-1",
            "1-9223372036854775808", "2--1", "3-+", "4-2-3", "5-", "6", "", "broken",
        )
        for (removed in listOf(0, 7, 8, 9, Int.MAX_VALUE, -1, 42)) {
            val expected = StoryCacheIndex.entries(encoded)
                .filterNot { it.storyId == removed }
                .mapTo(linkedSetOf()) { "${it.storyId}-${it.cachedAtMillis}" }
            assertEquals(expected.toList(), StoryCacheIndex.remove(encoded, removed).toList())
        }
        assertEquals(emptySet(), StoryCacheIndex.remove(emptySet(), 1))
        assertEquals(emptySet(), StoryCacheIndex.remove(setOf("7-12", "+7-+13"), 7))
    }

    @Test
    fun idOnlyReadsStillValidateTimestampsAndPreserveFirstOccurrenceOrder() {
        val entries = linkedSetOf(
            "9-100", "+7-+12", "0008-00013", "9-200", "2147483647-9223372036854775807",
            "0-1", "-1-1", "2147483648-1", "1-9223372036854775808", "2--1", "3-+",
            "4-2-3", "5-", "6", "", "broken",
        )

        assertEquals(listOf(9, 7, 8, Int.MAX_VALUE), StoryCacheIndex.storyIds(entries).toList())
        assertEquals(listOf(100L, 12L, 13L, 200L, Long.MAX_VALUE),
            StoryCacheIndex.entries(entries).map(StoryCacheEntry::cachedAtMillis))
    }

    @Test
    fun singleEvictionUsesIdToBreakTimestampTiesIncludingTheIncomingEntry() {
        val entries = linkedSetOf("9-100", "7-100", "8-200")
        assertEquals(listOf(7), StoryCacheIndex.record(entries, 10, 300, 3).evictedStoryIds)
        assertEquals(listOf(5), StoryCacheIndex.record(entries, 5, 100, 3).evictedStoryIds)
        assertEquals(listOf(1), StoryCacheIndex.record(emptySet(), 1, 0, 0).evictedStoryIds)
        assertEquals(listOf(7, 9, 8, 10),
            StoryCacheIndex.record(entries, 10, 300, -1).evictedStoryIds)
    }

    @Test
    fun recordKeepsFirstIdPositionAndLastTimestampWhileNormalizingValidEntries() {
        val entries = linkedSetOf("3-100", "+1-+200", "broken", "3-300", "02-0400")
        val result = StoryCacheIndex.record(entries, 1, 500, maximumEntries = 3)

        assertEquals(listOf("3-300", "1-500", "2-400"), result.encodedEntries.toList())
        assertEquals(emptyList(), result.evictedStoryIds)
        assertEquals(listOf("3-100", "+1-+200", "broken", "3-300", "02-0400"), entries.toList())
    }

    @Test
    fun publishedIdsMatchReopeningTheWrittenIndex() {
        val encoded = linkedSetOf("9-0", "+7-+12", "0008-00013", "7-14", "3--1", "4-+", "bad")
        for (id in listOf(0, 7, 18)) {
            for (time in listOf(-1L, 0L, 1_000L)) {
                for (capacity in listOf(0, 2, 4)) {
                    val retained = mutableSetOf<Int>()
                    val update = StoryCacheIndex.record(encoded, id, time, capacity, retained)
                    assertEquals(StoryCacheIndex.storyIds(update.encodedEntries), retained)
                }
            }
        }
    }

    @Test
    fun recordDeduplicatesAndEvictsTheOldestValidEntry() {
        val result = StoryCacheIndex.record(
            encodedEntries = setOf("1-100", "2-200", "broken"),
            storyId = 3,
            cachedAtMillis = 300,
            maximumEntries = 2,
        )

        assertEquals(setOf(2, 3), StoryCacheIndex.storyIds(result.encodedEntries))
        assertEquals(listOf(1), result.evictedStoryIds)
    }

    @Test
    fun recordBulkEvictionPreservesOldestThenStoryIdOrdering() {
        val result = StoryCacheIndex.record(
            encodedEntries = linkedSetOf("1-100", "2-100", "3-50", "4-200", "2-25"),
            storyId = 5,
            cachedAtMillis = 300,
            maximumEntries = 2,
        )

        assertEquals(setOf(4, 5), StoryCacheIndex.storyIds(result.encodedEntries))
        assertEquals(listOf(2, 3, 1), result.evictedStoryIds)
    }

    @Test
    fun recentEntriesAreFilteredAndOrderedDeterministically() {
        val entries = StoryCacheIndex.recentEntries(
            encodedEntries = setOf("3-950", "2-900", "1-100"),
            nowMillis = 1_000,
            maxAgeMillis = 100,
        )

        assertEquals(listOf(2, 3), entries.map(StoryCacheEntry::storyId))
    }

    @Test
    fun recentEntriesPreserveNumericParsingAndRejectOverflowOrMalformedValues() {
        val entries = StoryCacheIndex.recentEntries(
            encodedEntries = linkedSetOf(
                "2147483647-9223372036854775807",
                "+7-+12",
                "0008-000000013",
                "6-13",
                "2147483648-1",
                "1-9223372036854775808",
                "0-1",
                "1--1",
                "1-+",
                "1-2-3",
            ),
            nowMillis = Long.MAX_VALUE,
            maxAgeMillis = Long.MAX_VALUE,
        )

        assertEquals(
            listOf(
                StoryCacheEntry(7, 12),
                StoryCacheEntry(6, 13),
                StoryCacheEntry(8, 13),
                StoryCacheEntry(Int.MAX_VALUE, Long.MAX_VALUE),
            ),
            entries,
        )
    }

    @Test
    fun articleSnapshotSizePolicyRejectsEmptyAndOversizedFiles() {
        assertFalse(ArticleSnapshotPolicy.isValidSize(0))
        assertTrue(ArticleSnapshotPolicy.isValidSize(ArticleSnapshotPolicy.MAX_BYTES))
        assertFalse(ArticleSnapshotPolicy.isValidSize(ArticleSnapshotPolicy.MAX_BYTES + 1))
    }

    @Test
    fun cacheFileNamesAreParsedWithoutPlatformFileApis() {
        assertEquals(42, CacheFileNamePolicy.storyId("story-42.json", "story-", ".json"))
        assertEquals(null, CacheFileNamePolicy.storyId("story-invalid.json", "story-", ".json"))
        assertEquals(null, CacheFileNamePolicy.storyId("42.txt", suffix = ".json"))
    }
}
