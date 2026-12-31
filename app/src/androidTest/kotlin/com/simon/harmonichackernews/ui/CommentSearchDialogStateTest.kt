package com.simon.harmonichackernews.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.settings.DisplayStyle
import com.simon.harmonichackernews.ui.comments.CommentResults
import com.simon.harmonichackernews.ui.comments.CommentResultsDialog
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.HarmonicThemeCatalog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CommentSearchDialogStateTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun aRestoredSearchDraftRepopulatesARecreatedResultStoreWithoutLosingEnteredText() {
        val query = mutableStateOf("")
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            TestSearchDialog(query.value) { query.value = it }
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("Keep this comment search")
        compose.onNode(hasSetTextAction()).performTextInputSelection(TextRange(5, 9))
        compose.runOnIdle { query.value = "" }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("Keep this comment search")),
        )
        compose.onNode(hasSetTextAction()).assert(
            SemanticsMatcher.expectValue(SemanticsProperties.TextSelectionRange, TextRange(5, 9)),
        )
        compose.runOnIdle { assertEquals("Keep this comment search", query.value) }
    }

    @Test
    fun revertingAnEditPublishesTheDraftWhileSearchResultsAreStillPending() {
        val edits = mutableListOf<String>()
        compose.setContent { TestSearchDialog("reader") { edits.add(it) } }
        val field = compose.onNode(hasSetTextAction())
        field.performTextReplacement("reader mode")
        compose.runOnIdle { assertEquals(listOf("reader mode"), edits) }
        field.performTextReplacement("reader")
        compose.runOnIdle { assertEquals(listOf("reader mode", "reader"), edits) }
    }

    @Composable
    private fun TestSearchDialog(query: String, onQueryChanged: (String) -> Unit) {
        val palette = HarmonicThemeCatalog.resolve("light", false)
        HarmonicTheme(palette.colorScheme, palette.dark) {
            CommentResultsDialog(
                results = CommentResults.Search(query, emptyList(), false, onQueryChanged),
                settings = settings, storyAuthor = null, accountUser = null,
                maxDialogHeight = 800.dp,
                onDismiss = {}, onCommentSelected = {}, onOpenLink = {},
                onLinkLongClick = { _, _, _, _ -> },
                onReferenceLongClick = { _, _, _, _ -> },
            )
        }
    }

    private val settings = CommentDisplaySettings(
        collapseParent = false, showFavicons = false, showHeaderPreviewImage = false,
        tintHeader = false, showUpButton = false, paletteTintMode = "default",
        preferredTextSize = 14f, commentDepthIndicatorMode = "threads", showNavigationBar = false,
        font = "default", showInvert = false, showTopLevelDepthIndicator = false, theme = null,
        isTablet = false, faviconProvider = "default", swapLongPressTap = false,
        displayStyle = DisplayStyle.RAISED, showDividers = false,
        highlightCommentMeta = false, collectReferenceLinks = false, hasAccountDetails = false,
        canProvideSummary = false, showAdditionalSummaryInfo = false, enableSummaryBoldFormatting = true,
    )
}
