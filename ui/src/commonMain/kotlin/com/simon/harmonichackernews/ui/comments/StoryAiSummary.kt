@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simon.harmonichackernews.ui.comments


import com.simon.harmonichackernews.resources.*
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.rememberSelectionState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.summary.AskSource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.summary.GEMINI_NANO_POLICY_BLOCKED_MESSAGE
import com.simon.harmonichackernews.summary.StorySummaryDiagnostics
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.settings.GlassSurface
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import com.simon.harmonichackernews.ui.common.presetGlass
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import org.jetbrains.compose.resources.painterResource

/** Each summary owns its selection. The sheet observes all mounted summaries for drag handling. */
@Composable
internal fun SummarySelectionContainer(
    controller: CommentsScreenController?,
    content: @Composable () -> Unit,
) {
    val state = rememberSelectionState()
    if (controller != null) {
        DisposableEffect(controller, state) {
            controller.summarySelections.add(state)
            onDispose { controller.summarySelections.remove(state) }
        }
    }
    SelectionContainer(state = state, content = content)
}

@Composable
fun StoryAiSummary(
    story: StoryListItemSnapshot,
    settings: CommentDisplaySettings,
    onOpenLink: (String) -> Unit,
    diagnostics: StorySummaryDiagnostics? = null,
    streaming: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    onAsk: ((PostAskState) -> Unit)? = null,
    askVisible: Boolean = false,
    containerColorProvider: () -> Color = { containerColor },
    selectionController: CommentsScreenController? = null,
    glassBackdrop: HazeState? = null,
) {
    val summary = story.aiSummaryText.orEmpty()
    var showInfoDialog by remember(story.id) { mutableStateOf(false) }
    val policyBlocked = !story.summaryGeneratedSuccessfully &&
        summary == GEMINI_NANO_POLICY_BLOCKED_MESSAGE
    val typography = rememberContentTypography(
        preferredFont = settings.font,
        commentTextSize = settings.preferredTextSize,
    )
    AnimatedVisibility(
        visible = summary.isNotBlank(),
        enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top),
    ) {
        SummaryCard(
            title = "Summary",
            subjectKey = story.id,
            subject = if (story.summaryGeneratedSuccessfully && !streaming)
                AskSource.Post(story, summary, story.aiSummarySourceText) else null,
            fontFamily = typography.family,
            onAsk = onAsk.takeUnless { policyBlocked },
            askVisible = askVisible,
            containerColorProvider = containerColorProvider,
            glassBackdrop = glassBackdrop,
            headerAction = {
                if (settings.showAdditionalSummaryInfo) {
                    IconButton(
                        onClick = { showInfoDialog = true },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_info),
                            contentDescription = "AI summary info",
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
        ) {
            if (policyBlocked) {
                val iconTopPadding = with(LocalDensity.current) {
                    (((typography.commentTextSize + 2f).sp.toDp() - 18.dp) / 2).coerceAtLeast(0.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_block),
                        contentDescription = null,
                        modifier = Modifier
                            .padding(top = iconTopPadding, end = 7.dp)
                            .size(18.dp),
                        tint = MaterialTheme.colorScheme.error,
                    )
                    Text(
                        text = summary,
                        modifier = Modifier.weight(1f),
                        color = MaterialTheme.colorScheme.error,
                        fontFamily = typography.family,
                        fontSize = typography.commentTextSize.sp,
                        lineHeight = (typography.commentTextSize + 2f).sp,
                    )
                }
            } else if (summary.isNotBlank()) {
                SummarySelectionContainer(selectionController) {
                    SummaryMarkdownText(
                        markdown = summary,
                        baseUrl = story.url ?: "https://news.ycombinator.com/item?id=${story.id}",
                        onOpenLink = onOpenLink,
                        modifier = Modifier.padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        linkColor = MaterialTheme.colorScheme.primary,
                        fontFamily = typography.family,
                        fontSize = typography.commentTextSize.sp,
                        lineHeight = (typography.commentTextSize + 2f).sp,
                        enableBoldFormatting = settings.enableSummaryBoldFormatting,
                        animateStreamingText = streaming,
                        animationContentKey = story.id,
                    )
                }
                if (story.aiSummaryTruncated && !streaming) {
                    TruncatedResponseNotice(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
    if (showInfoDialog) {
        StorySummaryInfoDialog(
            summary = summary,
            diagnostics = diagnostics,
            streaming = streaming,
            onDismiss = { showInfoDialog = false },
        )
    }
}

@Composable
internal fun SummaryCard(
    title: String,
    subjectKey: Int,
    subject: AskSource?,
    fontFamily: FontFamily?,
    onAsk: ((PostAskState) -> Unit)?,
    askVisible: Boolean,
    containerColorProvider: () -> Color,
    glassBackdrop: HazeState? = null,
    headerAction: @Composable () -> Unit = {},
    content: @Composable () -> Unit,
) {
    val sourceLayer = rememberGraphicsLayer()
    val currentContainerColor by rememberUpdatedState(containerColorProvider)
    var sourceCoordinates by remember(subjectKey) { mutableStateOf<LayoutCoordinates?>(null) }
    val shape = RoundedCornerShape(14.dp)
    val material = if (glassBackdrop != null) {
        val preset = LocalHazePreferences.current?.glass?.preset(GlassSurface.Header) ?: GlassSurface.Header.defaultPreset
        Modifier.presetGlass(preset, shape, HazeInput.Sources(glassBackdrop),
            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
    } else {
        Modifier.drawBehind { drawRect(currentContainerColor()) }
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .onGloballyPositioned { sourceCoordinates = it }
            .drawWithContent {
                // Keep recording the themed foreground while Ask owns the visible surface,
                // so the reverse transform returns to the current summary without a flash.
                if (askVisible) clipRect(0f, 0f, 0f, 0f) { this@drawWithContent.drawContent() }
                else drawContent()
            }
            .clip(shape)
            .drawWithContent {
                sourceLayer.record { this@drawWithContent.drawContent() }
                drawLayer(sourceLayer)
            }
            .then(material)
            .animateContentSize(
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                alignment = Alignment.TopStart,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(Res.drawable.ic_auto_awesome),
                contentDescription = null,
                modifier = Modifier
                    .padding(end = 7.dp)
                    .size(18.dp),
            )
            Text(
                title,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.weight(1f))
            if (onAsk != null) {
                val canAsk = subject != null
                val askAlpha by animateFloatAsState(
                    targetValue = if (canAsk) 1f else 0f,
                    animationSpec = tween(120),
                    label = "Summary Ask visibility",
                )
                TextButton(modifier = Modifier.height(32.dp)
                    .graphicsLayer { alpha = askAlpha }
                    .then(if (canAsk) Modifier else Modifier.clearAndSetSemantics {}),
                    enabled = canAsk,
                    contentPadding = PaddingValues(horizontal = 12.dp), onClick = {
                    val origin = sourceCoordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: return@TextButton
                    onAsk(PostAskState(
                        subject = subject ?: return@TextButton,
                        source = sourceLayer,
                        bounds = { sourceCoordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: origin },
                        color = { currentContainerColor() },
                    ))
                }) {
                    Text("Ask", fontFamily = fontFamily, fontWeight = FontWeight.Bold)
                }
            }
            headerAction()
        }
        content()
    }
}

@Composable
internal fun TruncatedResponseNotice(modifier: Modifier = Modifier) {
    Row(
        modifier.clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(Res.drawable.ic_info), contentDescription = null,
            modifier = Modifier.padding(end = 6.dp).size(16.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
            "Response cut short: length limit reached.",
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontSize = 12.sp,
            lineHeight = 16.sp,
        )
    }
}
