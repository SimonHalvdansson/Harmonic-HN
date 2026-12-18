package com.simon.harmonichackernews.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.simon.harmonichackernews.MainActivity
import com.simon.harmonichackernews.navigation.EditorDestination
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.navigation.MainDestination
import com.simon.harmonichackernews.navigation.StoryDestination
import com.simon.harmonichackernews.platform.HackerNewsAccountState
import com.simon.harmonichackernews.ui.navigation.MainLaunchIntentRouter
import com.simon.harmonichackernews.widget.widgetStoriesIntent
import com.simon.harmonichackernews.widget.widgetStoryIntent
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Uses the real Android editor, its activity saved-state Bundle, and actual activity recreation. */
@RunWith(AndroidJUnit4::class)
class EditorDraftRestorationTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    // Keep each test's comment targets distinct even if a previous test failed mid-edit.
    private val firstParentId = kotlin.random.Random.nextInt(1_000_000_000, Int.MAX_VALUE - 1)

    @After
    fun closeTestEditor() {
        compose.runOnIdle { compose.activity.navigationController.closeEditor() }
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun backGestureHidesKeyboardBeforeAskingToDiscardPost() {
        openEditor(EditorType.POST)
        val fields = listOf(
            "compose_editor_title" to "Ask HN: keyboard back regression",
            "compose_editor_url" to "https://example.com/draft",
            "compose_editor_text" to "Keep this draft when hiding the keyboard.",
        )
        fields.forEach { (tag, draft) ->
            compose.onNodeWithTag(tag).performTextReplacement(draft)
        }
        fields.forEach { (tag, _) ->
            compose.onNodeWithTag(tag).performClick()
            awaitKeyboard(visible = true)
            swipeBack()
            awaitKeyboard(visible = false)
            compose.onNodeWithText("Discard post?").assertDoesNotExist()
            fields.forEach { (field, draft) -> assertFieldText(field, draft) }
        }

        // With the keyboard already hidden, the same gesture must protect the draft.
        swipeBack()
        awaitDiscardDialog()
        compose.onNodeWithText("Cancel", substring = false).performClick()
        fields.forEach { (tag, draft) -> assertFieldText(tag, draft) }
        discardEditor()
    }

    private fun awaitKeyboard(visible: Boolean) {
        var lastBottom = -1
        var stableSince = SystemClock.uptimeMillis()
        compose.waitUntil(10_000) {
            compose.runOnIdle {
                val insets = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                val bottom = insets?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: -1
                if (bottom != lastBottom) {
                    lastBottom = bottom
                    stableSince = SystemClock.uptimeMillis()
                }
                // Visibility flips before the platform IME animation and gesture target settle.
                insets != null && insets.isVisible(WindowInsetsCompat.Type.ime()) == visible &&
                    (if (visible) bottom > 0 else bottom == 0) &&
                    SystemClock.uptimeMillis() - stableSince >= 300
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun backGestureHidesKeyboardBeforeClosingEmptyPost() {
        openEditor(EditorType.POST)
        compose.onNodeWithTag("compose_editor_title").performClick()
        awaitKeyboard(visible = true)
        swipeBack()
        awaitKeyboard(visible = false)
        compose.onNodeWithTag("compose_editor_container").assertExists()
        compose.onNodeWithText("Discard post?").assertDoesNotExist()
        swipeBack()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun backKeyHidesKeyboardBeforeAskingToDiscardReply() {
        openEditor(EditorType.COMMENT_REPLY)
        val draft = "Keep this reply when hiding the keyboard."
        compose.onNodeWithTag(COMMENT).performTextReplacement(draft)
        compose.onNodeWithTag(COMMENT).performClick()
        awaitKeyboard(visible = true)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitKeyboard(visible = false)
        compose.onNodeWithText("Discard comment?").assertDoesNotExist()
        assertFieldText(COMMENT, draft)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitDiscardDialog()
        compose.onNodeWithText("Cancel", substring = false).performClick()
        assertFieldText(COMMENT, draft)
        discardEditor()
    }

    @Test
    fun replyKeepsBackHandlerDuringKeyboardDismissal() {
        openEditor(EditorType.COMMENT_REPLY)
        val draft = "A multiline reply that scrolls while typing.\n".repeat(20)
        compose.onNodeWithTag(COMMENT).performTextReplacement(draft)
        compose.onNodeWithTag(COMMENT).performClick()
        awaitKeyboard(visible = true)

        dismissKeyboardThroughActivity()
        compose.onNodeWithText("Discard comment?").assertDoesNotExist()
        assertFieldText(COMMENT, draft)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitDiscardDialog()
        compose.onNodeWithText("Cancel").performClick()
        assertFieldText(COMMENT, draft)
        discardEditor()
    }

    @Test
    fun emptyReplyKeepsBackHandlerEvenAfterDeletingTheDraft() {
        openEditor(EditorType.COMMENT_REPLY)
        val field = compose.onNodeWithTag(COMMENT)
        field.performClick()
        awaitKeyboard(visible = true)
        dismissKeyboardThroughActivity()
        assertFieldText(COMMENT, "")

        field.performClick()
        awaitKeyboard(visible = true)
        field.performTextReplacement("Temporary reply")
        field.performTextReplacement("")
        dismissKeyboardThroughActivity()
        assertFieldText(COMMENT, "")
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().isEmpty()
        }
    }

    // Simulate Android relinquishing IME Back before Compose sees the final hidden insets.
    private fun dismissKeyboardThroughActivity() {
        compose.runOnIdle {
            val dispatcher = compose.activity.onBackPressedDispatcher
            assertTrue("The reply must keep a Back handler while typing", dispatcher.hasEnabledCallbacks())
            dispatcher.onBackPressed()
        }
        awaitKeyboard(visible = false)
    }

    @Test
    fun sharedStoryTakesKeyboardFocusAndBackAwayFromCoveredReply() {
        openEditor(EditorType.COMMENT_REPLY)
        val draft = "Keep this reply under the shared story."
        compose.onNodeWithTag(COMMENT).performTextReplacement(draft)
        compose.onNodeWithTag(COMMENT).performClick()
        awaitKeyboard(visible = true)
        compose.onNodeWithTag(COMMENT).performTextInputSelection(TextRange(5, 9))
        val navigation = compose.activity.navigationController
        compose.runOnIdle {
            val share = Intent(Intent.ACTION_SEND).putExtra(
                Intent.EXTRA_TEXT, "https://news.ycombinator.com/item?id=47938184",
            )
            assertTrue(MainLaunchIntentRouter(navigation).route(share))
            assertEquals(MainDestination.STORY, navigation.navigationState.state.value.currentDestination)
        }
        awaitKeyboard(visible = false)
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) {
            navigation.navigationState.state.value.currentDestination == MainDestination.EDITOR
        }
        compose.onNodeWithText("Discard comment?").assertDoesNotExist()
        compose.onNodeWithTag(COMMENT).assertIsNotFocused()
        assertField(COMMENT, draft, TextRange(5, 9))
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitDiscardDialog()
        compose.onNodeWithText("Cancel").performClick()
        discardEditor()
    }

    @Test
    fun canceledBackIsNotReplayedAfterRecreation() {
        openEditor(EditorType.COMMENT_REPLY)
        val draft = "Draft to keep"
        compose.onNodeWithTag(COMMENT).performTextReplacement(draft)
        compose.onNodeWithTag(COMMENT).performClick()
        awaitKeyboard(visible = true)
        dismissKeyboardThroughActivity()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        awaitDiscardDialog()
        compose.onNodeWithText("Cancel").performClick()
        backgroundAndRecreate()
        compose.onNodeWithText("Discard comment?").assertDoesNotExist()
        assertFieldText(COMMENT, draft)
        discardEditor()
    }

    private fun swipeBack() {
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val (width, gestureY) = compose.runOnIdle {
            val view = compose.activity.window.decorView
            val imeBottom = ViewCompat.getRootWindowInsets(view)
                ?.getInsets(WindowInsetsCompat.Type.ime())?.bottom ?: 0
            // Start on the app surface. Keyboard touch/gesture exclusions must not turn a
            // system Back swipe into keyboard input as its height changes between fields.
            view.width to (view.height - imeBottom) * 0.5f
        }
        val downTime = SystemClock.uptimeMillis()
        for (step in 0..20) {
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                20 -> MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action,
                1f + width * 0.45f * step / 20, gestureY, 0,
            ).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
            try {
                assertTrue("System back gesture must be injected", automation.injectInputEvent(event, true))
            } finally {
                event.recycle()
            }
            SystemClock.sleep(16)
        }
        compose.waitForIdle()
    }

    @Test
    fun incompletePostCannotCloseWithoutAnExplicitDiscard() {
        val cases = listOf(
            "compose_editor_text" to "Body without a title",
            "compose_editor_title" to "Title without a URL or body",
            "compose_editor_url" to "https://example.com/unfinished",
            "compose_editor_title" to "x".repeat(81),
        )
        for ((tag, draft) in cases) {
            openEditor(EditorType.POST)
            compose.onNodeWithTag(tag).performTextReplacement(draft)
            compose.onNodeWithContentDescription("Close").performClick()
            awaitDiscardDialog()
            compose.onNodeWithText("Cancel", substring = false).performClick()
            assertFieldText(tag, draft)
            // System Back uses the same dirty-draft guard as the close button.
            compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
            awaitDiscardDialog()
            compose.onNodeWithText("Cancel", substring = false).performClick()
            assertFieldText(tag, draft)
            discardEditor()
        }
    }

    @Test
    fun ordinaryReplyRestoresTextAndSelectionAndDeletesFileOnDiscard() {
        val originalFiles = draftFiles()
        openEditor(EditorType.COMMENT_REPLY)
        val text = "A normal reply with a useful point."
        val selection = TextRange(2, 14)
        compose.onNodeWithTag(COMMENT).performTextReplacement(text)
        compose.onNodeWithTag(COMMENT).performTextInputSelection(selection)
        assertField(COMMENT, text, selection)

        assertSmallSavedState()
        backgroundAndRecreate()

        compose.waitUntil(10_000) { compose.onAllNodesWithTag(COMMENT).fetchSemanticsNodes().isNotEmpty() }
        assertField(COMMENT, text, selection)
        compose.waitUntil(10_000) { (draftFiles() - originalFiles).size == 1 }
        discardEditor()
        compose.waitUntil(10_000) { draftFiles() == originalFiles }
        openEditor(EditorType.COMMENT_REPLY)
        assertFieldText(COMMENT, "")
    }

    @Test
    fun formattingCanBeUndoneAndRedoneWithTheKeyboard() {
        openEditor(EditorType.COMMENT_REPLY)
        val text = "A useful reply"
        val field = compose.onNodeWithTag(COMMENT)
        field.performTextReplacement(text)
        field.performTextInputSelection(TextRange(2, 8))
        compose.onNodeWithContentDescription("Italic").performClick()
        assertFieldText(COMMENT, "A *useful* reply")
        field.performKeyInput {
            keyDown(Key.CtrlLeft)
            pressKey(Key.Z)
            keyUp(Key.CtrlLeft)
        }
        assertField(COMMENT, text, TextRange(2, 8))
        field.performKeyInput {
            keyDown(Key.CtrlLeft)
            keyDown(Key.ShiftLeft)
            pressKey(Key.Z)
            keyUp(Key.ShiftLeft)
            keyUp(Key.CtrlLeft)
        }
        assertFieldText(COMMENT, "A *useful* reply")
        discardEditor()
    }

    @Test
    fun largeReplyRestoresInFullAfterBackgroundingAndRecreationAndCleansUpOnDiscard() {
        val originalFiles = draftFiles()
        openEditor(EditorType.COMMENT_REPLY)
        val text = "Draft recovery ø🙂 with line breaks.\n".repeat(20_000)
        val selection = TextRange(450_000, 450_012)
        compose.onNodeWithTag(COMMENT).performTextReplacement(text)
        compose.onNodeWithTag(COMMENT).performTextInputSelection(selection)
        assertField(COMMENT, text, selection)

        assertSmallSavedState()
        compose.waitUntil(10_000) { (draftFiles() - originalFiles).size == 1 }
        backgroundAndRecreate()

        assertField(COMMENT, text, selection)
        compose.waitUntil(10_000) { (draftFiles() - originalFiles).size == 1 }
        discardEditor()
        compose.waitUntil(10_000) { draftFiles() == originalFiles }
    }

    @Test
    fun postFieldsRestoreIndependentlyWithLargeBody() {
        val originalFiles = draftFiles()
        openEditor(EditorType.POST)
        val title = "Ask HN: draft restoration"
        val url = "https://example.com/draft"
        val text = "Long post body ø🙂.\n".repeat(35_000)
        compose.onNodeWithTag("compose_editor_title").performTextReplacement(title)
        compose.onNodeWithTag("compose_editor_url").performTextReplacement(url)
        compose.onNodeWithTag("compose_editor_text").performTextReplacement(text)

        assertSmallSavedState()
        backgroundAndRecreate()

        assertFieldText("compose_editor_title", title)
        assertFieldText("compose_editor_url", url)
        assertFieldText("compose_editor_text", text)
        compose.waitUntil(10_000) { (draftFiles() - originalFiles).size == 1 }
        discardEditor()
        compose.waitUntil(10_000) { draftFiles() == originalFiles }
    }

    @Test
    fun widgetAndExternalLinkOfferResumeWithSelectionAndBackProtection() {
        for (intent in listOf(
            widgetStoriesIntent(compose.activity),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://news.ycombinator.com/item?id=47938184")),
        )) {
            openEditor(EditorType.COMMENT_REPLY)
            val draft = "Keep this draft through an interruption."
            compose.onNodeWithTag(COMMENT).performTextReplacement(draft)
            compose.onNodeWithTag(COMMENT).performTextInputSelection(TextRange(5, 9))
            assertField(COMMENT, draft, TextRange(5, 9))
            compose.runOnIdle {
                assertTrue(MainLaunchIntentRouter(compose.activity.navigationController).route(intent))
            }
            compose.waitUntil(10_000) {
                compose.onAllNodesWithText("Resume").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Draft saved").assertExists()
            compose.onNodeWithText("Resume").performClick()
            awaitEditor()
            assertField(COMMENT, draft, TextRange(5, 9))
            discardEditor()
        }
    }

    @Test
    fun widgetRowReturnsToThePostWithAllFieldsAndSelectionsIntact() {
        openEditor(EditorType.POST)
        val fields = listOf(
            Triple("compose_editor_title", "Ask HN: draft", TextRange(4)),
            Triple("compose_editor_url", "https://example.com", TextRange(8, 15)),
            Triple("compose_editor_text", "Keep all three fields", TextRange(5, 8)),
        )
        for ((tag, text, range) in fields) {
            compose.onNodeWithTag(tag).performTextReplacement(text)
            compose.onNodeWithTag(tag).performTextInputSelection(range)
        }
        val navigation = compose.activity.navigationController
        compose.runOnIdle {
            val row = widgetStoryIntent(compose.activity, StoryDestination(storyId = 47938184))
            assertTrue(MainLaunchIntentRouter(navigation).route(row))
            assertEquals(MainDestination.STORY, navigation.navigationState.state.value.currentDestination)
        }
        awaitKeyboard(visible = false)
        compose.onNodeWithText("Draft saved").assertDoesNotExist()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) {
            navigation.navigationState.state.value.currentDestination == MainDestination.EDITOR
        }
        awaitEditor()
        for ((tag, text, range) in fields) assertField(tag, text, range)
        discardEditor()
    }

    @Test
    fun signedOutSubmissionFailsLocallyAndPreservesReplyOnReopen() {
        openEditor(EditorType.COMMENT_REPLY)
        val navigation = compose.activity.navigationController
        val accounts = navigation.scene.app.platform.accounts
        assumeTrue(accounts.accountState.value == HackerNewsAccountState.LoggedOut)
        val text = "Unsent reply"
        compose.onNodeWithTag(COMMENT).performTextReplacement(text)
        compose.onNodeWithTag("compose_editor_submit").performClick()
        compose.waitUntil(10_000) { navigation.navigationState.state.value.failureRequest != null }
        compose.runOnIdle { navigation.dismissFailureDetailDialog() }
        closeTestEditor()
        openEditor(EditorType.COMMENT_REPLY)
        assertFieldText(COMMENT, text)
        discardEditor()
    }

    @Test
    fun differentParentsAndEditorTypesRestoreIndependentlyAfterLeavingAndClearing() {
        val originalFiles = draftFiles()
        val cases = listOf(
            Triple(EditorType.COMMENT_REPLY, firstParentId, "First reply"),
            Triple(EditorType.COMMENT_REPLY, firstParentId + 1, "Second reply"),
            Triple(EditorType.TOP_LEVEL_COMMENT, firstParentId, "Top-level comment"),
        )
        for ((type, id, text) in cases) {
            openEditor(type, id)
            assertFieldText(COMMENT, "")
            compose.onNodeWithTag(COMMENT).performTextReplacement(text)
            closeTestEditor()
        }
        compose.waitUntil(10_000) { (draftFiles() - originalFiles).size == cases.size }
        for ((type, id, text) in cases.reversed()) {
            openEditor(type, id)
            assertFieldText(COMMENT, text)
            compose.onNodeWithTag(COMMENT).performTextReplacement("")
            closeTestEditor()
            openEditor(type, id)
            assertFieldText(COMMENT, "")
            closeTestEditor()
        }
        compose.waitUntil(10_000) { draftFiles() == originalFiles }
    }

    private fun openEditor(type: EditorType, itemId: Int = firstParentId) {
        compose.runOnIdle {
            compose.activity.navigationController.apply {
                closeWelcome()
                dismissChangelogDialog()
                openEditor(EditorDestination(type = type, itemId = itemId, parentText = "Parent comment", postTitle = "Draft test"))
            }
        }
        awaitEditor()
    }

    private fun awaitEditor() {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().size == 1
        }
        compose.waitForIdle()
    }

    private fun assertSmallSavedState() {
        val state = Bundle()
        compose.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(compose.activity, state)
        }
        val parcel = Parcel.obtain()
        try {
            parcel.writeBundle(state)
            Log.i("EditorDraftTest", "Complete activity saved-state bytes: ${parcel.dataSize()}")
            assertTrue("Saved state should stay comfortably below Binder's limit", parcel.dataSize() < 256 * 1024)
        } finally {
            parcel.recycle()
        }
    }

    private fun backgroundAndRecreate() {
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.activityRule.scenario.recreate()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun assertField(tag: String, text: String, selection: TextRange) {
        assertFieldText(tag, text)
        assertEquals(selection, compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange])
    }

    private fun assertFieldText(tag: String, text: String) {
        // OutlinedTextField also exposes its label/counter as Text; compare only the editable value.
        val actual = compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.EditableText].text
        assertTrue("Full draft must match: expected ${text.length} characters, restored ${actual.length}", text == actual)
    }

    private fun discardEditor() {
        compose.onNodeWithContentDescription("Close").performClick()
        awaitDiscardDialog()
        compose.onNodeWithText("Discard", substring = false).performClick()
        compose.waitUntil(10_000) {
            compose.onAllNodesWithTag("compose_editor_container").fetchSemanticsNodes().isEmpty()
        }
    }

    private fun awaitDiscardDialog() {
        // The native IME animation runs outside Compose's test clock. The dialog deliberately
        // waits for it to finish before taking window focus.
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Discard", substring = false).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun draftFiles(): Set<String> = File(
        InstrumentationRegistry.getInstrumentation().targetContext.noBackupFilesDir,
        "editor-drafts",
    ).walkTopDown().filter { it.isFile && it.extension == "draft" }.map { it.absolutePath }.toSet()

    private companion object {
        const val COMMENT = "compose_editor_comment"
    }
}
