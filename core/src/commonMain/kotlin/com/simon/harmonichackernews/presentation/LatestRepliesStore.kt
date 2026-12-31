package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.CommentPresentationSnapshot
import com.simon.harmonichackernews.data.CommentSnapshot
import com.simon.harmonichackernews.data.expandShortenedAnchorText
import com.simon.harmonichackernews.network.LatestCommentReply
import com.simon.harmonichackernews.network.LatestCommentsPage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A flat latest reply, converted into the same presentation item the thread rows render. */
data class LatestReplyItem(
    val comment: PortableCommentItem,
    val storyId: Int,
    val storyTitle: String?,
) {
    val id: Int get() = comment.id
    val by: String? get() = comment.by
    val timeFormatted: String get() = comment.timeFormatted
    val html: String? get() = comment.text
}

data class LatestRepliesState(
    val replies: List<LatestReplyItem> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val endReached: Boolean = false,
    val failed: Boolean = false,
    val loadedPages: Int = 0,
    val nextPage: Int? = null,
    val revision: Long = 0,
) {
    val isEmpty: Boolean get() = replies.isEmpty()
    val canLoadMore: Boolean
        get() = nextPage != null && replies.isNotEmpty() && !loading && !loadingMore

    /** First load and retry share the "nothing to show yet" error treatment. */
    val showInitialFailure: Boolean get() = failed && replies.isEmpty() && !loading
}

/**
 * Portable paging over HN's reverse-chronological `latest?id=` listing.
 *
 * The endpoint can shift between pages while new comments arrive, so pages are merged by item ID
 * and keep the server's order. Failures never discard replies that are already on screen.
 */
class LatestRepliesStore(
    private val blockedAuthors: Set<String> = emptySet(),
    private val loadPage: suspend (page: Int) -> LatestCommentsPage,
) {
    private val mutableState = MutableStateFlow(LatestRepliesState())
    val state: StateFlow<LatestRepliesState> = mutableState.asStateFlow()
    private var generation = 0

    fun reset() {
        generation++
        mutableState.value = LatestRepliesState()
    }

    suspend fun loadInitial() {
        val current = mutableState.value
        if (current.loading || current.loadingMore) return
        load(page = 1, replace = true)
    }

    suspend fun loadMore() {
        val current = mutableState.value
        if (!current.canLoadMore) return
        load(page = requireNotNull(current.nextPage), replace = false)
    }

    suspend fun retry() {
        val current = mutableState.value
        if (current.replies.isEmpty()) {
            loadInitial()
        } else {
            loadMore()
        }
    }

    private suspend fun load(page: Int, replace: Boolean) {
        val requestGeneration = generation
        mutableState.value = mutableState.value.copy(
            loading = replace,
            loadingMore = !replace,
            failed = false,
        )
        val result = try {
            loadPage(page)
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (_: Exception) {
            if (generation == requestGeneration) {
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    loadingMore = false,
                    failed = true,
                    revision = mutableState.value.revision + 1,
                )
            }
            return
        }
        if (generation != requestGeneration) return
        val previous = if (replace) emptyList() else mutableState.value.replies
        val seen = previous.mapTo(mutableSetOf()) { it.id }
        val merged = buildList {
            addAll(previous)
            for (reply in result.replies) {
                if (reply.author in blockedAuthors) continue
                if (seen.add(reply.id)) add(reply.toLatestReplyItem(index = size))
            }
        }
        mutableState.value = mutableState.value.copy(
            replies = merged,
            loading = false,
            loadingMore = false,
            endReached = result.nextPage == null || result.replies.isEmpty(),
            loadedPages = page,
            nextPage = result.nextPage.takeUnless { result.replies.isEmpty() },
            revision = mutableState.value.revision + 1,
        )
    }
}

internal fun LatestCommentReply.toLatestReplyItem(index: Int): LatestReplyItem = LatestReplyItem(
    comment = PortableCommentItem(
        comment = CommentSnapshot(
            id = id,
            author = author,
            parentId = parentId,
            text = html,
            createdAtEpochSeconds = createdAtEpochSeconds,
            expandedAnchorText = expandShortenedAnchorText(html),
        ),
        presentation = CommentPresentationSnapshot(
            expanded = true,
            depth = 0,
            childCount = 0,
            totalReplies = 0,
            sortOrder = index,
        ),
    ),
    storyId = storyId,
    storyTitle = storyTitle,
)
