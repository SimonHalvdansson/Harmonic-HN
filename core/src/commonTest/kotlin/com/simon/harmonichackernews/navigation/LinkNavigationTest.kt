package com.simon.harmonichackernews.navigation

import com.simon.harmonichackernews.platform.ExternalLinkOpener
import com.simon.harmonichackernews.platform.ExternalLinkRequest
import com.simon.harmonichackernews.presentation.SubmissionFilter
import com.simon.harmonichackernews.utils.HackerNewsLinks
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class LinkNavigationTest {
    private val navigation = MainNavigationStore()
    private val launches = AppLaunchRouter(navigation)
    private val externalRequests = mutableListOf<ExternalLinkRequest>()
    private val links = AppLinkNavigator(navigation, object : ExternalLinkOpener {
        override fun open(request: ExternalLinkRequest): Boolean = externalRequests.add(request)
    })

    @Test
    fun nativeUserLinksKeepCaseAndOpenTheRequestedTabFromTheOriginalStory() {
        navigation.openStory(StoryRoute(42))
        for (prefix in listOf("https://news.ycombinator.com/", "http://NEWS.ycombinator.com/", "/", "")) {
            assertEquals(LinkNavigationResult.Opened, links.open("${prefix}user?id=MiXeD%2D1_2"))
            assertEquals("MiXeD-1_2", navigation.state.value.userRequest?.userName)
            assertEquals(42, navigation.state.value.storyRequest?.storyId)
            for ((path, filter) in listOf("submitted" to SubmissionFilter.STORIES, "threads" to SubmissionFilter.COMMENTS)) {
                assertEquals(LinkNavigationResult.Opened, links.open("${prefix}$path?p=1&id=pg#anchor"))
                val snapshot = navigation.state.value
                assertNull(snapshot.userRequest)
                assertEquals(MainDestination.SUBMISSIONS, snapshot.currentDestination)
                assertEquals("pg", snapshot.submissionsRequest?.userName)
                assertEquals(filter, snapshot.submissionsRequest?.initialFilter)
                val restored = MainNavigationStore(navigation.restoration())
                assertEquals(snapshot.submissionsRequest, restored.state.value.submissionsRequest)
                navigation.closeSubmissions()
                assertEquals(MainDestination.STORY, navigation.state.value.currentDestination)
            }
        }
        assertEquals(emptyList(), externalRequests)
        navigation.openSubmissions("pg")
        assertEquals(SubmissionFilter.BOTH, navigation.state.value.submissionsRequest?.initialFilter)
    }

    @Test
    fun launchUrlsAndSharedProseUseTheSameNativeDestinationsAndKeepItemFragments() {
        for ((path, expected) in listOf<Pair<String, LinkDestination.Native>>(
            "user?id=pg" to LinkDestination.Profile("pg"),
            "submitted?id=pg" to LinkDestination.Submissions("pg", SubmissionFilter.STORIES),
            "threads?id=pg" to LinkDestination.Submissions("pg", SubmissionFilter.COMMENTS),
            "item?id=123#456" to LinkDestination.Story(StoryDestination(123, scrollToCommentId = 456)),
        )) {
            val url = HackerNewsLinks.absolutePath(path)
            assertEquals(expected, LinkNavigationPolicy.resolve(url))
            for (request in listOf(
                AppLaunchRequest.ViewUrl(url),
                AppLaunchRequest.IncomingTextShare("Skip https://news.ycombinator.com/user?id= and see ($url)."),
            )) {
                assertEquals(AppLaunchResult.Routed, launches.route(request))
                val snapshot = navigation.state.value
                when (expected) {
                    is LinkDestination.Profile -> assertEquals(expected.userName, snapshot.userRequest?.userName)
                    is LinkDestination.Submissions -> {
                        assertNull(snapshot.userRequest)
                        assertEquals(expected.userName, snapshot.submissionsRequest?.userName)
                        assertEquals(expected.filter, snapshot.submissionsRequest?.initialFilter)
                    }
                    is LinkDestination.Story -> assertEquals(expected.destination, snapshot.storyRequest?.destination)
                }
            }
        }
    }

    @Test
    fun malformedAndUnrelatedLinksKeepTheBrowserPolicyAndCannotLaunchNativeScreens() {
        val original = navigation.state.value
        assertIs<AppLaunchResult.Invalid>(launches.route(AppLaunchRequest.IncomingTextShare(
            "https://example.com/?next=https://news.ycombinator.com/user?id=pg",
        )))
        for (url in listOf(
            "https://news.ycombinator.com.example.org/user?id=pg",
            "https://news.ycombinator.com@other.org/submitted?id=pg",
            "https://someone@news.ycombinator.com/threads?id=pg",
            "https://news.ycombinator.com:8080/user?id=pg",
            "https://news.ycombinator.com/user/other?id=pg",
            "https://news.ycombinator.com/users?id=pg",
            "https://news.ycombinator.com/threads?id=pg&id=other",
            "https://news.ycombinator.com/submitted?name=pg",
            "https://news.ycombinator.com/user?id=",
            "https://news.ycombinator.com/user?id=pg%2Fother",
            "https://news.ycombinator.com/user?id=%xx",
            "https://news.ycombinator.com/user?id=p+g",
            "ftp://news.ycombinator.com/user?id=pg",
            "//example.com/user?id=pg",
        )) {
            assertIs<AppLaunchResult.Invalid>(launches.route(AppLaunchRequest.ViewUrl(url)), url)
            links.open(url, preferInApp = false, shareable = false) { error("Unexpected native navigation for $url") }
            assertEquals(ExternalLinkRequest(url, preferInApp = false, shareable = false), externalRequests.last())
            assertEquals(original, navigation.state.value)
        }
    }

    @Test
    fun profileLinksDismissTheSourceDialogBeforeOpeningItsReplacement() {
        navigation.showUserDialog("first")
        links.open("/user?id=second") { navigation.dismissUserDialog() }
        assertEquals("second", navigation.state.value.userRequest?.userName)
    }
}
