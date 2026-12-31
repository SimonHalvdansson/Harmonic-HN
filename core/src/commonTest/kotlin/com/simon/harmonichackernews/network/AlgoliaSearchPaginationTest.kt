package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.StorySearchController
import com.simon.harmonichackernews.network.dto.AlgoliaSearchHitDto
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.descriptors.elementNames
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AlgoliaSearchPaginationTest {
    @Test
    fun searchFeedsAndSubmissionsRequestOnlyMappedFieldsWithoutHighlights() = runTest {
        val paths = mutableListOf<String>()
        val client = HttpClient(MockEngine { request ->
            val url = request.url
            paths += url.encodedPath
            val params = url.parameters
            assertEquals(listOf("[]"), params.getAll("attributesToHighlight"))
            assertEquals(
                AlgoliaSearchHitDto.serializer().descriptor.elementNames.toSet(),
                params.getAll("attributesToRetrieve")!!.single().split(',').toSet(),
            )
            assertEquals("2", params["page"])
            if (params["tags"] == "story") {
                assertEquals("200", params["hitsPerPage"])
                if (params["query"] == null) assertEquals("created_at_i>123", params["numericFilters"])
                else assertEquals("C++ & Kotlin", params["query"])
            } else {
                assertEquals("author_Alice,(story,poll,comment)", params["tags"])
                assertEquals("created_at_i<=456", params["numericFilters"])
            }
            respond("""{"hits":[{"objectID":"42","author":"Alice","title":"Story","_tags":["story"]}],"page":2,"nbPages":4}""")
        })
        try {
            val repository = KtorAlgoliaRepository(client)
            val controller = StorySearchController()
            for (sort in 0..1) {
                controller.sortIndex = sort
                val page = repository.search(controller.buildSearchUrl("C++ & Kotlin", 200, 2))
                assertEquals(42, page.stories.single().id)
                assertEquals(3, page.nextPage)
            }
            repository.search(controller.buildTopStoriesUrl(123, 200, 2))
            repository.getSubmissions("Alice", 100, cursor = AlgoliaSubmissionsCursor(2, 456))
            assertEquals(listOf("/api/v1/search", "/api/v1/search_by_date", "/api/v1/search", "/api/v1/search_by_date"), paths)
        } finally {
            client.close()
        }
    }

    @Test
    fun searchRetainsPaginationMetadataEvenWhenHitsCannotBeMapped() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"hits":[{"objectID":"invalid"}],"page":2,"nbPages":5,"nbHits":9999}""")
        })
        try {
            val result = KtorAlgoliaRepository(client).search("https://hn.algolia.com/api/v1/search?page=2")
            assertEquals(emptyList(), result.stories)
            assertEquals(2, result.page)
            assertEquals(5, result.pageCount)
            assertEquals(3, result.nextPage)
        } finally {
            client.close()
        }
    }

    @Test
    fun finalAccessiblePageStopsEvenWithMoreTotalMatchesAndAFullPage() = runTest {
        val client = HttpClient(MockEngine {
            respond("""{"hits":[{"objectID":"42","author":"fixture","title":"Story","_tags":["story"]}],"page":4,"nbPages":5,"nbHits":9999,"hitsPerPage":1}""")
        })
        try {
            val result = KtorAlgoliaRepository(client).search("https://hn.algolia.com/api/v1/search?page=4")
            assertEquals(42, result.stories.single().id)
            assertNull(result.nextPage)
        } finally {
            client.close()
        }
    }

    @Test
    fun emptyFinalPageStopsWithoutInventingAResultCount() = runTest {
        val client = HttpClient(MockEngine { respond("""{"hits":[],"page":0,"nbPages":0,"nbHits":0}""") })
        try {
            val result = KtorAlgoliaRepository(client).search("https://hn.algolia.com/api/v1/search")
            assertEquals(emptyList(), result.stories)
            assertNull(result.nextPage)
        } finally {
            client.close()
        }
    }
}
