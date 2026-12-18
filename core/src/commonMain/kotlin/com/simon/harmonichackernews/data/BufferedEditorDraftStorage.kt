package com.simon.harmonichackernews.data

import com.simon.harmonichackernews.platform.DRAFT_LIFETIME_MILLIS
import com.simon.harmonichackernews.platform.DraftFieldValue
import com.simon.harmonichackernews.platform.EditorDraft
import com.simon.harmonichackernews.platform.EditorDraftField
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.platform.EditorDraftStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Application-scoped. Sessions and edits are confined to the UI dispatcher. All filesystem
 * operations, including cleanup and reload, share one lock off the UI thread.
 */
class BufferedEditorDraftStorage(
    private val files: EditorDraftStorage,
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val disk = Mutex()
    private val entries = mutableMapOf<EditorDraftKey, Buffer>()

    private var lastSweep: Long? = null

    fun prune() {
        val instant = now()
        if (lastSweep?.let { instant - it in 0 until 24 * 60 * 60 * 1000L } == true) return
        lastSweep = instant
        scope.launch(dispatcher) {
            disk.withLock { runCatching { files.expire(instant - DRAFT_LIFETIME_MILLIS) } }
        }
    }

    fun acquire(key: EditorDraftKey): Buffer {
        prune()
        return entries.getOrPut(key) { Buffer(key) }.also { it.retain() }
    }

    suspend fun flushAll() {
        entries.values.toList().forEach { it.awaitPersisted() }
    }

    fun active(key: EditorDraftKey): Buffer? = entries[key]

    inner class Buffer internal constructor(val key: EditorDraftKey) {
        private var owners = 0
        private var timer: Job? = null
        private var writer: Job? = null
        private var dirty = false
        private val mutableFailures = MutableStateFlow(0)
        val failures = mutableFailures.asStateFlow()
        var draft: EditorDraft? = null
            private set
        private val mutableRevisions = MutableStateFlow(0L)
        val revisions = mutableRevisions.asStateFlow()
        val revision get() = mutableRevisions.value

        private val loading = scope.launch {
            try {
                draft = withContext(dispatcher) {
                    disk.withLock {
                        val saved = files.read(key)
                        if (saved != null && saved.updatedAt <= now() - DRAFT_LIFETIME_MILLIS) {
                            files.write(key, null)
                            null
                        } else saved
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableFailures.value++
            }
            evictIfIdle()
        }

        suspend fun awaitRestored() = loading.join()

        internal fun retain() { owners++ }

        fun release() {
            owners--
            flush()
            evictIfIdle()
        }

        private fun evictIfIdle() {
            if (owners == 0 && !dirty && writer == null && entries[key] === this) {
                entries.remove(key)
            }
        }

        fun stage(fields: Map<EditorDraftField, DraftFieldValue>) {
            check(loading.isCompleted)
            if (entries[key] !== this) return
            val content = fields.takeIf { it.values.any { field -> field.text.isNotEmpty() } }
            if (draft?.fields == content) return
            val previous = draft?.fields.orEmpty()
            draft = content?.let { EditorDraft(now(), it) }
            if (content == null || content.any { (field, value) -> value.text != previous[field]?.text }) {
                mutableRevisions.value++
            }
            dirty = true
            // Bound the unsaved interval even during continuous typing. Clearing is immediate.
            if (draft == null) flush()
            else if (timer == null) timer = scope.launch {
                delay(500)
                timer = null
                flush()
            }
        }

        fun discard() {
            if (draft == null) mutableRevisions.value++ else stage(emptyMap())
        }

        fun whenSaved(action: () -> Unit) {
            scope.launch {
                if (awaitPersisted() && draft != null) action()
            }
        }

        fun flush() {
            timer?.cancel()
            timer = null
            if (!dirty || writer != null) return
            writer = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    // Typing during a slow write starts a new coalescing window. Only a
                    // lifecycle flush or deletion should bypass that window.
                    while (dirty && timer == null) {
                        val snapshot = draft
                        dirty = false
                        try {
                            withContext(dispatcher) { disk.withLock { files.write(key, snapshot) } }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            mutableFailures.value++
                            if (!dirty) {
                                dirty = true
                                break
                            }
                        }
                    }
                } finally {
                    writer = null
                    evictIfIdle()
                }
            }
            writer?.start()
        }

        suspend fun awaitPersisted(): Boolean {
            flush()
            writer?.join()
            return !dirty && writer == null
        }

        /** Pin this version through network/captcha work, even if navigation disposes the editor. */
        fun submission(): Submission {
            retain()
            flush()
            return Submission(this, revision)
        }
    }

    class Submission internal constructor(private val buffer: Buffer, private val version: Long) {
        val account get() = buffer.key.account
        private var completed = false
        fun finish(success: Boolean): Boolean {
            if (completed) return false
            completed = true
            val current = version == buffer.revision
            if (success && current) buffer.discard()
            buffer.release()
            return current
        }
    }
}
