package com.simon.harmonichackernews.platform

import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.EditorType
import kotlinx.serialization.Serializable

enum class EditorDraftField { TITLE, URL, TEXT, COMMENT }

/** The reply recipient is not the author. Only the signed-in username scopes local drafts. */
@ConsistentCopyVisibility
data class EditorDraftKey private constructor(
    val account: String?,
    val type: EditorType,
    val parentId: Int?,
) {
    constructor(account: String?, destination: EditorDestination) : this(
        account, destination.type, destination.itemId.takeUnless { destination.type == EditorType.POST },
    )
}

@Serializable
data class DraftFieldValue(val text: String, val start: Int, val end: Int)

data class EditorDraft(val updatedAt: Long, val fields: Map<EditorDraftField, DraftFieldValue>)

const val DRAFT_LIFETIME_MILLIS = 7L * 24 * 60 * 60 * 1000

/** Blocking storage. The application buffer serializes all access on its file dispatcher. */
interface EditorDraftStorage {
    fun read(key: EditorDraftKey): EditorDraft?
    fun write(key: EditorDraftKey, draft: EditorDraft?)
    fun expire(cutoff: Long)
}

class InMemoryEditorDraftStorage : EditorDraftStorage {
    private val drafts = mutableMapOf<EditorDraftKey, EditorDraft>()
    override fun read(key: EditorDraftKey) = drafts[key]
    override fun write(key: EditorDraftKey, draft: EditorDraft?) {
        if (draft == null) drafts.remove(key) else drafts[key] = draft
    }
    override fun expire(cutoff: Long) {
        drafts.values.removeAll { it.updatedAt <= cutoff }
    }
}
