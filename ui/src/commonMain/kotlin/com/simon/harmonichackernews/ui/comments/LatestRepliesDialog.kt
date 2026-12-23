package com.simon.harmonichackernews.ui.comments

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.presentation.LatestRepliesState
import com.simon.harmonichackernews.presentation.LatestRepliesStore
import com.simon.harmonichackernews.presentation.LatestReplyItem
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.utils.HtmlTextUtils
import kotlinx.coroutines.launch

/**
 * Flat reverse-chronological review of a discussion, backed by HN's `latest?id=` listing.
 * Selecting a row reveals that comment in the threaded list instead of mutating the thread tree.
 */
@Composable
fun LatestRepliesDialog(
    storyId: Int,
    storyTitle: String?,
    settings: CommentDisplaySettings,
    onDismiss: () -> Unit,
    onReplySelected: (LatestReplyItem) -> Unit,
) {
    val dependencies = LocalHarmonicUiDependencies.current
    val web = dependencies.network.hackerNewsWebRepository
    val blockedAuthors = remember(dependencies.contentFilters) {
        dependencies.contentFilters.load().users
    }
    val scope = rememberCoroutineScope()
    val store = remember(storyId, web, blockedAuthors) {
        LatestRepliesStore(
            loadPage = { page -> web.getLatestComments(storyId, page) },
            blockedAuthors = blockedAuthors,
        )
    }
    val state by store.state.collectAsState()
    val listState = rememberLazyListState()
    val listMaxHeight = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.height.toDp() * 0.62f
    }
    LaunchedEffect(store) { store.loadInitial() }

    val loadMore: () -> Unit = { scope.launch { store.loadMore() } }
    val retry: () -> Unit = { scope.launch { store.retry() } }

    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        modifier = Modifier.heightIn(max = listMaxHeight + 160.dp),
        showButtons = false,
        title = {
            Column(Modifier.fillMaxWidth()) {
                Text("Latest replies", fontWeight = FontWeight.Bold)
                if (!storyTitle.isNullOrBlank()) {
                    Text(
                        text = storyTitle,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        text = {
            LatestRepliesContent(
                state = state,
                listState = listState,
                listMaxHeight = listMaxHeight,
                settings = settings,
                onReplySelected = onReplySelected,
                onLoadMore = loadMore,
                onRetry = retry,
            )
        },
    )
}

@Composable
internal fun LatestRepliesContent(
    state: LatestRepliesState,
    listState: LazyListState,
    listMaxHeight: Dp,
    settings: CommentDisplaySettings,
    onReplySelected: (LatestReplyItem) -> Unit,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    when {
        state.showInitialFailure -> Column(
            Modifier.fillMaxWidth().padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Couldn't load latest replies.")
            TextButton(onClick = onRetry) { Text("Try again") }
        }

        state.loading -> Box(
            Modifier.fillMaxWidth().heightIn(min = listMaxHeight).padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            HarmonicLoadingIndicator()
        }

        state.isEmpty -> Text(
            "No replies yet.",
            modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
        )

        else -> LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().heightIn(max = listMaxHeight),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            items(state.replies, key = { it.id }) { reply ->
                LatestReplyRow(reply, settings) { onReplySelected(reply) }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            item {
                LatestRepliesFooter(state, onLoadMore, onRetry)
            }
        }
    }
}

@Composable
private fun LatestReplyRow(
    reply: LatestReplyItem,
    settings: CommentDisplaySettings,
    onClick: () -> Unit,
) {
    val typography = rememberContentTypography(
        settings.font,
        commentTextSize = settings.preferredTextSize,
    )
    Column(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = reply.by?.takeIf(String::isNotBlank) ?: "[deleted]",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = reply.timeFormatted,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = HtmlTextUtils.plainText(reply.html),
            fontFamily = typography.family,
            fontSize = typography.commentTextSize.sp,
            maxLines = 6,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun LatestRepliesFooter(
    state: LatestRepliesState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        when {
            state.loadingMore -> HarmonicLoadingIndicator()
            state.failed -> TextButton(onClick = onRetry) { Text("Couldn't load more - retry") }
            state.canLoadMore -> TextButton(onClick = onLoadMore) { Text("Load more replies") }
            else -> Text(
                "End of latest replies",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
