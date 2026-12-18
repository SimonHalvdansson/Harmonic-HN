package com.simon.harmonichackernews.ui.editor

import androidx.compose.ui.text.TextRange
import com.simon.harmonichackernews.data.BufferedEditorDraftStorage
import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.platform.InMemoryEditorDraftStorage
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EditorDraftFieldsTest {
    @Test
    fun postFieldsRestoreIndependentlyIncludingReversedSelectionAndCursor() = runTest {
        val storage = BufferedEditorDraftStorage(
            InMemoryEditorDraftStorage(), backgroundScope, { 42L }, StandardTestDispatcher(testScheduler),
        )
        val key = EditorDraftKey("author", EditorDestination())
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        val original = EditorDraftFields(buffer, EditorType.POST)
        original.title.edit { append("A title"); selection = TextRange(1) }
        original.url.edit { append("https://example.com"); selection = TextRange(1, 4) }
        original.text.edit { append("Some text"); selection = TextRange(8, 3) }
        original.flush()
        assertTrue(buffer.awaitPersisted())
        buffer.release()
        val reopened = storage.acquire(key)
        reopened.awaitRestored()
        val restored = EditorDraftFields(reopened, EditorType.POST)
        assertEquals(original.snapshot(), restored.snapshot())
        assertEquals(TextRange(8, 3), restored.text.selection)
        reopened.release()
    }

    @Test
    fun staleDisposalCannotOverwriteNewEditsOrResurrectDeletion() = runTest {
        val files = InMemoryEditorDraftStorage()
        val storage = BufferedEditorDraftStorage(files, backgroundScope, { 42L }, StandardTestDispatcher(testScheduler))
        val key = EditorDraftKey("author", EditorDestination(EditorType.TOP_LEVEL_COMMENT, 1))
        val buffer = storage.acquire(key)
        buffer.awaitRestored()
        val outgoing = EditorDraftFields(buffer, key.type)
        outgoing.comment.edit { append("old") }
        outgoing.flush()
        val current = EditorDraftFields(buffer, key.type)
        current.comment.edit { append(" newer") }
        current.flush()
        outgoing.flush()
        assertEquals(current.snapshot(), buffer.draft?.fields)
        buffer.discard()
        current.flush()
        outgoing.flush()
        assertTrue(buffer.awaitPersisted())
        assertNull(files.read(key))
        buffer.release()
    }
}
