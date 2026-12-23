package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.network.HackerNewsListPage
import com.simon.harmonichackernews.network.HackerNewsWebRepository
import com.simon.harmonichackernews.utils.DomainNamePolicy
import com.simon.harmonichackernews.utils.HackerNewsLinks
import io.ktor.http.URLBuilder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/** Shared policy for the Hacker News "from?site=" listing of one link domain. */
object DomainSubmissionsPolicy {
    /** The story's link domain, or null when the story has no external article to browse by. */
    fun domainFor(url: String?, isLink: Boolean): String? {
        if (!isLink) return null
        val host = DomainNamePolicy.fromUrl(url)
            ?.lowercase()
            ?.removePrefix("www.")
            ?.takeIf(String::isNotBlank)
            ?: return null
        // `from?site=` cannot scope HN's own host or bare hosts such as IP literals.
        if (host == HackerNewsLinks.HOST || '.' !in host) return null
        return host
    }

    fun domainFor(story: Story): String? = domainFor(story.url, story.isLink)

    fun pageUrl(domain: String): String = URLBuilder(HackerNewsLinks.absolutePath("from")).apply {
        parameters.append("site", domain)
    }.buildString()

    /** Hacker News lists a domain's own host and its subdomains; unrelated links never match. */
    fun matches(candidateUrl: String?, domain: String): Boolean {
        val host = DomainNamePolicy.fromUrl(candidateUrl)?.lowercase() ?: return false
        val target = domain.trim().lowercase()
        return target.isNotEmpty() && (host == target || host.endsWith(".$target"))
    }
}

data class DomainSubmissionsState(
    val domain: String = "",
    val stories: List<Story> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val canLoadMore: Boolean = false,
    val failure: StoryLoadFailure? = null,
)

/** Fetches and paginates one domain's Hacker News submissions from the public listing page. */
class DomainSubmissionsStore(
    private val scope: CoroutineScope,
    private val webRepository: HackerNewsWebRepository,
    private val excludedStoryId: Int = -1,
) {
    private val mutableState = MutableStateFlow(DomainSubmissionsState())
    val state: StateFlow<DomainSubmissionsState> = mutableState.asStateFlow()

    private var nextPageUrl: String? = null
    private var failedUrl: String? = null
    private var job: Job? = null

    fun load(domain: String) {
        val normalized = domain.trim().lowercase()
        if (normalized.isEmpty()) return
        job?.cancel()
        nextPageUrl = null
        failedUrl = null
        mutableState.value = DomainSubmissionsState(domain = normalized, loading = true)
        job = scope.launch {
            request(DomainSubmissionsPolicy.pageUrl(normalized), loadMore = false)
        }
    }

    /** Resumes the page that failed instead of restarting the listing. */
    fun retry() {
        if (mutableState.value.domain.isEmpty()) return
        if (job?.isActive == true) return
        val url = failedUrl ?: nextPageUrl ?: return
        failedUrl = null
        val loadMore = mutableState.value.stories.isNotEmpty()
        mutableState.value = mutableState.value.copy(
            loading = !loadMore,
            loadingMore = loadMore,
            failure = null,
        )
        job = scope.launch { request(url, loadMore) }
    }

    fun loadMore() {
        if (job?.isActive == true) return
        val url = nextPageUrl ?: return
        mutableState.value = mutableState.value.copy(loadingMore = true, failure = null)
        job = scope.launch { request(url, loadMore = true) }
    }

    fun cancel() {
        job?.cancel()
    }

    private suspend fun request(url: String, loadMore: Boolean) {
        val domain = mutableState.value.domain
        val previous = if (loadMore) mutableState.value.stories else emptyList()
        val seen = previous.mapTo(mutableSetOf(), Story::id)
        var pageUrl: String? = url
        var additions: List<Story> = emptyList()
        var pages = 0
        while (pageUrl != null) {
            val page = try {
                webRepository.getStoryListPage(pageUrl, commentsPage = false)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                coroutineContext.ensureActive()
                failedUrl = pageUrl
                mutableState.value = mutableState.value.copy(
                    loading = false,
                    loadingMore = false,
                    failure = StoryFeedRefreshPolicy.failureFor(error),
                )
                return
            }
            coroutineContext.ensureActive()
            additions = additions + page.toDomainStories(domain, excludedStoryId, seen)
            nextPageUrl = page.nextPageUrl?.takeIf(String::isNotEmpty)
            // A page whose rows are all filtered out is not an empty listing; advance instead.
            pages++
            pageUrl = nextPageUrl?.takeIf { additions.isEmpty() && pages < MAX_EMPTY_PAGES }
        }
        mutableState.value = mutableState.value.copy(
            stories = previous + additions,
            loading = false,
            loadingMore = false,
            canLoadMore = nextPageUrl != null,
            failure = null,
        )
    }

    private companion object {
        const val MAX_EMPTY_PAGES = 3
    }
}

private fun HackerNewsListPage.toDomainStories(
    domain: String,
    excludedStoryId: Int,
    seen: MutableSet<Int>,
): List<Story> = itemIds.mapNotNull { id ->
    if (id == excludedStoryId || !seen.add(id)) return@mapNotNull null
    val header = storyHeaders[id] ?: return@mapNotNull null
    Story().also { story ->
        story.id = id
        header.applyTo(story)
    }.takeIf { DomainSubmissionsPolicy.matches(it.url, domain) }
}
