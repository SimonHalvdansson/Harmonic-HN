package com.simon.harmonichackernews.translation

import com.simon.harmonichackernews.platform.CommentTranslationResult
import com.simon.harmonichackernews.platform.CommentTranslationService
import com.simon.harmonichackernews.platform.TranslationLanguages
import com.simon.harmonichackernews.settings.CommentTranslationPreferences
import com.simon.harmonichackernews.settings.CommentTranslationProvider
import com.simon.harmonichackernews.utils.TranslatableComment
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.time.Clock

/**
 * Network comment translation, modelled on Kiss Translator's service matrix: free Microsoft
 * and Google endpoints that need no key, DeepL with a user key, and one OpenAI-compatible
 * implementation covering OpenAI / DeepSeek / OpenRouter / SiliconFlow / Ollama / etc.
 *
 * Unlike the on-device engines these send comment prose to a third-party server; the settings
 * UI says so explicitly. [prepare] stays a no-op: there is no model to download.
 */
fun networkCommentTranslationService(
    preferences: CommentTranslationPreferences,
    client: suspend () -> HttpClient,
): CommentTranslationService? = when (preferences.provider) {
    CommentTranslationProvider.OnDevice -> null
    CommentTranslationProvider.Microsoft -> MicrosoftCommentTranslationService(client)
    CommentTranslationProvider.Google -> GoogleCommentTranslationService(client)
    CommentTranslationProvider.DeepL -> DeepLCommentTranslationService(client, preferences.apiKey)
    CommentTranslationProvider.OpenAICompatible -> OpenAICompatibleCommentTranslationService(
        client = client,
        baseUrl = preferences.baseUrl,
        apiKey = preferences.apiKey,
        model = preferences.model,
    )
}

internal class TranslationRequestException(message: String) : Exception(message)

private val json = Json { ignoreUnknownKeys = true }

private suspend fun HttpResponse.requireSuccess(provider: String): String {
    val body = bodyAsText()
    if (!status.isSuccess()) {
        throw TranslationRequestException("$provider translation failed (HTTP ${status.value})")
    }
    return body
}

/**
 * Shared segment plumbing: extract prose segments, let the provider translate them in bulk,
 * and refill the DOM. Providers report the detected source language when they can; a match
 * with the target short-circuits to [CommentTranslationResult.SameLanguage].
 */
internal abstract class NetworkCommentTranslationService : CommentTranslationService {
    protected abstract val providerName: String
    protected open val languageNames: Map<String, String> get() = TranslationLanguageCatalog.names

    /** Returns translated segments in input order plus the detected source language, if known. */
    protected abstract suspend fun translateSegments(
        segments: List<String>,
        targetLanguage: String,
    ): Pair<List<String>, String?>

    override suspend fun languageOptions(): TranslationLanguages =
        TranslationLanguages(defaultLanguage = "en", names = languageNames)

    final override suspend fun translate(
        html: String,
        targetLanguage: String,
    ): CommentTranslationResult {
        val comment = TranslatableComment(html)
        val segments = comment.segments
        if (segments.isEmpty()) return CommentTranslationResult.Unsupported
        val (translated, detected) = translateSegments(segments, targetLanguage)
        if (TranslationLanguageCatalog.isSameLanguage(detected, targetLanguage)) {
            return CommentTranslationResult.SameLanguage
        }
        if (translated.size != segments.size) {
            throw TranslationRequestException(
                "$providerName returned ${translated.size} segments for ${segments.size} inputs",
            )
        }
        val bySegment = segments.zip(translated).toMap()
        return CommentTranslationResult.Translated(
            comment.translate { segment -> bySegment[segment] ?: segment },
        )
    }
}

/**
 * Microsoft Translator via the free Edge endpoint Kiss Translator defaults to. A short-lived
 * bearer token is fetched from edge.microsoft.com and cached until shortly before it expires.
 * This is an unofficial endpoint and may be rate-limited or changed by Microsoft at any time.
 */
internal class MicrosoftCommentTranslationService(
    private val client: suspend () -> HttpClient,
) : NetworkCommentTranslationService() {
    override val providerName = "Microsoft"
    private var cachedToken: String? = null
    private var tokenExpiresAtEpochSeconds: Long = 0

    private suspend fun authToken(): String {
        val now = Clock.System.now().epochSeconds
        cachedToken?.takeIf { now < tokenExpiresAtEpochSeconds - 60 }?.let { return it }
        val response = client().get("https://edge.microsoft.com/translate/auth")
        val token = response.requireSuccess(providerName).trim()
        if (token.isEmpty()) throw TranslationRequestException("Microsoft auth token was empty")
        cachedToken = token
        // The JWT carries its own expiry; fall back to a conservative ten minutes.
        tokenExpiresAtEpochSeconds = jwtExpiryEpochSeconds(token) ?: (now + 600)
        return token
    }

    override suspend fun translateSegments(
        segments: List<String>,
        targetLanguage: String,
    ): Pair<List<String>, String?> {
        val target = TranslationLanguageCatalog.microsoftCode(targetLanguage)
        val body = buildJsonArray {
            segments.forEach { segment -> add(buildJsonObject { put("Text", segment) }) }
        }.toString()
        val response = client().post(
            "https://api-edge.cognitive.microsofttranslator.com/translate" +
                "?api-version=3.0&to=$target",
        ) {
            header(HttpHeaders.Authorization, "Bearer ${authToken()}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val root = json.parseToJsonElement(response.requireSuccess(providerName)).jsonArray
        val translated = root.map { entry ->
            entry.jsonObject["translations"]?.jsonArray?.firstOrNull()
                ?.jsonObject?.get("text")?.jsonPrimitive?.contentOrNull
                ?: throw TranslationRequestException("Microsoft response was missing a translation")
        }
        val detected = root.firstOrNull()?.jsonObject
            ?.get("detectedLanguage")?.jsonObject?.get("language")
            ?.jsonPrimitive?.contentOrNull
        return translated to detected
    }

    private fun jwtExpiryEpochSeconds(token: String): Long? = runCatching {
        val payload = token.split('.').getOrNull(1) ?: return null
        val padded = payload.replace('-', '+').replace('_', '/')
            .let { it + "=".repeat((4 - it.length % 4) % 4) }
        @OptIn(ExperimentalEncodingApi::class)
        val decoded = Base64.decode(padded).decodeToString()
        json.parseToJsonElement(decoded).jsonObject["exp"]?.jsonPrimitive?.contentOrNull?.toLong()
    }.getOrNull()
}

/**
 * Google Translate via the free `gtx` web endpoint. It translates one text per request, so
 * segments are sent sequentially. Unofficial endpoint; may be rate-limited (HTTP 429).
 */
internal class GoogleCommentTranslationService(
    private val client: suspend () -> HttpClient,
) : NetworkCommentTranslationService() {
    override val providerName = "Google"
    override val requiresGoogleAttribution: Boolean get() = true

    override suspend fun translateSegments(
        segments: List<String>,
        targetLanguage: String,
    ): Pair<List<String>, String?> {
        val target = TranslationLanguageCatalog.googleCode(targetLanguage)
        var detected: String? = null
        val translated = segments.map { segment ->
            val response = client().get("https://translate.googleapis.com/translate_a/single") {
                parameter("client", "gtx")
                parameter("sl", "auto")
                parameter("tl", target)
                parameter("dt", "t")
                parameter("q", segment)
            }
            val root = json.parseToJsonElement(response.requireSuccess(providerName)).jsonArray
            if (detected == null) {
                detected = root.getOrNull(2)?.let { (it as? JsonPrimitive)?.contentOrNull }
            }
            val chunks = root.firstOrNull()?.jsonArray ?: JsonArray(emptyList())
            chunks.joinToString("") { chunk ->
                chunk.jsonArray.firstOrNull()?.let { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
            }.ifEmpty { throw TranslationRequestException("Google response was missing a translation") }
        }
        return translated to detected
    }
}

/** DeepL with a user API key; `:fx`-suffixed keys are free-plan and use the free endpoint. */
internal class DeepLCommentTranslationService(
    private val client: suspend () -> HttpClient,
    private val apiKey: String,
) : NetworkCommentTranslationService() {
    override val providerName = "DeepL"
    override val languageNames: Map<String, String> get() = TranslationLanguageCatalog.deepLNames

    override suspend fun translateSegments(
        segments: List<String>,
        targetLanguage: String,
    ): Pair<List<String>, String?> {
        val key = apiKey.trim()
        if (key.isEmpty()) throw TranslationRequestException("DeepL API key is not set")
        val host = if (key.endsWith(":fx")) "api-free.deepl.com" else "api.deepl.com"
        val body = buildJsonObject {
            putJsonArray("text") { segments.forEach { add(it) } }
            put("target_lang", TranslationLanguageCatalog.deepLCode(targetLanguage))
        }.toString()
        val response = client().post("https://$host/v2/translate") {
            header(HttpHeaders.Authorization, "DeepL-Auth-Key $key")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val translations = json.parseToJsonElement(response.requireSuccess(providerName))
            .jsonObject["translations"]?.jsonArray
            ?: throw TranslationRequestException("DeepL response was missing translations")
        val translated = translations.map { entry ->
            entry.jsonObject["text"]?.jsonPrimitive?.contentOrNull
                ?: throw TranslationRequestException("DeepL response was missing a translation")
        }
        val detected = translations.firstOrNull()?.jsonObject
            ?.get("detected_source_language")?.jsonPrimitive?.contentOrNull
        return translated to detected
    }
}

/**
 * One OpenAI-compatible chat-completions implementation for OpenAI, DeepSeek, OpenRouter,
 * SiliconFlow, Ollama and friends. Segments go out as a numbered JSON array in a single
 * request; if the model's reply cannot be parsed back into the same number of segments, the
 * request is retried segment by segment, and only then reported as a failure.
 */
internal class OpenAICompatibleCommentTranslationService(
    private val client: suspend () -> HttpClient,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
) : NetworkCommentTranslationService() {
    override val providerName = "AI model"

    override suspend fun translateSegments(
        segments: List<String>,
        targetLanguage: String,
    ): Pair<List<String>, String?> {
        val targetName = TranslationLanguageCatalog.names[targetLanguage] ?: targetLanguage
        val batch = runCatching { requestTranslation(segments, targetName) }
            .getOrElse { error ->
                if (error is CancellationException) throw error
                null
            }
        if (batch != null && batch.size == segments.size) return batch to null
        // Safe fallback: one segment per request, where parsing is trivial.
        val singles = segments.map { segment ->
            requestTranslation(listOf(segment), targetName).singleOrNull()
                ?: throw TranslationRequestException("AI model response could not be parsed")
        }
        return singles to null
    }

    private suspend fun requestTranslation(segments: List<String>, targetName: String): List<String> {
        val base = baseUrl.trim().trimEnd('/')
        if (base.isEmpty()) throw TranslationRequestException("AI model base URL is not set")
        if (model.isBlank()) throw TranslationRequestException("AI model name is not set")
        val numbered = buildJsonArray { segments.forEach { add(it) } }.toString()
        val body = buildJsonObject {
            put("model", model.trim())
            put("temperature", 0)
            putJsonArray("messages") {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        "You are a translation engine. Translate each string in the user's JSON " +
                            "array into $targetName. Reply with only a JSON array of the " +
                            "translated strings, in the same order and with the same length. " +
                            "Preserve meaning, tone, and any inline formatting. Do not add " +
                            "explanations or markdown fences.",
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", numbered)
                })
            }
        }.toString()
        val response = client().post("$base/chat/completions") {
            if (apiKey.isNotBlank()) header(HttpHeaders.Authorization, "Bearer ${apiKey.trim()}")
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        val content = json.parseToJsonElement(response.requireSuccess(providerName))
            .jsonObject["choices"]?.jsonArray?.firstOrNull()
            ?.jsonObject?.get("message")?.jsonObject?.get("content")
            ?.jsonPrimitive?.contentOrNull
            ?: throw TranslationRequestException("AI model response was missing content")
        return parseModelSegments(content, segments.size)
    }

    companion object {
        /**
         * Parses the model's reply into exactly [expected] segments. Accepts a bare JSON
         * array, a fenced one, or an array embedded in surrounding prose; as a last resort
         * accepts numbered lines (`1. …`). Anything else throws so the caller can fall back.
         */
        internal fun parseModelSegments(content: String, expected: Int): List<String> {
            val trimmed = content.trim()
                .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val arrayStart = trimmed.indexOf('[')
            val arrayEnd = trimmed.lastIndexOf(']')
            val arrayText = if (arrayStart in 0..arrayEnd) {
                trimmed.substring(arrayStart, arrayEnd + 1)
            } else {
                ""
            }
            if (arrayText.isNotEmpty()) {
                val parsed = runCatching {
                    json.parseToJsonElement(arrayText).jsonArray.map {
                        (it as? JsonPrimitive)?.contentOrNull
                            ?: throw TranslationRequestException("AI model returned a non-string segment")
                    }
                }.getOrNull()
                if (parsed != null && parsed.size == expected) return parsed
            }
            val numbered = trimmed.lines().mapNotNull { line ->
                Regex("""^\s*\d+\s*[.)、:：]\s*(.+)$""").find(line)?.groupValues?.get(1)?.trim()
            }
            if (numbered.size == expected) return numbered
            throw TranslationRequestException("AI model response could not be parsed")
        }
    }
}
