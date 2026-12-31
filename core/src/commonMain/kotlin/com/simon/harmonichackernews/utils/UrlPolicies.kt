package com.simon.harmonichackernews.utils

import com.simon.harmonichackernews.network.NetworkUrl
import com.simon.harmonichackernews.network.toNetworkUrlOrNull
import com.simon.harmonichackernews.serialization.JsonStringCodec
import com.simon.harmonichackernews.settings.DomainFilterHostPolicy
import kotlin.time.Clock

data class HackerNewsItemLink(
    val url: String,
    val itemId: Int,
    val scrollToCommentId: Int = -1,
)

object HackerNewsLinks {
    const val HOST = "news.ycombinator.com"
    const val BASE_URL = "https://$HOST"
    const val ROOT_URL = "$BASE_URL/"
    const val LOGIN_URL = "$BASE_URL/login"
    const val ITEM_URL_PREFIX = "$BASE_URL/item?id="

    private val sharedUrlPattern = Regex(
        """https?://news\.ycombinator\.com(?::\d+)?/(?:item|user|submitted|threads)\?[^\s<>"']+""",
        RegexOption.IGNORE_CASE,
    )

    fun itemUrl(itemId: Int, scrollToCommentId: Int = -1): String =
        "$ITEM_URL_PREFIX$itemId" +
            if (scrollToCommentId > 0) "#$scrollToCommentId" else ""

    fun isItemUrl(url: String?): Boolean = url.orEmpty().startsWith(ITEM_URL_PREFIX)

    fun absolutePath(path: String): String = "$BASE_URL/${path.trimStart('/')}"

    internal fun parseUrl(url: String?): NetworkUrl? {
        if (url == null || !url.hasHttpSchemePrefix()) return null
        return url.toNetworkUrlOrNull()?.takeIf {
            it.scheme.isHttpScheme() && it.host.equals(HOST, ignoreCase = true) &&
                it.value.port == it.value.protocol.defaultPort &&
                it.value.user == null && it.value.password == null
        }
    }

    fun parseItemLink(url: String?): HackerNewsItemLink? = parseUrl(url)?.let(::itemLink)

    internal fun itemLink(networkUrl: NetworkUrl): HackerNewsItemLink? {
        if (networkUrl.encodedPath != "/item") return null
        val itemId = positiveInt(networkUrl.queryParameter("id")) ?: return null
        return HackerNewsItemLink(
            url = networkUrl.toString(),
            itemId = itemId,
            scrollToCommentId = positiveInt(networkUrl.fragment) ?: -1,
        )
    }

    internal fun sharedUrls(text: String?): Sequence<String> =
        sharedUrlPattern.findAll(text.orEmpty()).filter { match ->
            // A nested target in another site's query string is not the shared URL.
            val previous = text?.getOrNull(match.range.first - 1)
            previous == null || previous.isWhitespace() || previous in "([<{'\"“‘«"
        }.map { match ->
            match.value.trimEnd { it in ".,;:!?)]}…’”»。、！？" }
        }

    fun findItemLink(text: String?): HackerNewsItemLink? =
        sharedUrls(text).firstNotNullOfOrNull(::parseItemLink)

    private fun positiveInt(value: String?): Int? =
        value?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }
            ?.toIntOrNull()
            ?.takeIf { it > 0 }
}

/** Browser protocol shared by Android WebView, WKWebView and the desktop web adapter. */
object HackerNewsCaptchaWebProtocol {
    const val RESPONSE_FIELD = "g-recaptcha-response"
    const val RESPONSE_SCRIPT =
        "(function(){var el=document.getElementById('$RESPONSE_FIELD');return el?el.value:'';})()"
    const val STATUS_SCRIPT = "window.__harmonicCaptchaStatus || 'loading'"
    const val TRUSTED_STATUS_SCRIPT =
        "(function(){return location.origin==='${HackerNewsLinks.BASE_URL}'?($STATUS_SCRIPT):'untrusted';})()"
    const val TRUSTED_RESPONSE_SCRIPT =
        "(function(){return location.origin==='${HackerNewsLinks.BASE_URL}'?($RESPONSE_SCRIPT):null;})()"

    fun decodeResponse(javaScriptValue: String?): String =
        JsonStringCodec.decodeJavascriptString(javaScriptValue).orEmpty()

    /** CAPTCHA widgets may navigate their frames, but may never replace the trusted document. */
    fun allowsNavigation(url: String?, isMainFrame: Boolean): Boolean {
        if (url == "about:blank") return true
        val parsed = url?.toNetworkUrlOrNull() ?: return false
        if (parsed.scheme != "https" || parsed.value.port != 443) return false
        if (!parsed.value.user.isNullOrEmpty() || !parsed.value.password.isNullOrEmpty()) return false
        val host = parsed.host.lowercase()
        if (host == HackerNewsLinks.HOST) return true
        return !isMainFrame && host in setOf(
            "google.com", "www.google.com", "recaptcha.google.com",
            "recaptcha.net", "www.recaptcha.net",
        )
    }
}

object ArchiveRedirectPolicy {
    private val archiveHosts = setOf(
        "archive.is",
        "archive.today",
        "archive.ph",
        "archive.vn",
        "archive.md",
    )

    fun parseDomains(value: String?): List<String> {
        if (value.isNullOrBlank()) return emptyList()
        val seen = mutableSetOf<String>()
        return value.split(',').mapNotNull { part ->
            normalizeDomain(part).takeIf { it.isNotEmpty() && seen.add(it) }
        }
    }

    /** Reject the entire edit if any entry is invalid. Stored lists still recover valid rules. */
    fun parseDomainInput(value: String): List<String> {
        val domains = value.split(',').map { normalizeDomain(it).ifEmpty { return emptyList() } }
        return domains.distinct()
    }

    fun normalizeDomain(value: String?): String {
        val domain = DomainFilterHostPolicy.normalize(value.orEmpty())?.removePrefix("www.") ?: return ""
        return domain.takeIf { '.' in it }.orEmpty()
    }

    fun redirectUrl(url: String?, configuredDomains: Collection<String>): String? {
        if (configuredDomains.isEmpty()) return null
        val parsed = url?.toNetworkUrlOrNull() ?: return null
        if (!parsed.scheme.isHttpScheme()) return null
        val host = normalizeDomain(parsed.host)
        if (host.isEmpty() || host in archiveHosts) return null
        val matches = configuredDomains.any { configured ->
            val domain = normalizeDomain(configured)
            domain.isNotEmpty() && (host == domain || host.endsWith(".$domain"))
        }
        return if (matches) "https://archive.is/newest/${percentEncode(url)}" else null
    }

    private fun percentEncode(value: String): String = buildString {
        value.encodeToByteArray().forEach { rawByte ->
            val byte = rawByte.toInt() and 0xff
            val character = byte.toChar()
            if (
                character in 'a'..'z' || character in 'A'..'Z' ||
                character in '0'..'9' || character in "-_.~"
            ) {
                append(character)
            } else {
                append('%')
                append(HEX[byte ushr 4])
                append(HEX[byte and 0x0f])
            }
        }
    }

    private const val HEX = "0123456789ABCDEF"
}

private fun String.isHttpScheme(): Boolean =
    equals("http", ignoreCase = true) || equals("https", ignoreCase = true)

private fun String.hasHttpSchemePrefix(): Boolean =
    startsWith("http://", ignoreCase = true) || startsWith("https://", ignoreCase = true)

object AgePolicy {
    const val TWO_HOURS_MILLIS: Long = 2L * 60L * 60L * 1_000L
    const val TWO_WEEKS_MILLIS: Long = 14L * 24L * 60L * 60L * 1_000L

    fun isOlderThan(epochSeconds: Int, nowEpochMillis: Long, ageMillis: Long): Boolean =
        nowEpochMillis - epochSeconds.toLong() * 1_000L > ageMillis

    fun isOlderThanTwoHours(
        epochSeconds: Int,
        nowEpochMillis: Long = Clock.System.now().toEpochMilliseconds(),
    ): Boolean = isOlderThan(epochSeconds, nowEpochMillis, TWO_HOURS_MILLIS)

    fun isOlderThanTwoWeeks(
        epochSeconds: Int,
        nowEpochMillis: Long = Clock.System.now().toEpochMilliseconds(),
    ): Boolean = isOlderThan(epochSeconds, nowEpochMillis, TWO_WEEKS_MILLIS)
}

object DomainNamePolicy {
    fun fromUrl(url: String?): String? {
        val normalizedUrl = url?.removeSuffix("#") ?: return null
        val host = fastHttpHost(normalizedUrl)
            ?: normalizedUrl.toNetworkUrlOrNull()?.host.orEmpty()
        return host.takeIf(String::isNotEmpty)?.removePrefix("www.")
    }

    /**
     * Avoid constructing a complete URL model for ordinary lower-case HTTP(S) story links.
     * Anything ambiguous stays on Ktor's fully validating parser in [fromUrl].
     */
    private fun fastHttpHost(url: String): String? {
        val authorityStart = when {
            url.startsWith("https://") -> 8
            url.startsWith("http://") -> 7
            else -> return null
        }
        var authorityEnd = url.length
        for (index in authorityStart..<url.length) {
            if (url[index] == '/' || url[index] == '?' || url[index] == '#') {
                authorityEnd = index
                break
            }
        }

        var hostEnd = authorityEnd
        val portSeparator = url.lastIndexOf(':', authorityEnd - 1)
        if (portSeparator >= authorityStart) {
            if (!hasValidPort(url, portSeparator + 1, authorityEnd)) return null
            hostEnd = portSeparator
        }

        var hostStart = authorityStart
        if (hostEnd - hostStart > 4 && url.regionMatches(hostStart, "www.", 0, 4)) {
            hostStart += 4
        }
        if (hostStart == hostEnd) return null
        for (index in hostStart..<hostEnd) {
            val character = url[index]
            if (character !in 'a'..'z' && character !in '0'..'9' &&
                character != '.' && character != '-'
            ) {
                return null
            }
        }
        return url.substring(hostStart, hostEnd)
    }

    private fun hasValidPort(url: String, start: Int, end: Int): Boolean {
        if (start == end || end - start > 5) return false
        var port = 0
        for (index in start..<end) {
            val character = url[index]
            if (character !in '0'..'9') return false
            port = port * 10 + (character - '0')
        }
        return port <= 65_535
    }

    fun formatForDisplay(domain: String?, includeTopLevelDomain: Boolean): String? {
        if (includeTopLevelDomain || domain.isNullOrEmpty()) return domain
        val lastDotIndex = domain.lastIndexOf('.')
        return if (lastDotIndex <= 0) domain else domain.substring(0, lastDotIndex)
    }
}

object TimeWindowPolicy {
    private const val MINUTES_PER_DAY = 24L * 60L

    /** Returns whether [currentTime] is in the half-open interval, including overnight ranges. */
    fun containsMinutes(initialTime: Long, finalTime: Long, currentTime: Long): Boolean {
        var normalizedFinalTime = finalTime
        var normalizedCurrentTime = currentTime
        if (normalizedFinalTime < initialTime) normalizedFinalTime += MINUTES_PER_DAY
        if (normalizedCurrentTime < initialTime) normalizedCurrentTime += MINUTES_PER_DAY
        return normalizedCurrentTime in initialTime..<normalizedFinalTime
    }
}
