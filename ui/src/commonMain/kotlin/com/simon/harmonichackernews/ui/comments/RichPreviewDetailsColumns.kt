package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.constrainHeight
import com.simon.harmonichackernews.data.LinkPreviewDetail
import com.simon.harmonichackernews.data.LinkPreviewDisplayFormatter
import com.simon.harmonichackernews.network.toNetworkUrlOrNull

// Keep the primary metadata first, even when a short name or link can share its last row.
private val trailingLabels = setOf("author", "authors", "project url", "publisher", "doi", "changes")

internal fun orderedRichPreviewDetails(details: List<LinkPreviewDetail>): List<LinkPreviewDetail> {
    val (trailing, primary) = details.partition { it.label.lowercase() in trailingLabels }
    return primary + trailing
}

@Composable
internal fun RichPreviewDetailsColumns(
    details: List<LinkPreviewDetail>,
    itemContent: @Composable (LinkPreviewDetail) -> Unit,
) {
    if (details.isEmpty()) return
    val ordered = remember(details) { orderedRichPreviewDetails(details) }
    Layout(
        content = { ordered.forEach { itemContent(it) } },
        modifier = Modifier.fillMaxWidth(),
    ) { items, constraints ->
        val width = if (constraints.hasBoundedWidth) {
            constraints.maxWidth
        } else {
            constraints.constrainWidth(items.maxOfOrNull { it.maxIntrinsicWidth(Constraints.Infinity) } ?: 0)
        }
        val gap = PreviewColumnGap.roundToPx()
        val columnWidth = (width - gap).coerceAtLeast(0) / 2
        val allowColumns = width >= (PreviewTwoColumnMinWidth * fontScale).roundToPx()
        val (compact, wide) = items.partition {
            allowColumns && it.maxIntrinsicWidth(Constraints.Infinity) <= columnWidth
        }
        val rows = compact.chunked(2) + wide.map { listOf(it) }
        val measuredRows = rows.map { row ->
            val cellWidth = if (row.size == 2) columnWidth else width
            row.map { it.measure(Constraints.fixedWidth(cellWidth)) }
        }
        val height = measuredRows.sumOf { row -> row.maxOf { it.height } }
        layout(width, constraints.constrainHeight(height)) {
            var top = 0
            measuredRows.forEach { row ->
                row.forEachIndexed { column, item -> item.placeRelative(column * (columnWidth + gap), top) }
                top += row.maxOf { it.height }
            }
        }
    }
}

internal fun LinkPreviewDetail.projectLink(): String? = value.trim().takeIf {
    label == "Project URL" &&
        (it.startsWith("https://", true) || it.startsWith("http://", true)) &&
        it.toNetworkUrlOrNull()?.host?.isNotBlank() == true
}

internal fun LinkPreviewDetail.previewText(): String = displayText ?: when {
    projectLink() != null -> value.trim().substringAfter("://").removeSuffix("/")
    label.lowercase() in setOf("author", "authors") -> value
    else -> "$label: ${if (label.lowercase() in compactCountLabels) {
        value.toLongOrNull()?.let(LinkPreviewDisplayFormatter::formatCompactCount) ?: value
    } else value}"
}

private val compactCountLabels = setOf(
    "stars", "github stars", "followers", "likes", "upvotes", "downloads", "recent downloads",
    "comments", "replies", "files", "commits", "items", "assets", "dependencies", "installs (30d)",
)
