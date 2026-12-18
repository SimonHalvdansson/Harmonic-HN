package com.simon.harmonichackernews.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import com.simon.harmonichackernews.data.BufferedEditorDraftStorage.Buffer
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.presentation.EditorSubmission

/** Android lifecycle/back-dispatch adapter around the platform-neutral editor screen. */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun ComposeEditorScreen(
    type: EditorType,
    draftStorage: Buffer?,
    parentText: String?,
    postTitle: String?,
    user: String?,
    submitting: Boolean,
    isCurrent: Boolean,
    predictiveBackEnabled: Boolean,
    onPredictiveBackEnabledChanged: (Boolean) -> Unit,
    onClose: () -> Unit,
    onSubmit: (EditorSubmission, Buffer) -> Unit,
    onOpenLink: (String) -> Unit = {},
) {
    // A Back press is a one-shot event. Restoring it would replay a canceled discard.
    var backRequestVersion by remember(draftStorage) { mutableIntStateOf(0) }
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
        } else if (draftStorage != null) {
            backRequestVersion++
        }
    }

    if (draftStorage == null) {
        SideEffect { if (isCurrent) onPredictiveBackEnabledChanged(false) }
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
        onSubmit = { onSubmit(it, draftStorage) },
        onOpenLink = onOpenLink,
        draftStorage = draftStorage,
        isCurrent = isCurrent,
    )
}
