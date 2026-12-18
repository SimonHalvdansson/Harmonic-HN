package com.simon.harmonichackernews.ui.editor

import android.widget.Toast
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.presentation.EditorSubmission
import java.util.UUID
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.simon.harmonichackernews.HarmonicApplication

/** Android lifecycle/back-dispatch adapter around the platform-neutral editor screen. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ComposeEditorScreen(
    type: EditorType,
    parentText: String?,
    postTitle: String?,
    user: String?,
    submitting: Boolean,
    isCurrent: Boolean,
    predictiveBackEnabled: Boolean,
    onPredictiveBackEnabledChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSubmit: (EditorSubmission) -> Unit,
    onOpenLink: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val draftId = rememberSaveable { UUID.randomUUID().toString() }
    val application = context.applicationContext as HarmonicApplication
    val draftStorage = remember(draftId) { application.editorDraft(draftId) }
    val restored by produceState(false, draftStorage) {
        draftStorage.awaitRestored()
        value = true
    }
    DisposableEffect(draftStorage, lifecycle, activity) {
        onDispose {
            // Keep recovery files when Android destroys the activity; delete on editor dismissal.
            if (lifecycle.currentState != Lifecycle.State.DESTROYED || activity?.isFinishing == true) {
                application.discardEditorDraft(draftId)
            }
        }
    }
    val reportDraftFailure: (EditorDraftStorageFailure) -> Unit = remember {
        val reported = mutableSetOf<EditorDraftStorageFailure>()
        return@remember { failure: EditorDraftStorageFailure ->
            if (reported.add(failure)) {
                val message = when (failure) {
                    EditorDraftStorageFailure.SAVE -> "Couldn’t save this large draft for recovery. Keep a copy before leaving."
                    EditorDraftStorageFailure.RESTORE -> "Couldn’t restore the saved draft text."
                }
                Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
            }
        }
    }
    LaunchedEffect(draftStorage) {
        draftStorage.failures.collect { failures ->
            if (failures > 0) reportDraftFailure(EditorDraftStorageFailure.SAVE)
        }
    }
    // A Back press is a one-shot event. Restoring it would replay a canceled discard.
    var backRequestVersion by remember { mutableIntStateOf(0) }
    val view = LocalView.current
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardShowingOrAnimating = WindowInsets.isImeVisible ||
        WindowInsets.ime.getBottom(LocalDensity.current) > 0
    NavigationBackHandler(
        state = rememberNavigationEventState(NavigationEventInfo.None),
        // The IME can release Back before its insets settle. Even an empty editor needs
        // this handler until the host has enabled its predictive exit.
        isBackEnabled = isCurrent && !predictiveBackEnabled,
    ) {
        // Root insets reflect the target visibility immediately. A second Back while
        // the IME is sliding away belongs to the editor, even with a nonzero inset.
        val imeVisible = ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime())
            ?: keyboardShowingOrAnimating
        if (imeVisible) {
            keyboard?.hide()
        } else if (restored) {
            backRequestVersion++
        }
    }

    // Keep the saveable field registrations absent until overflow text is in memory.
    if (!restored) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    EditorScreen(
        type = type,
        parentText = parentText,
        postTitle = postTitle,
        user = user,
        submitting = submitting,
        backRequestVersion = backRequestVersion,
        onPredictiveBackEnabledChanged = { enabled ->
            if (isCurrent) onPredictiveBackEnabledChanged(enabled && !keyboardShowingOrAnimating)
        },
        onClose = onClose,
        onSubmit = onSubmit,
        onOpenLink = onOpenLink,
        draftStorage = draftStorage,
        onDraftStorageFailure = reportDraftFailure,
    )
}
