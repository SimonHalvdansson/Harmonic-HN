package com.simon.harmonichackernews.ui.session

import com.simon.harmonichackernews.app.EditorFeatureSession
import com.simon.harmonichackernews.app.EditorFeatureSessionEvent
import com.simon.harmonichackernews.data.BufferedEditorDraftStorage
import com.simon.harmonichackernews.platform.ObservableHackerNewsAccountRepository
import com.simon.harmonichackernews.presentation.EditorSubmission
import com.simon.harmonichackernews.presentation.EditorWorkflowResult
import com.simon.harmonichackernews.network.HackerNewsCaptchaChallenge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Shared editor state/effect bridge; platform hosts only present native dialogs/navigation. */
class EditorScreenSession(
    scope: CoroutineScope,
    private val feature: EditorFeatureSession,
    private val accounts: ObservableHackerNewsAccountRepository,
) {
    private val mutableSubmitting = MutableStateFlow(feature.isSubmitting)
    private val mutableResults = MutableSharedFlow<EditorWorkflowResult>(extraBufferCapacity = 8)
    private var pending: BufferedEditorDraftStorage.Submission? = null
    private val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            feature.events.collect { event ->
                when (event) {
                    is EditorFeatureSessionEvent.Submitting -> mutableSubmitting.value = event.value
                    is EditorFeatureSessionEvent.Result -> handleResult(event.value)
                }
            }
        } finally {
            pending?.finish(success = false)
            pending = null
        }
    }

    private suspend fun handleResult(result: EditorWorkflowResult) {
        val submission = pending ?: return
        val sameAccount = submission.account == accounts.currentAccount?.username
        if (result is EditorWorkflowResult.Captcha) {
            if (sameAccount) mutableResults.emit(result) else feature.cancelCaptcha()
            return
        }
        if (result == EditorWorkflowResult.Ignored && feature.isSubmitting) return
        pending = null
        val current = submission.finish(success = result == EditorWorkflowResult.Success)
        // A late success must not close a newer draft. Failure details may contain private text.
        mutableResults.emit(if (sameAccount && current) result else EditorWorkflowResult.Ignored)
    }

    val submitting: StateFlow<Boolean> = mutableSubmitting.asStateFlow()
    val results: SharedFlow<EditorWorkflowResult> = mutableResults.asSharedFlow()

    fun submit(submission: EditorSubmission, buffer: BufferedEditorDraftStorage.Buffer): Boolean {
        if (pending != null || buffer.key.account != accounts.currentAccount?.username) return false
        pending = buffer.submission()
        feature.submit(submission, buffer.key.account)
        return true
    }

    fun respondToCaptcha(challenge: HackerNewsCaptchaChallenge, response: String) =
        feature.respondToCaptcha(challenge, response)
    fun cancelCaptcha() = feature.cancelCaptcha()
    fun dispose() = job.cancel()
}
