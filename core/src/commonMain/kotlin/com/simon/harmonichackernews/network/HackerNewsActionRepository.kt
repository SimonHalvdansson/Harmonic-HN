package com.simon.harmonichackernews.network

import com.fleeksoft.ksoup.Ksoup
import com.fleeksoft.ksoup.nodes.Document
import com.simon.harmonichackernews.platform.HackerNewsAccount
import com.simon.harmonichackernews.utils.HackerNewsCaptchaWebProtocol
import com.simon.harmonichackernews.utils.HackerNewsLinks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

typealias HackerNewsCredentials = HackerNewsAccount

data class HackerNewsCaptchaFormField(
    val name: String,
    val value: String,
)

data class HackerNewsCaptchaChallenge(
    val actionUrl: String,
    val siteKey: String,
    val formFields: List<HackerNewsCaptchaFormField>,
    val useCookies: Boolean,
) {
    val captchaHtml: String
        get() = """
            <!doctype html><html><head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <script>
            window.__harmonicCaptchaStatus='loading';
            function harmonicCaptchaReady(){window.__harmonicCaptchaStatus='ready';}
            function harmonicCaptchaSolved(){window.__harmonicCaptchaStatus='solved';}
            function harmonicCaptchaError(){window.__harmonicCaptchaStatus='error';}
            function harmonicCaptchaExpired(){window.__harmonicCaptchaStatus='expired';}
            </script>
            <style>body{margin:0;padding:16px;background:#fff;font-family:sans-serif}.wrap{min-height:420px}</style>
            </head><body><div class="wrap"><div class="g-recaptcha" data-sitekey="${siteKey.htmlEscape()}" data-callback="harmonicCaptchaSolved" data-error-callback="harmonicCaptchaError" data-expired-callback="harmonicCaptchaExpired"></div></div>
            <script>if(window.innerWidth<336){document.querySelector('.g-recaptcha').setAttribute('data-size','compact');}</script>
            <script src="https://www.google.com/recaptcha/api.js?onload=harmonicCaptchaReady" async defer onerror="harmonicCaptchaError()"></script>
            </body></html>
        """.trimIndent()

    val isLoginChallenge: Boolean
        get() = actionUrl.toNetworkUrlOrNull()?.let { url ->
            url.pathSegments.size == 1 && url.pathSegments.first() == LOGIN_PATH
        } == true

    private companion object {
        const val LOGIN_PATH = "login"
    }
}

enum class HackerNewsActionFailureReason {
    GENERAL,
    MISSING_CREDENTIALS,
    INVALID_CREDENTIALS,
    /** The request was dispatched, but the client could not confirm whether HN committed it. */
    INDETERMINATE,
}

/** Transport failed after a mutating HN request was dispatched. */
internal class IndeterminateHackerNewsActionException(cause: Throwable) :
    RuntimeException(cause.message, cause)

sealed interface HackerNewsActionResult {
    data class Success(
        val itemId: Int? = null,
        val itemTitle: String? = null,
        /** Exact account ID confirmed by HN's authenticated navigation, only for login results. */
        val authenticatedUsername: String? = null,
    ) : HackerNewsActionResult

    data class Failure(
        val summary: String,
        val detail: String? = null,
        val reason: HackerNewsActionFailureReason = HackerNewsActionFailureReason.GENERAL,
    ) : HackerNewsActionResult

    data class Captcha(val challenge: HackerNewsCaptchaChallenge) : HackerNewsActionResult
}

object HackerNewsActionMessages {
    fun favoriteFailure(summary: String?, response: String?): String {
        val safeSummary = summary?.trim()?.takeIf(String::isNotEmpty)
            ?: "Couldn't add to favorites"
        val safeResponse = response?.trim().orEmpty()
        if (safeResponse.isEmpty() || safeResponse == safeSummary) return safeSummary

        val compactResponse = safeResponse.replace('\n', ' ').replace(whitespace, " ")
        val displayedResponse = if (compactResponse.length > MAXIMUM_DETAIL_CHARS) {
            compactResponse.take(MAXIMUM_DETAIL_CHARS - 3) + "…"
        } else {
            compactResponse
        }
        return "$safeSummary: $displayedResponse"
    }

    private val whitespace = Regex("\\s+")
    private const val MAXIMUM_DETAIL_CHARS = 160
}

interface HackerNewsActionRepository {
    suspend fun login(credentials: HackerNewsCredentials): HackerNewsActionResult

    suspend fun continueLoginWithCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult

    suspend fun vote(
        credentials: HackerNewsCredentials,
        itemId: String,
        direction: String,
    ): HackerNewsActionResult

    suspend fun comment(
        credentials: HackerNewsCredentials,
        itemId: String,
        text: String,
    ): HackerNewsActionResult

    suspend fun submit(
        credentials: HackerNewsCredentials,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult

    suspend fun submitAfterLoginCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult

    suspend fun continueCaptchaAction(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult

    suspend fun setFavorite(
        credentials: HackerNewsCredentials,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult

    suspend fun continueFavoriteCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult

    /** Flags or vouches for an item through the action link HN renders on its item page. */
    suspend fun moderate(
        credentials: HackerNewsCredentials,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult

    suspend fun continueModerationCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult
}

/**
 * HN item moderation actions. Both are driven by the single-use action link HN renders on the
 * item page, so there is no form or wire parameter to post.
 */
enum class HackerNewsModerationAction {
    FLAG,
    VOUCH;

    val unavailableSummary: String
        get() = when (this) {
            FLAG -> "Flag unavailable"
            VOUCH -> "Vouch unavailable"
        }

    val unavailableDetail: String
        get() = when (this) {
            FLAG -> "HN did not return a flag action for this item."
            VOUCH -> "HN did not return a vouch action for this item."
        }

    val unconfirmedSummary: String
        get() = when (this) {
            FLAG -> "Flag not confirmed"
            VOUCH -> "Vouch not confirmed"
        }

    val unconfirmedDetail: String
        get() = when (this) {
            FLAG -> "HN still offers the flag action for this item."
            VOUCH -> "HN still offers the vouch action for this item."
        }
}

/** Body decoding and HTML parsing always run on a worker, including for UI callers. */
class KtorHackerNewsActionRepository(
    client: KtorHttpClient,
    cookieClient: KtorHttpClient,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : HackerNewsActionRepository {
    private val delegate = CallerContextHackerNewsActionRepository(client, cookieClient)
    override suspend fun login(credentials: HackerNewsCredentials): HackerNewsActionResult =
        withContext(dispatcher) { delegate.login(credentials) }

    override suspend fun continueLoginWithCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.continueLoginWithCaptcha(challenge, captchaResponse) }

    override suspend fun vote(
        credentials: HackerNewsCredentials,
        itemId: String,
        direction: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.vote(credentials, itemId, direction) }

    override suspend fun comment(
        credentials: HackerNewsCredentials,
        itemId: String,
        text: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.comment(credentials, itemId, text) }

    override suspend fun submit(
        credentials: HackerNewsCredentials,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.submit(credentials, title, text, url) }

    override suspend fun submitAfterLoginCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.submitAfterLoginCaptcha(challenge, captchaResponse, title, text, url) }

    override suspend fun continueCaptchaAction(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.continueCaptchaAction(challenge, captchaResponse) }

    override suspend fun setFavorite(
        credentials: HackerNewsCredentials,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.setFavorite(credentials, itemId, favorite) }

    override suspend fun continueFavoriteCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult = withContext(dispatcher) {
        delegate.continueFavoriteCaptcha(challenge, captchaResponse, itemId, favorite)
    }

    override suspend fun moderate(
        credentials: HackerNewsCredentials,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult =
        withContext(dispatcher) { delegate.moderate(credentials, itemId, action) }

    override suspend fun continueModerationCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult = withContext(dispatcher) {
        delegate.continueModerationCaptcha(challenge, captchaResponse, itemId, action)
    }
}

private class CallerContextHackerNewsActionRepository(
    private val client: KtorHttpClient,
    private val cookieClient: KtorHttpClient,
) : HackerNewsActionRepository {
    override suspend fun login(credentials: HackerNewsCredentials): HackerNewsActionResult =
        when (val page = loadLoginPage(loginRequest(credentials))) {
            is PageResult.Success -> authenticatedLoginResult(page.body)
            is PageResult.Result -> page.value
        }

    override suspend fun continueLoginWithCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult = when (
        val page = loadLoginPage(buildCaptchaRequest(challenge, captchaResponse))
    ) {
        is PageResult.Success -> authenticatedLoginResult(page.body)
        is PageResult.Result -> page.value
    }

    override suspend fun vote(
        credentials: HackerNewsCredentials,
        itemId: String,
        direction: String,
    ): HackerNewsActionResult = executeAction(
        client = client,
        request = postForm(
            VOTE_PATH,
            LOGIN_PARAM_ACCT to credentials.username,
            LOGIN_PARAM_PW to credentials.password,
            VOTE_PARAM_ID to itemId,
            VOTE_PARAM_HOW to direction,
        ),
        useCookies = false,
    )

    override suspend fun comment(
        credentials: HackerNewsCredentials,
        itemId: String,
        text: String,
    ): HackerNewsActionResult = executeAction(
        client = client,
        request = postForm(
            COMMENT_PATH,
            LOGIN_PARAM_ACCT to credentials.username,
            LOGIN_PARAM_PW to credentials.password,
            COMMENT_PARAM_PARENT to itemId,
            COMMENT_PARAM_TEXT to text,
        ),
        useCookies = false,
        requirePostConfirmation = true,
    )

    override suspend fun submit(
        credentials: HackerNewsCredentials,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult = when (val page = loadLoginPage(loginRequest(credentials))) {
        is PageResult.Result -> page.value
        is PageResult.Success -> submitWithPage(page.body, title, text, url)
    }

    override suspend fun submitAfterLoginCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult = when (
        val page = loadLoginPage(buildCaptchaRequest(challenge, captchaResponse))
    ) {
        is PageResult.Result -> page.value
        is PageResult.Success -> submitWithPage(page.body, title, text, url)
    }

    override suspend fun continueCaptchaAction(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HackerNewsActionResult = executeAction(
        client = if (challenge.useCookies) cookieClient else client,
        request = buildCaptchaRequest(challenge, captchaResponse),
        useCookies = challenge.useCookies,
        requirePostConfirmation = challenge.formFields.any {
            it.name == COMMENT_PARAM_TEXT || it.name == SUBMIT_PARAM_TITLE
        },
    )

    override suspend fun setFavorite(
        credentials: HackerNewsCredentials,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult {
        when (val loginPage = loadLoginPage(loginRequest(credentials))) {
            is PageResult.Result -> return loginPage.value
            is PageResult.Success -> Unit
        }

        return setFavoriteAuthenticated(itemId, favorite)
    }

    override suspend fun continueFavoriteCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        favorite: Boolean,
    ): HackerNewsActionResult {
        if (!challenge.isLoginChallenge) {
            return when (val action = continueCaptchaAction(challenge, captchaResponse)) {
                is HackerNewsActionResult.Success -> verifyFavorite(itemId, favorite)
                else -> action
            }
        }
        when (val loginPage = loadLoginPage(buildCaptchaRequest(challenge, captchaResponse))) {
            is PageResult.Result -> return loginPage.value
            is PageResult.Success -> Unit
        }
        return setFavoriteAuthenticated(itemId, favorite)
    }

    override suspend fun moderate(
        credentials: HackerNewsCredentials,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult {
        when (val loginPage = loadLoginPage(loginRequest(credentials))) {
            is PageResult.Result -> return loginPage.value
            is PageResult.Success -> Unit
        }
        return moderateAuthenticated(itemId, action)
    }

    override suspend fun continueModerationCaptcha(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult {
        if (!challenge.isLoginChallenge) {
            return when (val result = continueCaptchaAction(challenge, captchaResponse)) {
                is HackerNewsActionResult.Success -> verifyModeration(itemId, action)
                else -> result
            }
        }
        when (val loginPage = loadLoginPage(buildCaptchaRequest(challenge, captchaResponse))) {
            is PageResult.Result -> return loginPage.value
            is PageResult.Success -> Unit
        }
        return moderateAuthenticated(itemId, action)
    }

    private suspend fun moderateAuthenticated(
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult {
        val itemUrl = HackerNewsLinks.itemUrl(itemId)
        val initialPage = when (val page = loadPage(cookieClient, get(itemUrl), true)) {
            is PageResult.Result -> return page.value
            is PageResult.Success -> page.body
        }
        val links = parseModerationLinks(Ksoup.parse(initialPage, baseUri = HackerNewsLinks.ROOT_URL), itemId)
        if (!links.itemPresent) {
            return HackerNewsActionResult.Failure(
                summary = action.unavailableSummary,
                detail = "HN did not return this item page.",
            )
        }
        val actionUrl = links.actionUrl(action) ?: return if (
            action == HackerNewsModerationAction.FLAG && links.unflagPresent
        ) {
            // Already flagged: HN offers unflag instead of flag. Vouch has no inverse link, so an
            // item HN never offered it for stays a failure.
            HackerNewsActionResult.Success(itemId)
        } else {
            HackerNewsActionResult.Failure(
                summary = action.unavailableSummary,
                detail = action.unavailableDetail,
            )
        }

        when (val result = executeAction(cookieClient, get(actionUrl), true)) {
            is HackerNewsActionResult.Success -> Unit
            else -> return result
        }

        return verifyModeration(itemId, action)
    }

    /**
     * HN does not report flag/vouch in the redirect target, so reload the item page and compare
     * the action link state. Failure to read the confirmation is indeterminate, never success.
     */
    private suspend fun verifyModeration(
        itemId: Int,
        action: HackerNewsModerationAction,
    ): HackerNewsActionResult {
        val itemUrl = HackerNewsLinks.itemUrl(itemId)
        val verificationPage = when (
            val page = loadPageAfterMutation(cookieClient, get(itemUrl), true)
        ) {
            is PageResult.Result -> return HackerNewsActionResult.Failure(
                summary = action.unconfirmedSummary,
                detail = (page.value as? HackerNewsActionResult.Failure)?.detail,
                reason = HackerNewsActionFailureReason.INDETERMINATE,
            )
            is PageResult.Success -> page.body
        }
        val links = try {
            parseModerationLinks(Ksoup.parse(verificationPage, baseUri = HackerNewsLinks.ROOT_URL), itemId)
        } catch (error: Throwable) {
            throw IndeterminateHackerNewsActionException(error)
        }
        // A login form, error page, or empty body has no item to compare; never treat that as
        // confirmation merely because no vouch link is present.
        if (!links.itemPresent) {
            return HackerNewsActionResult.Failure(
                summary = action.unconfirmedSummary,
                detail = "HN did not return this item page.",
                reason = HackerNewsActionFailureReason.INDETERMINATE,
            )
        }
        if (!links.confirmed(action)) {
            return HackerNewsActionResult.Failure(
                summary = action.unconfirmedSummary,
                detail = action.unconfirmedDetail,
            )
        }
        return HackerNewsActionResult.Success(itemId)
    }

    private suspend fun setFavoriteAuthenticated(itemId: Int, favorite: Boolean): HackerNewsActionResult {
        val itemUrl = HackerNewsLinks.itemUrl(itemId)
        val initialPage = when (val page = loadPage(cookieClient, get(itemUrl), true)) {
            is PageResult.Result -> return page.value
            is PageResult.Success -> page.body
        }
        val initialDocument = Ksoup.parse(initialPage, baseUri = HackerNewsLinks.ROOT_URL)
        val itemTitle = findItemTitle(initialDocument, itemId)
        val favoriteLink = findFavoriteLink(initialDocument, itemId, favorite)
        if (favoriteLink.alreadyDesiredState) {
            return HackerNewsActionResult.Success(itemId, itemTitle)
        }
        val actionUrl = favoriteLink.actionUrl ?: return HackerNewsActionResult.Failure(
            "Favorite unavailable",
            "HN did not return a favorite action for this item.",
        )

        when (val action = executeAction(cookieClient, get(actionUrl), true)) {
            is HackerNewsActionResult.Success -> Unit
            else -> return action
        }

        return verifyFavorite(itemId, favorite, itemTitle)
    }

    private suspend fun verifyFavorite(itemId: Int, favorite: Boolean, itemTitle: String? = null): HackerNewsActionResult {
        val itemUrl = HackerNewsLinks.itemUrl(itemId)
        val verificationPage = when (
            val page = loadPageAfterMutation(cookieClient, get(itemUrl), true)
        ) {
            is PageResult.Result -> return HackerNewsActionResult.Failure(
                summary = "Favorite update not confirmed",
                detail = (page.value as? HackerNewsActionResult.Failure)?.detail,
                reason = HackerNewsActionFailureReason.INDETERMINATE,
            )
            is PageResult.Success -> page.body
        }
        val favoriteConfirmed = try {
            findFavoriteLink(verificationPage, itemId, favorite).alreadyDesiredState
        } catch (error: Throwable) {
            throw IndeterminateHackerNewsActionException(error)
        }
        if (!favoriteConfirmed) {
            return HackerNewsActionResult.Failure(
                "Favorite update not confirmed",
                if (favorite) {
                    "HN still reports this item as not favorited."
                } else {
                    "HN still reports this item as favorited."
                },
            )
        }
        return HackerNewsActionResult.Success(itemId, itemTitle)
    }

    private suspend fun submitWithPage(
        loginPage: String,
        title: String,
        text: String,
        url: String,
    ): HackerNewsActionResult {
        val fnid = Ksoup.parse(loginPage, baseUri = HackerNewsLinks.ROOT_URL)
            .selectFirst("input[name=fnid]")
            ?.attr("value")
            ?.takeIf(String::isNotBlank)
            ?: return HackerNewsActionResult.Failure(
                "HN submit form parsing error",
                "No fnid found on /submit",
            )
        return executeAction(
            client = cookieClient,
            request = postForm(
                SUBMIT_POST_PATH,
                SUBMIT_PARAM_FNID to fnid,
                SUBMIT_PARAM_FNOP to DEFAULT_FNOP,
                SUBMIT_PARAM_TITLE to title,
                SUBMIT_PARAM_URL to url,
                SUBMIT_PARAM_TEXT to text,
            ),
            useCookies = true,
            requirePostConfirmation = true,
        )
    }

    private fun loginRequest(credentials: HackerNewsCredentials): HttpRequest = postForm(
        LOGIN_PATH,
        LOGIN_PARAM_ACCT to credentials.username,
        LOGIN_PARAM_PW to credentials.password,
        LOGIN_PARAM_GOTO to SUBMIT_PATH,
    )

    private suspend fun authenticatedLoginResult(body: String): HackerNewsActionResult {
        // HN's submit page has a minimal header without the signed-in account link.
        // Confirm the exact identity on the news page with the same session cookies.
        val username = HackerNewsActionParser.authenticatedUsername(body) ?: when (
            val page = loadPage(cookieClient, get(HackerNewsLinks.absolutePath("news")), useCookies = true)
        ) {
            is PageResult.Success -> HackerNewsActionParser.authenticatedUsername(page.body)
            is PageResult.Result -> return page.value
        }
        return username?.let {
            HackerNewsActionResult.Success(authenticatedUsername = it)
        } ?: HackerNewsActionResult.Failure(
            "Login not confirmed", "HN did not identify the signed-in user.",
        )
    }

    private suspend fun loadLoginPage(request: HttpRequest): PageResult =
        when (val page = loadLoginResponse(request)) {
            is PageResult.Result -> page
            is PageResult.Success -> {
                val document = Ksoup.parse(page.body, baseUri = HackerNewsLinks.ROOT_URL)
                if (document.selectFirst("input[name=fnid]") == null) {
                    PageResult.Result(
                        HackerNewsActionResult.Failure("Bad login", "Submit form not found"),
                    )
                } else {
                    page
                }
            }
        }

    /**
     * HN completes a successful login POST with a 302 to the requested page. Ktor deliberately
     * does not follow POST redirects, and following one as another POST would resend credentials
     * to the redirect target. Follow only HN's expected submit-page redirect as a fresh GET.
     */
    private suspend fun loadLoginResponse(request: HttpRequest): PageResult {
        val response = cookieClient.execute(request)
        if (response.code !in HN_GET_REDIRECT_CODES) {
            return classifyResponse(response, useCookies = true)
        }

        val location = response.header(LOCATION_HEADER)
        response.close()
        val redirectUrl = request.url.resolve(location.orEmpty())?.takeIf { url ->
            url.scheme == "https" &&
                url.host.equals(HackerNewsLinks.HOST, ignoreCase = true) &&
                url.encodedPath == "/$SUBMIT_PATH"
        } ?: return PageResult.Result(
            HackerNewsActionResult.Failure(
                "Unexpected login redirect",
                "HN did not redirect to its submit page.",
            ),
        )
        return loadPage(cookieClient, get(redirectUrl.toString()), useCookies = true)
    }

    private suspend fun executeAction(
        client: KtorHttpClient,
        request: HttpRequest,
        useCookies: Boolean,
        requirePostConfirmation: Boolean = false,
    ): HackerNewsActionResult = runIndeterminateAfterDispatch {
        when (
            val page = loadActionResponse(
                client,
                request,
                useCookies,
                requirePostConfirmation,
            )
        ) {
            is PageResult.Success -> HackerNewsActionResult.Success()
            is PageResult.Result -> page.value
        }
    }

    /**
     * HN completes successful mutations with a redirect to the affected page or homepage. Ktor does not
     * follow POST redirects, so mirror the legacy OkHttp behavior with an explicit, same-origin
     * GET. Inspecting the destination page preserves HN's error and captcha classification.
     */
    private suspend fun loadActionResponse(
        client: KtorHttpClient,
        request: HttpRequest,
        useCookies: Boolean,
        requirePostConfirmation: Boolean,
    ): PageResult {
        val response = client.execute(request)
        if (response.code !in HN_GET_REDIRECT_CODES) {
            val page = classifyResponse(
                response = response,
                useCookies = useCookies,
                indeterminateOnHttpFailure = true,
            )
            // HN confirms posting with a redirect. A 200 error/form page must not dismiss
            // the editor merely because its message is not one of our known errors.
            return if (requirePostConfirmation && page is PageResult.Success) {
                unconfirmedPost(page.body)
            } else page
        }

        val location = response.header(LOCATION_HEADER)
        response.close()
        val redirectUrl = request.url.resolve(location.orEmpty())?.takeIf { url ->
            url.scheme == "https" &&
                url.host.equals(HackerNewsLinks.HOST, ignoreCase = true)
        } ?: return PageResult.Result(
            HackerNewsActionResult.Failure(
                summary = "Unexpected action redirect",
                detail = "HN did not redirect to one of its pages.",
                reason = HackerNewsActionFailureReason.INDETERMINATE,
            ),
        )
        val page = loadPage(
            client = client,
            request = get(redirectUrl.toString()),
            useCookies = useCookies,
            indeterminateOnHttpFailure = true,
        )
        return if (requirePostConfirmation && page is PageResult.Success &&
            redirectUrl.encodedPath !in setOf("/", "/item", "/newest", "/submitted", "/newcomments", "/threads")
        ) {
            unconfirmedPost(page.body)
        } else page
    }

    private fun unconfirmedPost(body: String): PageResult.Result {
        val message = Ksoup.parse(body).text().trim().take(1_600)
        val rejected = listOf("posting too fast", "please slow down", "can't post", "cannot post", "not allowed")
            .any { message.contains(it, ignoreCase = true) }
        return PageResult.Result(HackerNewsActionResult.Failure(
            summary = if (rejected) "HN rejected the post" else "Post not confirmed",
            detail = message.ifEmpty { "HN did not confirm the post. Check the thread before trying again." },
            reason = if (rejected) HackerNewsActionFailureReason.GENERAL else HackerNewsActionFailureReason.INDETERMINATE,
        ))
    }

    private suspend fun loadPageAfterMutation(
        client: KtorHttpClient,
        request: HttpRequest,
        useCookies: Boolean,
    ): PageResult = runIndeterminateAfterDispatch {
        loadPage(
            client,
            request,
            useCookies,
            indeterminateOnHttpFailure = true,
        )
    }

    private suspend fun <T> runIndeterminateAfterDispatch(block: suspend () -> T): T = try {
        block()
    } catch (error: IndeterminateHackerNewsActionException) {
        throw error
    } catch (error: CancellationException) {
        if (!currentCoroutineContext().isActive) throw error
        throw IndeterminateHackerNewsActionException(error)
    } catch (error: Throwable) {
        throw IndeterminateHackerNewsActionException(error)
    }

    private suspend fun loadPage(
        client: KtorHttpClient,
        request: HttpRequest,
        useCookies: Boolean,
        indeterminateOnHttpFailure: Boolean = false,
    ): PageResult = classifyResponse(
        response = client.execute(request),
        useCookies = useCookies,
        indeterminateOnHttpFailure = indeterminateOnHttpFailure,
    )

    private suspend fun classifyResponse(
        response: HttpResponse,
        useCookies: Boolean,
        indeterminateOnHttpFailure: Boolean = false,
    ): PageResult = try {
        val body = response.body.readText()
        if (!response.isSuccessful) {
            PageResult.Result(
                HackerNewsActionResult.Failure(
                    "Unsuccessful response",
                    response.toString(),
                    reason = if (indeterminateOnHttpFailure) {
                        HackerNewsActionFailureReason.INDETERMINATE
                    } else {
                        HackerNewsActionFailureReason.GENERAL
                    },
                ),
            )
        } else {
            classifyPage(body, useCookies)
        }
    } finally {
        response.close()
    }

    private fun classifyPage(body: String, useCookies: Boolean): PageResult = when {
        // HN's expired-action response is this plain body, without an HTML document.
        // Matching inside a normal item page also rejects successful actions when a user quotes it.
        body.trim() == UNKNOWN_OR_EXPIRED_LINK_TEXT -> PageResult.Result(
            HackerNewsActionResult.Failure("Unknown or expired link", body),
        )

        isBadLoginPage(body) -> PageResult.Result(
            HackerNewsActionResult.Failure(
                summary = "Bad login",
                detail = "Your session has expired or credentials are invalid. Logged out.",
                reason = HackerNewsActionFailureReason.INVALID_CREDENTIALS,
            ),
        )

        HackerNewsActionParser.isCaptchaRequired(body) -> PageResult.Result(
            HackerNewsActionParser.parseCaptchaChallenge(body, useCookies)?.let {
                HackerNewsActionResult.Captcha(it)
            } ?: HackerNewsActionResult.Failure(
                "Captcha parsing error",
                "HN asked for a captcha, but Harmonic could not read the challenge form.",
            ),
        )

        else -> PageResult.Success(body)
    }

    private fun isBadLoginPage(body: String): Boolean {
        val document = Ksoup.parse(body)
        // These are HN's author-controlled regions, rather than server authentication messages.
        // Parsing text also recognizes entities, nested formatting and surrounding explanation.
        document.select(".athing, .titleline, .commtext, .comment, .toptext, .pollopt-text, .about, textarea, input, select, script, style, head").remove()
        document.select("tr").filter { row ->
            row.children().firstOrNull()?.text()?.trim()?.equals("about:", ignoreCase = true) == true
        }.forEach { it.remove() }
        return BAD_LOGIN_PATTERN.containsMatchIn(document.body().text())
    }

    private fun buildCaptchaRequest(
        challenge: HackerNewsCaptchaChallenge,
        captchaResponse: String,
    ): HttpRequest {
        val form = FormRequestBody.Builder()
        challenge.formFields.forEach { form.add(it.name, it.value) }
        form.add(HackerNewsCaptchaWebProtocol.RESPONSE_FIELD, captchaResponse)
        return HttpRequest.Builder()
            .url(challenge.actionUrl)
            .post(form.build())
            .build()
    }

    private fun postForm(path: String, vararg fields: Pair<String, String>): HttpRequest {
        val form = FormRequestBody.Builder()
        fields.forEach { (name, value) -> form.add(name, value) }
        return HttpRequest.Builder()
            .url(HackerNewsLinks.absolutePath(path))
            .post(form.build())
            .build()
    }

    private fun get(url: String): HttpRequest = HttpRequest.Builder().url(url).get().build()

    private sealed interface PageResult {
        data class Success(val body: String) : PageResult
        data class Result(val value: HackerNewsActionResult) : PageResult
    }

    private companion object {
        const val LOGIN_PATH = "login"
        const val VOTE_PATH = "vote"
        const val COMMENT_PATH = "comment"
        const val SUBMIT_PATH = "submit"
        const val SUBMIT_POST_PATH = "r"
        const val LOGIN_PARAM_ACCT = "acct"
        const val LOGIN_PARAM_PW = "pw"
        const val LOGIN_PARAM_GOTO = "goto"
        const val VOTE_PARAM_ID = "id"
        const val VOTE_PARAM_HOW = "how"
        const val COMMENT_PARAM_PARENT = "parent"
        const val COMMENT_PARAM_TEXT = "text"
        const val SUBMIT_PARAM_TITLE = "title"
        const val SUBMIT_PARAM_URL = "url"
        const val SUBMIT_PARAM_TEXT = "text"
        const val SUBMIT_PARAM_FNID = "fnid"
        const val SUBMIT_PARAM_FNOP = "fnop"
        const val DEFAULT_FNOP = "submit-page"
        const val LOCATION_HEADER = "Location"
        val BAD_LOGIN_PATTERN = Regex("\\bBad\\s+login\\.", RegexOption.IGNORE_CASE)
        const val UNKNOWN_OR_EXPIRED_LINK_TEXT = "Unknown or expired link."
        val HN_GET_REDIRECT_CODES = setOf(301, 302, 303)
    }
}

object HackerNewsActionParser {
    /** Only the authenticated header identifies the account, never the entered login spelling. */
    fun authenticatedUsername(body: String): String? {
        val document = Ksoup.parse(body, baseUri = HackerNewsLinks.ROOT_URL)
        val links = document.select(".pagetop a#me[href]")
        if (links.size != 1) return null
        val link = links.first() ?: return null
        val url = link.absUrl("href").toNetworkUrlOrNull() ?: return null
        if (url.scheme != "https" || url.host != HackerNewsLinks.HOST ||
            url.encodedPath != "/user" || url.value.user != null || url.value.password != null ||
            url.value.port != 443 || url.fragment.isNotEmpty()
        ) return null
        val ids = url.value.parameters.getAll("id") ?: return null
        if (ids.size != 1) return null
        val exact = ids.single().takeIf { it.isNotBlank() && it == it.trim() } ?: return null
        return exact.takeIf { link.text().trim() == it }
    }

    private const val CAPTCHA_VALIDATION_TEXT =
        "Validation required. If this doesn't work, you can email"

    fun isCaptchaRequired(body: String?): Boolean =
        body?.contains(CAPTCHA_VALIDATION_TEXT) == true && body.contains("g-recaptcha")

    fun parseCaptchaChallenge(
        body: String,
        useCookies: Boolean,
    ): HackerNewsCaptchaChallenge? {
        val document = Ksoup.parse(body, baseUri = HackerNewsLinks.ROOT_URL)
        val captcha = document.selectFirst(".g-recaptcha[data-sitekey]") ?: return null
        val form = captcha.closest("form") ?: document.selectFirst("form[action]") ?: return null
        val actionUrl = form.absUrl("action").ifBlank {
            HackerNewsLinks.ROOT_URL.toNetworkUrlOrNull()
                ?.resolve(form.attr("action"))
                ?.toString()
                .orEmpty()
        }.takeIf(String::isNotBlank) ?: return null
        val siteKey = captcha.attr("data-sitekey").takeIf(String::isNotBlank) ?: return null
        val fields = form.select("input[name], textarea[name]").mapNotNull { input ->
            val name = input.attr("name")
            val type = input.attr("type")
            if (
                name.isBlank() ||
                name == HackerNewsCaptchaWebProtocol.RESPONSE_FIELD ||
                type.equals("submit", ignoreCase = true) ||
                type.equals("button", ignoreCase = true)
            ) {
                null
            } else {
                HackerNewsCaptchaFormField(name, input.value())
            }
        }
        return HackerNewsCaptchaChallenge(actionUrl, siteKey, fields, useCookies)
    }
}

private data class FavoriteLinkResult(
    val actionUrl: String? = null,
    val alreadyDesiredState: Boolean = false,
)

private fun findFavoriteLink(body: String, itemId: Int, favorite: Boolean): FavoriteLinkResult =
    findFavoriteLink(Ksoup.parse(body, baseUri = HackerNewsLinks.ROOT_URL), itemId, favorite)

private fun findFavoriteLink(
    document: Document,
    itemId: Int,
    favorite: Boolean,
): FavoriteLinkResult {
    document.select("a[href]").forEach { link ->
        val actionUrl = link.absUrl("href").toNetworkUrlOrNull() ?: return@forEach
        if (
            actionUrl.scheme != "https" ||
            actionUrl.host != HackerNewsLinks.HOST ||
            actionUrl.encodedPath != "/fave" ||
            actionUrl.queryParameter("id") != itemId.toString() ||
            actionUrl.queryParameter("auth").isNullOrBlank()
        ) {
            return@forEach
        }
        val unfavorite = actionUrl.queryParameter("un")
        if (unfavorite != null && unfavorite != "t") return@forEach
        val currentlyFavorited = unfavorite == "t"
        return if (currentlyFavorited == favorite) {
            FavoriteLinkResult(alreadyDesiredState = true)
        } else {
            FavoriteLinkResult(actionUrl = actionUrl.toString())
        }
    }
    return FavoriteLinkResult()
}

/**
 * HN renders one action link per item and viewer state: `flag` before flagging, `unflag`
 * afterwards, and `vouch` only while the item is dead. HN offers no inverse of vouch.
 */
private data class ModerationLinks(
    val itemPresent: Boolean = false,
    val flagUrl: String? = null,
    val unflagPresent: Boolean = false,
    val vouchUrl: String? = null,
) {
    fun actionUrl(action: HackerNewsModerationAction): String? = when (action) {
        HackerNewsModerationAction.FLAG -> flagUrl
        HackerNewsModerationAction.VOUCH -> vouchUrl
    }

    /** Only the item page after a committed action stops offering it. */
    fun confirmed(action: HackerNewsModerationAction): Boolean = when (action) {
        HackerNewsModerationAction.FLAG -> unflagPresent
        HackerNewsModerationAction.VOUCH -> vouchUrl == null
    }
}

private fun parseModerationLinks(document: Document, itemId: Int): ModerationLinks {
    var flagUrl: String? = null
    var unflagPresent = false
    var vouchUrl: String? = null
    document.select("a[href]").forEach { link ->
        // Only HN's own subtext/comhead controls count. Author-controlled story and comment
        // bodies can contain links to the same endpoints with an arbitrary auth token.
        if (link.closest(MODERATION_AUTHOR_CONTENT) != null) return@forEach
        if (link.closest(MODERATION_CONTROL_CONTAINER) == null) return@forEach
        if (link.text().trim().lowercase() !in MODERATION_ACTION_LABELS) return@forEach
        val actionUrl = link.absUrl("href").toNetworkUrlOrNull() ?: return@forEach
        if (
            actionUrl.scheme != "https" ||
            actionUrl.host != HackerNewsLinks.HOST ||
            actionUrl.queryParameter("id") != itemId.toString() ||
            actionUrl.queryParameter("auth").isNullOrBlank()
        ) {
            return@forEach
        }
        when (actionUrl.encodedPath) {
            "/flag" -> flagUrl = flagUrl ?: actionUrl.toString()
            "/unflag" -> unflagPresent = true
            "/vouch" -> vouchUrl = vouchUrl ?: actionUrl.toString()
        }
    }
    return ModerationLinks(
        itemPresent = document.getElementById(itemId.toString()) != null,
        flagUrl = flagUrl,
        unflagPresent = unflagPresent,
        vouchUrl = vouchUrl,
    )
}

private const val MODERATION_CONTROL_CONTAINER =
    "span.comhead, div.comhead, td.subtext, span.navs, div.navs"
private const val MODERATION_AUTHOR_CONTENT =
    "div.comment, div.toptext, span.titleline"
private val MODERATION_ACTION_LABELS = setOf("flag", "unflag", "vouch")

private fun findItemTitle(document: Document, itemId: Int): String? =
    document.getElementById(itemId.toString())
        ?.selectFirst("span.titleline > a")
        ?.text()
        ?.trim()
        ?.takeIf(String::isNotBlank)

private fun String.htmlEscape(): String = buildString(length) {
    this@htmlEscape.forEach { character ->
        append(
            when (character) {
                '&' -> "&amp;"
                '<' -> "&lt;"
                '>' -> "&gt;"
                '"' -> "&quot;"
                '\'' -> "&#39;"
                else -> character
            },
        )
    }
}
