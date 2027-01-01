@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simon.harmonichackernews.ui.comments


import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.SideEffect
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import com.simon.harmonichackernews.resources.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.CapturedAnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import com.simon.harmonichackernews.ui.common.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import com.simon.harmonichackernews.presentation.CommentsMoreAction
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.utils.AgePolicy
import org.jetbrains.compose.resources.painterResource
import kotlinx.coroutines.delay

@Composable
fun OpFilterBanner(controller: CommentsScreenController) {
    val colors = MaterialTheme.colorScheme
    val bannerColor = if (HarmonicTheme.isDark) colors.surfaceContainerHigh else colors.secondaryContainer
    val contentColor = if (HarmonicTheme.isDark) colors.onSurface else colors.onSecondaryContainer
    val active = controller.opThreadFilterEnabled || controller.userThreadFilterEnabled
    CapturedAnimatedVisibility(
        visible = active,
        enter = fadeIn(tween(130, 55)) + expandVertically(tween(220), expandFrom = Alignment.Top),
        exit = fadeOut(tween(85)) + shrinkVertically(tween(175), shrinkTowards = Alignment.Top),
    ) {
        val showingUserFilter = controller.userThreadFilterEnabled
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bannerColor)
                .padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val owner = if (showingUserFilter) "Threads with you" else {
                controller.story.by?.takeIf(String::isNotBlank)?.let { "Threads with $it" }
                    ?: "Threads with the author"
            }
            AnimatedContent(
                targetState = owner,
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
                transitionSpec = {
                    (fadeIn(tween(115, 65)) togetherWith fadeOut(tween(80)))
                        .using(SizeTransform { _, _ -> tween(180) })
                },
                label = "Filtered author",
            ) { label ->
                Text(label, color = contentColor, fontFamily = AppUiFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            TextButton(
                onClick = {
                    controller.listener.onMoreAction(
                        if (showingUserFilter) CommentsMoreAction.COMMENTS_BY_ME else CommentsMoreAction.COMMENTS_BY_OP,
                    )
                },
                modifier = Modifier.semantics { contentDescription = "Show all comments" },
            ) { Text("Show all", fontFamily = AppUiFontFamily, color = contentColor) }
        }
    }
}

private enum class HeaderStatusState {
    Loading,
    Failed,
    MissingBranches,
    LoadingBranches,
    Empty,
    Refresh,
    None,
}

internal fun shouldShowCommentsHeaderLoading(
    loadingFailed: Boolean,
    pullToRefreshInProgress: Boolean,
    headerRefreshInProgress: Boolean,
    commentsLoaded: Boolean,
    awaitingQuickCacheRead: Boolean,
    hasCommentContent: Boolean = false,
): Boolean = !pullToRefreshInProgress &&
    (headerRefreshInProgress || (!loadingFailed && !commentsLoaded && !awaitingQuickCacheRead && !hasCommentContent))

@Composable
fun CommentsHeaderStatus(controller: CommentsScreenController, lastRefreshedText: String?) {
    // A cache index hit usually resolves before the page opens. A slow or unusable entry
    // still needs loading feedback until either cached or live comments reach the screen.
    val expectingCache = controller.initialThreadCached && !controller.commentsLoaded
    var awaitingQuickCacheRead by remember(controller.story.id, expectingCache) { mutableStateOf(expectingCache) }
    LaunchedEffect(controller.story.id, expectingCache) {
        if (expectingCache) {
            delay(250)
            awaitingQuickCacheRead = false
        }
    }
    val showLoading = !controller.refreshButtonInProgress && shouldShowCommentsHeaderLoading(
        loadingFailed = controller.loadingFailed,
        pullToRefreshInProgress = controller.pullToRefreshInProgress,
        headerRefreshInProgress = controller.headerRefreshInProgress,
        commentsLoaded = controller.commentsLoaded,
        awaitingQuickCacheRead = awaitingQuickCacheRead,
        hasCommentContent = controller.story.isComment && !controller.story.text.isNullOrBlank(),
    )
    val showEmpty = !controller.loadingFailed && controller.commentsLoaded &&
        controller.comments.size <= 1
    AnimatedContent(
        modifier = Modifier.fillMaxWidth(),
        targetState = when {
            controller.screenState.failedOfficialBranches > 0 -> HeaderStatusState.MissingBranches
            controller.screenState.loadingOfficialBranches -> HeaderStatusState.LoadingBranches
            showLoading -> HeaderStatusState.Loading
            controller.loadingFailed -> HeaderStatusState.Failed
            showEmpty -> HeaderStatusState.Empty
            controller.showRefreshPrompt -> HeaderStatusState.Refresh
            else -> HeaderStatusState.None
        },
        transitionSpec = {
            // One size animation moves the comments on every window size. Expanding each
            // child as well made AnimatedContent chase a changing height and clip the spinner.
            // The loading layer owns its exit alpha so its translated pixels are not
            // clipped by an outer fading layer as the header expands underneath it.
            val brief = initialState == HeaderStatusState.Refresh || targetState == HeaderStatusState.Refresh ||
                initialState == HeaderStatusState.Empty || targetState == HeaderStatusState.Empty
            val exit = if (initialState == HeaderStatusState.Loading) ExitTransition.None else fadeOut(tween(if (brief) 75 else 90))
            (fadeIn(tween(if (brief) 130 else 180, delayMillis = if (brief) 48 else 80)) togetherWith exit).using(
                SizeTransform(clip = false) { _, _ ->
                    tween(if (brief) 190 else 260, easing = FastOutSlowInEasing)
                },
            )
        },
        label = "comments header status",
    ) { state ->
        when (state) {
            HeaderStatusState.LoadingBranches -> Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!controller.pullToRefreshInProgress && !controller.refreshButtonInProgress) {
                    HarmonicLoadingIndicator(Modifier.size(20.dp))
                }
                Text(
                    "Loading more comments…",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            HeaderStatusState.MissingBranches -> Row(
                Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(start = 16.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Some replies are missing",
                    Modifier.weight(1f).padding(vertical = 8.dp),
                    fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                TextButton(
                    onClick = controller.listener::onRetryOfficialBranches,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Retry", fontFamily = AppUiFontFamily) }
            }
            HeaderStatusState.Loading -> {
                val exitAlpha by transition.animateFloat(
                    transitionSpec = { tween(90) },
                    label = "stationary loading indicator exit",
                ) { if (it == EnterExitState.PostExit) 0f else 1f }
                HeaderLoadingStatus(
                    visible = showLoading,
                    commentsLoaded = controller.commentsLoaded,
                    exitAlpha = { exitAlpha },
                )
            }
            HeaderStatusState.Failed -> Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    painterResource(Res.drawable.ic_cloud_off),
                    null,
                    Modifier.size(40.dp),
                    tint = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    if (controller.loadingFailedServerError) "Loading failed" else "No internet connection",
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 6.dp),
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                )
                OutlinedButton(
                    onClick = {
                        controller.beginHeaderRefresh()
                        controller.listener.onHeaderAction(CommentsHeaderAction.REFRESH)
                    },
                    modifier = Modifier
                        .padding(top = 8.dp)
                        .height(48.dp),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Try again",
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                    )
                }
            }
            HeaderStatusState.Empty -> Column(
                Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(Res.drawable.ic_comment), null, Modifier.size(42.dp))
                Text(
                    if (controller.story.isComment) "No replies" else "No comments",
                    modifier = Modifier.padding(top = 4.dp),
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
                if (controller.displaySettings?.hasAccountDetails == true &&
                    !AgePolicy.isOlderThanTwoWeeks(controller.story.createdAtEpochSeconds)
                ) {
                    FilledTonalButton(
                        onClick = { controller.listener.onHeaderAction(CommentsHeaderAction.REPLY) },
                        modifier = Modifier.padding(top = 12.dp),
                    ) { Text(if (controller.story.isComment) "Write a reply" else "Write a comment") }
                }
            }
            HeaderStatusState.Refresh -> Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    lastRefreshedText != null,
                    enter = expandVertically(tween(185), expandFrom = Alignment.Top) + fadeIn(tween(110, 65)),
                    exit = shrinkVertically(tween(160), shrinkTowards = Alignment.Top) + fadeOut(tween(75)),
                ) {
                    var shown by remember { mutableStateOf(lastRefreshedText.orEmpty()) }
                    if (lastRefreshedText != null) androidx.compose.runtime.SideEffect { shown = lastRefreshedText }
                    Text(
                        text = lastRefreshedText ?: shown,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
                ExtendedFloatingActionButton(
                    onClick = {
                        controller.beginHeaderRefresh()
                        controller.listener.onHeaderAction(CommentsHeaderAction.REFRESH)
                    },
                    modifier = Modifier
                        .padding(top = 10.dp, bottom = 16.dp)
                        .height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = {
                        Icon(painterResource(Res.drawable.ic_refresh), contentDescription = null)
                    },
                    text = {
                        Text(
                            "Tap to refresh",
                            fontFamily = AppUiFontFamily,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                )
            }
            HeaderStatusState.None -> Spacer(Modifier.height(0.dp))
        }
    }
}

@Composable
private fun HeaderLoadingStatus(
    visible: Boolean,
    commentsLoaded: Boolean,
    exitAlpha: () -> Float,
) {
    // Retain the loading layout throughout its exit; newly loaded comments must not
    // change its padding. The header above can grow while this layer fades in place.
    val topPadding = remember { if (commentsLoaded) 16.dp else 44.dp }
    var lastVisiblePosition by remember { mutableStateOf<Offset?>(null) }
    var exitTranslation by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxWidth()
            .onPlaced { coordinates ->
                val position = coordinates.positionInRoot()
                if (visible) lastVisiblePosition = position
                exitTranslation = if (visible) Offset.Zero else {
                    lastVisiblePosition?.minus(position) ?: Offset.Zero
                }
            }
            .graphicsLayer {
                alpha = exitAlpha()
                translationX = exitTranslation.x
                translationY = exitTranslation.y
            }
            .padding(top = topPadding, bottom = 18.dp),
        contentAlignment = Alignment.Center,
    ) {
        HarmonicLoadingIndicator(Modifier.size(42.dp).testTag("comments-loading-indicator"))
    }
}
