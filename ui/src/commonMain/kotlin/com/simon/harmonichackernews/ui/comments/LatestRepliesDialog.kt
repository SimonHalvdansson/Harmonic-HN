package com.simon.harmonichackernews.ui.comments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.LatestRepliesState
import com.simon.harmonichackernews.presentation.LatestRepliesStore
import com.simon.harmonichackernews.presentation.PortableCommentItem
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_close
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource

/** HN supplies the reverse-chronological order. Keep the thread's sort and expansion state intact. */
@Composable
internal fun LatestRepliesContent(
    story: CommentResults.Latest,
    listState: LazyListState,
    onDismiss: () -> Unit,
    commentContent: @Composable (PortableCommentItem) -> Unit,
) {
    val storyId = story.storyId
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
    LaunchedEffect(store) { store.loadInitial() }

    val loadMore: () -> Unit = { scope.launch { store.loadMore() } }
    val retry: () -> Unit = { scope.launch { store.retry() } }

    val comments = remember(state.replies) { state.replies.map { it.comment } }
    CommentResultsLayout(
        listState = listState,
        visibleComments = comments,
        collectLinks = false,
        header = { compact -> LatestRepliesHeader(story.storyTitle, compact, onDismiss) },
        footer = {
            LatestRepliesFooter(state, loadMore, retry)
        },
        commentContent = commentContent,
    )
}

@Composable
private fun LatestRepliesHeader(storyTitle: String?, compact: Boolean, onDismiss: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(
            start = 24.dp, end = 12.dp, top = if (compact) 4.dp else 16.dp,
            bottom = if (compact) 0.dp else 8.dp,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                text = "Latest replies",
                modifier = Modifier.semantics { heading() },
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.Bold,
            )
            if (!compact && !storyTitle.isNullOrBlank()) {
                Text(
                    text = storyTitle,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = onDismiss) {
            Icon(
                painterResource(Res.drawable.ic_close),
                contentDescription = "Close latest replies",
                modifier = Modifier.size(36.dp)
                    .background(MaterialTheme.colorScheme.surface, CircleShape).padding(8.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LazyItemScope.LatestRepliesFooter(
    state: LatestRepliesState,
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

        state.loading || state.loadedPages == 0 -> Box(
            Modifier.fillMaxWidth().heightIn(min = 124.dp).padding(vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            HarmonicLoadingIndicator()
        }

        state.isEmpty -> Box(
            Modifier.fillMaxWidth().heightIn(min = 124.dp).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("No replies yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        else -> Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            val phase = when {
                state.loadingMore -> RepliesFooter.Loading
                state.failed -> RepliesFooter.Failed
                state.canLoadMore -> RepliesFooter.More
                else -> RepliesFooter.End
            }
            AnimatedContent(
                targetState = phase,
                modifier = Modifier.heightIn(min = 48.dp),
                contentAlignment = Alignment.Center,
                transitionSpec = {
                    (fadeIn(tween(105, 65)) togetherWith fadeOut(tween(75)))
                        .using(SizeTransform { _, _ -> tween(170) })
                }, label = "Latest replies status",
            ) { value ->
                when (value) {
                    RepliesFooter.Loading -> HarmonicLoadingIndicator()
                    RepliesFooter.Failed -> TextButton(onClick = onRetry, enabled = value == phase) { Text("Retry loading more replies") }
                    RepliesFooter.More -> TextButton(onClick = onLoadMore, enabled = value == phase) { Text("Load more replies") }
                    RepliesFooter.End -> Text(
                        "End of latest replies",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private enum class RepliesFooter { Loading, Failed, More, End }
