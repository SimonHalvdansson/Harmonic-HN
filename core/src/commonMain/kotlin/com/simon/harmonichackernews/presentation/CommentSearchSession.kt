package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.utils.HtmlTextUtils
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Builds a search index only while search is open, using immutable thread content on a worker. */
internal class CommentSearchSession(
    private val scope: CoroutineScope,
    private val thread: CommentThreadStore,
    private val dispatcher: CoroutineDispatcher,
    private val parseText: suspend (String) -> String = { HtmlTextUtils.plainText(it).lowercase() },
) {
    private var job: Job? = null
    private var index: Map<Int, SearchableCommentText> = emptyMap()
    private var indexedRevision: Long? = null

    fun setActive(active: Boolean) {
        if (!active) {
            job?.cancel()
            job = null
            thread.setSearchPreparing(false)
            thread.setSearchQuery("")
            return
        }
        if (job?.isActive == true) return
        thread.setSearchPreparing(true)
        job = scope.launch {
            thread.state.map { it.allComments }.distinctUntilChanged { old, new -> old === new }.collectLatest { source ->
                val state = thread.state.value
                if (state.allComments !== source) return@collectLatest
                thread.setSearchPreparing(true)
                val previous = index
                // Search edits do not change the thread revision. Reopening the same snapshot
                // needs no dispatcher round trip. Duplicate IDs still take the rebuild path.
                val unchanged = indexedRevision == state.revision && previous.size == source.lastIndex
                val prepared = if (unchanged) previous else withContext(dispatcher) {
                    // Search results follow thread order. Reuse the index if every row still matches.
                    if (previous.describes(source)) return@withContext previous
                    buildMap((source.size - 1).coerceAtLeast(0)) {
                        for (i in 1..<source.size) {
                            val item = source[i]
                            coroutineContext.ensureActive()
                            val html = item.expandedAnchorText.orEmpty()
                            put(item.id, previous[item.id]?.takeIf { it.source == html }
                                ?: SearchableCommentText(html, parseText(html)))
                        }
                    }
                }
                index = prepared
                indexedRevision = state.revision
                thread.installSearchIndex(source, prepared)
            }
        }
    }

    private suspend fun Map<Int, SearchableCommentText>.describes(source: List<PortableCommentItem>): Boolean {
        if (size != source.size - 1) return false // Skip the story header.
        var i = 1
        return all { (id, cached) ->
            coroutineContext.ensureActive()
            val item = source[i++]
            id == item.id && cached.source == item.expandedAnchorText.orEmpty()
        }
    }
}
