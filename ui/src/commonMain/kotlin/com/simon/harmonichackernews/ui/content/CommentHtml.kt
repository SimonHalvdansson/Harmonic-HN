package com.simon.harmonichackernews.ui.content

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Element
import com.fleeksoft.ksoup.nodes.Node
import com.fleeksoft.ksoup.nodes.TextNode

fun htmlAnnotatedString(
    html: String,
    linkColor: Color,
    linkListener: LinkInteractionListener,
    highlightQuotes: Boolean = true,
    retainQuoteDecoration: Boolean = false,
): AnnotatedString = runCatching {
    val prepared = CommentHtmlTextCache.get(html, highlightQuotes, retainQuoteDecoration)
    bindCommentLinks(prepared, linkColor, linkListener)
}.getOrElse { AnnotatedString(Ksoup.parse(html).text()) }

internal fun preparedCommentText(
    html: String,
    highlightQuotes: Boolean,
    retainQuoteDecoration: Boolean,
): AnnotatedString = preparedCommentContent(html).text(highlightQuotes, retainQuoteDecoration)

internal fun preparedCommentContent(html: String): PreparedCommentHtml = runCatching {
    CommentHtmlTextCache.getPrepared(html)
}.getOrElse { PreparedCommentHtml(AnnotatedString(Ksoup.parse(html).text())) }

internal fun AnnotatedString.hasCommentLinks(): Boolean =
    hasStringAnnotations(COMMENT_URL_TAG, 0, length)

internal fun bindCommentLinks(
    prepared: AnnotatedString,
    linkColor: Color,
    linkListener: LinkInteractionListener,
): AnnotatedString {
    val links = prepared.getStringAnnotations(COMMENT_URL_TAG, 0, prepared.length)
    // Most comments have no links to bind. Their cached text already contains every style.
    if (links.isEmpty()) {
        return prepared
    }
    val linkStyles = TextLinkStyles(
        SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
    )
    return buildAnnotatedString {
        append(prepared)
        links.forEach { link ->
            addLink(
                LinkAnnotation.Url(
                    url = link.item,
                    styles = linkStyles,
                    linkInteractionListener = linkListener,
                ),
                link.start,
                link.end,
            )
        }
    }
}

/** No theme, listener, mutable DOM, or screen references are retained in the prepared text. */
internal fun prepareCommentHtml(html: String): AnnotatedString = prepareCommentHtml(html, true)

internal fun prepareCommentHtml(html: String, highlightQuotes: Boolean): AnnotatedString =
    parseCommentHtml(html).let { if (highlightQuotes) it.withHighlightedQuotedLines() else it }

/** All quote presentations share one HTML parse and one cache entry. No bound link listeners. */
@Immutable
internal data class PreparedCommentHtml(
    val plain: AnnotatedString,
    val highlighted: AnnotatedString = plain,
    val decoratedPlain: AnnotatedString = plain,
) {
    // Quote-free content shares all three text variants, so no annotation scan is needed in UI.
    val hasQuotes: Boolean get() = highlighted !== plain || decoratedPlain !== plain

    fun text(highlightQuotes: Boolean, retainQuoteDecoration: Boolean = false): AnnotatedString = when {
        highlightQuotes -> highlighted
        retainQuoteDecoration -> decoratedPlain
        else -> plain
    }

    // Keep the previous conservative allowance for ordinary text, and account for quote variants.
    fun weightedChars(sourceLength: Int): Int = maxOf(
        sourceLength * 3,
        sourceLength + plain.length +
            (if (highlighted === plain) 0 else highlighted.length) +
            (if (decoratedPlain === plain) 0 else decoratedPlain.length),
    )
}

internal fun prepareCommentHtmlContent(html: String): PreparedCommentHtml {
    val plain = parseCommentHtml(html)
    val quotes = plain.quotedLines()
    if (quotes.isEmpty()) return PreparedCommentHtml(plain)
    return PreparedCommentHtml(
        plain = plain,
        highlighted = plain.withHighlightedQuotedLines(quotes, removeMarkers = true),
        decoratedPlain = plain.withHighlightedQuotedLines(quotes, removeMarkers = false),
    )
}

private fun parseCommentHtml(html: String): AnnotatedString {
    simpleCommentText(html)?.let { return AnnotatedString(it) }
    val document = Ksoup.parse(preserveLegacyCommentParagraphSpacing(html))
    return buildAnnotatedString {
        val renderer = CommentHtmlRenderer(this)
        val body = document.body()
        for (index in 0 until body.childNodeSize()) renderer.appendNode(body.childNode(index))
    }.trimmedCommentText()
}

/** Plain HN prose, its literal paragraph separator, and the character references HN emits. */
private fun simpleCommentText(html: String): String? {
    // Ksoup handles nulls specially and uses U+FFFF as its end-of-input sentinel.
    if ('\u0000' in html || '\uffff' in html) return null
    val firstTag = html.indexOf('<')
    var tag = firstTag
    while (tag >= 0) {
        if (!html.startsWith("<p>", tag)) return null
        tag = html.indexOf('<', tag + 3)
    }
    val text = collapseHtmlWhitespace(html)
    // Match the renderer's ordinary-space trimming beside breaks. Decode character references
    // afterward so literal text such as &lt;p&gt; never becomes a paragraph separator.
    val paragraphs = if (firstTag < 0) text else {
        text.replace(" <p>", "<p>").replace("<p> ", "<p>").replace("<p>", "\n\n")
    }
    return decodeHnEntities(paragraphs)?.trim()
}

private fun decodeHnEntities(text: String): String? {
    var amp = text.indexOf('&')
    if (amp < 0) return text
    return buildString(text.length) {
        var start = 0
        while (amp >= 0) {
            append(text, start, amp)
            val end = text.indexOf(';', amp + 1)
            if (end < 0 || end - amp > 5) return null
            val character = when (text.substring(amp + 1, end)) {
                "#x27" -> '\''
                "#x2F" -> '/'
                "quot" -> '"'
                "gt" -> '>'
                "lt" -> '<'
                "amp" -> '&'
                else -> return null
            }
            append(character)
            start = end + 1
            amp = text.indexOf('&', start)
        }
        append(text, start, text.length)
    }
}

private const val COMMENT_URL_TAG = "harmonic-comment-url"
internal const val COMMENT_MONO_BLOCK_TAG = "harmonic-comment-mono-block"
internal const val COMMENT_QUOTE_TAG = "harmonic-comment-quote"

/** Mark HN's leading > quote paragraphs without altering links or inline formatting. */
internal fun AnnotatedString.withHighlightedQuotedLines(removeMarkers: Boolean = true): AnnotatedString {
    return withHighlightedQuotedLines(quotedLines(), removeMarkers)
}

private data class QuotedLine(val start: Int, val contentStart: Int, val end: Int)

private fun AnnotatedString.quotedLines(): List<QuotedLine> {
    if ('>' !in text) return emptyList()
    val sourceText = text
    val codeSpans = spanStyles.filter { it.item.fontFamily == FontFamily.Monospace }
    return buildList {
        var lineStart = 0
        while (lineStart < sourceText.length) {
            val lineEnd = sourceText.indexOf('\n', lineStart).let { if (it < 0) sourceText.length else it }
            var marker = lineStart
            while (marker < lineEnd && marker - lineStart < 3 && sourceText[marker] == ' ') marker++
            if (marker < lineEnd && sourceText[marker] == '>' &&
                codeSpans.none { it.start <= marker && it.end > marker }
            ) {
                var contentStart = marker
                while (contentStart < lineEnd && sourceText[contentStart] == '>') contentStart++
                if (contentStart < lineEnd && sourceText[contentStart] == ' ') contentStart++
                add(QuotedLine(lineStart, contentStart, lineEnd))
            }
            lineStart = if (lineEnd < sourceText.length) lineEnd + 1 else sourceText.length
        }
    }
}

private fun AnnotatedString.withHighlightedQuotedLines(
    quotes: List<QuotedLine>,
    removeMarkers: Boolean,
): AnnotatedString {
    if (quotes.isEmpty()) return this
    return buildAnnotatedString {
        var copiedThrough = 0
        quotes.forEach { quote ->
            append(this@withHighlightedQuotedLines, copiedThrough, quote.start)
            val start = length
            append(this@withHighlightedQuotedLines, if (removeMarkers) quote.contentStart else quote.start, quote.end)
            if (length > start) {
                // ParagraphStyle would add implicit paragraph breaks; draw the decoration instead.
                addStringAnnotation(COMMENT_QUOTE_TAG, "quote", start, length)
            }
            copiedThrough = quote.end
        }
        append(this@withHighlightedQuotedLines, copiedThrough, this@withHighlightedQuotedLines.length)
    }
}

/** Split only at blank lines adjacent to quotes, preserving inline annotations. */
internal fun AnnotatedString.quoteSpacedSegments(): List<AnnotatedString> {
    val quotes = getStringAnnotations(COMMENT_QUOTE_TAG, 0, length)
    if (quotes.isEmpty()) return listOf(this)
    val blankLines = IntArray(quotes.size * 2)
    var boundaryCount = 0
    quotes.forEach { quote ->
        if (quote.start >= 2 && text[quote.start - 2] == '\n' && text[quote.start - 1] == '\n') {
            blankLines[boundaryCount++] = quote.start - 2
        }
        if (quote.end + 1 < length && text[quote.end] == '\n' && text[quote.end + 1] == '\n') {
            blankLines[boundaryCount++] = quote.end
        }
    }
    if (boundaryCount == 0) return listOf(this)
    blankLines.sort(0, boundaryCount)
    return buildList {
        var copiedThrough = 0
        for (boundaryIndex in 0 until boundaryCount) {
            val index = blankLines[boundaryIndex]
            // With three newlines, the separators beside two quotes overlap. Keep the extra
            // authored newline in the next segment rather than slicing backwards over it.
            if (index < copiedThrough) continue
            add(this@quoteSpacedSegments.subSequence(copiedThrough, index))
            copiedThrough = index + 2
        }
        add(this@quoteSpacedSegments.subSequence(copiedThrough, this@quoteSpacedSegments.length))
    }
}

/** Isolate quote lines so padding never indents an adjacent unquoted reply. */
internal fun AnnotatedString.quotePaddingSegments(): List<AnnotatedString> {
    val quotes = getStringAnnotations(COMMENT_QUOTE_TAG, 0, length)
    if (quotes.isEmpty()) return listOf(this)
    val boundaries = IntArray(quotes.size * 2)
    var boundaryCount = 0
    quotes.forEach { quote ->
        repeat(2) { side ->
            val index = if (side == 0) quote.start - 1 else quote.end
            if (index > 0 && index < length - 1 && text[index] == '\n' &&
                text[index - 1] != '\n' && text[index + 1] != '\n'
            ) boundaries[boundaryCount++] = index
        }
    }
    if (boundaryCount == 0) return listOf(this)
    boundaries.sort(0, boundaryCount)
    return buildList {
        var start = 0
        for (boundaryIndex in 0 until boundaryCount) {
            val end = boundaries[boundaryIndex]
            if (end < start) continue // Adjacent/overlapping quote annotations share boundaries.
            add(this@quotePaddingSegments.subSequence(start, end))
            start = end + 1
        }
        add(this@quotePaddingSegments.subSequence(start, length))
    }
}

private class CommentHtmlRenderer(private val builder: AnnotatedString.Builder) {
    private var pendingCodeBoundary = false
    // Keep just the tail needed for spacing; materializing the entire builder per text node
    // repeatedly copied all preceding text and spans in formatting-heavy comments.
    private var trailingLineBreaks = 0

    private fun appendText(text: String) {
        builder.append(text)
        if (text.isEmpty()) return
        var breaks = 0
        var index = text.lastIndex
        while (index >= 0 && text[index] == '\n' && breaks < 2) {
            breaks++
            index--
        }
        trailingLineBreaks = if (index < 0) (trailingLineBreaks + breaks).coerceAtMost(2) else breaks
    }

    private fun ensureCodeBlockBoundary() {
        if (builder.length == 0) return
        repeat(2 - trailingLineBreaks) { appendText("\n") }
    }

    fun appendNode(node: Node, convertedCode: Boolean = false, preformatted: Boolean = false): Unit = with(builder) {
        when (node) {
            is TextNode -> {
                // Converted code stores authored spaces as NBSP and line breaks as <br>.
                // Ksoup may insert ordinary whitespace when expanding shortened links.
                var text = node.getWholeText()
                if (convertedCode) {
                    text = text.filterNot { it == ' ' || it == '\n' || it == '\r' }
                        // Compose preserves ordinary spaces, so restore word-wrap opportunities
                        // after removing whitespace introduced by HTML serialization.
                        .replace('\u00a0', ' ')
                } else if (!preformatted) {
                    text = collapseHtmlWhitespace(text)
                    if (length == 0 || trailingLineBreaks > 0) text = text.trimStart(' ')
                    val nextTag = (node.nextSibling() as? Element)?.normalName()
                    if (nextTag == "p" || nextTag == "br" || nextTag == "pre" || nextTag == "div") {
                        text = text.trimEnd(' ')
                    }
                }
                if (pendingCodeBoundary) {
                    text = text.trimStart()
                    if (text.isEmpty()) return
                    ensureCodeBlockBoundary()
                    pendingCodeBoundary = false
                }
                appendText(text)
            }
            is Element -> {
                val tag = node.normalName()
                if (tag == "script" || tag == "style") return
                if (tag == "br") {
                    if (!pendingCodeBoundary) appendText("\n")
                    return
                }

                val convertedCodeElement = if (tag == "div") {
                    node.childElementsList().singleOrNull()?.takeIf { it.normalName() == "tt" }
                } else null
                val codeBlock = tag == "pre" || convertedCodeElement != null
                if (codeBlock || pendingCodeBoundary) {
                    ensureCodeBlockBoundary()
                    pendingCodeBoundary = false
                }

                val start = length
                val style = htmlSpanStyle(tag)
                if (style != null) pushStyle(style)
                if (convertedCodeElement != null) {
                    appendNode(convertedCodeElement, convertedCode = true, preformatted = preformatted)
                } else {
                    val preserveWhitespace = preformatted || tag == "pre" || tag == "code" || tag == "tt"
                    for (index in 0 until node.childNodeSize()) {
                        appendNode(node.childNode(index), convertedCode, preserveWhitespace)
                    }
                }
                if (style != null) pop()
                val end = length
                if (tag == "a" && start < end) {
                    val url = node.attr("href").trim()
                    if (url.isNotEmpty()) addStringAnnotation(COMMENT_URL_TAG, url, start, end)
                }
                if (codeBlock) {
                    if (start < end && !preformatted && !convertedCode) {
                        addStringAnnotation(COMMENT_MONO_BLOCK_TAG, "", start, end)
                    }
                    pendingCodeBoundary = true
                }
            }
        }
    }
}

/** Same five HTML whitespace characters as the renderer's original regex, including form feed. */
private fun Char.isCollapsibleHtmlWhitespace(): Boolean =
    this == ' ' || this == '\t' || this == '\r' || this == '\n' || this == '\u000c'

private fun collapseHtmlWhitespace(text: String): String {
    var previousSpace = false
    var needsCollapse = false
    for (character in text) {
        if (character.isCollapsibleHtmlWhitespace()) {
            if (character != ' ' || previousSpace) {
                needsCollapse = true
                break
            }
            previousSpace = true
        } else previousSpace = false
    }
    if (!needsCollapse) return text
    return buildString(text.length) {
        var inWhitespace = false
        for (character in text) {
            if (character.isCollapsibleHtmlWhitespace()) {
                if (!inWhitespace) append(' ')
                inWhitespace = true
            } else {
                append(character)
                inWhitespace = false
            }
        }
    }
}

// SpanStyle is immutable. All comments can share these style values without sharing ranges.
private object CommentHtmlStyles {
    val bold = SpanStyle(fontWeight = FontWeight.Bold)
    val italic = SpanStyle(fontStyle = FontStyle.Italic)
    val underline = SpanStyle(textDecoration = TextDecoration.Underline)
    val strike = SpanStyle(textDecoration = TextDecoration.LineThrough)
    val code = SpanStyle(fontFamily = FontFamily.Monospace)
    val small = SpanStyle(fontSize = 0.8.em)
}

private fun htmlSpanStyle(tag: String): SpanStyle? = when (tag) {
    "b", "strong" -> CommentHtmlStyles.bold
    "i", "em" -> CommentHtmlStyles.italic
    "u" -> CommentHtmlStyles.underline
    "s", "strike", "del" -> CommentHtmlStyles.strike
    "pre", "code", "tt" -> CommentHtmlStyles.code
    "small" -> CommentHtmlStyles.small
    else -> null
}

internal fun AnnotatedString.trimmedCommentText(): AnnotatedString {
    // Do not trim indentation or trailing whitespace belonging to preformatted code.
    var codeStart = length
    var codeEnd = 0
    val spans = spanStyles
    for (index in spans.indices) {
        val span = spans[index]
        if (span.item.fontFamily == FontFamily.Monospace) {
            codeStart = minOf(codeStart, span.start)
            codeEnd = maxOf(codeEnd, span.end)
        }
    }
    val start = minOf(
        text.indexOfFirst { !it.isWhitespace() }.takeIf { it >= 0 } ?: length,
        codeStart,
    )
    val end = maxOf(
        text.indexOfLast { !it.isWhitespace() } + 1,
        codeEnd,
    )
    if (start >= end) return AnnotatedString("")
    return subSequence(start, end)
}

internal fun preserveLegacyCommentParagraphSpacing(html: String): String = html
    .replace(formattedCommentParagraphStartPattern, "<br><br>")
    .replace(commentParagraphStartPattern, "<br><br>")
    .replace(commentParagraphBoundaryPattern, "</p><br><p")
    .replace(commentDivBoundaryPattern, "</div><br><div")

private val commentParagraphStartPattern = Regex("<p\\s*>", RegexOption.IGNORE_CASE)
private val formattedCommentParagraphStartPattern = Regex("[\\r\\n]+[ \\t]*<p\\s*>", RegexOption.IGNORE_CASE)
private val commentParagraphBoundaryPattern = Regex("</p>\\s*<p", RegexOption.IGNORE_CASE)
private val commentDivBoundaryPattern = Regex("</div>\\s*<div", RegexOption.IGNORE_CASE)
