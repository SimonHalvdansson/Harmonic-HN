package com.simon.harmonichackernews.settings

/** Search metadata is separate from preference values: accounts, keys and user data are never indexed. */
data class SettingsSearchEntry(
    val id: String,
    val screenRoute: String,
    val title: String,
    val path: List<String>,
    val keywords: String = "",
    val settingTitle: String? = title,
    val aliases: List<String> = emptyList(),
)

/** A small, pre-tokenized offline index. Every query word must match, in any order. */
class SettingsSearchIndex(entries: List<SettingsSearchEntry>) {
    private class IndexedEntry(
        val entry: SettingsSearchEntry,
        val title: Words,
        val keywords: Words,
        val path: Words,
        val aliases: List<String>,
    )

    /** Normalization leaves exactly one space between words. Keep their offsets in one string. */
    private class Words(val text: String) {
        private val starts = IntArray(1 + text.count { it == ' ' }).apply {
            for (i in 1 until size) this[i] = text.indexOf(' ', this[i - 1]) + 1
        }

        fun match(term: String, exact: Int, prefix: Int): Int? {
            var best: Int? = null
            for (start in starts) {
                if (!text.startsWith(term, start)) continue
                val end = start + term.length
                if (exact == prefix || end == text.length || text[end] == ' ') return exact
                best = prefix
            }
            return best
        }
    }

    private val indexed: List<IndexedEntry>

    init {
        val paths = mutableMapOf<List<String>, Words>()
        indexed = entries.map { entry ->
            val keywords = if (entry.aliases.isEmpty()) {
                entry.keywords
            } else {
                entry.keywords + " " + entry.aliases.joinToString(" ")
            }
            IndexedEntry(
                entry = entry,
                title = Words(normalize(entry.title)),
                keywords = Words(normalize(keywords)),
                path = paths.getOrPut(entry.path) { Words(normalize(entry.path.joinToString(" "))) },
                aliases = if (entry.aliases.isEmpty()) emptyList() else entry.aliases.map(::normalize),
            )
        }
    }

    fun search(query: String): List<SettingsSearchEntry> {
        val normalized = normalize(query)
        if (normalized.isEmpty()) return emptyList()
        val terms = normalized.split(' ').distinct()
        return indexed.mapNotNull { indexed ->
            var score = 0
            for (term in terms) {
                score += indexed.title.match(term, exact = 100, prefix = 80)
                    ?: indexed.keywords.match(term, exact = 60, prefix = 50)
                    ?: indexed.path.match(term, exact = 20, prefix = 20)
                    ?: return@mapNotNull null
            }
            score += when {
                indexed.title.text == normalized -> 1000
                normalized in indexed.aliases -> 1000
                indexed.title.text.startsWith(normalized) -> 500
                indexed.title.text.contains(normalized) -> 200
                else -> 0
            }
            indexed.entry to score
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun normalize(value: String): String {
        // Lowercase the whole string to retain expansions and contextual Unicode casing.
        val lower = value.lowercase()
        if (lower.firstOrNull() != ' ' && lower.lastOrNull() != ' ' && "  " !in lower &&
            lower.all { it == ' ' || it.isLetterOrDigit() }
        ) return lower

        return buildString(lower.length) {
            var pendingSpace = false
            for (character in lower) {
                if (character.isLetterOrDigit()) {
                    if (pendingSpace) append(' ')
                    append(character)
                    pendingSpace = false
                } else {
                    pendingSpace = isNotEmpty()
                }
            }
        }
    }
}
