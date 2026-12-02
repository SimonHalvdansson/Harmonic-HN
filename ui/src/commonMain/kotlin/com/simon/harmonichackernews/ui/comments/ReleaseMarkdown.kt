package com.simon.harmonichackernews.ui.comments

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import kotlin.math.roundToInt
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.fleeksoft.ksoup.Ksoup
import com.simon.harmonichackernews.network.LinkSummaryParser
import com.simon.harmonichackernews.network.toNetworkUrlOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_add
import com.simon.harmonichackernews.resources.ic_remove
import com.simon.harmonichackernews.ui.common.OutlinedButton
import org.jetbrains.compose.resources.painterResource

internal sealed interface ReleaseMarkdownBlock {
    data class Text(val markdown: String) : ReleaseMarkdownBlock
    data class Image(val url: String, val alt: String, val link: String?) : ReleaseMarkdownBlock
}

private const val RELEASE_PREVIEW_LINE_BUDGET = 20
private const val RELEASE_PREVIEW_IMAGE_LINE_COST = 8
private const val RELEASE_PREVIEW_CHARACTERS_PER_LINE = 56
// The 20-line preview needs only a small prefix, including room for image URLs and markup.
// Bound optional image matching before running its regexes, even on a single malformed line.
private const val RELEASE_PREVIEW_SOURCE_CHARACTERS = 8 * 1024

/** Keep images in document order, including GitHub's linked HTML video thumbnails. */
internal fun releaseMarkdownBlocks(markdown: String, pageUrl: String): List<ReleaseMarkdownBlock> {
    val source = markdown.stripMarkdownHtmlComments()
    val blocks = mutableListOf<ReleaseMarkdownBlock>()
    val text = StringBuilder()
    var fence: String? = null
    fun flushText() {
        text.toString().trim().takeIf(String::isNotEmpty)?.let {
            blocks += ReleaseMarkdownBlock.Text(it)
        }
        text.clear()
    }
    fun resolve(value: String): String? =
        (pageUrl.toNetworkUrlOrNull()?.resolve(value)?.toString() ?: value)
            .let(LinkSummaryParser::normalizeHttpUrl)

    // Code fences are deliberately left to the text renderer; image examples are not images.
    val lines = source.lines()
    var index = 0
    while (index < lines.size) {
        val line = lines[index]
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            val marker = trimmed.take(3)
            fence = if (fence == marker) null else fence ?: marker
        }
        if (fence != null || trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            text.appendLine(line)
            index++
            continue
        }
        // An HTML anchor and its image can span several lines (as in Audacity's release notes).
        var chunk = line
        if (trimmed.startsWith("<a ", ignoreCase = true) && !chunk.contains("</a>", true)) {
            val end = (index + 1 until minOf(index + 9, lines.size))
                .firstOrNull { lines[it].contains("</a>", true) }
            if (end != null) {
                chunk = lines.subList(index, end + 1).joinToString("\n")
                index = end
            }
        }
        var consumed = 0
        RELEASE_IMAGE.findAll(chunk).forEach { match ->
            if (match.range.first > 0 && chunk[match.range.first - 1] == '\\') return@forEach
            // Leave inline code untouched too.
            if (chunk.take(match.range.first).count { it == '`' } % 2 != 0) return@forEach
            val token = match.value
            val image = if (token.startsWith('<')) {
                val document = Ksoup.parse(token, baseUri = pageUrl)
                document.selectFirst("img[src]")?.let { element ->
                    resolve(element.attr("src"))?.let { url ->
                        ReleaseMarkdownBlock.Image(
                            url, element.attr("alt"),
                            document.selectFirst("a[href]")?.attr("href")?.let(::resolve),
                        )
                    }
                }
            } else {
                val imageMatch = MARKDOWN_IMAGE.find(token) ?: return@forEach
                resolve(imageMatch.groupValues[2].removeSurrounding("<", ">"))?.let { url ->
                    val link = if (token.startsWith("[!")) {
                        token.substring(imageMatch.range.last + 1).removePrefix("](").removeSuffix(")")
                            .let(::resolve)
                    } else null
                    ReleaseMarkdownBlock.Image(url, imageMatch.groupValues[1], link)
                }
            }
            if (image != null) {
                text.append(chunk.substring(consumed, match.range.first))
                flushText()
                blocks += image
                consumed = match.range.last + 1
            }
        }
        text.appendLine(chunk.substring(consumed))
        index++
    }
    flushText()
    return blocks
}

/**
 * Bounds the whole release preview rather than each text fragment. Images keep their source
 * position and consume part of the same approximate line budget as the surrounding markdown.
 */
internal fun releaseMarkdownPreviewBlocks(
    markdown: String,
    pageUrl: String,
    lineBudget: Int = RELEASE_PREVIEW_LINE_BUDGET,
): List<ReleaseMarkdownBlock> = releaseMarkdownPreview(markdown, pageUrl, lineBudget).blocks

internal data class ReleaseMarkdownPreview(val blocks: List<ReleaseMarkdownBlock>, val truncated: Boolean)

internal fun releaseMarkdownPreview(
    markdown: String,
    pageUrl: String,
    lineBudget: Int = RELEASE_PREVIEW_LINE_BUDGET,
): ReleaseMarkdownPreview {
    require(lineBudget > 0)
    val visibleSource = markdown.stripMarkdownHtmlComments()
    val source = releaseMarkdownBlocks(visibleSource.take(RELEASE_PREVIEW_SOURCE_CHARACTERS), pageUrl)
    val preview = mutableListOf<ReleaseMarkdownBlock>()
    var remainingLines = lineBudget
    var truncated = visibleSource.length > RELEASE_PREVIEW_SOURCE_CHARACTERS

    blockLoop@ for (block in source) {
        if (remainingLines <= 0) {
            truncated = true
            break
        }
        when (block) {
            is ReleaseMarkdownBlock.Image -> {
                if (remainingLines < RELEASE_PREVIEW_IMAGE_LINE_COST) {
                    truncated = true
                    break@blockLoop
                }
                preview += block
                remainingLines -= RELEASE_PREVIEW_IMAGE_LINE_COST
            }
            is ReleaseMarkdownBlock.Text -> {
                val keptLines = mutableListOf<String>()
                var textTruncated = false
                for (line in block.markdown.lines()) {
                    if (line.isBlank()) {
                        keptLines += line
                        continue
                    }
                    val estimatedLines = maxOf(
                        1,
                        (line.trim().length + RELEASE_PREVIEW_CHARACTERS_PER_LINE - 1) /
                            RELEASE_PREVIEW_CHARACTERS_PER_LINE,
                    )
                    if (estimatedLines > remainingLines) {
                        if (preview.isEmpty() && keptLines.all(String::isBlank)) {
                            // A release may open with a single paragraph longer than the entire budget.
                            val prefix = line.take(remainingLines * RELEASE_PREVIEW_CHARACTERS_PER_LINE)
                            keptLines += prefix.substringBeforeLast(' ', prefix).trimEnd()
                        }
                        truncated = true
                        textTruncated = true
                        break
                    }
                    keptLines += line
                    remainingLines -= estimatedLines
                }
                keptLines.joinToString("\n").trim().takeIf(String::isNotEmpty)?.let {
                    preview += ReleaseMarkdownBlock.Text(it)
                }
                if (textTruncated) break@blockLoop
            }
        }
    }

    if (truncated) {
        val last = preview.lastOrNull()
        if (last is ReleaseMarkdownBlock.Text) {
            preview[preview.lastIndex] = last.copy(markdown = "${last.markdown.trimEnd()}\n\n...")
        } else {
            preview += ReleaseMarkdownBlock.Text("...")
        }
    }
    return ReleaseMarkdownPreview(preview, truncated)
}

private val MARKDOWN_IMAGE = Regex("!\\[([^]]*)]\\((<[^>]+>|[^\\s]+?)(?:\\s+\"[^\"]*\")?\\)")
private val RELEASE_IMAGE = Regex(
    "<a\\b[^>]*>\\s*<img\\b[^>]*>\\s*</a>|<img\\b[^>]*>|" +
        "\\[!\\[[^]]*]\\([^\\n]+?\\)]\\([^\\n]+?\\)|!\\[[^]]*]\\([^\\n]+?\\)",
    RegexOption.IGNORE_CASE,
)

@Composable
internal fun ReleaseMarkdownContent(markdown: String, pageUrl: String, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(pageUrl, markdown) { mutableStateOf(false) }
    var preview by remember(markdown, pageUrl) { mutableStateOf<ReleaseMarkdownPreview?>(null) }
    var full by remember(markdown, pageUrl) { mutableStateOf<List<ReleaseMarkdownBlock>?>(null) }
    LaunchedEffect(markdown, pageUrl) {
        preview = withContext(Dispatchers.Default) { releaseMarkdownPreview(markdown, pageUrl) }
    }
    val excerpt = preview ?: return
    LaunchedEffect(expanded, excerpt) {
        if (expanded && full == null) {
            full = if (excerpt.truncated) withContext(Dispatchers.Default) {
                releaseMarkdownBlocks(markdown, pageUrl)
            } else excerpt.blocks
        }
    }

    var textOverflows by remember(excerpt) { mutableStateOf(false) }
    val transition = updateTransition(expanded && full != null, label = "Release notes")
    val progress by transition.animateFloat(
        transitionSpec = { tween(320) }, label = "Release notes height",
    ) { if (it) 1f else 0f }
    val windowHeight = LocalWindowInfo.current.containerSize.height
    Column(modifier) {
        transition.AnimatedVisibility(
            visible = { it },
            modifier = Modifier.align(Alignment.End),
            enter = expandVertically(tween(320), expandFrom = Alignment.Top) + fadeIn(tween(220)),
            exit = shrinkVertically(tween(320), shrinkTowards = Alignment.Top) + fadeOut(tween(180)),
        ) {
            PreviewExpansionButton(true, { expanded = false }, Modifier)
        }
        // Measure the excerpt at this width and font scale. Keep the full notes placed
        // throughout collapse so the bottom control follows the visible text in both directions.
        Layout(
            modifier = Modifier.fillMaxWidth().clipToBounds().testTag("release-notes-body"),
            content = {
                Column {
                    ReleaseBlocks(
                        excerpt.blocks, pageUrl,
                        maxLines = if (excerpt.blocks.size == 1) 8 else Int.MAX_VALUE,
                        onOverflowChanged = { textOverflows = it },
                    )
                }
                if (transition.currentState || transition.targetState || transition.isRunning) {
                    full?.let { Column { ReleaseBlocks(it, pageUrl) } }
                }
            },
        ) { measurables, constraints ->
            val collapsed = measurables.first().measure(constraints)
            val complete = measurables.getOrNull(1)?.measure(constraints)
            // A changelog can span dozens of screens. Reveal the first screen at the
            // same pace as a short note, then finish the remaining offscreen distance.
            val distance = (complete?.height ?: collapsed.height) - collapsed.height
            val firstScreen = minOf(distance, windowHeight)
            val tailProgress = ((progress - .75f) * 4f).coerceAtLeast(0f)
            val height = collapsed.height + firstScreen * progress +
                (distance - firstScreen) * tailProgress * tailProgress
            layout(constraints.maxWidth, height.roundToInt()) {
                (if (progress > 0f) complete ?: collapsed else collapsed).placeRelative(0, 0)
            }
        }
        if (excerpt.truncated || textOverflows) {
            PreviewExpansionButton(expanded, { expanded = !expanded }, Modifier.align(Alignment.End))
        }
    }
}

@Composable
private fun ReleaseBlocks(
    blocks: List<ReleaseMarkdownBlock>,
    pageUrl: String,
    maxLines: Int = Int.MAX_VALUE,
    onOverflowChanged: ((Boolean) -> Unit)? = null,
) {
    val platform = LocalCommentsPreviewPlatform.current
    blocks.forEach { block ->
        when (block) {
            is ReleaseMarkdownBlock.Text -> SummaryMarkdownText(
                markdown = block.markdown,
                maxLines = maxLines,
                overflow = TextOverflow.Ellipsis,
                onOverflowChanged = onOverflowChanged,
                baseUrl = pageUrl,
                onOpenLink = platform.openLink,
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.onSurface,
                linkColor = MaterialTheme.colorScheme.primary,
                fontFamily = LocalPreviewFontFamily.current,
                fontSize = 14.sp,
                lineHeight = 19.sp,
            )
            is ReleaseMarkdownBlock.Image -> AsyncImage(
                model = block.url,
                contentDescription = block.alt.ifBlank { "Release image" },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    .clickable { platform.openCustomTab(block.link ?: block.url) },
                contentScale = ContentScale.FillWidth,
            )
        }
    }
}

@Composable
internal fun PreviewExpansionButton(expanded: Boolean, onClick: () -> Unit, modifier: Modifier) {
    OutlinedButton(onClick = onClick, modifier = modifier) {
        Icon(painterResource(if (expanded) Res.drawable.ic_remove else Res.drawable.ic_add),
            contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (expanded) "Show less" else "Show more", fontFamily = LocalPreviewFontFamily.current)
    }
}
