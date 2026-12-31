package com.simon.harmonichackernews.data

import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountCreationCacheTest {
    @Test
    fun aFullBucketEvictsItsOldestEntryAcrossRestarts() = runTest {
        val files = InMemoryStoryCacheFileStore()
        val names = generateSequence(0) { it + 1 }.map { "user$it" }
            .filter { it.hashCode() and 31 == 0 }.take(129).toList()
        val cache = AccountCreationCache(files)
        for (name in names.take(128)) cache.store(name, 123L)
        AccountCreationCache(files).store(names.last(), 456L)

        val restored = AccountCreationCache(files)
        assertNull(restored.read(names.first()))
        assertEquals(123L, restored.read(names[1]))
        assertEquals(456L, restored.read(names.last()))
        assertTrue(files.list(AccountCreationCache.NAMESPACE).single().sizeBytes <= 8192L)
    }

    @Test
    fun concurrentWritesToOneBucketSurviveAndClearTogether() = runTest {
        val files = InMemoryStoryCacheFileStore()
        val cache = AccountCreationCache(files)
        val names = listOf("AaAa", "BBBB", "AaBB", "BBAa")
        names.mapIndexed { i, name -> launch { cache.store(name, i + 1L) } }.forEach { it.join() }
        val restored = AccountCreationCache(files)
        names.forEachIndexed { i, name -> assertEquals(i + 1L, restored.read(name)) }
        restored.clear()
        assertNull(restored.read(names.first()))
        assertTrue(files.list(AccountCreationCache.NAMESPACE).isEmpty())
    }

    @Test
    fun corruptAndOversizedFilesAreMissesAndCanBeReplaced() = runTest {
        val files = InMemoryStoryCacheFileStore()
        AccountCreationCache(files).store("alice", 123L)
        val namespace = AccountCreationCache.NAMESPACE
        val key = files.list(namespace).single().key
        for (content in listOf("{bad", " ".repeat(8192) + """{"alice":1}""")) {
            files.write(namespace, key, content.encodeToByteArray())
            val cache = AccountCreationCache(files)
            assertNull(cache.read("alice"))
            cache.store("alice", 456L)
            assertEquals(456L, AccountCreationCache(files).read("alice"))
        }
    }
}
