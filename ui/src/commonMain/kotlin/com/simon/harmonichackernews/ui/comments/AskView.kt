@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package com.simon.harmonichackernews.ui.comments

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.clipToBounds
import com.simon.harmonichackernews.ui.common.statusBarScrollToTop
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.launch
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.summary.AskConversation
import com.simon.harmonichackernews.summary.AskSource
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.HarmonicTopAppBar
import com.simon.harmonichackernews.ui.content.UserAvatar
import com.simon.harmonichackernews.ui.content.htmlAnnotatedString
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.settings.SettingsSection
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.painterResource

@Composable
internal fun AskSurface(
    controller: CommentsScreenController,
    subject: AskSource,
    origin: Rect,
    progress: () -> Float,
    source: GraphicsLayer,
    settings: CommentDisplaySettings,
    color: Color,
    onOpenLink: (String) -> Unit,
) {
    val dependencies = LocalHarmonicUiDependencies.current
    val comment = (subject as? AskSource.Comment)?.comment
    val post = subject as? AskSource.Post
    val isDiscussion = subject is AskSource.Discussion
    val summary = if (isDiscussion) controller.discussionSummary else null
    val canAskDiscussion = !isDiscussion || (controller.canSummarizeDiscussion &&
        summary?.running == false && summary.error == null && summary.text.isNotBlank())
    val summaryText = post?.summary ?: summary?.text
    val sourceKey = comment?.id ?: subject.story.id
    val baseUrl = if (post != null) subject.story.url else "https://news.ycombinator.com/item?id=$sourceKey"
    val scope = rememberCoroutineScope()
    val discussion = remember(subject) {
        AskConversation(
            scope, dependencies.network.hackerNewsApi,
            dependencies.network.summaryUseCase, dependencies.aiSummarySettings,
            dependencies.localSummaryEngine, subject,
            mockAnswers = { dependencies.userSettings.debug.mockAiAnswers },
            builtInModelSelected = { dependencies.localModels?.selectedModel?.systemManaged == true },
            discussionContext = { controller.discussionSummary },
        )
    }
    val state = discussion.state.collectAsState().value
    val fullyOpened by remember(progress) { computedStateOf { progress() == 1f } }
    val suggestionsVisible by remember(progress) { computedStateOf { progress() >= 0.65f } }
    var draft by remember(subject) { mutableStateOf("") }
    var expanded by remember(subject) { mutableStateOf(false) }
    val scroll = rememberLazyListState()
    val turnKeyStore = remember(subject) { AskTurnKeys() }
    val turnKeys = remember(turnKeyStore, state.turns.size) { turnKeyStore.forCount(state.turns.size) }
    val keyboard = LocalSoftwareKeyboardController.current
    val typography = rememberContentTypography(settings.font, commentTextSize = settings.preferredTextSize)
    val questions = remember(subject) { AskConversation.suggestedQuestions(subject) }
    val remainingQuestions = remember(questions, state.suggestedQuestions, state.turns) {
        remainingDiscussionQuestions(questions + state.suggestedQuestions, state.turns.map { it.question })
    }
    val revealedTurns = remember(subject) { mutableSetOf<Int>() }
    val resetAlpha = remember(subject) { Animatable(1f) }
    val density = LocalDensity.current
    var confirmClear by remember(subject) { mutableStateOf(false) }
    var resetting by remember(subject) { mutableStateOf(false) }
    var questionMorph by remember(subject) { mutableStateOf<AskQuestionMorph?>(null) }
    var followOutput by remember(subject) { mutableStateOf(true) }
    // A short drag away from the end is enough to pause following. While pinned,
    // layout changes from streaming, wrapping or the keyboard keep the latest output visible.
    LaunchedEffect(scroll, discussion) {
        snapshotFlow { Triple(scroll.layoutInfo, scroll.isScrollInProgress,
            followOutput && questionMorph?.inFlight != true) }
            .collect { (layout, scrolling, follow) ->
                if (scrolling) {
                    followOutput = !scroll.canScrollForward
                } else if (follow && discussion.state.value.turns.isNotEmpty() &&
                    layout.totalItemsCount > 0 && scroll.canScrollForward
                ) {
                    // Layout info can be published during measurement. Queue the next measure
                    // instead of forcing a nested layout through scrollToItem.
                    scroll.requestScrollToItem(layout.totalItemsCount - 1)
                }
            }
    }
    SideEffect(state.turns.size) { followOutput = true }
    LaunchedEffect(controller.askOpen) {
        if (!controller.askOpen) keyboard?.hide()
    }
    LaunchedEffect(controller.askOpen, state.turns.isEmpty()) {
        if (controller.askOpen && state.turns.isEmpty()) discussion.generateSuggestedQuestions()
        else discussion.cancelSuggestedQuestions()
    }
    fun reset() {
        if (resetting) return
        resetting = true
        discussion.stop()
        keyboard?.hide()
        scope.launch {
            try {
                resetAlpha.animateTo(0f, tween(140))
                discussion.reset()
                questionMorph = null
                revealedTurns.clear()
                draft = ""
                followOutput = true
                scroll.scrollToItem(0)
                withFrameNanos { }
                resetAlpha.animateTo(1f, tween(220, easing = AskEasing))
            } finally {
                resetting = false
                resetAlpha.snapTo(1f)
            }
        }
    }
    if (confirmClear && state.contextLimitReached) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Reset this discussion?") },
            text = { Text("This will clear the questions, answers and draft here. You can keep asking about the same source.") },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; reset() }) {
                    Text("Reset discussion", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
    fun send() {
        if (draft.isBlank() || state.running || resetting || !canAskDiscussion) return
        discussion.ask(draft)
        draft = ""
        keyboard?.hide()
    }
    fun sendSuggestion(question: String) {
        if (state.running || resetting || !canAskDiscussion) return
        val morph = AskQuestionMorph(question, state.turns.size, remainingQuestions)
        questionMorph = morph
        keyboard?.hide()
        discussion.ask(question)
        scope.launch {
            try {
                morph.animate()
                // A fast reply can fill the viewport before the shared element settles.
                // Catch up smoothly afterwards instead of snapping its destination mid-morph.
                if (followOutput && !scroll.isScrollInProgress && scroll.canScrollForward) {
                    scroll.animateScrollToItem((scroll.layoutInfo.totalItemsCount - 1).coerceAtLeast(0))
                }
            } finally {
                morph.inFlight = false
            }
        }
    }

    AskContainer(origin, progress, color, source, sourceCornerRadius = if (summaryText != null) 14.dp else 28.dp,
        summarySource = summaryText != null) {
        SharedTransitionLayout {
            val sharedQuestions = this
            AskLayout(
                header = {
                    HarmonicTopAppBar(
                        title = when {
                            isDiscussion -> "Discussion"
                            post != null -> "Ask about this post"
                            else -> "Ask about this comment"
                        },
                        onBack = controller::closeAsk,
                        navigationContentDescription = when {
                            isDiscussion -> "Back to comments"
                            post != null -> "Back to summary"
                            else -> "Back to comment"
                        },
                        toolbarHeight = 64.dp * density.fontScale.coerceAtLeast(1f),
                        navigationContainerColor = lerp(color, MaterialTheme.colorScheme.onSurface, 0.06f),
                    )
                },
                composer = { modifier ->
                    Column(modifier.fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = state.omittedTurns > 0,
                            enter = expandVertically(tween(210), expandFrom = Alignment.Bottom) +
                                fadeIn(tween(135, delayMillis = 50)),
                            exit = shrinkVertically(tween(155), shrinkTowards = Alignment.Bottom) +
                                fadeOut(tween(85)),
                        ) {
                            var lastCount by remember { mutableStateOf(state.omittedTurns) }
                            if (state.omittedTurns > 0) SideEffect { lastCount = state.omittedTurns }
                            val dropped = state.omittedTurns.takeIf { it > 0 } ?: lastCount
                            val label = if (dropped == 1) "The first exchange is" else "The first $dropped exchanges are"
                            Row(
                                Modifier.padding(horizontal = 22.dp, vertical = 3.dp)
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(12.dp))
                                    .padding(vertical = 9.dp, horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val tint = MaterialTheme.colorScheme.onSurfaceVariant
                                Icon(painterResource(Res.drawable.ic_info), null, Modifier.size(18.dp), tint)
                                Text("$label outside the AI’s context. Repeat any details you need.",
                                    color = tint, fontSize = 13.sp, lineHeight = 18.sp)
                            }
                        }
                        AskComposer(
                            draft = draft,
                            onDraftChanged = { draft = it },
                            hasTurns = state.turns.isNotEmpty(),
                            running = state.running,
                            enabled = !resetting && canAskDiscussion,
                            onSend = ::send,
                            onStop = discussion::stop,
                            surfaceColor = color,
                            // Include the settling animation after cancellation, not just gesture progress.
                            showCursor = controller.askOpen && controller.askBackProgress == 0f && fullyOpened,
                            modifier = Modifier,
                        )
                    }
                },
            ) { bottomSpacer ->
                LazyColumn(
                    Modifier.fillMaxSize()
                        .testTag("ask-transcript")
                        .statusBarScrollToTop(enabled = controller.askOpen, priority = 1) {
                            followOutput = false
                            scroll.animateScrollToItem(0)
                        }.graphicsLayer {
                        alpha = resetAlpha.value
                        translationY = (1f - resetAlpha.value) * 8.dp.toPx()
                    },
                    state = scroll,
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    item(key = "subject", contentType = "ask-subject") {
                        Column {
                            val linkColor = MaterialTheme.colorScheme.primary
                            val body = remember(comment?.expandedAnchorText, linkColor, onOpenLink) {
                                htmlAnnotatedString(comment?.expandedAnchorText.orEmpty(), linkColor,
                                    LinkInteractionListener { link -> (link as? LinkAnnotation.Url)?.url?.let(onOpenLink) })
                            }
                            val caretRotation by animateFloatAsState(
                                if (expanded) 180f else 0f,
                                tween(260, easing = AskEasing), label = "Comment caret",
                            )
                            Column(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                                    .clickable(role = Role.Button, onClickLabel = if (summaryText != null) "Toggle summary preview" else "Toggle comment preview") {
                                        followOutput = false
                                        expanded = !expanded
                                    }
                                    .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                                    .padding(12.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (settings.userAvatarsEnabled && !comment?.by.isNullOrBlank()) {
                                        UserAvatar(author = comment.by!!, options = settings.userAvatarOptions,
                                            modifier = Modifier.size(22.dp))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    if (summaryText != null) {
                                        Icon(painterResource(Res.drawable.ic_auto_awesome), null, Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary)
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text(if (isDiscussion) "Discussion summary" else if (post != null) "AI summary" else comment?.by ?: "Unknown user", Modifier.weight(1f),
                                        color = MaterialTheme.colorScheme.primary, fontFamily = typography.family,
                                        fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Icon(painterResource(Res.drawable.ic_keyboard_arrow_down), null,
                                        Modifier.size(20.dp).graphicsLayer { rotationZ = caretRotation },
                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
                                }
                                Spacer(Modifier.height(if (summaryText == null) 2.dp else 6.dp))
                                if (summaryText != null) {
                                    Text(subject.story.title.orEmpty(), fontFamily = typography.family,
                                        fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(6.dp))
                                    AskPreviewText(expanded, lineHeight = 18.sp) { maxLines ->
                                        SummaryMarkdownText(
                                            markdown = summaryText,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                            linkColor = linkColor, fontFamily = typography.family,
                                            fontSize = 13.sp, lineHeight = 18.sp, onOpenLink = onOpenLink,
                                            baseUrl = baseUrl, maxLines = maxLines,
                                            overflow = TextOverflow.Ellipsis,
                                            enableBoldFormatting = true,
                                        )
                                    }
                                } else {
                                    AskPreviewText(expanded, lineHeight = 18.sp) { maxLines ->
                                        Text(body, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                            fontFamily = typography.family, fontSize = 13.sp, lineHeight = 18.sp,
                                            maxLines = maxLines, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                            if (post != null) {
                                val notice = when {
                                    post.articleText.isNullOrBlank() -> "Summary only · Article text unavailable"
                                    state.articleIncluded == false -> "Summary only · Article too long for this model"
                                    state.articleShortened -> "Article excerpt and summary"
                                    else -> "Article and summary"
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp, start = 4.dp, end = 4.dp),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    Icon(painterResource(Res.drawable.ic_info), null, Modifier.size(17.dp), tint)
                                    AnimatedContent(
                                        targetState = notice,
                                        transitionSpec = {
                                            (fadeIn(tween(125, 65)) togetherWith fadeOut(tween(85)))
                                                .using(SizeTransform { _, _ -> tween(185) })
                                        },
                                        label = "Article scope",
                                    ) { scope ->
                                        Text(scope, color = tint, fontSize = 13.sp, lineHeight = 18.sp)
                                    }
                                }
                            }
                            AnimatedVisibility(
                                visible = state.turns.isEmpty() && canAskDiscussion,
                                exit = fadeOut(tween(120)) + shrinkVertically(tween(240, easing = AskEasing)),
                            ) {
                                val questionVisibility = this
                                var fixedQuestionsRevealed by remember { mutableStateOf(false) }
                                val show = suggestionsVisible && controller.askOpen
                                // Include the gap in the shrinking content. An outer spacedBy gap
                                // disappears in one frame when AnimatedVisibility removes its child.
                                Column(Modifier.padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!isDiscussion) Text("What would you like to understand?",
                                        modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        style = MaterialTheme.typography.titleMedium)
                                    questions.forEachIndexed { index, question ->
                                        DiscussionQuestionButton(
                                            question = question,
                                            show = show,
                                            index = index,
                                            enabled = !resetting,
                                            fontFamily = typography.family,
                                            shared = sharedQuestions,
                                            visibility = questionVisibility,
                                            morph = questionMorph?.takeIf { it.question == question },
                                            backdrop = color,
                                            onClick = { sendSuggestion(question) },
                                            onRevealed = { if (index == questions.lastIndex) fixedQuestionsRevealed = true },
                                        )
                                    }
                                    // The completion callback uses the animation clock, including system motion
                                    // scaling, so even an immediate model response waits for the fixed questions.
                                    AnimatedVisibility(
                                        visible = fixedQuestionsRevealed &&
                                            (state.loadingSuggestions || state.suggestedQuestions.isNotEmpty()),
                                        enter = fadeIn(tween(220)) + expandVertically(tween(300, easing = AskEasing)),
                                        exit = fadeOut(tween(150)) + shrinkVertically(tween(220)),
                                    ) {
                                        AnimatedContent(
                                            targetState = state.suggestedQuestions,
                                            transitionSpec = {
                                                (fadeIn(tween(145, 55)) togetherWith fadeOut(tween(75)))
                                                    .using(SizeTransform { _, _ -> tween(215) })
                                            },
                                            modifier = Modifier.fillMaxWidth().clipToBounds(),
                                            label = "Generated suggestions",
                                        ) { items ->
                                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                if (items.isEmpty()) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        HarmonicLoadingIndicator(modifier = Modifier.size(18.dp))
                                                        Text("Finding more questions…", fontSize = 13.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                    }
                                                } else {
                                                    items.forEachIndexed { index, question ->
                                                        key(question) {
                                                            DiscussionQuestionButton(
                                                                question = question,
                                                                show = show,
                                                                index = index,
                                                                enabled = !resetting,
                                                                fontFamily = typography.family,
                                                                generated = true,
                                                                quickReveal = true,
                                                                shared = sharedQuestions,
                                                                visibility = questionVisibility,
                                                                morph = questionMorph?.takeIf { it.question == question },
                                                                backdrop = color,
                                                                onClick = { sendSuggestion(question) },
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(
                        state.turns,
                        key = { index, _ -> turnKeys[index] },
                        contentType = { _, _ -> "ask-turn" },
                    ) { index, turn ->
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            var entered by remember { mutableStateOf(index in revealedTurns) }
                            if (!entered) SideEffect {
                                revealedTurns.add(index)
                                entered = true
                            }
                            AnimatedVisibility(
                                entered,
                                enter = if (questionMorph?.turnIndex == index) EnterTransition.None else fadeIn(tween(180)) +
                                    expandVertically(tween(260, easing = AskEasing), Alignment.Top) +
                                    slideInVertically(tween(260, easing = AskEasing)) { it / 4 },
                            ) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End,
                                    verticalAlignment = Alignment.Top) {
                                    val morph = questionMorph?.takeIf { it.turnIndex == index }
                                    val bubbleVisibility = this@AnimatedVisibility
                                    Box(Modifier.weight(1f, fill = false)
                                        .then(if (morph != null) Modifier.askQuestionBounds(sharedQuestions, bubbleVisibility,
                                            turn.question, incoming = true, morph = morph, backdrop = color)
                                            else Modifier.askQuestionSurface(null, sent = true, backdrop = color))
                                        .testTag("ask-sent-question-$index")
                                        .padding(horizontal = 14.dp, vertical = 10.dp)) {
                                        AskQuestionText(turn.question, morph, sent = true, typography.family,
                                            typography.commentTextSize.sp, (typography.commentTextSize + 2f).sp,
                                            Modifier.then(if (morph != null) Modifier.askQuestionBounds(sharedQuestions,
                                                bubbleVisibility, turn.question, text = true, incoming = true) else Modifier))
                                    }
                                }
                            }
                            // An empty answer must not reserve a text line or an extra item gap.
                            // Once text arrives, retain the renderer through streaming and completion.
                            if (turn.answer.isNotBlank()) {
                                SelectionContainer {
                                    SummaryMarkdownText(
                                        markdown = turn.answer,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        linkColor = MaterialTheme.colorScheme.primary,
                                        fontFamily = typography.family,
                                        fontSize = typography.commentTextSize.sp,
                                        lineHeight = (typography.commentTextSize + 2f).sp,
                                        enableBoldFormatting = true,
                                        onOpenLink = onOpenLink,
                                        baseUrl = baseUrl,
                                        animateStreamingText = state.running && index == state.turns.lastIndex,
                                        animationContentKey = sourceKey to index,
                                    )
                                }
                            }
                            if (turn.truncated) {
                                TruncatedResponseNotice()
                            }
                        }
                    }
                    item(key = "status", contentType = "ask-status") {
                        Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                            val thinking = state.running && state.turns.lastOrNull()?.answer.isNullOrBlank()
                            val errorCard = state.error?.let {
                                discussionErrorPresentation(it, state.contextLimitReached, state.inputTooLarge)
                            }
                            AnimatedContent(
                                targetState = thinking to errorCard,
                                transitionSpec = {
                                    if (initialState.second == null && targetState.second == null) {
                                        (EnterTransition.None togetherWith ExitTransition.None).using(null)
                                    } else {
                                        (fadeIn(tween(145, 60)) togetherWith fadeOut(tween(85)))
                                            .using(SizeTransform { _, _ -> tween(210) })
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                label = "Ask recovery",
                            ) { (showThinking, presentation) ->
                                if (showThinking) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        HarmonicLoadingIndicator(modifier = Modifier.size(18.dp))
                                        Text("Thinking…", Modifier.padding(start = 10.dp),
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                            fontSize = 13.sp)
                                    }
                                }
                                if (presentation != null) {
                                    AskErrorCard(
                                        presentation = presentation,
                                        enabled = !resetting && !state.running && presentation == errorCard,
                                        onAction = {
                                            when (presentation.action) {
                                                DiscussionErrorAction.OpenSettings -> {
                                                    keyboard?.hide()
                                                    dependencies.navigation.openSettings(SettingsSection.AiSummary.route)
                                                }
                                                DiscussionErrorAction.Reset -> confirmClear = true
                                                DiscussionErrorAction.Retry -> discussion.retry()
                                            }
                                        },
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = state.turns.isNotEmpty() && !state.running &&
                                    state.error == null &&
                                    questionMorph?.inFlight != true && remainingQuestions.isNotEmpty(),
                                enter = fadeIn(tween(180)) + expandVertically(tween(240, easing = AskEasing)),
                                exit = fadeOut(tween(120)) + shrinkVertically(tween(180)),
                            ) {
                                val questionVisibility = this
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    // Retain the expanded list until its exit transition completes.
                                    var expandedQuestions by remember { mutableStateOf(false) }
                                    val outgoing = questionMorph?.takeIf { state.running || it.inFlight }?.outgoingQuestions ?: remainingQuestions
                                    val chevron = animateFloatAsState(
                                        if (expandedQuestions) 180f else 0f, tween(210), label = "Questions chevron"
                                    )
                                    @Composable
                                    fun FollowUp(index: Int, question: String) {
                                        key(question) {
                                            DiscussionQuestionButton(
                                                question = question,
                                                show = suggestionsVisible && controller.askOpen,
                                                index = index,
                                                quickReveal = index > 0,
                                                enabled = !resetting && !state.running && (index == 0 || expandedQuestions),
                                                fontFamily = typography.family,
                                                generated = question !in questions,
                                                shared = sharedQuestions,
                                                visibility = questionVisibility,
                                                morph = questionMorph?.takeIf { it.question == question },
                                                backdrop = color,
                                                onClick = { sendSuggestion(question) },
                                            )
                                        }
                                    }
                                    Column {
                                        outgoing.firstOrNull()?.let { FollowUp(0, it) }
                                        AnimatedVisibility(
                                            visible = expandedQuestions,
                                            enter = expandVertically(tween(235), expandFrom = Alignment.Top) + fadeIn(tween(150, 48)),
                                            exit = shrinkVertically(tween(195), shrinkTowards = Alignment.Top) + fadeOut(tween(100)),
                                        ) {
                                            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                outgoing.drop(1).forEachIndexed { index, question -> FollowUp(index + 1, question) }
                                            }
                                        }
                                    }
                                    if (outgoing.size > 1) {
                                        Row(
                                            Modifier.fillMaxWidth()
                                                .testTag("ask-more-questions")
                                                .clip(RoundedCornerShape(14.dp))
                                                .clickable(
                                                    enabled = !state.running && !resetting, role = Role.Button,
                                                    onClickLabel = if (expandedQuestions) "Hide questions" else "Show questions",
                                                ) { expandedQuestions = !expandedQuestions }
                                                .semantics { stateDescription = if (expandedQuestions) "Expanded" else "Collapsed" }
                                                .heightIn(min = 48.dp).padding(horizontal = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                if (expandedQuestions) "Show fewer" else if (outgoing.size == 2) "1 more question" else "${outgoing.size - 1} more questions",
                                                Modifier.weight(1f), color = MaterialTheme.colorScheme.primary,
                                                style = MaterialTheme.typography.titleSmall,
                                            )
                                            Icon(
                                                painterResource(Res.drawable.ic_keyboard_arrow_down), contentDescription = null,
                                                modifier = Modifier.size(20.dp).graphicsLayer { rotationZ = chevron.value },
                                                tint = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    item(key = "end", contentType = "ask-end") {
                        Spacer(Modifier.height(4.dp))
                        Spacer(bottomSpacer.fillMaxWidth())
                    }
                }
            }
        }
    }
}


@Composable
private fun DiscussionQuestionButton(
    question: String,
    show: Boolean,
    index: Int,
    enabled: Boolean,
    fontFamily: androidx.compose.ui.text.font.FontFamily,
    shared: SharedTransitionScope,
    visibility: AnimatedVisibilityScope,
    morph: AskQuestionMorph?,
    backdrop: Color,
    onClick: () -> Unit,
    generated: Boolean = false,
    onRevealed: () -> Unit = {},
    quickReveal: Boolean = false,
) {
    val entrance = remember(question) { Animatable(if (quickReveal) 1f else 0f) }
    val currentOnRevealed by rememberUpdatedState(onRevealed)
    LaunchedEffect(show) {
        if (show) {
            if (entrance.value < 1f) {
                delay(index * 160L)
                entrance.animateTo(1f, tween(420, easing = AskEasing))
            }
            currentOnRevealed()
        }
    }
    val offset = with(LocalDensity.current) { 12.dp.toPx() }
    val entranceEnabled by remember(entrance) { computedStateOf { entrance.value > 0.9f } }
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .graphicsLayer {
                alpha = entrance.value
                translationY = offset * (1f - entrance.value)
            }
            .askQuestionBounds(shared, visibility, question, morph = morph, backdrop = backdrop)
            .testTag("ask-suggestion-$question")
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = entranceEnabled && enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val questionIcon = when {
            generated || question == "Explain this comment" -> Res.drawable.ic_auto_awesome
            "example" in question -> Res.drawable.ic_preview
            "Summarize" in question -> Res.drawable.ic_subject
            "technical" in question -> Res.drawable.ic_code_blocks
            "parent" in question -> Res.drawable.ic_forum
            else -> Res.drawable.ic_live_help
        }
        Icon(painterResource(questionIcon), null, Modifier.size(20.dp).askQuestionIcon(morph),
            tint = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.width(12.dp))
        AskQuestionText(question, morph, sent = false, fontFamily, 14.sp, 19.sp,
            Modifier.weight(1f).wrapContentWidth(Alignment.Start).askQuestionBounds(shared, visibility, question, text = true))
    }
}

/** Keep unused starter and generated questions available after each turn. */
internal fun remainingDiscussionQuestions(suggestions: List<String>, asked: List<String>): List<String> {
    val askedQuestions = asked.map { it.trim().lowercase() }.toSet()
    return suggestions.distinctBy { it.trim().lowercase() }
        .filter { it.isNotBlank() && it.trim().lowercase() !in askedQuestions }
}


/** Append-only turns retain their identities through token updates; removed turns never reuse IDs. */
private class AskTurnKeys {
    private var next = 0L
    private var keys = emptyList<Long>()

    fun forCount(count: Int): List<Long> {
        keys = when {
            count < keys.size -> keys.take(count)
            count > keys.size -> keys + List(count - keys.size) { next++ }
            else -> keys
        }
        return keys
    }
}
