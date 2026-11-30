package com.simon.harmonichackernews.platform

import com.simon.harmonichackernews.settings.OpenPostAction
import com.simon.harmonichackernews.settings.StoryReadBehavior
import com.simon.harmonichackernews.data.ReadSource
import com.simon.harmonichackernews.data.History
import com.simon.harmonichackernews.data.HistoryLedger
import com.simon.harmonichackernews.settings.KeyValueStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface HackerNewsAccountState {
    data object Loading : HackerNewsAccountState
    data object LoggedOut : HackerNewsAccountState
    data class LoggedIn(val account: HackerNewsAccount) : HackerNewsAccountState
}

val HackerNewsAccountState.accountOrNull: HackerNewsAccount?
    get() = (this as? HackerNewsAccountState.LoggedIn)?.account

/**
 * Suspend-friendly observable account storage for platform vault implementations.
 *
 * Secure storage is never exposed through a synchronous read. UI code consumes [accountState],
 * while operations that require credentials can suspend through [awaitAccount] until the one-time
 * background initialization has completed.
 */
interface ObservableHackerNewsAccountRepository {
    val accountState: StateFlow<HackerNewsAccountState>
    val currentAccount: HackerNewsAccount?
        get() = accountState.value.accountOrNull

    suspend fun awaitAccount(): HackerNewsAccount? =
        accountState.first { it !is HackerNewsAccountState.Loading }.accountOrNull

    suspend fun saveAccount(account: HackerNewsAccount): Boolean
    /** Replace a provisional login only while its exact credential pair remains current. */
    suspend fun replaceAccountIfMatches(expected: HackerNewsAccount, replacement: HackerNewsAccount): Boolean =
        if (currentAccount == expected) saveAccount(replacement) else false
    suspend fun clearAccount(): Boolean
    /** Ignore a rejected login from a request that belongs to an older account. */
    suspend fun clearAccountIfMatches(account: HackerNewsAccount): Boolean =
        if (currentAccount == account) clearAccount() else false
    fun close() = Unit
}

data class HistoryStoreSnapshot(
    val histories: List<History> = emptyList(),
    val changeVersion: Long = 0L,
) {
    val sources: Map<Int, ReadSource>
    val ids: Set<Int> get() = sources.keys
    private val openedIds: Set<Int>
    private val openedOrLegacyIds: Set<Int>

    init {
        var openedCount = 0
        var legacyCount = 0
        sources = buildMap(histories.size) {
            // A legacy store can contain duplicate IDs. The newest entry is loaded first.
            for (entry in histories) {
                getOrPut(entry.id) {
                    when (entry.source) {
                        ReadSource.Opened -> openedCount++
                        ReadSource.Unknown -> legacyCount++
                        ReadSource.ScrolledPast -> Unit
                    }
                    entry.source
                }
            }
        }
        // Most histories need the same ID set for multiple policies. Prepare distinct subsets
        // before publishing so switching the feed's policy never builds an index on the UI thread.
        openedIds = matchingIds(openedCount) { it == ReadSource.Opened }
        openedOrLegacyIds = if (legacyCount == 0) openedIds else
            matchingIds(openedCount + legacyCount) { it != ReadSource.ScrolledPast }
    }

    private inline fun matchingIds(count: Int, include: (ReadSource) -> Boolean): Set<Int> = when (count) {
        0 -> emptySet()
        sources.size -> ids
        else -> buildSet(count) {
            for ((id, source) in sources) if (include(source)) add(id)
        }
    }

    fun hiddenIds(behavior: StoryReadBehavior): Set<Int> = when {
        behavior.opening != OpenPostAction.Hide -> emptySet()
        behavior.legacyOpening == OpenPostAction.Hide -> openedOrLegacyIds
        else -> openedIds
    }
}

/** Suspend-friendly observable history storage for new shared feature code. */
interface ObservableHistoryStore : HistoryStore {
    val historyState: StateFlow<HistoryStoreSnapshot>
    /** Returns a stable snapshot after any asynchronous initialization has finished. */
    suspend fun awaitHistories(): List<History> = load()
    suspend fun recordHistory(id: Int, createdAtMillis: Long): Boolean
    suspend fun recordScrolledPosts(ids: List<Int>, createdAtMillis: Long)
    suspend fun removeHistory(id: Int): Boolean
    suspend fun clearHistory()
    fun close() = Unit
}

object StoredHistoryKeys {
    const val HISTORIES = "com.simon.harmonichackernews.KEY_SHARED_PREFERENCES_HISTORIES"
}

/**
 * Portable history ledger and persistence. Android, iOS, and desktop only provide a
 * [KeyValueStore], preventing platform implementations from drifting on ordering and versions.
 */
class StoredHistoryStore(
    private val store: KeyValueStore,
    private val storageKey: String = StoredHistoryKeys.HISTORIES,
    private val storageDispatcher: CoroutineDispatcher = Dispatchers.Default,
) : ObservableHistoryStore {
    private val ledger = HistoryLedger()
    private val mutationMutex = Mutex()
    private val initialization = CompletableDeferred<Unit>()
    private val storageScope = CoroutineScope(SupervisorJob() + storageDispatcher)
    private val mutableHistoryState = MutableStateFlow(HistoryStoreSnapshot())
    override val historyState: StateFlow<HistoryStoreSnapshot> = mutableHistoryState.asStateFlow()

    init {
        storageScope.launch { initializeFromStorage() }
    }

    /** Initialization starts when the store is constructed and never blocks the caller. */
    override fun initialize() = Unit

    override fun load(): List<History> = historyState.value.histories

    override suspend fun awaitHistories(): List<History> {
        initialization.await()
        return load()
    }

    /** Legacy synchronous mutations are queued; shared feature code uses the suspend variants. */
    override fun record(id: Int, createdAtMillis: Long) {
        storageScope.launch { recordHistory(id, createdAtMillis) }
    }

    override fun remove(id: Int) {
        storageScope.launch { removeHistory(id) }
    }

    override fun clear() {
        storageScope.launch { clearHistory() }
    }

    override fun contains(id: Int): Boolean = id in historyState.value.ids

    override val size: Int
        get() = historyState.value.histories.size

    override val changeVersion: Long
        get() = historyState.value.changeVersion

    override suspend fun recordHistory(id: Int, createdAtMillis: Long): Boolean =
        withContext(storageDispatcher) {
            initialization.await()
            mutationMutex.withLock {
                ledger.record(id, createdAtMillis, ReadSource.Opened).also { changed ->
                    if (changed) persistAndPublish()
                }
            }
        }

    override suspend fun recordScrolledPosts(ids: List<Int>, createdAtMillis: Long) = withContext(storageDispatcher) {
        initialization.await()
        mutationMutex.withLock {
            if (ledger.recordAll(ids, createdAtMillis, ReadSource.ScrolledPast)) persistAndPublish()
        }
    }

    override suspend fun removeHistory(id: Int): Boolean = withContext(storageDispatcher) {
        initialization.await()
        mutationMutex.withLock {
            ledger.remove(id).also { changed ->
                if (changed) persistAndPublish()
            }
        }
    }

    override suspend fun clearHistory() = withContext(storageDispatcher) {
        initialization.await()
        mutationMutex.withLock {
            ledger.clear()
            persistAndPublish()
        }
    }

    override fun close() {
        storageScope.cancel()
    }

    private fun persistAndPublish() {
        store.putString(storageKey, ledger.serialize())
        publish()
    }

    private suspend fun initializeFromStorage() {
        try {
            mutationMutex.withLock {
                val trimmed = runCatching { ledger.initialize(store.getString(storageKey)) }
                    .getOrElse {
                        ledger.initialize(null)
                        false
                    }
                if (trimmed) store.putString(storageKey, ledger.serialize())
                publish()
            }
        } finally {
            initialization.complete(Unit)
        }
    }

    private fun publish() {
        mutableHistoryState.value = HistoryStoreSnapshot(ledger.load(), ledger.changeVersion)
    }
}
