package com.simon.harmonichackernews.presentation

import com.fleeksoft.ksoup.Ksoup
import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.StorySnapshot
import com.simon.harmonichackernews.utils.CommentSorter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class CommentSearchSessionTest {
    @Test
    fun indexedTextAndMatchesFollowHtmlTextSemantics() = runTest {
        val inputs = listOf("Plain Text", " a   b ", "<p>A&amp;B</p><p>Second</p>",
            "Straße &amp; CAFÉ", "<pre>  pre\n text</pre>", "a\u00a0b", "A\u200bB")
        val thread = CommentThreadStore().apply {
            reset(null)
            replaceParsedComments(null, inputs.mapIndexed { i, text -> comment(text).apply { id = i + 1 } },
                "Default", false)
        }
        val session = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler))
        session.setActive(true)
        runCurrent()
        val expected = inputs.map { Ksoup.parse(it).text().lowercase() }
        val indexed = thread.capturePreparationInput().searchIndex
        assertEquals(expected, inputs.indices.map { indexed.getValue(it + 1).text })
        for (query in listOf("PLAIN", "a b", "a&b", "second", "café", "PRE", "ab", "absent")) {
            thread.setSearchQuery(query)
            assertEquals(inputs.indices.filter { query.lowercase() in expected[it] }.map { it + 1 },
                thread.state.value.searchResultIds)
        }
    }

    @Test
    fun preparationIsLazyAndReopeningReusesUnchangedText() = runTest {
        val thread = thread("first")
        var parses = 0
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler)) {
            parses++
            it
        }
        runCurrent()
        assertEquals(0, parses)
        search.setActive(true)
        runCurrent()
        assertEquals(1, parses)
        search.setActive(false)
        search.setActive(true)
        runCurrent()
        assertEquals(1, parses)
        assertFalse(thread.state.value.searchPreparing)
    }

    @Test
    fun latestQueryIsAppliedWhenBackgroundPreparationFinishes() = runTest {
        val thread = thread("second")
        val release = CompletableDeferred<Unit>()
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler)) {
            release.await()
            it
        }
        search.setActive(true)
        runCurrent()
        thread.setSearchQuery("first")
        thread.setSearchQuery("second")
        assertTrue(thread.state.value.searchPreparing)
        release.complete(Unit)
        runCurrent()
        assertEquals("second", thread.state.value.searchQuery)
        assertEquals(listOf(1), thread.state.value.searchResultIds)
        assertFalse(thread.state.value.searchPreparing)
    }

    @Test
    fun replacedThreadCancelsOldPreparationAndSearchesNewText() = runTest {
        val thread = thread("old")
        val blocked = CompletableDeferred<Unit>()
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler)) {
            if (it == "old") blocked.await()
            it
        }
        search.setActive(true)
        runCurrent()
        thread.setSearchQuery("new")
        thread.replaceParsedComments(null, listOf(comment("new")), "Default", false)
        runCurrent()
        blocked.complete(Unit)
        runCurrent()
        assertEquals(listOf(1), thread.state.value.searchResultIds)
        thread.setSearchQuery("old")
        assertTrue(thread.state.value.searchResults.isEmpty())
    }

    @Test
    fun closingCancelsIndexPublicationAndDoesNotIndexLaterRefreshes() = runTest {
        val thread = thread("old")
        val release = CompletableDeferred<Unit>()
        var parses = 0
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler)) {
            parses++
            release.await()
            it
        }
        search.setActive(true)
        runCurrent()
        thread.setSearchQuery("old")
        search.setActive(false)
        thread.replaceParsedComments(null, listOf(comment("new")), "Default", false)
        release.complete(Unit)
        runCurrent()
        assertEquals(1, parses)
        assertEquals("", thread.state.value.searchQuery)
        assertFalse(thread.state.value.searchPreparing)
    }

    @Test
    fun blankSearchReusesIdsOnlyWhileTheOrderAndPlaceholderVisibilityStillMatch() {
        val thread = CommentThreadStore().apply {
            reset(null)
            setHideDeadComments(false)
            replaceParsedComments(null, listOf(
                comment(" \u2003[dead]\t"),
                comment("still [dead]").apply { id = 2 },
                comment(" [flagged] ").apply { id = 3 },
                comment("[dead] reply").apply { id = 4 },
            ), "Default", false)
        }
        thread.setSearchQuery("")
        val all = thread.state.value.searchResultIds
        assertEquals(listOf(1, 2, 3, 4), all)
        thread.setSearchQuery("  \t")
        assertSame(all, thread.state.value.searchResultIds)

        thread.setHideDeadComments(true)
        assertEquals(listOf(2, 3, 4), thread.state.value.searchResultIds)
        thread.setHideFlaggedComments(true)
        assertEquals(listOf(2, 4), thread.state.value.searchResultIds)
        thread.setHideDeadComments(false)
        thread.setHideFlaggedComments(false)
        assertEquals(all, thread.state.value.searchResultIds)

        thread.replaceParsedComments(null, listOf(
            comment("changed").apply { id = 4 },
            comment("ordinary").apply { id = 3 },
            comment("").apply { id = 2 },
            comment("[x]"),
        ), "Default", false)
        thread.setSearchQuery("")
        assertEquals(listOf(4, 3, 2, 1), thread.state.value.searchResultIds)
        assertEquals("changed", thread.state.value.searchResults.first().text)
        assertEquals(listOf(1, 2, 3, 4), all)
    }

    @Test
    fun presentationChangesKeepIndexedTextButResultsStillFollowTheCurrentOrder() = runTest {
        val thread = CommentThreadStore().apply {
            reset(null)
            appendLoadedComments(null, listOf(
                comment("first match").apply { time = 1 },
                comment("next match").apply { id = 2; time = 2 },
            ), "Default", false)
        }
        val parsed = mutableListOf<String>()
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler)) {
            parsed += it
            it
        }
        search.setActive(true)
        runCurrent()
        thread.setSearchQuery("match")
        val before = thread.capturePreparationInput()
        thread.toggleExpanded(1)
        runCurrent()
        assertSame(before.searchIndex, thread.capturePreparationInput().searchIndex)
        thread.setSorting(CommentSorter.NEWEST_FIRST)
        runCurrent()
        assertEquals(listOf(2, 1), thread.state.value.searchResultIds)
        assertEquals(listOf(2, 1), thread.capturePreparationInput().searchIndex.keys.toList())
        assertEquals(listOf(1, 2), before.searchIndex.keys.toList())
        assertEquals(listOf(1, 2), before.state.searchResultIds)
        assertEquals(listOf("first match", "next match"), parsed)
    }

    @Test
    fun refreshingOrResettingDoesNotMutateAnIndexHeldByAWorker() = runTest {
        val thread = thread("original")
        thread.replaceParsedComments(null, listOf(
            comment("original"), comment("removed").apply { id = 2 },
        ), "Default", false)
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler))
        search.setActive(true)
        runCurrent()
        thread.setSearchQuery("original")
        val snapshot = thread.capturePreparationInput()
        val prepared = CommentThreadStore.prepareUpdate(
            snapshot, StorySnapshot(99), listOf(comment("edited")),
            collapseTopLevel = false, preserveExisting = true,
        )
        assertEquals(listOf(1), prepared.searchIndex.keys.toList())
        assertTrue(prepared.state.searchResultIds.isEmpty())
        thread.commitPreparedInitialComments(null, prepared)
        runCurrent()
        thread.setSearchQuery("edited")
        assertEquals(listOf(1), thread.state.value.searchResultIds)
        thread.installSearchIndex(snapshot.state.allComments, snapshot.searchIndex)
        assertEquals("edited", thread.capturePreparationInput().searchIndex.getValue(1).source)
        search.setActive(false)
        thread.reset(null)
        assertTrue(thread.capturePreparationInput().searchIndex.isEmpty())
        assertEquals(listOf("original", "removed"), snapshot.searchIndex.values.map { it.source })
        assertEquals(listOf(1), snapshot.state.searchResultIds)
    }

    @Test
    fun reopeningSkipsTheWorkerOnlyForAnUnchangedThread() = runTest {
        val thread = thread("first")
        var dispatches = 0
        val delegate = StandardTestDispatcher(testScheduler)
        val worker = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches++
                delegate.dispatch(context, block)
            }
        }
        val search = CommentSearchSession(backgroundScope, thread, worker)
        search.setActive(true)
        runCurrent()
        val originalDispatches = dispatches
        assertTrue(originalDispatches > 0)
        val index = thread.capturePreparationInput().searchIndex
        thread.setSearchQuery("missing")
        search.setActive(false)

        search.setActive(true)
        runCurrent()
        assertEquals(originalDispatches, dispatches)
        assertSame(index, thread.capturePreparationInput().searchIndex)
        assertFalse(thread.state.value.searchPreparing)
        assertEquals(listOf(1), thread.state.value.searchResultIds)
        search.setActive(false)

        thread.replaceParsedComments(null, listOf(comment("edited")), "Default", false)
        search.setActive(true)
        thread.setSearchQuery("first")
        runCurrent()
        assertTrue(dispatches > originalDispatches)
        assertTrue(thread.state.value.searchResultIds.isEmpty())
        thread.setSearchQuery("edited")
        assertEquals(listOf(1), thread.state.value.searchResultIds)
        search.setActive(false)
    }

    @Test
    fun reopeningAfterAResetDoesNotResurrectPreviousMatches() = runTest {
        val thread = thread("initial")
        val search = CommentSearchSession(backgroundScope, thread, StandardTestDispatcher(testScheduler))
        search.setActive(true)
        runCurrent()
        search.setActive(false)
        thread.reset(null)
        search.setActive(true)
        runCurrent()
        assertTrue(thread.capturePreparationInput().searchIndex.isEmpty())
        assertTrue(thread.state.value.searchResults.isEmpty())
        thread.appendLoadedComments(null, listOf(comment("unrelated")), "Default", false)
        thread.setSearchQuery("initial")
        runCurrent()
        assertTrue(thread.state.value.searchResults.isEmpty())
        assertEquals("unrelated", thread.capturePreparationInput().searchIndex.getValue(1).source)
        search.setActive(false)
    }

    private fun thread(text: String) = CommentThreadStore().apply {
        reset(null)
        appendLoadedComments(null, listOf(comment(text)), "Default", false)
    }

    private fun comment(html: String) = Comment().apply {
        id = 1
        parent = -1
        by = "author"
        text = html
    }
}
