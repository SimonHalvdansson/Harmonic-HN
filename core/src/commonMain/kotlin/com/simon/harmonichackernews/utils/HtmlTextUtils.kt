package com.simon.harmonichackernews.utils

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.parser.Parser
import com.fleeksoft.ksoup.select.Selector

object HtmlTextUtils {
    /** Decode residual entities in already-extracted text without treating literal tags as HTML. */
    fun decodeEntities(text: String): String =
        if ('&' in text) Parser.unescapeEntities(text, false) else text

    fun plainText(inputHtml: String?): String {
        if (inputHtml.isNullOrEmpty()) return ""
        // Return normalized ASCII without allocating a builder or a document.
        var previousWasSpace = true
        for (index in 0 until inputHtml.length) {
            val character = inputHtml[index]
            if (character !in ' '..'~' || character == '<' || character == '&' ||
                (character == ' ' && previousWasSpace)
            ) {
                return simpleCommentText(inputHtml, index) ?: Ksoup.parse(inputHtml).text()
            }
            previousWasSpace = character == ' '
        }
        return if (previousWasSpace) inputHtml.dropLast(1) else inputHtml
    }

    /** Handle HN paragraph separators and common escapes. Leave other HTML to Ksoup. */
    private fun simpleCommentText(text: String, first: Int): String? {
        if (text[first] !in ' '..'~' && !text[first].isLetterOrDigit()) return null
        // Check the tags before copying anything. A link or preformatted block needs the DOM.
        var tag = text.indexOf('<', first)
        while (tag >= 0) {
            if (!text.startsWith("<p>", tag)) return null
            tag = text.indexOf('<', tag + 3)
        }

        val out = StringBuilder(minOf(text.length, 4096))
        out.append(text, 0, first)
        var i = first
        while (i < text.length) {
            val char = text[i]
            when {
                char == ' ' || char == '<' -> {
                    if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
                    i += if (char == ' ') 1 else 3
                }
                // Decode once. An escaped <p> is literal text, not another separator.
                char == '&' -> when {
                    text.startsWith("&#x27;", i) -> { out.append('\''); i += 6 }
                    text.startsWith("&#x2F;", i) -> { out.append('/'); i += 6 }
                    text.startsWith("&quot;", i) -> { out.append('"'); i += 6 }
                    text.startsWith("&gt;", i) -> { out.append('>'); i += 4 }
                    text.startsWith("&lt;", i) -> { out.append('<'); i += 4 }
                    text.startsWith("&amp;", i) -> { out.append('&'); i += 5 }
                    else -> return null
                }
                char in '!'..'~' || char.isLetterOrDigit() -> {
                    out.append(char)
                    i++
                }
                else -> return null
            }
        }
        if (out.lastOrNull() == ' ') out.setLength(out.length - 1)
        return out.toString()
    }

    fun expandShortenedAnchorText(inputHtml: String?): String? {
        if (inputHtml.isNullOrEmpty() || !inputHtml.contains("<a")) return inputHtml

        val document = Ksoup.parse(inputHtml, Parser.htmlParser(), "")
        for (link in document.select(AnchorTextSelector.anchorsWithHref)) {
            val decodedLinkText = plainText(link.text())
            if (!decodedLinkText.endsWith("...")) continue
            val decodedHref = plainText(link.attr("href"))
            val prefix = decodedLinkText.dropLast(3)
            if (decodedHref.startsWith(prefix)) link.text(decodedHref)
        }
        return document.body().html()
    }

    // Initialize only when an input contains anchors; the evaluator is reusable across documents.
    private object AnchorTextSelector {
        val anchorsWithHref = Selector.evaluatorOf("a[href]")
    }

    fun normalizeAndTruncatePlainText(value: String, maximumChars: Int): String =
        // Normalization only removes characters, so these inputs cannot require truncation.
        if (maximumChars <= 0 || value.length <= maximumChars) normalizePlainText(value)
        else normalizeBoundedPlainText(value, maximumChars)

    private fun normalizeBoundedPlainText(value: String, maximumChars: Int): String {
        if (value.isEmpty()) return value
        val limit = maximumChars
        val normalized = StringBuilder(minOf(value.length, limit))
        var pendingSpace = false
        var pendingNewlines = 0
        var index = 0

        fun flushPending() {
            if (pendingNewlines > 0) {
                repeat(minOf(pendingNewlines, 2, limit - normalized.length)) { normalized.append('\n') }
            } else if (pendingSpace && normalized.length < limit) {
                normalized.append(' ')
            }
            pendingSpace = false
            pendingNewlines = 0
        }

        while (index < value.length) {
            val character = value[index++]
            // The final trim would discard all leading Unicode whitespace as well.
            if (normalized.isEmpty() && character.isWhitespace()) continue
            when {
                character == '\r' -> {
                    if (index < value.length && value[index] == '\n') index++
                    pendingSpace = false
                    pendingNewlines++
                }

                character == '\n' -> {
                    pendingSpace = false
                    pendingNewlines++
                }

                character.isCollapsibleHorizontalWhitespace() -> {
                    if (pendingNewlines == 0) pendingSpace = true
                }

                else -> {
                    flushPending()
                    // A non-whitespace character beyond the prefix proves that the final trim
                    // cannot make it fit. Whitespace alone still needs a lookahead to EOF.
                    if (normalized.length == limit && !character.isWhitespace()) {
                        val minimumBoundary = (limit * 0.75f).toInt()
                        val end = (limit - 1 downTo minimumBoundary)
                            .firstOrNull { normalized[it].isWhitespace() }
                            ?: limit
                        return normalized.substring(0, end).trim() + "…"
                    }
                    if (normalized.length < limit) normalized.append(character)
                }
            }
        }

        // Pending ASCII whitespace would be removed by the final trim, so avoid materializing it.
        return normalized.toString().trim()
    }

    private fun normalizePlainText(value: String): String {
        if (value.isEmpty()) return value
        val normalized = StringBuilder(value.length)
        var pendingSpace = false
        var pendingNewlines = 0
        var index = 0

        fun flushPending() {
            if (pendingNewlines > 0) {
                repeat(minOf(pendingNewlines, 2)) { normalized.append('\n') }
            } else if (pendingSpace) {
                normalized.append(' ')
            }
            pendingSpace = false
            pendingNewlines = 0
        }

        while (index < value.length) {
            val character = value[index++]
            when {
                character == '\r' -> {
                    if (index < value.length && value[index] == '\n') index++
                    pendingSpace = false
                    pendingNewlines++
                }

                character == '\n' -> {
                    pendingSpace = false
                    pendingNewlines++
                }

                character.isCollapsibleHorizontalWhitespace() -> {
                    if (pendingNewlines == 0) pendingSpace = true
                }

                else -> {
                    flushPending()
                    normalized.append(character)
                }
            }
        }

        // Pending ASCII whitespace would be removed by the final trim, so avoid materializing it.
        return normalized.toString().trim()
    }

    private fun Char.isCollapsibleHorizontalWhitespace(): Boolean =
        this == ' ' || this == '\t' || this == '\u000B' || this == '\u000C' ||
            this == '\u00A0'
}
