package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.presentation.PortableCommentItem
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_reply
import com.simon.harmonichackernews.ui.content.CommentRow
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.ui.content.CommentRowStyleContext
import com.simon.harmonichackernews.ui.content.toCommentRowStyle
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.ui.settings.SettingsDialogDismissState
import com.simon.harmonichackernews.ui.settings.CompleteSettingsDialogDismissal
import com.simon.harmonichackernews.ui.common.PlatformDisableDialogWindowAnimations
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.utils.CollectedReferenceLinks
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun CommentResultsDialog(
    controller: CommentsScreenController,
    settings: CommentDisplaySettings,
    maxDialogHeight: Dp,
    onOpenLink: (String) -> Unit,
    linkPreview: @Composable () -> Unit,
) {
    val latest = controller.latestRepliesVisible
    // Resolve only against visible parents. A hidden author must stay hidden.
    val authors = remember(controller.visibleComments) {
        controller.visibleComments.associate { it.comment.id to it.comment.by }
    }
    CommentResultsDialog(
        results = if (latest) {
            CommentResults.Latest(controller.story.id, controller.story.title)
        } else {
            CommentResults.Search(
                controller.searchQuery, controller.searchResults, controller.searchPreparing,
                controller::updateSearchQuery,
            )
        },
        settings = settings,
        replyParents = authors,
        storyAuthor = controller.story.by,
        accountUser = controller.accountUser,
        maxDialogHeight = maxDialogHeight,
        onDismiss = {
            if (controller.linkPreviewOverlay != null) controller.requestDismissLinkPreview()
            else controller.dismissCommentResults()
        },
        onCommentSelected = if (latest) controller::selectLatestReply else controller::selectSearchResult,
        onOpenLink = onOpenLink,
        onLinkLongClick = { comment, url, title, bounds ->
            controller.showReferencePreview(url, title, sourceBounds = bounds, sourceCommentId = comment.id)
        },
        onReferenceLongClick = { comment, link, bounds, layer ->
            controller.showReferencePreview(link, bounds, sourceCommentId = comment.id, sourceContentLayer = layer)
        },
        foreground = {
            SearchLinkPreviewBackHandler(controller)
            linkPreview()
        },
    )
}

sealed interface CommentResults {
    data class Search(
        val query: String,
        val comments: List<PortableCommentItem>,
        val preparing: Boolean,
        val onQueryChanged: (String) -> Unit,
    ) : CommentResults

    data class Latest(val storyId: Int, val storyTitle: String?) : CommentResults
}

@Composable
fun CommentResultsDialog(
    results: CommentResults,
    settings: CommentDisplaySettings,
    storyAuthor: String?,
    accountUser: String?,
    maxDialogHeight: Dp,
    onDismiss: () -> Unit,
    onCommentSelected: (PortableCommentItem) -> Unit,
    onOpenLink: (String) -> Unit,
    onLinkLongClick: (PortableCommentItem, String, String, Rect) -> Unit,
    onReferenceLongClick: (
        PortableCommentItem,
        CollectedReferenceLinks.ReferenceLink,
        Rect,
        GraphicsLayer?,
    ) -> Unit,
    foreground: (@Composable BoxScope.() -> Unit)? = null,
    replyParents: Map<Int, String?> = emptyMap(),
) {
    val dismissal = remember { SettingsDialogDismissState() }
    // The native dialog has its own saveable registry. Keep its draft and scroll in the host's
    // registry so rebuilding the window on rotation does not discard an active search.
    val listState = rememberLazyListState()
    val search = results as? CommentResults.Search
    val fieldState = if (search != null) {
        val field = rememberTextFieldState(initialText = search.query)
        val publishSearch by rememberUpdatedState(search.onQueryChanged)
        LaunchedEffect(field) {
            var lastPublished = search.query
            snapshotFlow { field.text.toString() }.collect { draft ->
                if (!dismissal.isClosing && draft != lastPublished) {
                    lastPublished = draft
                    publishSearch(draft)
                }
            }
        }
        field
    } else null
    val itemStyle = remember(settings) { settings.toCommentRowStyle(CommentRowStyleContext.Search) }
    val rowTypography = rememberContentTypography(
        preferredFont = itemStyle.preferredFont,
        commentTextSize = itemStyle.textSize,
    )
    val resumedAt = rememberTimeOnResume()
    SettingsAlertDialog(
        onDismissRequest = { dismissal.request(onDismiss) },
        confirmButton = {},
        modifier = Modifier.heightIn(max = maxDialogHeight),
        // Filled cards share surfaceContainerHigh in dark themes.
        containerColor = if (HarmonicTheme.isDark) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        text = {
            PlatformDisableDialogWindowAnimations()
            CompleteSettingsDialogDismissal(dismissal)
            val row: @Composable (PortableCommentItem) -> Unit = { comment ->
                val replyTo = replyParents[comment.parent]
                CommentRow(
                    comment = comment,
                    headerAction = if (replyTo.isNullOrBlank() || replyTo == comment.by) null else {
                        {
                            val muted = MaterialTheme.colorScheme.onSurfaceVariant
                            Row(
                                Modifier.widthIn(max = 108.dp).clearAndSetSemantics {
                                    contentDescription = "In reply to $replyTo"
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(painterResource(Res.drawable.ic_reply), null, Modifier.size(15.dp), tint = muted)
                                Spacer(Modifier.width(3.dp))
                                Text(
                                    replyTo, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = muted, fontFamily = AppUiFontFamily, fontSize = 12.sp,
                                )
                            }
                        }
                    },
                    style = itemStyle,
                    typography = rowTypography,
                    age = remember(comment.time, resumedAt) { ItemTimeFormatter.formatNow(comment.time) },
                    storyAuthor = storyAuthor,
                    accountUser = accountUser,
                    userTag = null,
                    subtreeReplyCount = 0,
                    collapseParent = false,
                    showTopLevelIndicator = false,
                    flattenHierarchy = true,
                    forceExpanded = true,
                    searchTerm = search?.query.orEmpty(),
                    animateSearchMatches = search != null,
                    enableLongClick = false,
                    clickActionLabel = "Show comment in thread",
                    onToggleExpanded = { _ -> dismissal.request { onCommentSelected(comment) } },
                    onShowActions = {},
                    onLinkLongClick = { url, title, bounds ->
                        onLinkLongClick(comment, url, title, bounds)
                    },
                    onReferenceLongClick = { link, bounds, sourceContentLayer ->
                        onReferenceLongClick(comment, link, bounds, sourceContentLayer)
                    },
                    onLinkClick = onOpenLink,
                )
            }
            when (results) {
                is CommentResults.Search -> CommentSearchScreen(
                    fieldState = requireNotNull(fieldState),
                    listState = listState,
                    visibleComments = results.comments,
                    mutedColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    requestFocus = !dismissal.isClosing,
                    preparing = results.preparing,
                    collectLinks = settings.collectReferenceLinks,
                    commentContent = row,
                )
                is CommentResults.Latest -> LatestRepliesContent(
                    story = results,
                    listState = listState,
                    onDismiss = { dismissal.request(onDismiss) },
                    commentContent = row,
                )
            }
        },
        edgeToEdgeContent = true,
        scrollableContent = true,
        showButtons = false,
        foreground = foreground,
    )
}
