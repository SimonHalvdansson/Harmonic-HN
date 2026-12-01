package com.simon.harmonichackernews.data

data class StoryCacheIndexUpdate(
    val encodedEntries: Set<String>,
    val evictedStoryIds: List<Int>,
)

data class StoryCacheEntry(val storyId: Int, val cachedAtMillis: Long)

object StoryCacheIndex {
    const val DEFAULT_MAX_AGE_MILLIS: Long = 7L * 24L * 60L * 60L * 1_000L

    private val evictionOrder = Comparator<StoryCacheEntry> { first, second ->
        val timeOrder = first.cachedAtMillis.compareTo(second.cachedAtMillis)
        if (timeOrder != 0) timeOrder else first.storyId.compareTo(second.storyId)
    }

    fun record(
        encodedEntries: Set<String>,
        storyId: Int,
        cachedAtMillis: Long,
        maximumEntries: Int,
    ): StoryCacheIndexUpdate = record(encodedEntries, storyId, cachedAtMillis, maximumEntries, null)

    private class IndexedValue(val timestamp: Long, val encoded: String)

    private val oldestFirst = Comparator<Map.Entry<Int, IndexedValue>> { first, second ->
        val timeOrder = first.value.timestamp.compareTo(second.value.timestamp)
        if (timeOrder != 0) timeOrder else first.key.compareTo(second.key)
    }

    internal fun record(
        encodedEntries: Set<String>,
        storyId: Int,
        cachedAtMillis: Long,
        maximumEntries: Int,
        retainedIds: MutableSet<Int>?,
    ): StoryCacheIndexUpdate {
        val validEntries = LinkedHashMap<Int, IndexedValue>(encodedEntries.size)
        encodedEntries.forEach { value ->
            parse(value) { id, time, timeStart ->
                validEntries[id] = IndexedValue(time, normalized(value, id, time, timeStart))
            }
        }
        validEntries[storyId] = IndexedValue(cachedAtMillis, "$storyId-$cachedAtMillis")
        val evictionCount = validEntries.size - maximumEntries.coerceAtLeast(0)
        val evicted = if (evictionCount == 1) {
            // The normal at-capacity write needs only the oldest entry, not a sorted copy.
            val oldestId = validEntries.entries.minWithOrNull(oldestFirst)!!.key
            validEntries.remove(oldestId)
            listOf(oldestId)
        } else if (evictionCount > 0) {
            val oldestIds = validEntries.entries.sortedWith(oldestFirst).take(evictionCount).map { it.key }
            oldestIds.forEach(validEntries::remove)
            oldestIds
        } else {
            emptyList()
        }
        val encoded = LinkedHashSet<String>(validEntries.size)
        for ((id, entry) in validEntries) {
            encoded.add(entry.encoded)
            // The new entry can have a legacy caller-supplied invalid ID or timestamp.
            if (id > 0 && entry.timestamp >= 0) retainedIds?.add(id)
        }
        return StoryCacheIndexUpdate(encoded, evicted)
    }

    fun remove(encodedEntries: Set<String>, storyId: Int): Set<String> {
        val retained = linkedSetOf<String>()
        for (value in encodedEntries) {
            parse(value) { id, cachedAt, timeStart ->
                if (id != storyId) retained.add(normalized(value, id, cachedAt, timeStart))
            }
        }
        return retained
    }

    fun storyIds(encodedEntries: Set<String>): Set<Int> =
        encodedEntries.mapNotNullTo(linkedSetOf()) { value -> parse(value) { id, _, _ -> id } }

    fun entries(encodedEntries: Set<String>): List<StoryCacheEntry> =
        encodedEntries.mapNotNull(::parse)

    fun recentEntries(
        encodedEntries: Set<String>,
        nowMillis: Long,
        maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
    ): List<StoryCacheEntry> {
        val oldestAllowed = nowMillis - maxAgeMillis.coerceAtLeast(0L)
        val recent = ArrayList<StoryCacheEntry>(encodedEntries.size)
        encodedEntries.forEach { value ->
            val entry = parse(value) ?: return@forEach
            if (entry.cachedAtMillis >= oldestAllowed) recent += entry
        }
        recent.sortWith(evictionOrder)
        return recent
    }

    private fun parse(value: String): StoryCacheEntry? =
        parse(value) { id, time, _ -> StoryCacheEntry(id, time) }

    // parse has already validated every digit. Only a plus sign or extra leading zeros
    // distinguish an existing encoding from the one we would write.
    private fun normalized(value: String, id: Int, time: Long, timeStart: Int): String =
        if (value[0] in '1'..'9' && (value[timeStart] in '1'..'9' || timeStart == value.lastIndex)) value
        else "$id-$time"

    // ID-only reads validate the complete entry without an intermediate object.
    private inline fun <T> parse(value: String, result: (Int, Long, Int) -> T): T? {
        if (value.isEmpty()) return null

        var index = 0
        if (value[index] == '+') index++

        var id = 0
        var idDigits = 0
        while (index < value.length && value[index] != '-') {
            val digit = value[index] - '0'
            if (digit !in 0..9 || id > (Int.MAX_VALUE - digit) / 10) return null
            id = id * 10 + digit
            idDigits++
            index++
        }
        if (idDigits == 0 || id <= 0 || index >= value.lastIndex) return null
        index++

        val timeStart = index
        if (value[index] == '+') index++

        var time = 0L
        var timeDigits = 0
        while (index < value.length) {
            val digit = value[index] - '0'
            if (digit !in 0..9 || time > (Long.MAX_VALUE - digit) / 10L) return null
            time = time * 10L + digit
            timeDigits++
            index++
        }
        if (timeDigits == 0) return null
        return result(id, time, timeStart)
    }
}

object ArticleSnapshotPolicy {
    const val MAX_BYTES: Long = 5L * 1_024L * 1_024L

    fun isValidSize(byteCount: Long): Boolean = byteCount in 1L..MAX_BYTES
}

object CacheFileNamePolicy {
    fun storyId(value: String, prefix: String = "", suffix: String = ""): Int? {
        if (!value.startsWith(prefix) || !value.endsWith(suffix)) return null
        val contentEnd = value.length - suffix.length
        if (contentEnd < prefix.length) return null
        return value.substring(prefix.length, contentEnd).toIntOrNull()?.takeIf { it > 0 }
    }
}
