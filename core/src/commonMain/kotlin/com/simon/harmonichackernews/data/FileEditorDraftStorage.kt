package com.simon.harmonichackernews.data

import com.simon.harmonichackernews.network.StableHash
import com.simon.harmonichackernews.platform.EditorDraft
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.platform.EditorDraftStorage
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.serialization.json.Json

/** One atomic snapshot per editor, with a fixed-size timestamp for cheap expiry scans. */
class FileEditorDraftStorage(
    private val root: Path,
    private val fileSystem: FileSystem = SystemFileSystem,
) : EditorDraftStorage {
    private fun path(key: EditorDraftKey): Path {
        val owner = key.account?.let { "user:$it" } ?: "guest"
        val hash = StableHash.sha256Hex("${key.type.name}:${key.parentId}:$owner")
        return Path(root, "$hash.draft")
    }

    override fun write(key: EditorDraftKey, draft: EditorDraft?) {
        val target = path(key)
        if (draft == null) {
            fileSystem.delete(target, mustExist = false)
            return
        }
        fileSystem.createDirectories(root)
        val temporary = Path(root, "${target.name}.tmp")
        try {
            fileSystem.sink(temporary).buffered().use { sink ->
                sink.writeLong(draft.updatedAt)
                sink.write(Json.encodeToString(draft.fields).encodeToByteArray())
            }
            fileSystem.atomicMove(temporary, target)
        } finally {
            fileSystem.delete(temporary, mustExist = false)
        }
    }

    override fun read(key: EditorDraftKey): EditorDraft? {
        val target = path(key)
        if (!fileSystem.exists(target)) return null
        return fileSystem.source(target).buffered().use {
            EditorDraft(it.readLong(), Json.decodeFromString(it.readByteArray().decodeToString(throwOnInvalidSequence = true)))
        }
    }

    override fun expire(cutoff: Long) {
        if (!fileSystem.exists(root)) return
        for (file in fileSystem.list(root)) {
            if (file.name.endsWith(".draft.tmp")) {
                fileSystem.delete(file, mustExist = false)
            } else if (file.name.endsWith(".draft")) {
                val timestamp = runCatching {
                    fileSystem.source(file).buffered().use { it.readLong() }
                }.getOrNull() ?: continue
                if (timestamp <= cutoff) fileSystem.delete(file, mustExist = false)
            }
        }
    }
}
