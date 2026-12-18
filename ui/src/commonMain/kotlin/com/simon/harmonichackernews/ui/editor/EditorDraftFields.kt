package com.simon.harmonichackernews.ui.editor

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simon.harmonichackernews.app.HarmonicAppComposition
import com.simon.harmonichackernews.data.BufferedEditorDraftStorage.Buffer
import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.platform.DraftFieldValue
import com.simon.harmonichackernews.platform.EditorDraftField
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.platform.HackerNewsAccountState
import com.simon.harmonichackernews.platform.accountOrNull
import com.simon.harmonichackernews.presentation.UserMessageStore
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first

/** Do not mount empty fields until both the account and its private snapshot are known. */
@Composable
fun rememberEditorDraft(
    app: HarmonicAppComposition,
    destination: EditorDestination,
    messages: UserMessageStore,
): Buffer? {
    val account by app.platform.accounts.accountState.collectAsState()
    if (account == HackerNewsAccountState.Loading) return null
    val identity = EditorDraftKey(account.accountOrNull?.username, destination)
    return key(identity) {
        val draft by produceState<Buffer?>(null, app.editorDrafts) {
            val buffer = app.editorDrafts.acquire(identity)
            try {
                buffer.awaitRestored()
                value = buffer
                buffer.failures.first { it > 0 }
                messages.show("Couldn’t access this draft on disk. Keep a copy before leaving.")
                awaitCancellation()
            } finally {
                buffer.release()
            }
        }
        draft
    }
}

/** Text and selection live together. Neither text nor undo history goes in the saved-state Bundle. */
internal class EditorDraftFields(private val buffer: Buffer?, private val type: EditorType) {
    private fun restore(field: EditorDraftField): TextFieldState {
        val value = buffer?.draft?.fields?.get(field) ?: return TextFieldState()
        return TextFieldState(value.text, TextRange(value.start, value.end))
    }

    val title = restore(EditorDraftField.TITLE)
    val url = restore(EditorDraftField.URL)
    val text = restore(EditorDraftField.TEXT)
    val comment = restore(EditorDraftField.COMMENT)
    var revision = buffer?.revision
        private set

    var focused by mutableStateOf<EditorDraftField?>(null)
        private set

    fun focusChanged(field: EditorDraftField, hasFocus: Boolean) {
        if (hasFocus) focused = field else if (focused == field) focused = null
    }

    private fun TextFieldState.value(field: EditorDraftField): DraftFieldValue {
        val value = DraftFieldValue(text.toString(), selection.start, selection.end)
        // Compose collapses a range when focus is cleared during navigation. That synthetic
        // cursor movement must not replace the selection the author made before leaving.
        if (focused != field && selection.collapsed) {
            val previous = buffer?.draft?.fields?.get(field)
            if (previous != null && previous.start != previous.end && previous.text == value.text &&
                selection.start == maxOf(previous.start, previous.end)
            ) return previous
        }
        return value
    }

    fun snapshot() = if (type == EditorType.POST) {
        mapOf(
            EditorDraftField.TITLE to title.value(EditorDraftField.TITLE),
            EditorDraftField.URL to url.value(EditorDraftField.URL),
            EditorDraftField.TEXT to text.value(EditorDraftField.TEXT),
        )
    } else mapOf(EditorDraftField.COMMENT to comment.value(EditorDraftField.COMMENT))

    fun stage(fields: Map<EditorDraftField, DraftFieldValue> = snapshot()) {
        // Disposal, focus loss and delayed effects must never overwrite a newer edit or deletion.
        if (buffer == null || revision != buffer.revision) return
        buffer.stage(fields)
        revision = buffer.revision
    }

    /** A retained editor can lose focus to a covering story without being recreated. */
    fun restoreSelections() {
        if (buffer == null || revision != buffer.revision) return
        fun TextFieldState.restoreRange(field: EditorDraftField) {
            val saved = value(field)
            if (selection.collapsed && saved.start != saved.end) {
                edit { selection = TextRange(saved.start, saved.end) }
            }
        }
        if (type == EditorType.POST) {
            title.restoreRange(EditorDraftField.TITLE)
            url.restoreRange(EditorDraftField.URL)
            text.restoreRange(EditorDraftField.TEXT)
        } else comment.restoreRange(EditorDraftField.COMMENT)
    }

    fun flush() {
        stage()
        buffer?.flush()
    }
}

@Composable
internal fun rememberEditorDraftFields(buffer: Buffer?, type: EditorType): EditorDraftFields {
    var fields by remember(buffer, type) { mutableStateOf(EditorDraftFields(buffer, type)) }
    if (buffer != null) {
        val current = fields
        LaunchedEffect(current) {
            snapshotFlow { current.snapshot() }.collect { current.stage(it) }
        }
        LaunchedEffect(buffer) {
            buffer.revisions.collect {
                if (fields.revision != buffer.revision) fields = EditorDraftFields(buffer, type)
            }
        }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle, current) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP -> current.flush()
                    Lifecycle.Event.ON_RESUME -> current.restoreSelections()
                    else -> Unit
                }
            }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                current.flush()
            }
        }
    }
    return fields
}
