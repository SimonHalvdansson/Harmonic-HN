package com.simon.harmonichackernews.ui.comments

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.presentation.PortableCommentItem
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.ui.common.fadingScrollEdges
import com.simon.harmonichackernews.ui.content.PrefetchCommentContent
import com.simon.harmonichackernews.ui.settings.RequestSettingsDialogFocus

/** Stateless comment-search surface backed by the shared comment-thread store. */
@Composable
fun CommentSearchScreen(
    fieldState: TextFieldState,
    listState: LazyListState,
    visibleComments: List<PortableCommentItem>,
    mutedColor: Color,
    fontFamily: FontFamily,
    requestFocus: Boolean,
    preparing: Boolean = false,
    collectLinks: Boolean = false,
    commentContent: @Composable (PortableCommentItem) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    RequestSettingsDialogFocus(focusRequester, enabled = requestFocus)
    val size = visibleComments.size
    val emptyQuery = fieldState.text.isBlank()
    val matchLabel = when {
        preparing -> "Searching…"
        emptyQuery -> if (size == 1) "1 comment" else "$size comments"
        size == 0 -> "No matches"
        size == 1 -> "1 match"
        else -> "$size matches"
    }
    CommentResultsLayout(
        listState = listState,
        visibleComments = visibleComments,
        collectLinks = collectLinks,
        steadyHeight = true,
        header = { compact ->
            Row(
                Modifier.fillMaxWidth().padding(
                    horizontal = if (compact) 12.dp else 18.dp, vertical = if (compact) 2.dp else 0.dp,
                ).padding(top = if (compact) 0.dp else 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                com.simon.harmonichackernews.ui.common.DialogSearchField(
                    state = fieldState,
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).focusRequester(focusRequester),
                    placeholder = "Search comments",
                )
                if (compact) {
                    Text(
                        matchLabel, Modifier.padding(start = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        fontFamily = fontFamily, color = mutedColor, fontSize = 12.sp,
                    )
                }
            }
            if (!compact) Text(
                matchLabel, Modifier.fillMaxWidth().padding(start = 26.dp, end = 16.dp, top = 10.dp, bottom = 2.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = mutedColor, fontFamily = fontFamily,
                fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Medium,
            )
        },
        footer = if (size == 0 && !preparing && !emptyQuery) {
            {
                Column(
                    Modifier.fillParentMaxWidth().fillParentMaxHeight(.84f).padding(horizontal = 26.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        "Try a shorter word or phrase.",
                        textAlign = TextAlign.Center, color = mutedColor,
                        fontFamily = fontFamily, fontSize = 15.sp, lineHeight = 20.sp,
                    )
                    TextButton(onClick = { fieldState.clearText(); focusRequester.requestFocus() }) {
                        Text("Show all comments", fontFamily = fontFamily)
                    }
                }
            }
        } else null,
        commentContent = commentContent,
    )
}

/** Search and latest replies both show a flat list beneath a fixed header. */
@Composable
internal fun CommentResultsLayout(
    listState: LazyListState,
    visibleComments: List<PortableCommentItem>,
    collectLinks: Boolean,
    header: @Composable (compact: Boolean) -> Unit,
    footer: (@Composable LazyItemScope.() -> Unit)? = null,
    steadyHeight: Boolean = false,
    commentContent: @Composable (PortableCommentItem) -> Unit,
) {
    val listMaxHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() * 0.62f }
    PrefetchCommentContent(listState, visibleComments, collectLinks)
    // Give results the remaining *visible* height, rather than nesting a window-sized list
    // inside another scrolling column that focus can pan above the keyboard.
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val compact = maxHeight < 200.dp * LocalDensity.current.fontScale
        Column(Modifier.fillMaxWidth()) {
            header(compact)
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f, fill = steadyHeight).heightIn(max = listMaxHeight)
                    .fadingScrollEdges(topScroll = {
                        if (listState.firstVisibleItemIndex > 0) Float.POSITIVE_INFINITY
                        else listState.firstVisibleItemScrollOffset.toFloat()
                    }),
                contentPadding = PaddingValues(
                    top = if (compact) 0.dp else 8.dp,
                    bottom = if (compact) 8.dp else 24.dp,
                ),
            ) {
                items(visibleComments, key = PortableCommentItem::id, contentType = { "comment" }) { comment ->
                    Box(
                        Modifier.fillMaxWidth().animateItem(
                            fadeInSpec = tween(
                                durationMillis = SearchResultFadeInDurationMillis,
                                delayMillis = SearchResultPlacementDelayMillis,
                            ),
                            placementSpec = tween(
                                durationMillis = SearchResultPlacementDurationMillis,
                                delayMillis = SearchResultPlacementDelayMillis,
                                easing = FastOutSlowInEasing,
                            ),
                            fadeOutSpec = tween(durationMillis = SearchResultFadeOutDurationMillis),
                        ),
                    ) {
                        commentContent(comment)
                    }
                }
                if (footer != null) {
                    if (!steadyHeight) item(content = footer)
                    else item(key = "no-matches") {
                        Box(Modifier.animateItem(
                                fadeInSpec = tween(135, delayMillis = 98),
                                placementSpec = null, fadeOutSpec = tween(75),
                        )) { footer() }
                    }
                }
            }
        }
    }
}

private const val SearchResultFadeOutDurationMillis = 78
private const val SearchResultFadeInDurationMillis = 125
private const val SearchResultPlacementDelayMillis = 38
private const val SearchResultPlacementDurationMillis = 170
