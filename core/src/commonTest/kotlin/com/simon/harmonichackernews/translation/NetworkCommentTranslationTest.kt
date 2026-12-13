package com.simon.harmonichackernews.translation

import com.simon.harmonichackernews.platform.CommentTranslationResult
import com.simon.harmonichackernews.settings.CommentTranslationPreferences
import com.simon.harmonichackernews.settings.CommentTranslationProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkCommentTranslationTest {
    private fun client(
        requests: MutableList<HttpRequestData>,
        handler: (HttpRequestData) -> Pair<String, HttpStatusCode>,
    ): HttpClient = HttpClient(MockEngine { request ->
        requests += request
        val (body, status) = handler(request)
        respond(
            content = ByteReadChannel(body),
            status = status,
            headers = headersOf(HttpHeaders.ContentType, "application/json"),
        )
    })

    private fun service(
        preferences: CommentTranslationPreferences,
        requests: MutableList<HttpRequestData>,
        handler: (HttpRequestData) -> Pair<String, HttpStatusCode>,
    ) = networkCommentTranslationService(preferences) { client(requests, handler) }!!

    @Test
    fun onDeviceProviderHasNoNetworkService() {
        assertNull(networkCommentTranslationService(CommentTranslationPreferences()) {
            error("client must not be created")
        })
    }

    @Test
    fun microsoftFetchesTokenAndTranslatesBatch() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.Microsoft),
            requests,
        ) { request ->
            when {
                request.url.host == "edge.microsoft.com" -> "test-token" to HttpStatusCode.OK
                else -> """[
                    {"detectedLanguage":{"language":"en","score":1.0},
                     "translations":[{"text":"你好","to":"zh-Hans"}]},
                    {"detectedLanguage":{"language":"en","score":1.0},
                     "translations":[{"text":"世界","to":"zh-Hans"}]}
                ]""" to HttpStatusCode.OK
            }
        }
        val result = service.translate("<p>Hello <i>world</i></p>", "zh-CN")
        assertEquals(CommentTranslationResult.Translated("<p>你好 <i>世界</i></p>"), result)
        val translateRequest = requests.last()
        assertTrue(translateRequest.url.toString().contains("to=zh-Hans"))
        assertEquals("Bearer test-token", translateRequest.headers[HttpHeaders.Authorization])
    }

    @Test
    fun microsoftReportsSameLanguageFromDetection() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.Microsoft),
            requests,
        ) { request ->
            if (request.url.host == "edge.microsoft.com") "token" to HttpStatusCode.OK
            else """[{"detectedLanguage":{"language":"zh-Hans","score":1.0},
                "translations":[{"text":"你好","to":"zh-Hans"}]}]""" to HttpStatusCode.OK
        }
        assertEquals(
            CommentTranslationResult.SameLanguage,
            service.translate("<p>你好</p>", "zh-CN"),
        )
    }

    @Test
    fun googleTranslatesPerSegmentAndJoinsChunks() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.Google),
            requests,
        ) { request ->
            val query = request.url.parameters["q"]
            assertEquals("zh-CN", request.url.parameters["tl"])
            when (query) {
                "Hello" -> """[[["你","Hello",null,null,1],["好","",null,null,1]],null,"en"]""" to
                    HttpStatusCode.OK
                else -> """[[["世界","world",null,null,1]],null,"en"]""" to HttpStatusCode.OK
            }
        }
        val result = service.translate("<p>Hello <i>world</i></p>", "zh-CN")
        assertEquals(CommentTranslationResult.Translated("<p>你好 <i>世界</i></p>"), result)
        assertEquals(2, requests.size)
        assertTrue(service.requiresGoogleAttribution)
    }

    @Test
    fun deepLFreeKeyUsesFreeEndpointAndMappedTarget() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(
                provider = CommentTranslationProvider.DeepL,
                apiKey = "abc:fx",
            ),
            requests,
        ) {
            """{"translations":[{"detected_source_language":"EN","text":"你好"}]}""" to
                HttpStatusCode.OK
        }
        val result = service.translate("<p>Hello</p>", "zh-CN")
        assertEquals(CommentTranslationResult.Translated("<p>你好</p>"), result)
        assertEquals("api-free.deepl.com", requests.single().url.host)
        assertEquals("DeepL-Auth-Key abc:fx", requests.single().headers[HttpHeaders.Authorization])
    }

    @Test
    fun deepLProKeyUsesProEndpointAndEnglishVariant() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(
                provider = CommentTranslationProvider.DeepL,
                apiKey = "abc",
            ),
            requests,
        ) { request ->
            val body = (request.body as io.ktor.http.content.TextContent).text
            assertTrue(body.contains("\"EN-US\""), body)
            """{"translations":[{"detected_source_language":"ZH","text":"Hello"}]}""" to
                HttpStatusCode.OK
        }
        assertEquals(
            CommentTranslationResult.Translated("<p>Hello</p>"),
            service.translate("<p>你好</p>", "en"),
        )
        assertEquals("api.deepl.com", requests.single().url.host)
    }

    @Test
    fun deepLWithoutKeyFailsBeforeAnyRequest() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.DeepL),
            requests,
        ) { error("must not be called") }
        assertFailsWith<TranslationRequestException> { service.translate("<p>Hello</p>", "zh-CN") }
        assertTrue(requests.isEmpty())
    }

    @Test
    fun httpErrorSurfacesAsFailure() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.Google),
            requests,
        ) { "rate limited" to HttpStatusCode.TooManyRequests }
        assertFailsWith<TranslationRequestException> { service.translate("<p>Hello</p>", "zh-CN") }
    }

    @Test
    fun openAICompatibleTranslatesNumberedBatch() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val service = service(
            CommentTranslationPreferences(
                provider = CommentTranslationProvider.OpenAICompatible,
                baseUrl = "https://api.deepseek.com/v1/",
                apiKey = "sk-test",
                model = "deepseek-chat",
            ),
            requests,
        ) { request ->
            assertEquals("https://api.deepseek.com/v1/chat/completions", request.url.toString())
            assertEquals("Bearer sk-test", request.headers[HttpHeaders.Authorization])
            """{"choices":[{"message":{"content":"[\"你好\", \"世界\"]"}}]}""" to HttpStatusCode.OK
        }
        val result = service.translate("<p>Hello <i>world</i></p>", "zh-CN")
        assertEquals(CommentTranslationResult.Translated("<p>你好 <i>世界</i></p>"), result)
        assertEquals(1, requests.size)
    }

    @Test
    fun openAICompatibleFallsBackToSingleSegmentsWhenBatchUnparseable() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        var calls = 0
        val service = service(
            CommentTranslationPreferences(
                provider = CommentTranslationProvider.OpenAICompatible,
                baseUrl = "http://localhost:11434/v1",
                model = "qwen3",
            ),
            requests,
        ) {
            calls++
            when (calls) {
                1 -> """{"choices":[{"message":{"content":"Sure! Here you go."}}]}""" to
                    HttpStatusCode.OK
                2 -> """{"choices":[{"message":{"content":"[\"你好\"]"}}]}""" to HttpStatusCode.OK
                else -> """{"choices":[{"message":{"content":"[\"世界\"]"}}]}""" to HttpStatusCode.OK
            }
        }
        val result = service.translate("<p>Hello <i>world</i></p>", "zh-CN")
        assertEquals(CommentTranslationResult.Translated("<p>你好 <i>世界</i></p>"), result)
        assertEquals(3, requests.size)
        // Local endpoints such as Ollama need no key, so no Authorization header is sent.
        assertNull(requests.first().headers[HttpHeaders.Authorization])
    }

    @Test
    fun parseModelSegmentsAcceptsFencesAndNumberedLines() {
        assertEquals(
            listOf("你好", "世界"),
            OpenAICompatibleCommentTranslationService.parseModelSegments(
                "```json\n[\"你好\", \"世界\"]\n```", expected = 2,
            ),
        )
        assertEquals(
            listOf("你好", "世界"),
            OpenAICompatibleCommentTranslationService.parseModelSegments(
                "1. 你好\n2. 世界", expected = 2,
            ),
        )
        assertFailsWith<TranslationRequestException> {
            OpenAICompatibleCommentTranslationService.parseModelSegments("[\"只有一个\"]", expected = 2)
        }
    }

    @Test
    fun languageOptionsCoverCommonTargets() = runTest {
        val requests = mutableListOf<HttpRequestData>()
        val microsoft = service(
            CommentTranslationPreferences(provider = CommentTranslationProvider.Microsoft),
            requests,
        ) { error("must not be called") }
        val options = microsoft.languageOptions()
        listOf("zh-CN", "zh-TW", "en", "ja", "ko", "de", "fr", "es", "ru").forEach { code ->
            assertTrue(code in options.names, code)
        }
    }
}
