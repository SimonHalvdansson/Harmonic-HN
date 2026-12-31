package com.simon.harmonichackernews.navigation

import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.platform.ExternalLinkOpener
import com.simon.harmonichackernews.platform.ExternalLinkRequest
import com.simon.harmonichackernews.presentation.SubmissionFilter
import com.simon.harmonichackernews.presentation.UserMessageStore
import com.simon.harmonichackernews.utils.HackerNewsLinks

/** A destination resolved without knowing which native navigation framework will execute it. */
sealed interface LinkDestination {
    sealed interface Native : LinkDestination
    data class Story(val destination: StoryDestination) : Native
    data class Profile(val userName: String) : Native
    data class Submissions(val userName: String, val filter: SubmissionFilter) : Native
    data class External(val request: ExternalLinkRequest) : LinkDestination
}

/** Shared internal-HN versus external-link routing policy. */
object LinkNavigationPolicy {
    fun resolve(
        url: String?,
        preferInApp: Boolean = true,
        shareable: Boolean = true,
    ): LinkDestination? {
        val normalized = url?.trim().orEmpty()
        if (normalized.isEmpty()) return null
        // HN comments can contain relative hrefs. Preserve the host of network-path references.
        val candidate = when {
            normalized.startsWith("//") -> "https:$normalized"
            normalized.startsWith('/') -> HackerNewsLinks.BASE_URL + normalized
            normalized.substringBefore('?') in relativePaths -> HackerNewsLinks.absolutePath(normalized)
            else -> normalized
        }
        return nativeDestination(candidate) ?: LinkDestination.External(
            ExternalLinkRequest(url = normalized, preferInApp = preferInApp, shareable = shareable),
        )
    }

    internal fun nativeDestination(url: String?): LinkDestination.Native? {
        val parsed = HackerNewsLinks.parseUrl(url) ?: return null
        HackerNewsLinks.itemLink(parsed)?.let { item ->
            return LinkDestination.Story(
                StoryDestination(storyId = item.itemId, scrollToCommentId = item.scrollToCommentId),
            )
        }
        val user = parsed.value.parameters.getAll("id")?.singleOrNull() ?: return null
        if (!userName.matches(user)) return null
        return when (parsed.encodedPath) {
            "/user" -> LinkDestination.Profile(user)
            "/submitted" -> LinkDestination.Submissions(user, SubmissionFilter.STORIES)
            "/threads" -> LinkDestination.Submissions(user, SubmissionFilter.COMMENTS)
            else -> null
        }
    }

    private val relativePaths = setOf("item", "user", "submitted", "threads")
    private val userName = Regex("[a-zA-Z0-9_-]{1,32}")
}

internal inline fun LinkDestination.Native.open(
    navigation: MainNavigationStore,
    openStory: (StoryDestination) -> Unit,
) {
    when (this) {
        is LinkDestination.Story -> openStory(destination)
        is LinkDestination.Profile -> navigation.showUserDialog(userName)
        is LinkDestination.Submissions -> navigation.openSubmissions(userName, filter)
    }
}

sealed interface LinkNavigationResult {
    data object Opened : LinkNavigationResult
    data object Invalid : LinkNavigationResult
    data object Failed : LinkNavigationResult
}

/**
 * Application-scoped navigator used by Compose, SwiftUI, and desktop hosts. Native code supplies
 * only the external URL implementation; internal Hacker News links always enter the shared graph.
 */
class AppLinkNavigator(
    private val navigation: MainNavigationStore,
    private val externalLinks: ExternalLinkOpener,
    private val userMessages: UserMessageStore? = null,
    private val cachedComment: (String) -> StorySnapshot? = { null },
) {
    fun open(
        url: String?,
        preferInApp: Boolean = true,
        shareable: Boolean = true,
        beforeNativeNavigation: () -> Unit = {},
    ): LinkNavigationResult = when (
        val destination = LinkNavigationPolicy.resolve(url, preferInApp, shareable)
    ) {
        is LinkDestination.Native -> {
            beforeNativeNavigation()
            destination.open(navigation) { route ->
                // A #comment preview belongs to the fragment, while navigation opens its parent story.
                val comment = cachedComment(url.orEmpty())?.takeIf {
                    it.id == route.storyId && it.isComment && !it.text.isNullOrBlank()
                }
                navigation.openLinkedStory(
                    if (comment == null) route else route.copy(seed = StoryNavigationSeed(comment)),
                )
            }
            LinkNavigationResult.Opened
        }
        is LinkDestination.External -> openExternal(destination.request)
        null -> LinkNavigationResult.Invalid
    }

    fun openExternal(request: ExternalLinkRequest): LinkNavigationResult {
        if (externalLinks.open(request)) return LinkNavigationResult.Opened
        userMessages?.show("Couldn't open link to: ${request.url}")
        return LinkNavigationResult.Failed
    }
}
