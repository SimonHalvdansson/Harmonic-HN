package com.simon.harmonichackernews.utils

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CollectedReferenceLinksTest {
    @Test
    fun dottedAndSymbolReferencesKeepTheirMarkersAndInlineProse() {
        val html = "Mars has a basin[1] opposite volcanoes[2]." +
            "<p>1. <a href='https://trek.nasa.gov/mars/?x=72&amp;y=-42'>Mars basin</a>" +
            "<p>2. <a href='https://trek.nasa.gov/mars/?x=-116'>Volcanoes</a>" +
            "<p>The older system (<i>etc</i>†) was replaced." +
            "<p>† <a href='https://example.com/history'>History</a>"
        val parsed = CollectedReferenceLinks.parse(html)
        assertEquals(listOf("1.", "2.", "†"), parsed.links.map { it.markerLabel })
        assertEquals(listOf("1", "2", null), parsed.links.map { it.number })
        assertEquals("https://trek.nasa.gov/mars/?x=72&y=-42", parsed.links.first().url)
        assertTrue("basin[1]" in parsed.bodyHtml)
        assertTrue("<i>etc</i>†" in parsed.bodyHtml)
        assertEquals(listOf(false, true, true, false, true), parsed.contentBlocks.map { it.isLink() })
    }

    @Test
    fun referenceMarkerVariantsDoNotConsumeExplanatoryFootnotesOrOrdinaryLists() {
        for (marker in listOf("1.", "2)", "†", "‡", "*", "**", "§", "¶", "[†]")) {
            for (link in listOf("https://example.com/source", "<a href='https://example.com/source'>Source</a>")) {
                val result = CollectedReferenceLinks.parse("<p>$marker $link</p>")
                assertEquals(marker, result.links.single().markerLabel)
                assertEquals("https://example.com/source", result.links.single().url)
            }
            for (prose in listOf("An explanatory footnote.", "See <a href='https://example.com'>this</a> for context.")) {
                val html = "<p>$marker $prose</p>"
                assertFalse(CollectedReferenceLinks.parse(html).hasLinks(), html)
            }
        }
        assertFalse(CollectedReferenceLinks.parse("<p>1.5 is the version; see <a href='https://example.com'>details</a>.</p>").hasLinks())
    }

    @Test
    fun longFailedDomainCandidatesKeepTheirText() {
        for (html in listOf("a".repeat(32 * 1024) + ".", "a.".repeat(16 * 1024) + "1")) {
            val result = CollectedReferenceLinks.parse(html)
            assertFalse(result.hasLinks())
            assertEquals(html, result.bodyHtml)
        }
    }

    @Test
    fun oversizedReferencesFallBackToTheOriginalHtmlWithoutDroppingContent() {
        val html = "a".repeat(64 * 1024) + "<p><a href='https://example.com'>Source</a></p>"
        val result = CollectedReferenceLinks.parse(html)
        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun bareDomainsKeepPortsPathsAndCaseWithoutAcceptingInvalidHosts() {
        for (domain in listOf("Example.COM:8080/path", "example.co/", "example.org/a?b=c#d")) {
            assertEquals("https://$domain", CollectedReferenceLinks.parse("<p>$domain</p>").links.single().url)
        }
        for (domain in listOf("example.com:port/path", "example.com?query", "a".repeat(254) + ".com")) {
            val result = CollectedReferenceLinks.parse("<p>$domain</p>")
            assertFalse(result.hasLinks())
        }
    }

    @Test
    fun unsupportedAnchorBeforeAWebLinkRunIsPreserved() {
        for (href in listOf("mailto:reader@example.com", "tel:12345", "#section")) {
            val html = "<a href='$href'>Contact or jump</a> " +
                "<a href='https://example.com/one'>First article</a> " +
                "<a href='https://example.com/two'>Second article</a>"
            val result = CollectedReferenceLinks.parse(html)
            assertTrue("Contact or jump" in result.bodyHtml, result.bodyHtml)
            assertTrue(href in result.bodyHtml, result.bodyHtml)
            val allContent = result.bodyHtml + result.links.joinToString { it.label.orEmpty() }
            assertTrue("First article" in allContent)
            assertTrue("Second article" in allContent)
        }
    }

    @Test
    fun longUnbrokenCodeWithoutDotsStaysUnchanged() {
        val html = "<pre>" + "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789".repeat(100) + "</pre>"
        val result = CollectedReferenceLinks.parse(html)
        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun dotlessExplicitUrlsAndAnchorsStillUseReferenceExtraction() {
        for (html in listOf(
            "<p>https://localhost/path</p>",
            "<p><a href='https://localhost/path'>Local source</a></p>",
        )) {
            assertEquals("https://localhost/path", CollectedReferenceLinks.parse(html).links.single().url)
        }
        val relativeAnchor = CollectedReferenceLinks.parse("<A HREF='/item?id=42'>Earlier thread</A>")
        assertEquals("https://news.ycombinator.com/item?id=42", relativeAnchor.links.single().url)
    }

    @Test
    fun largeReferenceListPreservesSourceOrderAndInterleavedText() {
        val html = buildString {
            repeat(150) {
                append("<p>Prose $it.</p><p>[${it + 1}] <a href='https://example.com/$it'>Source $it</a></p>")
            }
            append("<br>\n")
        }
        val result = CollectedReferenceLinks.parse(html)
        assertEquals((1..150).map(Int::toString), result.links.map { it.number })
        assertEquals(300, result.contentBlocks.size)
        repeat(150) {
            assertEquals("<p>Prose $it.</p>", result.contentBlocks[it * 2].bodyHtml)
            assertEquals("https://example.com/$it", result.contentBlocks[it * 2 + 1].getLink()?.url)
        }
    }

    @Test
    fun normalizedContainersKeepEntitiesNestedFormattingAndUnclosedParagraphs() {
        for (tag in listOf("p", "div", "span", "li")) {
            val result = CollectedReferenceLinks.parse(
                "<$tag>[1] <a href='https://example.com/?a=1&amp;b=2'><b>A &amp; B</b></a></$tag>" +
                    "<p>[2]&nbsp;<a href='https://example.org/'><i>Other</i> source</a>" +
                    "<p>[3] This explanatory footnote stays in the body.",
            )
            assertEquals(listOf("https://example.com/?a=1&b=2", "https://example.org/"), result.links.map { it.url })
            assertEquals(listOf("A & B", "Other source"), result.links.map { it.label })
            assertEquals(listOf(true, true, false), result.contentBlocks.map { it.isLink() })
            assertTrue(result.bodyHtml.contains("[3] This explanatory footnote"))
        }
    }

    @Test
    fun numberedLinksBeforeAProseFootnoteAreCollectedInPlace() {
        // HN emits unclosed paragraphs; [3] is an explanatory footnote, not a URL.
        val html = "See the poster [1] and video [2]." +
            "<p>[1] <a href=\"https://example.com/poster\">https://example.com/poster</a>" +
            "<p>[2] <a href=\"https://www.youtube.com/watch?v=0VLAoVGf_74\">Video</a>" +
            "<p>[3] When multiplying A by V, transform each column."
        val result = CollectedReferenceLinks.parse(html)

        assertEquals(listOf("[1]", "[2]"), result.links.map { it.markerLabel })
        assertEquals(listOf(false, true, true, false), result.contentBlocks.map { it.isLink() })
        assertTrue(result.contentBlocks.first().bodyHtml.orEmpty().contains("poster [1]"))
        assertTrue(result.contentBlocks.last().bodyHtml.orEmpty().contains("[3] When multiplying"))
        assertTrue(result.hasInterleavedLinks())
    }

    @Test
    fun numberedLinksEmbeddedInProseRemainUntouched() {
        val html = "Before [1] <a href=\"https://example.com\">Source</a><p>After."
        assertFalse(CollectedReferenceLinks.parse(html).hasLinks())
    }

    @Test
    fun explicitHrefPreservesTerminalPunctuationWhileBareProseStillTrimsIt() {
        for (url in listOf(
            "https://en.wikipedia.org/wiki/Yahoo!",
            "https://example.com/search?q=hello!",
            "https://example.com/end.",
            "https://example.com/empty?",
        )) {
            for (marker in listOf("", "[1] ")) {
                val result = CollectedReferenceLinks.parse("<p>$marker<a href=\"$url\">Source</a></p>")
                assertEquals(url, result.links.single().url)
            }
        }
        assertEquals(
            "https://example.com/path",
            CollectedReferenceLinks.parse("<p>[1] https://example.com/path.</p>").links.single().url,
        )
    }

    @Test
    fun plainCommentUsesEmptyResultWithoutChangingBody() {
        val html = "<p>A comment without a link.</p>"

        val result = CollectedReferenceLinks.parse(html)

        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun anchorStillUsesFullReferenceExtraction() {
        val result = CollectedReferenceLinks.parse(
            "<p>Discussion.</p><p>[1] <a href=\"https://example.com/source\">Source</a></p>",
        )

        assertTrue(result.hasLinks())
        assertEquals("https://example.com/source", result.links.single().url)
    }

    @Test
    fun bareDomainStillUsesFullReferenceExtraction() {
        val result = CollectedReferenceLinks.parse("<p>[1] example.com/source</p>")

        assertTrue(result.hasLinks())
        assertEquals("https://example.com/source", result.links.single().url)
    }

    @Test
    fun inlineAnchorsInProseRemainInCommentBody() {
        val html =
            "<a href=\"https:&#x2F;&#x2F;felonybench.org&#x2F;\" rel=\"nofollow\">" +
                "https:&#x2F;&#x2F;felonybench.org&#x2F;</a> and " +
                "<a href=\"https:&#x2F;&#x2F;felonybench.com&#x2F;\" rel=\"nofollow\">" +
                "https:&#x2F;&#x2F;felonybench.com&#x2F;</a> seem unrelated?<p>" +
                "One&#x27;s hosted on porkbun and one&#x27;s hosted on namecheap."

        val result = CollectedReferenceLinks.parse(html)

        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun longCommaSeparatedInlineRunWithTrailingProseRemainsInCommentBody() {
        val anchors = (1..64).joinToString(", ") { index ->
            "<a href=\"https://example.com/$index\">Source $index</a>"
        }
        val html = "$anchors all support the same argument."

        val result = CollectedReferenceLinks.parse(html)

        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun standaloneRunAfterInlineProseStillCollectsAcrossLineAndBlockBoundaries() {
        val inlineHtml =
            "<a href=\"https://example.com/inline\">Inline</a>, " +
                "<a href=\"https://example.com/also-inline\">Also inline</a> remain in prose."
        val standaloneHtml =
            "<a href=\"https://example.com/first\">First</a>, " +
                "<a href=\"https://example.com/second\">Second</a>"
        for (boundary in listOf("<br>", "<p>References.</p>")) {
            val result = CollectedReferenceLinks.parse(
                "$inlineHtml$boundary$standaloneHtml<p>After.</p>",
            )

            assertEquals(
                listOf("https://example.com/first", "https://example.com/second"),
                result.links.map { it.url },
            )
            assertEquals("$inlineHtml$boundary<p>After.</p>", result.bodyHtml)
            assertEquals(2, result.contentBlocks.count { it.isLink() })
            assertTrue(result.hasInterleavedLinks())
        }
    }

    @Test
    fun commaSeparatedTopLevelAnchorsAreCollectedAsSeparateLinks() {
        val html =
            "<a href=\"https:&#x2F;&#x2F;twitter.com&#x2F;cdngdev&#x2F;status&#x2F;2091909073038082139\" " +
                "rel=\"nofollow\">https:&#x2F;&#x2F;twitter.com&#x2F;cdngdev&#x2F;status&#x2F;" +
                "2091909073038082139</a>, <a href=\"https:&#x2F;&#x2F;xcancel.com&#x2F;cdngdev&#x2F;" +
                "status&#x2F;2091909073038082139\" rel=\"nofollow\">https:&#x2F;&#x2F;xcancel.com&#x2F;" +
                "cdngdev&#x2F;status&#x2F;2091909073038082139</a>"

        val result = CollectedReferenceLinks.parse(html)

        assertEquals(
            listOf(
                "https://twitter.com/cdngdev/status/2091909073038082139",
                "https://xcancel.com/cdngdev/status/2091909073038082139",
            ),
            result.links.map { it.url },
        )
        assertEquals("", result.bodyHtml)
        assertEquals(2, result.contentBlocks.count { it.isLink() })
    }

    @Test
    fun standaloneTopLevelAnchorStillCollectsWhenBoundedByBlocks() {
        val result = CollectedReferenceLinks.parse(
            "<p>Discussion.</p><a href=\"https://example.com/source\">Source</a><p>After.</p>",
        )

        assertTrue(result.hasLinks())
        assertEquals("https://example.com/source", result.links.single().url)
        assertTrue(result.hasInterleavedLinks())
    }

    @Test
    fun numberedFragmentWithTrailingProseIsNotCollected() {
        val html =
            "<p>Discussion.</p><p>[1] <a href=\"https://example.com/source\">Source</a> commentary</p>"

        val result = CollectedReferenceLinks.parse(html)

        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun dottedIdentifierWithUncommonTldIsNotCollectedAsBareDomain() {
        val html = "<p>browser.ml.enable</p>"

        val result = CollectedReferenceLinks.parse(html)

        assertFalse(result.hasLinks())
        assertEquals(html, result.bodyHtml)
    }

    @Test
    fun commonLongBareDomainTldsAreCollected() {
        val result = CollectedReferenceLinks.parse(
            "<p>[1] example.online/source</p><p>[2] example.store/source</p>",
        )

        assertEquals(
            listOf("https://example.online/source", "https://example.store/source"),
            result.links.map { it.url },
        )
    }
}
