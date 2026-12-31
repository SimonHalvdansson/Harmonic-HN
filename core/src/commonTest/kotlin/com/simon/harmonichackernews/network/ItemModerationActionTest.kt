package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.platform.HackerNewsAccount
import com.simon.harmonichackernews.platform.HackerNewsAccountState
import com.simon.harmonichackernews.platform.ObservableHackerNewsAccountRepository
import io.ktor.client.HttpClient
import io.ktor.client.request.HttpResponseData
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Flag and vouch are driven by the single-use action links HN renders on the item page. */
class ItemModerationActionTest {
    @Test
    fun flagDispatchesTheItemPageLinkAndVerifiesTheNewState() = runTest {
        val requests = mutableListOf<String>()
        var itemLoads = 0
        val transport = transport { path, query ->
            requests += "$path?$query"
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(
                    if (itemLoads++ == 0) itemPage(flagLink = true) else itemPage(flagLink = false),
                )
                "/flag" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/item?id=42"))
                else -> respond("unexpected")
            }
        }
        try {
            val result = userService(transport).moderate(42, HackerNewsModerationAction.FLAG)

            assertIs<HackerNewsActionResult.Success>(result)
            assertEquals(42, result.itemId)
            assertEquals(1, requests.count { it.startsWith("/flag?") })
            assertEquals(3, itemLoads)
        } finally {
            transport.close()
        }
    }

    @Test
    fun alreadyFlaggedItemSucceedsWithoutDispatchingAnAction() = runTest {
        val requests = mutableListOf<String>()
        val transport = transport { path, query ->
            requests += "$path?$query"
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(itemPage(flagLink = false))
                else -> respond("unexpected")
            }
        }
        try {
            assertIs<HackerNewsActionResult.Success>(
                userService(transport).moderate(42, HackerNewsModerationAction.FLAG),
            )
            assertTrue(requests.none { it.startsWith("/flag?") || it.startsWith("/vouch?") })
        } finally {
            transport.close()
        }
    }

    @Test
    fun vouchIsUnavailableOnAnItemWithoutAVouchLink() = runTest {
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(itemPage(flagLink = true))
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.VOUCH),
            )
            assertEquals("Vouch unavailable", failure.summary)
            assertEquals(HackerNewsActionFailureReason.GENERAL, failure.reason)
        } finally {
            transport.close()
        }
    }

    @Test
    fun vouchDispatchesOnlyTheDeadItemVouchLink() = runTest {
        var itemLoads = 0
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(
                    if (itemLoads++ == 0) itemPage(flagLink = false, vouchLink = true)
                    else itemPage(flagLink = false),
                )
                "/vouch" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/item?id=42"))
                else -> respond("unexpected")
            }
        }
        try {
            assertIs<HackerNewsActionResult.Success>(
                userService(transport).moderate(42, HackerNewsModerationAction.VOUCH),
            )
        } finally {
            transport.close()
        }
    }

    @Test
    fun authorControlledModerationLinksAreIgnored() = runTest {
        val requests = mutableListOf<String>()
        val transport = transport { path, query ->
            requests += "$path?$query"
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(
                    "<html><body><table>" +
                        "<tr class='athing' id='42'><td><span class='titleline'><a>Story</a></span></td></tr>" +
                        "<tr><td class='subtext'><div class='comment'>" +
                        "<a href='flag?id=42&amp;auth=attacker'>flag</a>" +
                        "</div></td></tr></table></body></html>",
                )
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.FLAG),
            )
            assertEquals("Flag unavailable", failure.summary)
            assertTrue(requests.none { it.startsWith("/flag?") })
        } finally {
            transport.close()
        }
    }

    @Test
    fun aVerificationPageWithoutTheItemIsIndeterminate() = runTest {
        var itemLoads = 0
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(
                    if (itemLoads++ == 0) itemPage(flagLink = false, vouchLink = true)
                    else "<html><body><p>No such item.</p></body></html>",
                )
                "/vouch" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/item?id=42"))
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.VOUCH),
            )
            assertEquals(HackerNewsActionFailureReason.INDETERMINATE, failure.reason)
        } finally {
            transport.close()
        }
    }

    @Test
    fun unconfirmedFlagReportsAFailure() = runTest {
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                // The action link never changes, so HN never committed the flag.
                "/item" -> respond(itemPage(flagLink = true))
                "/flag" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/item?id=42"))
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.FLAG),
            )
            assertEquals("Flag not confirmed", failure.summary)
        } finally {
            transport.close()
        }
    }

    @Test
    fun failedConfirmationReadIsIndeterminate() = runTest {
        var itemLoads = 0
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                // The first item read supplies the action link; the confirmation read fails.
                "/item" -> if (itemLoads++ == 0) {
                    respond(itemPage(flagLink = true))
                } else {
                    respond("", HttpStatusCode.InternalServerError)
                }
                "/flag" -> respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "/item?id=42"))
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.FLAG),
            )
            assertEquals(HackerNewsActionFailureReason.INDETERMINATE, failure.reason)
        } finally {
            transport.close()
        }
    }

    @Test
    fun aModerationLinkForAnotherItemIsIgnored() = runTest {
        val transport = transport { path, query ->
            when (path) {
                "/login" -> respond(LOCATION_LOGIN_FORM)
                "/item" -> respond(noActionLinksForItemPage())
                else -> respond("unexpected")
            }
        }
        try {
            val failure = assertIs<HackerNewsActionResult.Failure>(
                userService(transport).moderate(42, HackerNewsModerationAction.FLAG),
            )
            assertEquals("Flag unavailable", failure.summary)
        } finally {
            transport.close()
        }
    }

    private fun transport(
        handler: suspend MockRequestHandleScope.(path: String, query: String) -> HttpResponseData,
    ): HttpClient = HttpClient(MockEngine { request ->
        handler(request.url.encodedPath, request.url.encodedQuery)
    })

    private fun itemPage(
        flagLink: Boolean,
        vouchLink: Boolean = false,
        unrelatedFlagLink: Boolean = false,
    ): String = buildString {
        append("<html><body><table>")
        append("<tr class='athing' id='42'><td><span class='titleline'><a>Story</a></span></td></tr>")
        append("<tr><td class='subtext'>")
        when {
            flagLink -> append("<a href='flag?id=42&amp;auth=token&amp;goto=item%3Fid%3D42'>flag</a>")
            else -> append("<a href='unflag?id=42&amp;auth=token&amp;goto=item%3Fid%3D42'>unflag</a>")
        }
        if (vouchLink) append(" | <a href='vouch?id=42&amp;auth=token'>vouch</a>")
        if (unrelatedFlagLink) append(" | <a href='flag?id=7&amp;auth=token'>flag</a>")
        append("</td></tr></table></body></html>")
    }

    /** An item page that offers this viewer no flag and no vouch link for item 42. */
    private fun noActionLinksForItemPage(): String =
        "<html><body><table>" +
            "<tr class='athing' id='42'><td><span class='titleline'><a>Story</a></span></td></tr>" +
            "<tr><td class='subtext'><a href='flag?id=7&amp;auth=token&amp;goto=item%3Fid%3D7'>flag</a></td></tr>" +
            "</table></body></html>"

    private fun userService(transport: HttpClient): HackerNewsUserService {
        val actions = KtorHackerNewsActionRepository(
            client = KtorHttpClient(transport),
            cookieClient = KtorHttpClient(transport),
        )
        return HackerNewsUserService(
            session = object : HackerNewsAuthenticatedSession {
                override val actions: HackerNewsActionRepository = actions
                override val authenticatedWeb: HackerNewsWebRepository = UnusedWebRepository
                override val publicWeb: HackerNewsWebRepository = UnusedWebRepository
                override fun reset() = Unit
            },
            accounts = LoggedInAccounts(),
        )
    }

    private class LoggedInAccounts : ObservableHackerNewsAccountRepository {
        private val mutableAccount = MutableStateFlow<HackerNewsAccountState>(
            HackerNewsAccountState.LoggedIn(HackerNewsAccount("tester", "secret")),
        )
        override val accountState: StateFlow<HackerNewsAccountState> = mutableAccount
        override suspend fun saveAccount(account: HackerNewsAccount): Boolean {
            mutableAccount.value = HackerNewsAccountState.LoggedIn(account)
            return true
        }

        override suspend fun clearAccount(): Boolean {
            mutableAccount.value = HackerNewsAccountState.LoggedOut
            return true
        }
    }

    private data object UnusedWebRepository : HackerNewsWebRepository {
        override suspend fun getStoryList(
            path: String,
            commentsPage: Boolean,
            day: String?,
        ): HackerNewsListPage = error("unused")

        override suspend fun getStoryListPage(
            url: String,
            commentsPage: Boolean,
        ): HackerNewsListPage = error("unused")

        override suspend fun getLatestComments(storyId: Int, page: Int): LatestCommentsPage = error("unused")

        override suspend fun getListDirectory(): List<com.simon.harmonichackernews.data.Story> =
            error("unused")

        override suspend fun getUserItems(path: String, username: String): HackerNewsUserItems =
            error("unused")
    }

    private companion object {
        const val LOCATION_LOGIN_FORM = "<form action='/login'><input name='fnid' value='token'></form>"
    }
}
