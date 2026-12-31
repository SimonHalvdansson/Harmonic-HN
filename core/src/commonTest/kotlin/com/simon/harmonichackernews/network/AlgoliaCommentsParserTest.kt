package com.simon.harmonichackernews.network

import com.simon.harmonichackernews.data.PreparedCommentCodec
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.toSnapshot
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class AlgoliaCommentsParserTest {
    @Test
    fun rootOptionsSurviveDirectParsingPreparedStorageAndBothHeaderPaths() = runTest {
        val response = """{"id":42,"title":"Choose","type":"poll","options":[9,7],
            "children":[{"id":5,"text":"Reply","options":[12]}]}"""
        val parser = AlgoliaCommentsParser()
        val prepared = parser.prepare(response, listOf(5))
        val restored = assertNotNull(PreparedCommentCodec.decode(PreparedCommentCodec.encode(prepared))).restore()
        for (parsed in listOf(parser.parse(response), parser.parseForDisplay(response), restored)) {
            val story = Story()
            parsed.updateStoryInformation(story, 0)
            assertEquals(listOf(9, 7), story.pollOptionIds?.toList())
            story.pollOptionIds = intArrayOf(10, 8)
            parsed.updateStoryInformation(story, 0)
            assertEquals(listOf(10, 8), story.pollOptionIds?.toList())
        }
        for (header in listOf(JSONParser.compactAlgoliaStoryResponse(response, 42), restored.cacheSummary?.encode(42))) {
            val story = Story()
            assertNotNull(JSONParser.prepareCachedStoryHeader(header, 42)).applyTo(story)
            assertEquals(listOf(9, 7), story.pollOptionIds?.toList())
        }
    }

    @Test
    fun invalidOptionsDoNotBreakCommentsOrCreatePartialBallots() = runTest {
        val parser = AlgoliaCommentsParser()
        for (options in listOf("null", "[]", "{}", "[7,null]", "[7,0]", "[7,-1]", "[7,7]", "[7,1.5]")) {
            val response = """{"id":42,"type":"poll","title":"Choose","options":$options,
                "children":[{"id":5,"text":"Reply","options":[12]}]}"""
            val story = Story()
            val parsed = parser.parseForDisplay(response)
            parsed.updateStoryInformation(story, 0)
            assertEquals(5, parsed.comments.single().id)
            assertEquals(null, story.pollOptionIds, options)
            assertEquals(true, story.isPoll)
        }
    }

    @Test
    fun preparedAndDirectParsingPreserveSortedSiblingsAndStableTies() = runTest {
        val parser = AlgoliaCommentsParser()
        val children = listOf(
            """{"id":11,"text":"largest","children":[{"id":111,"text":"a"},{"id":112,"text":"b"}]}""",
            """{"id":12,"text":"first tie","children":[{"id":121,"text":"a"}]}""",
            """{"id":13,"text":"second tie","children":[{"id":131,"text":"a"}]}""",
            """{"id":14,"text":"leaf"}""",
        )
        for (order in listOf(children, listOf(children[3], children[1], children[0], children[2]))) {
            val response = """{"children":[{"id":1,"text":"root","children":[${order.joinToString()}]}]}"""
            val direct = parser.parse(response).comments
            val prepared = parser.parseForDisplay(response).comments
            assertEquals(listOf(1, 11, 111, 112, 12, 121, 13, 131, 14), direct.map { it.id })
            assertEquals(direct.map { it.toSnapshot() }, prepared.map { it.toSnapshot() })
            assertEquals(direct.map { it.depth }, prepared.map { it.depth })
        }
    }

    @Test
    fun integerFieldsDecodeOrdinaryValuesAndNulls() = runTest {
        // Exercise every integer field independently of string fallback.
        val cases = listOf(
            "0" to 0, "42" to 42, "2147483647" to Int.MAX_VALUE,
            "-1" to -1, "-2147483648" to Int.MIN_VALUE,
            "null" to 0,
        )
        for ((value, expected) in cases) {
            val parsed = AlgoliaCommentsParser().parse(
                """{"children":[{"id":$value,"parent_id":$value,"created_at_i":$value,"text":"kept"}]}""",
            ).comments.single()
            assertEquals(expected, parsed.id, value)
            assertEquals(expected, parsed.parent, value)
            assertEquals(expected, parsed.time, value)
        }
    }

    @Test
    fun missingAndNullIntegersDefaultToZero() = runTest {
        val parsed = AlgoliaCommentsParser().parse(
            """{"children":[
              {"text":"missing"},
              {"id":null,"parent_id":null,"created_at_i":null,"text":"null fields"},
              {"id":42,"parent_id":10,"created_at_i":123,"text":"present"}
            ]}""",
        ).comments
        assertEquals(listOf(0, 0, 42), parsed.map { it.id })
        assertEquals(listOf(0, 0, 10), parsed.map { it.parent })
        assertEquals(listOf(0, 0, 123), parsed.map { it.time })
    }

    @Test
    fun lateStringFallbackPreservesDirectIntegersAndRestartsTheCompleteTree() = runTest {
        val parsed = AlgoliaCommentsParser().parse(
            """{"children":[
              {"id":1,"text":"first","children":[{"id":2,"text":"child"}]},
              {"id":3,"parent_id":null,"created_at_i":4,"author":123,"text":"last"}
            ]}""",
        )
        assertEquals(listOf(1, 2, 3), parsed.comments.map { it.id })
        assertEquals(listOf(0, 1, 0), parsed.comments.map { it.depth })
        assertEquals(0, parsed.comments.last().parent)
        assertEquals(4, parsed.comments.last().time)
        assertEquals("123", parsed.comments.last().by)
    }

    @Test
    fun invalidCommentIntegersFailInBothStringDecoders() = runTest {
        for (field in listOf("id", "parent_id", "created_at_i")) {
            for (value in listOf("2147483648", "-2147483649", "1.0", "1.5", "true", "{}", "[]")) {
                // A numeric author forces string fallback before the integer is reached.
                for (author in listOf("\"ordinary\"", "123")) {
                    assertFailsWith<ApiDecodingException>("$field=$value, author=$author") {
                        AlgoliaCommentsParser().parse(
                            """{"children":[{"author":$author,"$field":$value,"text":"kept"}]}""",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun orderingUsesRawChildCountsAndStableTies() = runTest {
        val response = """{"children":[
          {"id":1,"text":"one","children":[
            {"id":11,"text":"first tie","children":[{"text":null}]},
            {"id":12,"text":"largest","children":[{"text":null},{"text":null}]},
            {"id":13,"text":"second tie","children":[{"text":null}]}
          ]},
          {"id":2,"text":"two"},{"id":3,"text":"three"},{"id":4,"text":"four"}
        ]}"""
        val parsed = AlgoliaCommentsParser().parse(response, listOf(2, 1, 2))
        assertEquals(listOf(2, 1, 12, 11, 13, 3, 4), parsed.comments.map { it.id })
        assertEquals(listOf(0, 0, 1, 1, 1, 0, 0), parsed.comments.map { it.depth })
        assertEquals(listOf(0, 3, 2, 1, 1, 0, 0), parsed.comments.map { it.children })
    }

    @Test
    fun unusualStringScalarsAndRootMetadataKeepLegacyCoercions() = runTest {
        val response = """{"points":2.0,"title":123,"children":[
          {"id":42,"parent_id":100,"created_at_i":3,"author":123,"text":456},
          {"id":2,"parent_id":4,"created_at_i":5,"author":false,"text":"kept"},
          {"id":null,"parent_id":null,"created_at_i":null,"author":null,"text":"null fields"},
          {"text":{},"children":[{"text":"hidden"}]},
          {"text":false},{"text":null}
        ]}"""
        val parsed = AlgoliaCommentsParser().parse(response)
        assertEquals("123", parsed.title)
        assertEquals(2, parsed.points)
        assertEquals(listOf(42, 2, 0), parsed.comments.map { it.id })
        assertEquals(listOf(100, 4, 0), parsed.comments.map { it.parent })
        assertEquals(listOf(3, 5, 0), parsed.comments.map { it.time })
        assertEquals(listOf("123", "", ""), parsed.comments.map { it.by })
        assertEquals(listOf("456", "kept", "null fields"), parsed.comments.map { it.text })
    }

    @Test
    fun nullChildrenStillFailRatherThanSilentlyBecomingEmpty() = runTest {
        assertFailsWith<ApiDecodingException> {
            AlgoliaCommentsParser().parse("""{"children":[{"text":"parent","children":null}]}""")
        }
    }

    @Test
    fun reusedSummaryPreservesMetadataAndCountsFilteredSubtrees() = runTest {
        val response = """{
          "id":100,"title":true,"type":null,"points":"3.5","story_id":null,
          "story_url":"https://example.com/story","text":"<p>original</p>",
          "preview_image_url":"https://example.com/image","preview_image_url_loaded":true,
          "preview_image_tint_color":123,"preview_image_tint_color_loaded":true,
          "preview_image_tint_source_url":"source","preview_image_tint_base_color":456,
          "preview_image_tint_mode":"mode","favicon_tint_color":789,
          "favicon_tint_color_loaded":true,"favicon_tint_source_url":"favicon",
          "favicon_tint_base_color":321,"favicon_tint_mode":"favicon-mode",
          "children":[{"author":"blocked","text":"parent","children":[{"text":"child"}]},
                      {"text":null,"children":[{"text":"also hidden"}]},{"text":"visible"}]
        }"""
        val parsed = AlgoliaCommentsParser().parse(response, filteredUsers = setOf("blocked"))
        assertEquals(1, parsed.comments.size)
        val reused = Json.parseToJsonElement(assertNotNull(parsed.cacheSummary).encode(100)).jsonObject
        val standalone = Json.parseToJsonElement(assertNotNull(JSONParser.compactAlgoliaStoryResponse(response, 100)))
        assertEquals(standalone, reused)
        assertEquals("5", reused["descendants"].toString())
        assertEquals("\"true\"", reused["title"].toString())
        assertEquals("3", reused["points"].toString())
        assertEquals("\"story\"", reused["type"].toString())
        assertEquals("\"favicon-mode\"", reused["favicon_tint_mode"].toString())
    }

    @Test
    fun summaryRetainsPermissiveCountingForNonObjectChildren() {
        val response = """{"children":[null,1,{"children":[false,{},null]},{"children":null}]}"""
        val summary = Json.parseToJsonElement(assertNotNull(JSONParser.compactAlgoliaStoryResponse(response, 100))).jsonObject
        assertEquals("7", summary["descendants"].toString())
        assertEquals("100", summary["id"].toString())
    }

    @Test
    fun blankAndNullParentsDiscardTheirSubtrees() = runTest {
        val parsed = AlgoliaCommentsParser().parse(
            """
            {
              "id": 100,
              "children": [
                {
                  "id": 1,
                  "author": "blank-parent",
                  "text": "   ",
                  "children": [
                    {"id": 2, "parent_id": 1, "author": "kept", "text": "discarded child"}
                  ]
                },
                {
                  "id": 3,
                  "author": "null-parent",
                  "text": null,
                  "children": [
                    {"id": 4, "parent_id": 3, "author": "kept", "text": "discarded child"}
                  ]
                },
                {
                  "id": 5,
                  "author": "null-literal-parent",
                  "text": "NULL",
                  "children": [
                    {"id": 6, "parent_id": 5, "author": "kept", "text": "discarded child"}
                  ]
                },
                {
                  "id": 7,
                  "author": "kept",
                  "text": "accepted parent",
                  "children": [
                    {"id": 8, "parent_id": 7, "author": "kept", "text": "accepted child"}
                  ]
                }
              ]
            }
            """.trimIndent(),
        )

        assertEquals(listOf(7, 8), parsed.comments.map { it.id })
        assertEquals(listOf(0, 1), parsed.comments.map { it.depth })
        assertEquals(1, parsed.comments.first().children)
    }

    @Test
    fun filteredParentDiscardsSubtreeWhileEmptyFiltersKeepAuthors() = runTest {
        val response =
            """
            {
              "id": 100,
              "children": [
                {
                  "id": 1,
                  "author": " SpAmMeR ",
                  "text": "filtered parent",
                  "children": [
                    {"id": 2, "parent_id": 1, "author": "kept", "text": "discarded child"}
                  ]
                },
                {"id": 3, "author": "MiXeDCase", "text": "accepted"}
              ]
            }
            """.trimIndent()

        val filtered = AlgoliaCommentsParser().parse(
            response,
            filteredUsers = setOf(" SpAmMeR ", "SPAMMER", "", "   "),
        )
        assertEquals(listOf(3), filtered.comments.map { it.id })
        assertEquals("MiXeDCase", filtered.comments.single().by)

        val otherIdentity = AlgoliaCommentsParser().parse(response, filteredUsers = setOf("spammer"))
        assertEquals(listOf(1, 2, 3), otherIdentity.comments.map { it.id })

        val unfiltered = AlgoliaCommentsParser().parse(response)
        assertEquals(listOf(1, 2, 3), unfiltered.comments.map { it.id })
        assertEquals("SpAmMeR", unfiltered.comments.first().by)
    }
}
