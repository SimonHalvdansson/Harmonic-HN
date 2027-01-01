package com.simon.harmonichackernews.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.jetbrains.compose.resources.DrawableResource
import com.simon.harmonichackernews.ui.common.harmonicTextFieldColors
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.resources.*

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import com.simon.harmonichackernews.ui.common.ScrollableTextDecorations
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.HarmonicTooltip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.simon.harmonichackernews.ui.common.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.content.htmlAnnotatedString
import com.simon.harmonichackernews.ui.settings.SettingsAlertDialog
import com.simon.harmonichackernews.navigation.EditorType
import com.simon.harmonichackernews.data.BufferedEditorDraftStorage.Buffer
import com.simon.harmonichackernews.platform.EditorDraftField
import com.simon.harmonichackernews.presentation.EditorSubmission
import com.simon.harmonichackernews.presentation.EditorPolicy
import com.simon.harmonichackernews.presentation.formatEditorCodeBlock
import com.simon.harmonichackernews.presentation.formatEditorItalic
import com.simon.harmonichackernews.presentation.validate
import com.simon.harmonichackernews.presentation.hasDraft
import kotlinx.coroutines.flow.first

private enum class EditorDialog {
    Information,
    OriginalComment,
    Discard,
}

@Composable
fun EditorScreen(
    type: EditorType,
    parentText: String?,
    postTitle: String?,
    user: String?,
    submitting: Boolean,
    backRequestVersion: Int = 0,
    onPredictiveBackEnabledChanged: (Boolean) -> Unit = {},
    onClose: () -> Unit,
    onSubmit: (EditorSubmission) -> Unit,
    onOpenLink: (String) -> Unit = {},
    draftStorage: Buffer? = null,
    isCurrent: Boolean = true,
) {
    val titleMaxLength = EditorPolicy.TITLE_MAX_LENGTH
    val fields = rememberEditorDraftFields(draftStorage, type)
    LaunchedEffect(fields, isCurrent) {
        if (isCurrent) fields.restoreSelections() else fields.flush()
    }
    val title = fields.title
    val url = fields.url
    val text = fields.text
    val comment = fields.comment
    var dialog by rememberSaveable { mutableStateOf<EditorDialog?>(null) }
    var discardRequested by rememberSaveable { mutableStateOf(false) }
    var discardConfirmed by rememberSaveable { mutableStateOf(false) }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    val previewScrollState = rememberScrollState()

    LaunchedEffect(discardRequested) {
        if (discardRequested) {
            keyboardController?.hide()
            // Keep the editor window in control of the IME until its animated inset reaches
            // zero. Opening the dialog earlier transfers focus and snaps the editor to the
            // final inset while the dialog is still moving with the disappearing keyboard.
            snapshotFlow { imeInsets.getBottom(density) }.first { it == 0 }
            // Ending the input session while the IME is visible can also change its key layout.
            focusManager.clearFocus(force = true)
            dialog = EditorDialog.Discard
            discardRequested = false
        }
    }

    // Let the dialog leave composition before starting the editor's parent exit transition.
    LaunchedEffect(discardConfirmed) {
        if (discardConfirmed) onClose()
    }

    val isPost = type == EditorType.POST
    fun currentSubmission() = EditorSubmission(
        title.text.toString(), url.text.toString(), text.text.toString(), comment.text.toString(),
    )
    val submission = currentSubmission()
    val validation = submission.validate(type, titleMaxLength)
    val titleTooLong = validation.titleTooLong
    val canSubmit = validation.canSubmit
    val hasDraft = submission.hasDraft(type)
    val predictiveBackEnabled = !hasDraft && dialog == null && !discardRequested && !submitting

    SideEffect { onPredictiveBackEnabledChanged(predictiveBackEnabled) }

    fun requestClose() {
        if (discardRequested || dialog != null) return
        if (hasDraft) discardRequested = true else onClose()
    }

    LaunchedEffect(backRequestVersion) {
        if (backRequestVersion > 0 && dialog == null) requestClose()
    }

    val topAndSideInsets = WindowInsets.systemBars
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    val bottomInsets = WindowInsets.navigationBars
        .union(WindowInsets.ime)
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom)

    val editorActions: @Composable (Boolean) -> Unit = { compact ->
        ComposeEditorActionBar(
            compact = compact,
            submitEnabled = canSubmit,
            formattingEnabled = !isPost ||
                fields.focused == null ||
                fields.focused == EditorDraftField.TEXT,
            submitting = submitting,
            onItalic = {
                applyItalicFormatting(if (isPost) text else comment)
            },
            onCode = {
                applyCodeBlockFormatting(if (isPost) text else comment)
            },
            onInformation = { dialog = EditorDialog.Information },
            onSubmit = {
                if (canSubmit && !submitting) {
                    fields.flush()
                    onSubmit(currentSubmission())
                }
            },
        )
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.pageBackground)
            .testTag("compose_editor_container")
            .windowInsetsPadding(topAndSideInsets.union(bottomInsets)),
    ) {
        // Wide, short windows can keep all actions in one row and give the editor the height.
        val compactToolbar = maxWidth >= 600.dp && maxHeight < 360.dp
        val density = LocalDensity.current
        val minBar = if (compactToolbar) 48.dp else if (type == EditorType.COMMENT_REPLY) 64.dp else 72.dp
        val topBarHeight = with(density) {
            (if (type == EditorType.POST) 28.sp.toDp() else 28.sp.toDp() + 20.sp.toDp()) + 8.dp
        }.coerceAtLeast(minBar)
        val preferredPreviewHeight = with(density) {
            (LocalWindowInfo.current.containerSize.height / 3f)
                .toDp().coerceIn(112.dp, 180.dp)
        }
        // Leave several lines for writing, including space for the field label and padding.
        val reservedReplyHeight = with(density) { 96.sp.toDp() } + 48.dp
        val availableHeight = maxHeight - topBarHeight - if (compactToolbar) 0.dp else 94.dp
        val minimumPreviewHeight = with(density) { 56.dp + 56.sp.toDp() }
        val previewFraction = ((availableHeight - reservedReplyHeight - minimumPreviewHeight) / 116.dp)
            .coerceIn(0f, 1f)
        val previewHeight = replyPreviewHeight(
            availableHeight = availableHeight,
            preferredPreviewHeight = preferredPreviewHeight,
            reservedReplyHeight = reservedReplyHeight,
            minimumPreviewHeight = minimumPreviewHeight,
        ) * previewFraction
        Column(Modifier.fillMaxSize()) {
            ComposeEditorTopBar(
                type = type,
                user = user.orEmpty(),
                subtitle = if (isPost) null else postTitle ?: parentText,
                onClose = ::requestClose,
                height = topBarHeight,
                onOriginalComment = if (type == EditorType.COMMENT_REPLY && previewHeight == 0.dp) {
                    {
                        keyboardController?.hide()
                        dialog = EditorDialog.OriginalComment
                    }
                } else null,
                actions = { if (compactToolbar) editorActions(true) },
            )
            Column(
                Modifier
                    .weight(1f)
                    .widthIn(max = HarmonicDimens.fullscreen_content_max_width)
                    .fillMaxWidth()
                    .align(Alignment.CenterHorizontally),
            ) {
                if (isPost) {
                    KeepImeOpenDuringFieldHandoff {
                        PostFields(
                            title = title,
                            url = url,
                            text = text,
                            onFieldFocusChange = fields::focusChanged,
                            titleMaxLength = titleMaxLength,
                            titleTooLong = titleTooLong,
                            modifier = Modifier.weight(1f),
                        )
                    }
                } else {
                    Column(Modifier.weight(1f).fillMaxWidth()) {
                        if (type == EditorType.COMMENT_REPLY && previewHeight > 0.dp) {
                            Box(Modifier.graphicsLayer { alpha = (previewFraction * 1.9f).coerceAtMost(1f) }) {
                                ReplyPreview(
                                    parentText = parentText.orEmpty(),
                                    onOpenLink = onOpenLink,
                                    previewHeight = previewHeight,
                                    scrollState = previewScrollState,
                                )
                            }
                        }
                        CommentField(
                            state = comment,
                            reply = type == EditorType.COMMENT_REPLY,
                            compact = compactToolbar,
                            modifier = Modifier.weight(1f).onFocusChanged {
                                fields.focusChanged(EditorDraftField.COMMENT, it.isFocused)
                            },
                        )
                    }
                }
                if (!compactToolbar) editorActions(false)
            }
        }
    }

    when (dialog) {
        EditorDialog.OriginalComment -> SettingsAlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Replying to ${user.orEmpty()}", fontFamily = AppUiFontFamily) },
            scrollableContent = true,
            text = {
                OriginalCommentText(
                    parentText = parentText.orEmpty(),
                    onOpenLink = onOpenLink,
                    modifier = Modifier.padding(top = 16.dp).verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { dialog = null }) { Text("Back to reply") }
            },
        )
        EditorDialog.Information -> EditorMessageActionDialog(
            title = if (isPost) "Posting tips" else "Formatting tips",
            message = informationMessage(isPost),
            negativeLabel = "Dismiss",
            addTitleBodySpacing = true,
            keepImeVisible = true,
            onNegative = { dialog = null },
            onDismiss = { dialog = null },
        )
        EditorDialog.Discard -> EditorMessageActionDialog(
            message = if (isPost) "Discard post?" else "Discard comment?",
            positiveLabel = "Discard",
            negativeLabel = "Cancel",
            onPositive = {
                dialog = null
                draftStorage?.discard()
                discardConfirmed = true
            },
            onNegative = { dialog = null },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun EditorMessageActionDialog(
    message: String,
    title: String? = null,
    positiveLabel: String? = null,
    negativeLabel: String? = null,
    addTitleBodySpacing: Boolean = false,
    keepImeVisible: Boolean = false,
    onPositive: () -> Unit = {},
    onNegative: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        scrollableContent = true,
        title = title?.let { value ->
            {
                if (keepImeVisible) EditorInformationDialogImeBehavior()
                Text(
                    text = value,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily,
                )
            }
        },
        text = {
            Text(
                text = buildAnnotatedString {
                    if (!keepImeVisible) append(message)
                    else {
                        val label = SpanStyle(fontWeight = FontWeight.Bold)
                        val literal = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 15.sp)
                        fun label(t: String) = withStyle(label) { append(t) }
                        if (title == "Posting tips") {
                            label("Link or discussion")
                            append("\nLeave the URL empty for a discussion. With a link, text is optional.\n\n")
                        }
                        label("Italics")
                        append("\n")
                        withStyle(literal) { append("*two words*") }
                        append("  →  ")
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append("two words") }
                        append("\nUse \\* or ** for a literal asterisk.\n\n")
                        label("Paragraphs and code")
                        append("\nSeparate paragraphs with a blank line. For code, start after a blank line and indent each line by two spaces.\n\n")
                        withStyle(literal) { append("  x = 2\n  print(x)") }
                        append("\n\n")
                        label("Links")
                        if (title == "Posting tips") append("\nIn the text of a post, links stay plain.")
                        else {
                            append("\nLinks work automatically. To mark an end point, use angle brackets.\n")
                            withStyle(literal) { append("<https://example.org>") }
                        }
                    }
                },
                modifier = (if (addTitleBodySpacing && title != null) {
                    Modifier.padding(top = 16.dp)
                } else {
                    Modifier
                }).verticalScroll(rememberScrollState()),
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = AppUiFontFamily,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                style = includeFontPaddingStyle,
            )
        },
        confirmButton = {
            positiveLabel?.let { label ->
                TextButton(onClick = onPositive) { Text(label) }
            }
        },
        dismissButton = {
            negativeLabel?.let { label ->
                TextButton(onClick = onNegative) { Text(label) }
            }
        },
    )
}

@Composable
private fun ComposeEditorTopBar(
    type: EditorType,
    user: String,
    subtitle: String?,
    onClose: () -> Unit,
    height: Dp,
    onOriginalComment: (() -> Unit)?,
    actions: @Composable () -> Unit,
) {
    val concise = LocalDensity.current.fontScale >= 1.3f || onOriginalComment != null
    val title = when (type) {
        EditorType.TOP_LEVEL_COMMENT -> if (concise) "Comment" else "New comment"
        EditorType.COMMENT_REPLY -> if (concise) "@$user" else "Replying to $user"
        EditorType.POST -> "New post"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .testTag("compose_editor_top_app_bar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onClose,
            modifier = Modifier
                .size(height.coerceAtMost(56.dp))
                .testTag("compose_editor_close"),
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_close),
                contentDescription = "Close",
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 16.dp)
                .semantics { heading() },
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = AppUiFontFamily,
                fontSize = if (concise) 19.sp else 22.sp,
                lineHeight = 28.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = includeFontPaddingStyle,
            )
            if (!subtitle.isNullOrEmpty()) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = includeFontPaddingStyle,
                )
            }
        }
        if (onOriginalComment != null) {
            TextButton(onClick = onOriginalComment, modifier = Modifier.semantics { contentDescription = "Original comment" }) {
                Text("Original")
            }
        }
        actions()
    }
}

@Composable
private fun ReplyPreview(
    parentText: String,
    onOpenLink: (String) -> Unit,
    previewHeight: Dp,
    scrollState: ScrollState,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = previewHeight),
    ) {
        OriginalCommentText(
            parentText = parentText,
            onOpenLink = onOpenLink,
            modifier = Modifier
                .verticalScroll(scrollState)
                .testTag("compose_editor_replying_scrollview")
                .padding(start = 16.dp, end = 16.dp, bottom = 4.dp),
        )
        ScrollableTextDecorations(
            state = scrollState,
            containerColor = MaterialTheme.colorScheme.pageBackground,
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun OriginalCommentText(
    parentText: String,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val linkListener = remember(onOpenLink) {
        LinkInteractionListener { annotation ->
            if (annotation is LinkAnnotation.Url) {
                onOpenLink(annotation.url)
            }
        }
    }
    val formattedParent = remember(parentText, linkColor, linkListener) {
        htmlAnnotatedString(parentText, linkColor, linkListener)
    }

    SelectionContainer {
        Text(
            text = formattedParent,
            modifier = modifier.fillMaxWidth().testTag("compose_editor_replying_text"),
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = AppUiFontFamily,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            style = includeFontPaddingStyle,
        )
    }
}

@Composable
private fun PostFields(
    title: TextFieldState,
    url: TextFieldState,
    text: TextFieldState,
    onFieldFocusChange: (EditorDraftField, Boolean) -> Unit,
    titleMaxLength: Int,
    titleTooLong: Boolean,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        // Fill the viewport using the fields' measured heights, and scroll only when
        // their minimum heights no longer fit (for example, with the keyboard open).
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .heightIn(min = maxHeight)
                .height(IntrinsicSize.Min),
        ) {
            TextField(
                state = title,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 8.dp, end = 16.dp)
                    .heightIn(min = 80.75.dp)
                    .onFocusChanged { onFieldFocusChange(EditorDraftField.TITLE, it.isFocused) }
                    .testTag("compose_editor_title"),
                label = { Text("Title") },
                supportingText = {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        val hint = when {
                            titleTooLong -> "Title must be $titleMaxLength characters or less"
                            title.text.isBlank() && (url.text.isNotBlank() || text.text.isNotBlank()) -> "Add a title"
                            url.text.isBlank() && text.text.isBlank() -> "Add a URL or write text"
                            else -> ""
                        }
                        AnimatedContent(
                            targetState = hint,
                            modifier = Modifier.weight(1f),
                            transitionSpec = {
                                (fadeIn(tween(100, 40)) togetherWith fadeOut(tween(70)))
                                    .using(SizeTransform { _, _ -> tween(160) })
                            },
                            label = "Post guidance",
                        ) { label ->
                            Text(label, Modifier.padding(end = 8.dp))
                        }
                        Text("${title.text.length}/$titleMaxLength")
                    }
                },
                isError = titleTooLong,
                textStyle = editorTextStyle,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Next,
                ),
                onKeyboardAction = { focusManager.moveFocus(FocusDirection.Next) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = TextFieldDefaults.roundedShape,
                colors = harmonicTextFieldColors(MaterialTheme.colorScheme.cardBackground),
            )
            TextField(
                state = url,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                    .heightIn(min = 61.25.dp)
                    .onFocusChanged { onFieldFocusChange(EditorDraftField.URL, it.isFocused) }
                    .testTag("compose_editor_url"),
                label = { Text("URL") },
                textStyle = editorTextStyle,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Next,
                ),
                onKeyboardAction = { focusManager.moveFocus(FocusDirection.Next) },
                lineLimits = TextFieldLineLimits.SingleLine,
                shape = TextFieldDefaults.roundedShape,
                colors = harmonicTextFieldColors(MaterialTheme.colorScheme.cardBackground),
            )
            TextField(
                state = text,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    // Weight can expand this height; long text should scroll inside the field.
                    .height(160.dp)
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                    .onFocusChanged { onFieldFocusChange(EditorDraftField.TEXT, it.isFocused) }
                    .testTag("compose_editor_text"),
                label = {
                    Row {
                        Text("Text")
                        AnimatedVisibility(
                            visible = url.text.isNotBlank(),
                            enter = fadeIn(tween(135, 30)) + expandHorizontally(tween(175), expandFrom = Alignment.Start),
                            exit = fadeOut(tween(85)) + shrinkHorizontally(tween(145), shrinkTowards = Alignment.Start),
                        ) { Text(" (optional)") }
                    }
                },
                textStyle = editorTextStyle,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                ),
                shape = TextFieldDefaults.roundedShape,
                colors = harmonicTextFieldColors(MaterialTheme.colorScheme.cardBackground),
            )
        }
    }
}

@Composable
private fun CommentField(
    state: TextFieldState,
    reply: Boolean,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    TextField(
        state = state,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = if (compact) 0.dp else if (reply) 4.dp else 8.dp, end = 16.dp)
            .semantics {
                contentDescription = if (reply) "Reply text" else "Comment text"
            }
            .testTag("compose_editor_comment"),
        label = { Text(if (reply) "Reply" else "Comment") },
        textStyle = editorTextStyle,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
        ),
        shape = TextFieldDefaults.roundedShape,
        colors = harmonicTextFieldColors(MaterialTheme.colorScheme.cardBackground),
    )
}

@Composable
private fun ComposeEditorActionBar(
    submitEnabled: Boolean,
    formattingEnabled: Boolean,
    submitting: Boolean,
    onItalic: () -> Unit,
    onCode: () -> Unit,
    onInformation: () -> Unit,
    onSubmit: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(
        modifier = modifier
            .then(if (compact) Modifier else Modifier.fillMaxWidth())
            .padding(
                if (compact) PaddingValues(end = 8.dp)
                else PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 12.dp),
            )
            .testTag("compose_editor_bottom_toolbar_row"),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .width(160.dp)
                .height(if (compact) 48.dp else 64.dp)
                .testTag("compose_editor_formatting_toolbar"),
            shape = RoundedCornerShape(32.dp),
            color = if (compact) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = if (compact) 0.dp else 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FormattingButton(
                    icon = Res.drawable.ic_format_italic,
                    description = "Italic",
                    enabled = formattingEnabled,
                    onClick = onItalic,
                )
                FormattingButton(
                    icon = Res.drawable.ic_code_blocks,
                    description = "Code block",
                    enabled = formattingEnabled,
                    onClick = onCode,
                )
                FormattingButton(
                    icon = Res.drawable.ic_info,
                    description = "Information",
                    onClick = onInformation,
                )
            }
        }
        HarmonicTooltip("Submit") {
            SubmitButton(
                enabled = submitEnabled,
                submitting = submitting,
                onClick = onSubmit,
                modifier = Modifier.padding(start = if (compact) 0.dp else 12.dp),
                compact = compact,
            )
        }
    }
}

@Composable
private fun FormattingButton(
    icon: DrawableResource,
    description: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    HarmonicTooltip(description) {
        IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                    alpha = animateFloatAsState(
                        if (enabled) 1f else 0.38f, tween(135), label = "Formatting availability",
                    ).value,
                ),
            )
        }
    }
}


@Composable
private fun SubmitButton(
    enabled: Boolean,
    submitting: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val enabledBackground = colors.primary
    val isDarkTheme = colors.surface.luminance() < colors.onSurface.luminance()
    val disabledTarget = if (isDarkTheme) Color.Black else Color.White
    val disabledBackground = lerp(enabledBackground, disabledTarget, 0.72f)
    val background by androidx.compose.animation.animateColorAsState(
        targetValue = if (enabled) enabledBackground else disabledBackground,
        animationSpec = tween(180),
        label = "editor submit background",
    )
    val content by androidx.compose.animation.animateColorAsState(
        targetValue = if (enabled) MaterialTheme.colorScheme.onPrimary else enabledBackground,
        animationSpec = tween(180),
        label = "editor submit content",
    )
    Box(
        modifier = modifier
            .size(if (compact) 48.dp else 72.dp)
            .testTag("compose_editor_submit_slot"),
        contentAlignment = Alignment.Center,
    ) {
        FloatingActionButton(
            onClick = { if (enabled && !submitting) onClick() },
            modifier = Modifier
                .size(if (compact) 44.dp else 60.dp)
                .then(
                    if (enabled && !submitting) Modifier
                    else Modifier.semantics { disabled() },
                )
                .testTag("compose_editor_submit"),
            shape = RoundedCornerShape(20.dp),
            containerColor = background,
            contentColor = content,
            elevation = FloatingActionButtonDefaults.elevation(
                defaultElevation = 4.dp,
                pressedElevation = 4.dp,
                focusedElevation = 4.dp,
                hoveredElevation = 6.dp,
            ),
        ) {
            AnimatedContent(
                targetState = submitting,
                transitionSpec = {
                    (fadeIn(tween(106, 62)) + scaleIn(tween(146, 40), .72f)) togetherWith
                    (fadeOut(tween(70)) + scaleOut(tween(92), .78f))
                },
                contentAlignment = Alignment.Center,
                label = "editor submitting",
            ) { loading ->
                if (loading) {
                    HarmonicLoadingIndicator(
                        modifier = Modifier.size(30.dp),
                        color = content,
                    )
                } else {
                    Icon(
                        painter = painterResource(Res.drawable.ic_send),
                        contentDescription = "Submit",
                        modifier = Modifier.size(if (compact) 24.dp else 30.dp),
                        tint = content,
                    )
                }
            }
        }
    }
}

internal fun applyItalicFormatting(state: TextFieldState) {
    state.edit {
        val formatted = formatEditorItalic(toString(), selection.start, selection.end)
        replace(0, length, formatted.text)
        selection = TextRange(formatted.selectionStart, formatted.selectionEnd)
    }
}

internal fun applyCodeBlockFormatting(state: TextFieldState) {
    state.edit {
        val formatted = formatEditorCodeBlock(toString(), selection.start, selection.end)
        replace(0, length, formatted.text)
        selection = TextRange(formatted.selectionStart, formatted.selectionEnd)
    }
}

private fun informationMessage(isPost: Boolean): String = buildString {
    if (isPost) {
        append("Link or discussion\nLeave the URL empty for a discussion. Your text appears above the comments. With a link, text is optional.\n\n")
    }
    append("Paragraphs\nLeave a blank line between them.\n\n")
    append("Italics\nWrite *like this*. Use \\* or ** for a literal asterisk.\n\n")
    append("Code blocks\nLeave a blank line, then indent every line by at least two spaces.\n\n")
    if (isPost) append("Links\nURLs in the text of a post stay as plain text.")
    else append("Links\nURLs become links automatically. Wrap a URL in <angle brackets> to mark where it ends.")
}

private val editorTextStyle: TextStyle
    @Composable get() = TextStyle(
        fontFamily = AppUiFontFamily,
        fontSize = 16.sp,
        lineHeight = 20.sp,
    )

private val includeFontPaddingStyle = TextStyle()
