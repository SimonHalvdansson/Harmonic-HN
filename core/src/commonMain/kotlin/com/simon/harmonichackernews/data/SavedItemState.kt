package com.simon.harmonichackernews.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TimestampedItem(
    val id: Int,
    val created: Long,
)

private inline fun <T> encodeTimestampedItems(
    items: List<T>,
    id: (T) -> Int,
    created: (T) -> Long,
    suffix: (T) -> String = { "" },
): String = buildString {
    for (item in items) {
        if (isNotEmpty()) append('-')
        append(id(item))
        append('q')
        append(created(item))
        append(suffix(item))
    }
}

object SavedItemCodec {
    fun decode(value: String?, sortedByCreated: Boolean = false): List<TimestampedItem> =
        decode(value, sortedByCreated, strict = false)

    // Imports can replace the entire collection; legacy persistence still recovers valid entries.
    internal fun decodeImport(value: String): List<TimestampedItem> =
        decode(value, sortedByCreated = true, strict = true)

    private fun decode(value: String?, sortedByCreated: Boolean, strict: Boolean): List<TimestampedItem> {
        if (value.isNullOrEmpty()) return emptyList()
        val items = ArrayList<TimestampedItem>()
        if (!decodeInto(value, strict, items, history = false) { id, time, _ -> TimestampedItem(id, time) }) return emptyList()
        if (sortedByCreated) items.sortByDescending(TimestampedItem::created)
        return items
    }

    internal fun decodeHistories(value: String?, sorted: Boolean): MutableList<History> {
        val histories = ArrayList<History>()
        if (!value.isNullOrEmpty()) decodeInto(value, strict = false, histories, history = true, ::History)
        if (sorted) histories.sortByDescending(History::created)
        return histories
    }

    // History uses the same persisted format, without first allocating a second model per entry.
    private inline fun <T> decodeInto(
        value: String,
        strict: Boolean,
        items: MutableList<T>,
        history: Boolean,
        create: (Int, Long, ReadSource) -> T,
    ): Boolean {
        var segmentStart = 0
        while (segmentStart <= value.length) {
            val segmentEnd = value.indexOf('-', segmentStart).let {
                if (it < 0) value.length else it
            }
            // Search only this segment. Searching the remaining document for each malformed
            // segment made imports without a 'q' separator quadratic in the document size.
            var separator = -1
            for (index in segmentStart until segmentEnd) {
                if (value[index] == 'q') {
                    if (separator >= 0) {
                        separator = -1
                        break
                    }
                    separator = index
                }
            }
            if (separator > segmentStart) {
                val id = parseInt(value, segmentStart, separator)
                val source = if (history) when (value[segmentEnd - 1]) {
                    'o' -> ReadSource.Opened
                    's' -> ReadSource.ScrolledPast
                    else -> ReadSource.Unknown
                } else ReadSource.Unknown
                val timeEnd = if (source == ReadSource.Unknown) segmentEnd else segmentEnd - 1
                val created = parseLong(value, separator + 1, timeEnd)
                if (id != null && created != null && (!strict || id > 0)) {
                    items += create(id, created, source)
                } else if (strict) return false
            } else if (strict) return false
            if (segmentEnd == value.length) break
            segmentStart = segmentEnd + 1
        }
        return true
    }

    private fun parseInt(value: String, start: Int, end: Int): Int? {
        if (start >= end) return null
        var index = start
        val negative = value[index] == '-'
        if (negative && ++index == end) return null
        val limit = if (negative) Int.MIN_VALUE else -Int.MAX_VALUE
        val multiplicationLimit = limit / 10
        var result = 0
        while (index < end) {
            val digit = value[index++] - '0'
            if (digit !in 0..9 || result < multiplicationLimit) return null
            result *= 10
            if (result < limit + digit) return null
            result -= digit
        }
        return if (negative) result else -result
    }

    private fun parseLong(value: String, start: Int, end: Int): Long? {
        if (start >= end) return null
        var index = start
        val negative = value[index] == '-'
        if (negative && ++index == end) return null
        val limit = if (negative) Long.MIN_VALUE else -Long.MAX_VALUE
        val multiplicationLimit = limit / 10L
        var result = 0L
        while (index < end) {
            val digit = value[index++] - '0'
            if (digit !in 0..9 || result < multiplicationLimit) return null
            result *= 10L
            if (result < limit + digit) return null
            result -= digit
        }
        return if (negative) result else -result
    }

    fun encode(items: List<TimestampedItem>): String =
        encodeTimestampedItems(items, TimestampedItem::id, TimestampedItem::created)

    /** Keeps the newest timestamp for each ID without moving its first position in the list. */
    internal fun deduplicate(items: List<TimestampedItem>): List<TimestampedItem> {
        val newestById = linkedMapOf<Int, TimestampedItem>()
        items.forEach { item ->
            val previous = newestById[item.id]
            if (previous == null || item.created > previous.created) {
                newestById[item.id] = item
            }
        }
        return newestById.values.toList()
    }

    fun add(items: List<TimestampedItem>, id: Int, created: Long): List<TimestampedItem> =
        if (items.any { it.id == id }) items.toList() else items + TimestampedItem(id, created)

    fun remove(items: List<TimestampedItem>, id: Int): List<TimestampedItem> {
        var removed = false
        return items.filter { item ->
            if (!removed && item.id == id) {
                removed = true
                false
            } else {
                true
            }
        }
    }

    fun setMembership(
        items: List<TimestampedItem>,
        id: Int,
        present: Boolean,
        created: Long,
    ): List<TimestampedItem> = if (present) add(items, id, created) else remove(items, id)

    fun fromIds(ids: List<Int>, createdAtMillis: Long): List<TimestampedItem> {
        val seen = mutableSetOf<Int>()
        return ids.mapNotNull { id ->
            if (seen.add(id)) TimestampedItem(id, createdAtMillis - seen.size + 1L) else null
        }
    }

}

data class SavedItemSnapshot(
    val itemIds: List<Int>,
    val commentIds: Set<Int>,
) {
    fun matches(cachedItems: List<TimestampedItem>, cachedCommentIds: Set<Int>): Boolean =
        cachedItems.map(TimestampedItem::id) == itemIds && cachedCommentIds == commentIds
}

object SavedItemSnapshots {
    fun normalize(itemIds: List<Int>, commentIds: List<Int>): SavedItemSnapshot {
        val normalizedItemIds = itemIds.distinct().sortedDescending()
        val itemIdSet = normalizedItemIds.toHashSet()
        return SavedItemSnapshot(
            itemIds = normalizedItemIds,
            commentIds = commentIds.filterTo(mutableSetOf()) { it in itemIdSet },
        )
    }
}

class HistoryLedger(
    private val maximumEntries: Int = DEFAULT_MAXIMUM_ENTRIES,
) {
    private val histories = mutableListOf<History>()
    private val historyIds = mutableSetOf<Int>()

    init {
        require(maximumEntries > 0) { "History capacity must be positive" }
    }

    var changeVersion: Long = 0L
        private set

    val size: Int get() = histories.size

    fun initialize(serialized: String?): Boolean {
        val decoded = decodeHistories(serialized, sorted = true)
        histories.clear()
        histories += decoded.take(maximumEntries)
        historyIds.clear()
        histories.mapTo(historyIds, History::id)
        changeVersion++
        return decoded.size > histories.size
    }

    fun load(): List<History> = histories.toList()

    fun find(id: Int): History? = histories.firstOrNull { it.id == id }

    fun contains(id: Int): Boolean = id in historyIds

    fun record(id: Int, createdAtMillis: Long, source: ReadSource = ReadSource.Unknown): Boolean =
        append(id, createdAtMillis, source).also { if (it) changeVersion++ }

    fun recordAll(ids: List<Int>, createdAtMillis: Long, source: ReadSource): Boolean {
        var changed = false
        for (id in ids) if (append(id, createdAtMillis, source)) changed = true
        if (changed) changeVersion++
        return changed
    }

    private fun append(id: Int, createdAtMillis: Long, source: ReadSource): Boolean {
        if (!historyIds.add(id)) {
            if (source != ReadSource.Opened) return false
            val index = histories.indexOfFirst { it.id == id }
            val existing = histories[index]
            if (existing.source == ReadSource.Opened) return false
            histories[index] = existing.copy(source = source)
            return true
        }
        histories += History(id, createdAtMillis, source)
        if (histories.size > maximumEntries) {
            val oldestIndex = histories.indices.minBy { histories[it].created }
            historyIds.remove(histories.removeAt(oldestIndex).id)
        }
        return true
    }

    fun remove(id: Int): Boolean {
        val index = histories.indexOfFirst { it.id == id }
        if (index < 0) return false
        histories.removeAt(index)
        if (histories.none { it.id == id }) historyIds.remove(id)
        changeVersion++
        return true
    }

    fun clear() {
        histories.clear()
        historyIds.clear()
        changeVersion++
    }

    fun serialize(): String = encodeTimestampedItems(histories, History::id, History::created) {
        when (it.source) {
            ReadSource.Unknown -> ""
            ReadSource.Opened -> "o"
            ReadSource.ScrolledPast -> "s"
        }
    }

    companion object {
        const val DEFAULT_MAXIMUM_ENTRIES = 10_000

        fun decodeHistories(serialized: String?, sorted: Boolean): MutableList<History> =
            SavedItemCodec.decodeHistories(serialized, sorted)
    }
}

data class HistoryLedgerSnapshot(
    val histories: List<History>,
    val changeVersion: Long,
    val serialized: String,
)

/**
 * Coroutine-safe, observable history state for new platform persistence adapters.
 * Existing adapters can migrate without changing [HistoryLedger]'s legacy synchronous API.
 */
class AtomicHistoryLedger(serialized: String? = null) {
    private val ledger = HistoryLedger().apply { initialize(serialized) }
    private val mutationMutex = Mutex()
    private val mutableState = MutableStateFlow(ledger.snapshot())

    val state: StateFlow<HistoryLedgerSnapshot> = mutableState.asStateFlow()

    suspend fun initialize(serialized: String?) = mutationMutex.withLock {
        ledger.initialize(serialized)
        publish()
    }

    suspend fun record(id: Int, createdAtMillis: Long): Boolean = mutationMutex.withLock {
        ledger.record(id, createdAtMillis).also { changed ->
            if (changed) publish()
        }
    }

    suspend fun remove(id: Int): Boolean = mutationMutex.withLock {
        ledger.remove(id).also { changed ->
            if (changed) publish()
        }
    }

    suspend fun clear() = mutationMutex.withLock {
        ledger.clear()
        publish()
    }

    fun current(): HistoryLedgerSnapshot = state.value

    private fun publish() {
        mutableState.value = ledger.snapshot()
    }

    private fun HistoryLedger.snapshot() = HistoryLedgerSnapshot(
        histories = load(),
        changeVersion = changeVersion,
        serialized = serialize(),
    )
}
