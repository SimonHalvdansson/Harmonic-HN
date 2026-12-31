package com.simon.harmonichackernews.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Immutable account creation times shared across threads. Split into small files so a successful
 * lookup replaces only one bucket, even when the cache is full. Evict oldest first per bucket.
 */
class AccountCreationCache internal constructor(private val files: StoryCacheFileStore) {
    private val mutex = Mutex()
    private val buckets = arrayOfNulls<LinkedHashMap<String, Long>>(BUCKET_COUNT)

    internal suspend fun read(username: String): Long? = withContext(Dispatchers.Default) {
        mutex.withLock { bucket(index(username))[username] }
    }

    internal suspend fun store(username: String, created: Long) {
        if (!validUsername(username) || created <= 0) return
        withContext(Dispatchers.Default) {
            mutex.withLock {
                val index = index(username)
                val entries = bucket(index)
                if (entries[username] == created) return@withLock
                entries[username] = created
                if (entries.size > MAX_PER_BUCKET) entries.remove(entries.keys.first())
                files.write(NAMESPACE, "$index.json", Json.encodeToString(entries).encodeToByteArray())
            }
        }
    }

    internal suspend fun clear() = withContext(Dispatchers.Default) {
        mutex.withLock {
            buckets.fill(null)
            files.clear(NAMESPACE)
        }
    }

    private fun index(username: String) = username.hashCode() and (BUCKET_COUNT - 1)

    private fun bucket(index: Int): LinkedHashMap<String, Long> =
        buckets[index] ?: restore(index).also { buckets[index] = it }

    private fun restore(index: Int): LinkedHashMap<String, Long> {
        val key = "$index.json"
        val size = files.info(NAMESPACE, key)?.sizeBytes ?: return linkedMapOf()
        if (size !in 1L..MAX_BUCKET_BYTES) return linkedMapOf()
        val text = files.readText(NAMESPACE, key) ?: return linkedMapOf()
        val entries = try {
            Json.decodeFromString<LinkedHashMap<String, Long>>(text)
        } catch (_: SerializationException) {
            return linkedMapOf()
        }
        if (entries.size > MAX_PER_BUCKET) return linkedMapOf()
        entries.entries.removeAll { (name, time) -> !validUsername(name) || time <= 0 }
        return entries
    }

    private fun validUsername(name: String) = name.length in 1..32 && name.all {
        it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_'
    }

    internal companion object {
        const val NAMESPACE = "account_creation"
        private const val BUCKET_COUNT = 32
        private const val MAX_PER_BUCKET = 128
        private const val MAX_BUCKET_BYTES = 8L * 1024
    }
}
