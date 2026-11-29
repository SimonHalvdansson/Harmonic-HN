package com.simon.harmonichackernews.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** App-scoped, bounded storage for parsed cards. Reads on the first-frame path never suspend. */
internal class RecentLinkPreviews(private val capacity: Int = 100) {
    private data class Entry(val request: Request, val preview: LinkPreviewData?)
    private val entries = MutableStateFlow(emptyMap<String, Entry>())

    fun get(url: String, nitterInstance: String? = null): LinkPreviewData? {
        val snapshot = entries.value
        if (snapshot.isEmpty()) return null
        return snapshot[url]?.preview ?: snapshot[key(url, nitterInstance)]?.preview
    }

    fun begin(url: String, nitterInstance: String? = null): Request {
        val key = key(url, nitterInstance)
        val request = Request(key)
        entries.update { current ->
            val updated = LinkedHashMap(current)
            val previous = updated.remove(key)
            updated[key] = Entry(request, previous?.preview)
            if (updated.size > capacity) updated.remove(updated.keys.first())
            updated
        }
        return request
    }

    inner class Request internal constructor(private val key: String) {
        fun complete(preview: LinkPreviewData) {
            entries.update { current ->
                // A newer refresh or a cache clear supersedes this response.
                if (current[key]?.request !== this) current
                else current + (key to Entry(this, preview))
            }
        }
    }

    fun clear() {
        entries.value = emptyMap()
    }

    private fun key(url: String, nitterInstance: String?): String {
        if (nitterInstance != null &&
            (NitterPreview.isConvertibleUrl(url) || NitterPreview.isNitterUrl(url, nitterInstance))
        ) {
            val page = NitterPreview.statusId(url) ?: url
            return "nitter:${NitterInstance.effectiveUrl(nitterInstance)}:$page"
        }
        return ArxivLinkPreview.arxivId(url)?.let { "arxiv:$it" } ?: url
    }
}
