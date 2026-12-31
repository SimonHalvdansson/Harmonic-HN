package com.simon.harmonichackernews.ui.navigation

import android.content.Intent
import android.os.Bundle
import com.simon.harmonichackernews.CommentsIntentExtras
import com.simon.harmonichackernews.data.toEditorDestination
import com.simon.harmonichackernews.data.toStoryDestinationOrNull
import com.simon.harmonichackernews.navigation.AppLaunchRequest
import com.simon.harmonichackernews.navigation.AppLaunchResult
import com.simon.harmonichackernews.navigation.AppLaunchRouter
import com.simon.harmonichackernews.navigation.AppDestinationCodec
import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.MainDestination
import com.simon.harmonichackernews.navigation.StoryDestination
import com.simon.harmonichackernews.navigation.SubmissionsDestination
import com.simon.harmonichackernews.platform.EditorDraftKey
import com.simon.harmonichackernews.ui.debug.CoulombGasContract
import com.simon.harmonichackernews.ui.editor.ComposeEditorContract
import com.simon.harmonichackernews.ui.settings.SettingsIntents
import com.simon.harmonichackernews.ui.submissions.SubmissionsContract
import com.simon.harmonichackernews.widget.ACTION_OPEN_WIDGET_STORIES

/** Android decoder for the platform-neutral application launch router. */
internal class MainLaunchIntentRouter(
    private val navigation: AndroidMainNavigationController,
) {
    private val launches = AppLaunchRouter(navigation.navigationState)

    fun route(intent: Intent?): Boolean {
        val before = navigation.navigationState.state.value
        val editor = before.editorRequest?.destination.takeIf { before.currentDestination == MainDestination.EDITOR }
        if (intent?.action == ACTION_OPEN_WIDGET_STORIES) {
            navigation.navigationState.returnToStories()
            editor?.let(::offerResume)
            return true
        }
        return when (
            val result = launches.route(intent?.toLaunchRequest() ?: AppLaunchRequest.Unknown)
        ) {
            AppLaunchResult.Routed -> {
                val after = navigation.navigationState.state.value
                if (Intent.ACTION_VIEW.equals(intent?.action, ignoreCase = true) &&
                    after.storyRequest?.serial != before.storyRequest?.serial
                ) {
                    navigation.markExternalStoryEntry()
                    editor?.let(::offerResume)
                }
                true
            }
            AppLaunchResult.Ignored -> false
            is AppLaunchResult.Invalid -> {
                navigation.showMessage(result.message)
                false
            }
        }
    }

    // Shares and widget rows retain the editor as the Back destination. Only offer a shortcut
    // when the new launch replaces the task root, and never redirect after further navigation.
    private fun offerResume(editor: EditorDestination) {
        val scene = navigation.scene
        val accounts = scene.app.platform.accounts
        val key = EditorDraftKey(accounts.currentAccount?.username, editor)
        val buffer = scene.app.editorDrafts.active(key) ?: return
        val target = navigation.navigationState.state.value.destinationStack
        fun stillHere() = buffer.draft != null && accounts.currentAccount?.username == key.account &&
            navigation.navigationState.state.value.destinationStack == target
        buffer.whenSaved {
            if (stillHere()) {
                scene.userMessages.show("Draft saved", actionLabel = "Resume") {
                    if (stillHere()) navigation.openEditor(editor)
                }
            }
        }
    }

    private fun Intent.toLaunchRequest(): AppLaunchRequest = when {
        action == SettingsIntents.ACTION_OPEN_SETTINGS -> AppLaunchRequest.Settings(
            getStringExtra(SettingsIntents.EXTRA_SETTINGS_SECTION),
        )
        action == ComposeEditorContract.ACTION_OPEN_EDITOR -> AppLaunchRequest.Editor(
            decodedDestination<EditorDestination>()
                ?: (extras?.let(::Bundle) ?: Bundle()).toEditorDestination(),
        )
        action == SubmissionsContract.ACTION_OPEN_SUBMISSIONS -> AppLaunchRequest.Submissions(
            decodedDestination<SubmissionsDestination>()?.userName
                ?: getStringExtra(SubmissionsContract.EXTRA_USER),
        )
        action == CoulombGasContract.ACTION_OPEN -> AppLaunchRequest.CoulombGas
        Intent.ACTION_VIEW.equals(action, ignoreCase = true) ->
            AppLaunchRequest.ViewUrl(data?.toString())
        Intent.ACTION_SEND.equals(action, ignoreCase = true) -> AppLaunchRequest.IncomingTextShare(
            getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString(),
        )
        else -> AppLaunchRequest.Story(directStoryDestination())
    }

    private fun Intent.directStoryDestination(): StoryDestination? {
        decodedDestination<StoryDestination>()?.let { return it }
        val arguments = extras ?: return null
        return if (arguments.getInt(CommentsIntentExtras.EXTRA_ID, -1) <= 0) null
        else arguments.toStoryDestinationOrNull()
    }

    private inline fun <reified T> Intent.decodedDestination(): T? =
        AppDestinationCodec.decode(getStringExtra(AppDestinationCodec.ANDROID_PAYLOAD_EXTRA)) as? T
}
