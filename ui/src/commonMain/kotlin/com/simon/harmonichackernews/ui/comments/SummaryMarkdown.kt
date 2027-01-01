package com.simon.harmonichackernews.ui.comments

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import com.simon.harmonichackernews.network.toNetworkUrlOrNull
import kotlin.math.roundToInt

@Composable
internal fun SummaryMarkdownText(
    markdown: String,
    color: Color,
    linkColor: Color,
    fontFamily: FontFamily,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    onOpenLink: (String) -> Unit,
    baseUrl: String? = null,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    enableBoldFormatting: Boolean = true,
    animateStreamingText: Boolean = false,
    animationContentKey: Any? = null,
    onOverflowChanged: ((Boolean) -> Unit)? = null,
) {
    val rows = remember(markdown, animateStreamingText) { summaryMarkdownRows(markdown, animateStreamingText) }
    // Keep a streamed introduction in the same layout when a later chunk starts a list.
    // Bound the number of Text nodes for unusually long release notes or provider output.
    if (rows.size > MAX_LAYOUT_ROWS ||
        (!animateStreamingText && animationContentKey == null && rows.none { it.marker.isNotEmpty() })
    ) {
        val rendered = remember(rows, linkColor, enableBoldFormatting, baseUrl, onOpenLink, animateStreamingText) {
            rows.annotated(linkColor, enableBoldFormatting, baseUrl, onOpenLink, animateStreamingText)
        }
        SummaryMarkdownRenderedText(
            rendered = rendered,
            color = color,
            fontFamily = fontFamily,
            fontSize = fontSize,
            lineHeight = lineHeight,
            modifier = modifier,
            maxLines = maxLines,
            overflow = overflow,
            animateStreamingText = animateStreamingText,
            animationContentKey = animationContentKey,
            onOverflowChanged = onOverflowChanged,
        )
        return
    }
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val bodyStyle = LocalTextStyle.current.copy(fontFamily = fontFamily, fontSize = fontSize, lineHeight = lineHeight)
    val indentStep = with(density) { (fontSize.toPx() * 1.25f).roundToInt() }
    BoxWithConstraints(modifier) {
        val availableWidth = constraints.maxWidth
        Column {
            var remainingLines = maxLines
            var truncated = false
            rows.forEachIndexed { index, row ->
                if (remainingLines <= 0) {
                    truncated = true
                    return@forEachIndexed
                }
                // Measure each distinct marker independently. A new numbered or task item
                // must never shift or rewrap the already visible part of a stream.
                val markerWidth = remember(row.marker, bodyStyle, textMeasurer) {
                    fun width(text: String) = textMeasurer.measure(text, style = bodyStyle, maxLines = 1).size.width
                    when (row.marker) {
                        "" -> 0
                        "☑ ", "☐ " -> maxOf(width("☑ "), width("☐ "))
                        else -> width(row.marker)
                    }
                }
                val indent = (row.depth * indentStep).coerceAtMost(availableWidth / 3)
                val textWidth = (availableWidth - markerWidth - indent).coerceAtLeast(0)
                val allowedLines = remainingLines
                val streaming = animateStreamingText && index == rows.lastIndex
                val prepared = remember(row, linkColor, enableBoldFormatting, baseUrl, onOpenLink, streaming) {
                    buildAnnotatedString {
                        appendMarkdownRow(row, linkColor, enableBoldFormatting, streaming)
                    }.bindMarkdownLinks(baseUrl, onOpenLink)
                }
                val lineCount = if (maxLines == Int.MAX_VALUE) 0 else textMeasurer.measure(
                    text = prepared,
                    style = bodyStyle,
                    constraints = Constraints(maxWidth = textWidth),
                ).lineCount
                remainingLines -= lineCount
                if (lineCount > allowedLines) truncated = true
                val rendered = if (remainingLines == 0 && index < rows.lastIndex &&
                    overflow == TextOverflow.Ellipsis) prepared + AnnotatedString("…") else prepared
                Row(Modifier.fillMaxWidth().padding(start = with(density) { indent.toDp() })) {
                    if (row.marker.isNotEmpty()) {
                        SummaryMarkdownRenderedText(
                            rendered = AnnotatedString(
                                if (streaming && rendered.text.isBlank()) "" else row.marker,
                            ),
                            animateStreamingText = animateStreamingText,
                            animationContentKey = animationContentKey to index,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.width(with(density) { markerWidth.toDp() }),
                            color = color,
                            fontFamily = fontFamily,
                            fontSize = fontSize,
                            lineHeight = lineHeight,
                        )
                    }
                    SummaryMarkdownRenderedText(
                        rendered = rendered,
                        maxLines = allowedLines,
                        overflow = overflow,
                        color = color,
                        fontFamily = fontFamily,
                        fontSize = fontSize,
                        lineHeight = lineHeight,
                        modifier = Modifier.weight(1f),
                        animateStreamingText = animateStreamingText,
                        animationContentKey = animationContentKey to index,
                    )
                }
            }
            SideEffect { onOverflowChanged?.invoke(truncated) }
        }
    }
}

@Composable
private fun SummaryMarkdownRenderedText(
    rendered: AnnotatedString,
    color: Color,
    fontFamily: FontFamily,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    overflow: TextOverflow = TextOverflow.Clip,
    animateStreamingText: Boolean = false,
    animationContentKey: Any? = null,
    onOverflowChanged: ((Boolean) -> Unit)? = null,
) {
    val history = remember(animationContentKey) { StreamingTextHistory() }
    val fadeRange = remember(animationContentKey, rendered.text, animateStreamingText) {
        streamingTextFadeRange(
            previous = history.renderedText,
            current = rendered.text,
            streaming = animateStreamingText,
            wasStreaming = history.streaming,
        )
    }
    SideEffect {
        history.renderedText = rendered.text
        history.streaming = animateStreamingText
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    // Static rows and updates with no new characters need no animation or coroutine.
    val fadeModifier = if (fadeRange == null) Modifier else {
        val fadeAlpha = remember(animationContentKey, rendered.text, animateStreamingText) {
            Animatable(0f)
        }
        LaunchedEffect(fadeAlpha) {
            fadeAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = STREAMING_TEXT_FADE_MILLIS,
                    easing = LinearOutSlowInEasing,
                ),
            )
        }
        val fading by remember(fadeAlpha) { derivedStateOf { fadeAlpha.value < 1f } }
        if (fading) Modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithCache {
                // Text may add link styles to its layout input. Match characters, not annotations.
                val path = layout?.takeIf { it.layoutInput.text.text == rendered.text }
                    ?.getPathForRange(fadeRange.first, fadeRange.last + 1)
                onDrawWithContent {
                    drawContent()
                    // Read animation state only while drawing. Keep text, links and layout stable.
                    if (path != null) drawPath(
                        path, Color.Black, alpha = 1f - fadeAlpha.value, blendMode = BlendMode.DstOut,
                    )
                }
            } else Modifier
    }
    Text(
        onTextLayout = {
            layout = it
            onOverflowChanged?.invoke(it.hasVisualOverflow)
        },
        text = rendered,
        softWrap = softWrap,
        modifier = modifier.then(fadeModifier),
        color = color,
        fontFamily = fontFamily,
        fontSize = fontSize,
        lineHeight = lineHeight,
        maxLines = maxLines,
        overflow = overflow,
    )
}

internal data class SummaryMarkdownRow(
    val marker: String,
    val content: String,
    val depth: Int = 0,
    val code: Boolean = false,
)

/**
 * A list item owns a row, including its wrapped lines. In a single Compose Text, changing
 * ParagraphStyle at a newline inserts another visual line and the first-line indent only
 * applies to the first sibling. Keep markers separate even in mixed summaries.
 */
internal fun summaryMarkdownRows(markdown: String, streaming: Boolean = false): List<SummaryMarkdownRow> {
    if (markdown.length > MAX_FORMATTED_MARKDOWN_CHARS) return listOf(SummaryMarkdownRow("", markdown))
    val text = markdown.stripMarkdownHtmlComments().trimEnd()
    if (text.isEmpty()) return emptyList()
    val lines = text.lineSequence().iterator()
    val rows = mutableListOf<SummaryMarkdownRow>()
    val margins = mutableListOf<Int>()
    var inFence = false
    var blank = false
    var lineNumber = 0
    while (lines.hasNext()) {
        val line = lines.next().trimEnd()
        if (lineNumber == 0 && line.isEmpty()) continue
        lineNumber++
        val lastLine = !lines.hasNext()
        val trimmed = line.trimStart()
        val partial = streaming && lastLine
        if (trimmed.startsWith("```")) {
            if (blank) rows.add(SummaryMarkdownRow("", ""))
            blank = false
            margins.clear()
            inFence = !inFence
            continue
        }
        if (inFence) {
            if (partial && (trimmed == "`" || trimmed == "``")) continue
            rows.add(SummaryMarkdownRow("", line, code = true))
            continue
        }
        if (trimmed.isEmpty()) {
            blank = true
            continue
        }
        val bullet = trimmed.markdownBulletItemContent()
        val numbered = trimmed.markdownNumberedItemContent()
        val incomplete = (streaming || lineNumber > 1) && lastLine && trimmed in INCOMPLETE_BULLET_MARKERS
        val listItem = bullet != null || numbered != null || incomplete
        if (blank) {
            // Retain paragraph breaks but compact provider-inserted blank lines within lists.
            val previous = rows.lastOrNull()
            if (previous != null && !(listItem && margins.isNotEmpty()) &&
                (previous.code || !previous.content.isMarkdownHeading())
            ) {
                rows.add(SummaryMarkdownRow("", ""))
                margins.clear()
            }
            blank = false
        }
        val columns = line.markdownIndentColumns()
        if (!listItem) {
            // Indented continuation lines belong to the preceding item.
            if (margins.isNotEmpty() && columns >= margins.last() + 2) {
                rows.add(SummaryMarkdownRow("", trimmed, depth = margins.size))
            } else {
                margins.clear()
                rows.add(SummaryMarkdownRow("", if (rows.isEmpty()) trimmed else line))
            }
            continue
        }
        // An equally indented list can have a leading margin. One level is one increase
        // in indentation, whether the provider uses two spaces, four spaces or tabs.
        while (margins.isNotEmpty() && columns < margins.last()) margins.removeAt(margins.lastIndex)
        if (margins.isEmpty() || columns >= margins.last() + 2) margins.add(columns)
        val depth = margins.lastIndex
        val task = bullet?.markdownTaskItemContent(partial)
        val marker = when {
            task != null -> task.first
            numbered != null -> "${numbered.first}. "
            depth > 0 -> "◦ "
            else -> "• "
        }
        rows.add(SummaryMarkdownRow(marker, task?.second ?: numbered?.second ?: bullet.orEmpty(), depth))
    }
    return rows
}

internal fun streamingTextFadeRange(
    previous: String,
    current: String,
    streaming: Boolean,
    wasStreaming: Boolean,
): IntRange? {
    if ((!streaming && !wasStreaming) || current.isEmpty() || current == previous) return null
    var commonPrefixLength = 0
    val limit = minOf(previous.length, current.length)
    while (commonPrefixLength < limit && previous[commonPrefixLength] == current[commonPrefixLength]) {
        commonPrefixLength++
    }
    // Match commonPrefixWith's code-point boundary without allocating the prefix string.
    if (commonPrefixLength > 0 && previous[commonPrefixLength - 1].isHighSurrogate() &&
        ((commonPrefixLength < previous.length && previous[commonPrefixLength].isLowSurrogate()) ||
            (commonPrefixLength < current.length && current[commonPrefixLength].isLowSurrogate()))
    ) commonPrefixLength--
    if (commonPrefixLength >= current.length) return null
    return commonPrefixLength until current.length
}

private class StreamingTextHistory(
    var renderedText: String = "",
    var streaming: Boolean = false,
)

/** Renders the compact Markdown subset requested from summary providers. */
internal fun summaryMarkdownAnnotatedString(
    markdown: String,
    linkColor: Color = Color.Unspecified,
    enableBoldFormatting: Boolean = true,
    baseUrl: String? = null,
    onOpenLink: ((String) -> Unit)? = null,
    streaming: Boolean = false,
): AnnotatedString = summaryMarkdownRows(markdown, streaming).annotated(
    linkColor, enableBoldFormatting, baseUrl, onOpenLink, streaming,
)

private fun List<SummaryMarkdownRow>.annotated(
    linkColor: Color,
    enableBoldFormatting: Boolean,
    baseUrl: String?,
    onOpenLink: ((String) -> Unit)?,
    streaming: Boolean = false,
): AnnotatedString = buildAnnotatedString {
    this@annotated.forEachIndexed { index, row ->
        if (index > 0) append('\n')
        append(row.marker)
        appendMarkdownRow(row, linkColor, enableBoldFormatting, streaming && index == this@annotated.lastIndex)
    }
}.bindMarkdownLinks(baseUrl, onOpenLink)

private fun AnnotatedString.Builder.appendMarkdownRow(
    row: SummaryMarkdownRow,
    linkColor: Color,
    enableBoldFormatting: Boolean,
    streaming: Boolean,
) {
    val line = row.content
    if (line.length > MAX_FORMATTED_MARKDOWN_CHARS) {
        append(line)
        return
    }
    val trimmed = line.trimStart()
    when {
        row.code -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(line) }
        trimmed.isMarkdownHeading() -> {
            val heading = trimmed.trimStart('#').trimStart()
            if (enableBoldFormatting) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendSummaryMarkdownInline(heading, linkColor, true, streaming)
                }
            } else {
                appendSummaryMarkdownInline(heading, linkColor, false, streaming)
            }
        }
        trimmed.startsWith("> ") -> {
            val quote = trimmed.drop(2)
            val alert = quote.markdownAlertLabel()
            if (alert != null) {
                if (enableBoldFormatting) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(alert) }
                } else {
                    append(alert)
                }
            } else {
                append("› ")
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendSummaryMarkdownInline(quote, linkColor, enableBoldFormatting, streaming)
                }
            }
        }
        else -> appendSummaryMarkdownInline(line, linkColor, enableBoldFormatting, streaming)
    }
}

private fun AnnotatedString.bindMarkdownLinks(baseUrl: String?, onOpenLink: ((String) -> Unit)?): AnnotatedString {
    val parsed = this
    val links = getLinkAnnotations(0, length)
    if (links.isEmpty()) return this
    val parsedBaseUrl = baseUrl?.toNetworkUrlOrNull()
    // Rebind parsed links after rendering so nested emphasis, lists and headings all use
    // the same base URL and host routing, without retaining a platform URI handler.
    return buildAnnotatedString {
        append(AnnotatedString(parsed.text, parsed.spanStyles, parsed.paragraphStyles))
        links.forEach { range ->
            val link = range.item as? LinkAnnotation.Url ?: return@forEach
            val url = parsedBaseUrl?.resolve(link.url)?.toString() ?: link.url
            addLink(
                LinkAnnotation.Url(
                    url = url,
                    styles = link.styles,
                    linkInteractionListener = onOpenLink?.let { open ->
                        LinkInteractionListener { open(url) }
                    },
                ),
                range.start,
                range.end,
            )
        }
    }
}

private fun String.markdownIndentColumns(): Int {
    var columns = 0
    for (char in this) {
        if (!char.isWhitespace()) break
        columns += if (char == '\t') 4 - columns % 4 else 1
    }
    return columns
}

private fun String.isMarkdownHeading(): Boolean = trimStart().let { trimmed ->
    trimmed.startsWith('#') && trimmed.dropWhile { it == '#' }.startsWith(' ')
}

private fun String.markdownBulletItemContent(): String? =
    if (length > 1 && this[0] in "-*+•" && this[1].isWhitespace()) drop(2).trimStart() else null

private fun String.markdownNumberedItemContent(): Pair<String, String>? {
    val delimiter = indexOfFirst { !it.isDigit() }
    if (delimiter !in 1..9 || this[delimiter] !in ".)" || getOrNull(delimiter + 1)?.isWhitespace() != true) return null
    return substring(0, delimiter) to substring(delimiter + 2).trimStart()
}

private fun String.markdownTaskItemContent(partial: Boolean): Pair<String, String>? = when {
    startsWith("[x] ", ignoreCase = true) || (partial && equals("[x]", ignoreCase = true)) -> "☑ " to drop(4)
    startsWith("[ ] ") || (partial && this == "[ ]") -> "☐ " to drop(4)
    else -> null
}

private fun String.markdownAlertLabel(): String? {
    if (!startsWith("[!") || !endsWith(']')) return null
    return substring(2, length - 1)
        .lowercase()
        .replaceFirstChar(Char::uppercase)
}

internal fun String.stripMarkdownHtmlComments(): String {
    val first = indexOf("<!--")
    if (first < 0) return this
    val source = this
    return buildString(length) {
        var copiedThrough = 0
        var start = first
        while (start >= 0) {
            val end = source.indexOf("-->", start + 4)
            if (end < 0) break // No later opener can close either; retain the unfinished text.
            append(source, copiedThrough, start)
            copiedThrough = end + 3
            start = source.indexOf("<!--", copiedThrough)
        }
        append(source, copiedThrough, source.length)
    }
}

/** Recognize tags only while parsing prose, so code such as `List<T>` stays intact. */
private fun String.markdownHtmlTagEnd(start: Int): Int {
    var index = start + 1
    if (getOrNull(index) == '/') index++
    if (getOrNull(index)?.isAsciiLetter() != true) return -1
    index++
    while (index < length && (this[index].isAsciiLetter() || this[index] in '0'..'9' || this[index] == '-')) index++
    if (getOrNull(index)?.isWhitespace() == true) {
        while (index < length && this[index] != '<' && this[index] != '>') index++
    } else if (getOrNull(index) == '/') {
        index++
    }
    return if (getOrNull(index) == '>') index else -1
}

private fun Char.isAsciiLetter(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

private val MARKDOWN_AUTOLINK = Regex("[A-Za-z][A-Za-z0-9+.-]{1,31}:[^<>\\s]*")
private val MARKDOWN_EMAIL_AUTOLINK = Regex("[^<>\\s@]+@[^<>\\s@]+\\.[^<>\\s@]+")

private fun String.markdownLinkEnd(start: Int): Int {
    var depth = 0
    var index = start
    while (index < length) {
        when (this[index]) {
            '\\' -> if (index + 1 < length && this[index + 1] in MARKDOWN_ESCAPABLE_CHARACTERS) index++
            '(' -> depth++
            ')' -> if (depth == 0) return index else depth--
        }
        index++
    }
    return -1
}

private fun String.unescapeMarkdownDestination(): String = buildString {
    var index = 0
    while (index < this@unescapeMarkdownDestination.length) {
        val char = this@unescapeMarkdownDestination[index]
        if (char == '\\' && index + 1 < this@unescapeMarkdownDestination.length &&
            this@unescapeMarkdownDestination[index + 1] in MARKDOWN_ESCAPABLE_CHARACTERS) index++
        append(this@unescapeMarkdownDestination[index++])
    }
}

private fun AnnotatedString.Builder.appendSummaryMarkdownInline(
    source: String,
    linkColor: Color,
    enableBoldFormatting: Boolean,
    streaming: Boolean = false,
) {
    var index = 0
    var nextLinkLabelEnd = -2
    var nextLinkDestinationEnd = -1
    while (index < source.length) {
        when {
            source[index] == '<' -> {
                var end = index + 1
                while (end < source.length && source[end] != '<' && source[end] != '>' && !source[end].isWhitespace()) end++
                val label = if (end < source.length && source[end] == '>') source.substring(index + 1, end) else ""
                val url = when {
                    MARKDOWN_AUTOLINK.matches(label) -> label
                    MARKDOWN_EMAIL_AUTOLINK.matches(label) -> "mailto:$label"
                    else -> null
                }
                if (url == null) {
                    val tagEnd = source.markdownHtmlTagEnd(index)
                    if (tagEnd >= 0) {
                        index = tagEnd + 1
                    } else {
                        append('<')
                        index++
                    }
                } else {
                    val style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(style))) { append(label) }
                    index = end + 1
                }
            }

            source[index] == '!' && index + 1 < source.length && source[index + 1] == '[' -> {
                // Render image Markdown as its linked alt text in this compact text-only surface.
                index++
            }

            source[index] == '\\' && index + 1 < source.length &&
                source[index + 1] in MARKDOWN_ESCAPABLE_CHARACTERS -> {
                append(source[index + 1])
                index += 2
            }

            source[index] == '*' || source[index] == '_' -> {
                val char = source[index]
                var start = index + 1
                while (start < source.length && source[start] == char && start - index < 3) start++
                val delimiter = source.substring(index, start)
                val previousIsWord = source.getOrNull(index - 1)?.isLetterOrDigit() == true
                if (source.getOrNull(start)?.isWhitespace() == true || (char == '_' && previousIsWord)) {
                    append(delimiter)
                    index = start
                    continue
                }
                val end = source.indexOf(delimiter, start)
                // Optimistically style an unfinished span in the active line. When the
                // closing delimiter arrives the text stays put and only new letters fade.
                if (end < 0 && (!streaming || previousIsWord)) {
                    append(delimiter)
                    index = start
                    continue
                }
                val content = if (end < 0) source.substring(start).trimEnd(char) else source.substring(start, end)
                val bold = delimiter.length >= 2 && enableBoldFormatting
                val italic = delimiter.length != 2
                if (bold || italic) {
                    withStyle(SpanStyle(
                        fontWeight = FontWeight.Bold.takeIf { bold },
                        fontStyle = FontStyle.Italic.takeIf { italic },
                    )) {
                        appendSummaryMarkdownInline(content, linkColor, enableBoldFormatting, streaming && end < 0)
                    }
                } else {
                    appendSummaryMarkdownInline(content, linkColor, false, streaming && end < 0)
                }
                index = if (end < 0) source.length else end + delimiter.length
            }

            source[index] == '`' -> {
                val end = source.indexOf('`', index + 1)
                if (end < 0 && !streaming) {
                    append('`')
                    index++
                } else {
                    val contentEnd = if (end < 0) source.length else end
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) {
                        append(source, index + 1, contentEnd)
                    }
                    index = contentEnd + 1
                }
            }

            source[index] == '[' -> {
                // Unfinished streamed links often contain many '[' characters. Share the failed
                // suffix lookup until the cursor passes that label, rather than scanning per '['.
                if (nextLinkLabelEnd != -1 && nextLinkLabelEnd < index) {
                    nextLinkLabelEnd = source.indexOf("](", index + 1)
                    nextLinkDestinationEnd = if (nextLinkLabelEnd >= 0) source.markdownLinkEnd(nextLinkLabelEnd + 2) else -1
                }
                val labelEnd = nextLinkLabelEnd
                val urlEnd = nextLinkDestinationEnd
                if (streaming && urlEnd < 0) {
                    // Never make a partial destination clickable or flash it as visible prose.
                    val close = if (labelEnd >= 0) labelEnd else source.indexOf(']', index + 1)
                    if (close == -1 || close == source.lastIndex || labelEnd >= 0) {
                        val label = source.substring(index + 1, if (close < 0) source.length else close)
                        appendSummaryMarkdownInline(label, linkColor, enableBoldFormatting)
                        break
                    }
                    append(source, index, close + 1)
                    index = close + 1
                } else if (labelEnd < 0 || urlEnd < 0) {
                    append('[')
                    index++
                } else {
                    val label = source.substring(index + 1, labelEnd)
                    val url = source.substring(labelEnd + 2, urlEnd).unescapeMarkdownDestination()
                    val linkStyle = SpanStyle(
                        color = linkColor,
                        textDecoration = TextDecoration.Underline,
                    )
                    withLink(LinkAnnotation.Url(url, TextLinkStyles(linkStyle))) {
                        appendSummaryMarkdownInline(label, linkColor, enableBoldFormatting)
                    }
                    index = urlEnd + 1
                }
            }

            else -> {
                // Copy ordinary prose in one operation; only syntax characters need the
                // formatting checks above. Keep malformed delimiters on the same path.
                val start = index++
                while (index < source.length) {
                    when (source[index]) {
                        '<', '!', '\\', '*', '_', '`', '[' -> break
                    }
                    index++
                }
                append(source, start, index)
            }
        }
    }
}

private val INCOMPLETE_BULLET_MARKERS = setOf("-", "*", "+", "•")
private const val MAX_LAYOUT_ROWS = 256
private const val MAX_FORMATTED_MARKDOWN_CHARS = 64 * 1024
private const val STREAMING_TEXT_FADE_MILLIS = 180
private const val MARKDOWN_ESCAPABLE_CHARACTERS = "\\`*{}[]()#+-.!_>"
