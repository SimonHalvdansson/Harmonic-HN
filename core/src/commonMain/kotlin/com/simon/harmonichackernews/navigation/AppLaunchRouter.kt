package com.simon.harmonichackernews.navigation

import com.simon.harmonichackernews.utils.HackerNewsLinks

/** Normalized app entry supplied after a platform has decoded its native launch object. */
sealed interface AppLaunchRequest {
    data class Settings(val sectionRoute: String? = null) : AppLaunchRequest
    data class Editor(val destination: EditorDestination) : AppLaunchRequest
    data class Submissions(val userName: String?) : AppLaunchRequest
    data object CoulombGas : AppLaunchRequest
    data class Story(val destination: StoryDestination?) : AppLaunchRequest
    data class ViewUrl(val url: String?) : AppLaunchRequest
    data class IncomingTextShare(val text: String?) : AppLaunchRequest
    data object Unknown : AppLaunchRequest
}

sealed interface AppLaunchResult {
    data object Routed : AppLaunchResult
    data object Ignored : AppLaunchResult
    data class Invalid(val message: String) : AppLaunchResult
}

/** Common validation and navigation policy for Android intents, iOS URLs, and desktop launches. */
class AppLaunchRouter(
    private val navigation: MainNavigationStore,
) {
    fun route(request: AppLaunchRequest): AppLaunchResult = when (request) {
        is AppLaunchRequest.Settings -> routed { navigation.openSettings(request.sectionRoute) }
        is AppLaunchRequest.Editor -> if (request.destination.isValid) {
            routed { navigation.openEditor(request.destination) }
        } else {
            AppLaunchResult.Invalid("Invalid comment id")
        }
        is AppLaunchRequest.Submissions -> request.userName
            ?.trim()
            ?.takeIf(String::isNotEmpty)
            ?.let { user -> routed { navigation.openSubmissions(user) } }
            ?: AppLaunchResult.Invalid("Invalid username")
        AppLaunchRequest.CoulombGas -> routed(navigation::openCoulombGas)
        is AppLaunchRequest.Story -> request.destination?.let { destination ->
            routed { navigation.openStory(destination) }
        } ?: AppLaunchResult.Ignored
        is AppLaunchRequest.ViewUrl -> routeLink(LinkNavigationPolicy.nativeDestination(request.url))
        is AppLaunchRequest.IncomingTextShare -> routeLink(
            HackerNewsLinks.sharedUrls(request.text).firstNotNullOfOrNull(LinkNavigationPolicy::nativeDestination),
        )
        AppLaunchRequest.Unknown -> AppLaunchResult.Ignored
    }

    private fun routeLink(link: LinkDestination.Native?): AppLaunchResult {
        if (link == null) return AppLaunchResult.Invalid("Unable to open Hacker News link")
        return routed { link.open(navigation, navigation::openStory) }
    }

    private inline fun routed(action: () -> Unit): AppLaunchResult {
        action()
        return AppLaunchResult.Routed
    }
}
