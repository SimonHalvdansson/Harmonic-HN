package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.AccountCreationCache
import com.simon.harmonichackernews.network.HackerNewsApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlin.time.Clock

/**
 * Hacker News' own convention for accounts created within the last two weeks.
 *
 * Creation timestamps come from the public user endpoint in epoch seconds. Malformed, missing, and
 * future timestamps never qualify, so a device clock that moved backwards cannot badge everyone.
 */
object NewAccountPolicy {
    const val WINDOW_DAYS: Int = 14
    const val WINDOW_SECONDS: Long = WINDOW_DAYS * 86_400L
    private const val MILLIS_PER_SECOND = 1_000L

    fun isNewAccount(createdSeconds: Long, nowMillis: Long): Boolean {
        if (createdSeconds <= 0L || createdSeconds > nowMillis / MILLIS_PER_SECOND) return false
        val ageMillis = nowMillis - createdSeconds * MILLIS_PER_SECOND
        return ageMillis in 0 until WINDOW_SECONDS * MILLIS_PER_SECOND
    }
}

/** Reads only the public creation time, reusing already-loaded profiles as a cache. */
class NewAccountCreationTimeLoader(
    private val api: HackerNewsApi,
    private val profiles: UserProfileLoader,
) : UserProfileLoader {
    override fun cached(username: String): UserProfileData? {
        val key = username.trim()
        return profiles.cached(key)?.takeIf { it.id == key }?.let {
            UserProfileData(id = it.id, created = it.created, karma = 0, about = "", hasSubmissions = false)
        }
    }

    override suspend fun load(username: String): UserProfileData? {
        val key = username.trim()
        if (key.isEmpty()) return null
        val created = api.getUserCreated(key) ?: return null
        return UserProfileData(id = key, created = created, karma = 0, about = "", hasSubmissions = false)
    }
}

/**
 * Lazily resolves comment authors against [NewAccountPolicy] without unbounded network traffic.
 *
 * Opening rows and later on-demand requests share in-flight lookups by username.
 * Parallelism is capped and a bounded, oldest-first cache retains creation timestamps. A failed
 * lookup is remembered for [failureRetryMillis] so an offline device does not retry on every
 * scroll or recomposition, and [maxLookups] caps the distinct requests a session can issue. Every
 * path degrades to "unknown", which callers render without a badge.
 */
class NewAccountTracker(
    private val loader: UserProfileLoader,
    private val nowMillis: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val maxEntries: Int = 1024,
    private val maxLookups: Int = 512,
    private val maxConcurrentLookups: Int = 5,
    private val failureRetryMillis: Long = 5 * 60 * 1000L,
    private val creationCache: AccountCreationCache? = null,
    private val isOnline: () -> Boolean = { true },
) {
    /** A retained creation timestamp, or a remembered failure that may be retried once it expires. */
    private class Entry(val created: Long?, val checkedAt: Long)

    private class Lookup(val verdict: Boolean?, val retryable: Boolean)

    private class Claim(val waiter: CompletableDeferred<Boolean?>, val owner: Boolean)

    private val mutex = Mutex()
    private val permits = Semaphore(maxConcurrentLookups)
    private val state = MutableStateFlow<Map<String, Entry>>(emptyMap())
    private val pending = mutableMapOf<String, CompletableDeferred<Boolean?>>()
    private var lookups = 0

    init {
        require(maxEntries > 0 && maxLookups >= 0 && maxConcurrentLookups > 0 && failureRetryMillis >= 0)
    }

    /** An account must be at least as old as its comment. Missing times give us no lower bound. */
    fun authorForBadge(comment: PortableCommentItem, accountUser: String?, enabled: Boolean): String? {
        if (!enabled) return null
        val author = comment.by?.trim()?.takeIf { it.isNotEmpty() && it != accountUser } ?: return null
        if (comment.time > 0 && nowMillis() / 1_000L - comment.time >= NewAccountPolicy.WINDOW_SECONDS) return null
        return author
    }

    /** Best known verdict without touching the network; null while unknown or after a failure. */
    fun cached(username: String): Boolean? = lookup(username.trim(), nowMillis())?.verdict

    /** Gives a new thread its own lookup budget after a long browsing session. */
    suspend fun startSession() = mutex.withLock { lookups = 0 }

    suspend fun resolve(username: String): Boolean? {
        val key = username.trim()
        if (key.isEmpty()) return null
        val now = nowMillis()
        lookup(key, now)?.let { if (!it.retryable) return it.verdict }
        // Local hits work offline and never consume the thread's network budget.
        val stored = creationCache?.read(key)
        val local = stored ?: loader.cached(key)?.created
        if (local != null && local in 1..(now / 1_000L)) {
            if (stored == null) creationCache?.store(key, local)
            record(key, Entry(local, now))
            return NewAccountPolicy.isNewAccount(local, now)
        }
        if (!isOnline()) return null
        val claim = mutex.withLock {
            // A concurrent row may have finished while this one was reading the cache.
            lookup(key, nowMillis())?.let { if (!it.retryable) return it.verdict }
            val waiting = pending[key]
            when {
                waiting != null -> Claim(waiting, owner = false)
                lookups >= maxLookups -> return null
                else -> {
                    lookups++
                    Claim(CompletableDeferred<Boolean?>().also { pending[key] = it }, owner = true)
                }
            }
        }
        if (!claim.owner) return claim.waiter.await()
        try {
            val value = permits.withPermit {
                val profile = try {
                    loader.load(key)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Offline or rate limited: keep the row plain and stop retrying for a while.
                    null
                }
                val checkedAt = nowMillis()
                val created = profile?.created?.takeIf { it in 1..(checkedAt / 1_000L) }
                if (created != null) creationCache?.store(key, created)
                record(key, Entry(created, checkedAt))
                created?.let { NewAccountPolicy.isNewAccount(it, checkedAt) }
            }
            claim.waiter.complete(value)
            return value
        } catch (cancelled: CancellationException) {
            // Co-waiters degrade to "unknown" instead of inheriting this cancellation.
            claim.waiter.complete(null)
            throw cancelled
        } finally {
            withContext(NonCancellable) {
                mutex.withLock { if (pending[key] === claim.waiter) pending.remove(key) }
            }
        }
    }

    private fun lookup(key: String, now: Long): Lookup? {
        val entry = state.value[key] ?: return null
        // Creation time is immutable, so the window itself is what expires the badge.
        entry.created?.let { return Lookup(NewAccountPolicy.isNewAccount(it, now), retryable = false) }
        val age = now - entry.checkedAt
        // A remembered failure stays settled for its retry window; afterwards it is only a hint.
        return Lookup(null, retryable = age !in 0..failureRetryMillis)
    }

    private suspend fun record(key: String, entry: Entry) = mutex.withLock {
        val updated = LinkedHashMap(state.value)
        updated.remove(key)
        updated[key] = entry
        while (updated.size > maxEntries) updated.remove(updated.keys.first())
        state.value = updated
    }
}
