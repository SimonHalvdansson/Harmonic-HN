package com.simon.harmonichackernews.data

import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.platform.DraftFieldValue
import com.simon.harmonichackernews.platform.EditorDraft
import com.simon.harmonichackernews.platform.EditorDraftField
import com.simon.harmonichackernews.platform.EditorDraftKey
import kotlin.io.path.createTempDirectory
import kotlinx.io.files.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileEditorDraftStorageTest {
    private val key = EditorDraftKey("alice", EditorDestination())
    private val another = EditorDraftKey("bob", EditorDestination())

    private fun post(time: Long, text: String) = EditorDraft(time, mapOf(
        EditorDraftField.TITLE to DraftFieldValue("Ask HN: quotes \" ?", 4, 3),
        EditorDraftField.URL to DraftFieldValue("https://example.com", 5, 5),
        EditorDraftField.TEXT to DraftFieldValue(text, 0, text.length),
    ))

    @Test
    fun largePostRestoresAcrossInstancesAndExpiryOnlyRemovesAbandonedDrafts() {
        val directory = createTempDirectory("harmonic-editor-").toFile()
        try {
            val root = Path(directory.path)
            val storage = FileEditorDraftStorage(root)
            val draft = post(2, "Long draft ø🙂\n".repeat(50_000))
            storage.write(key, post(1, "original"))
            storage.write(key, draft)
            storage.write(another, post(1, "other"))
            assertEquals(2, directory.list()!!.size)
            assertTrue(directory.list()!!.all { it.matches(Regex("[a-f0-9]{64}[.]draft")) })
            val restored = FileEditorDraftStorage(root)
            assertEquals(draft, restored.read(key))
            directory.resolve("aborted.draft.tmp").writeText("unfinished")
            restored.expire(1)
            assertEquals(draft, restored.read(key))
            assertNull(restored.read(another))
            assertEquals(1, directory.list()!!.size)
            restored.write(key, null)
            assertTrue(directory.list()!!.isEmpty())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun unusedStorageDoesNotCreateDirectoriesAndFailedReplacementPreservesOriginal() {
        val directory = createTempDirectory("harmonic-editor-").toFile()
        try {
            val drafts = directory.resolve("drafts")
            val storage = FileEditorDraftStorage(Path(drafts.path))
            storage.write(key, null)
            assertFalse(drafts.exists())
            val original = post(1, "original")
            storage.write(key, original)
            val temp = drafts.resolve(drafts.list()!!.single() + ".tmp")
            temp.mkdirs()
            temp.resolve("blocker").writeText("keep")
            assertFails { storage.write(key, post(2, "replacement")) }
            assertEquals(original, storage.read(key))
            assertEquals("keep", temp.resolve("blocker").readText())
        } finally {
            directory.deleteRecursively()
        }
    }
}
