@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simon.harmonichackernews.ui.stories

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import com.simon.harmonichackernews.ui.common.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_cloud_off
import com.simon.harmonichackernews.resources.ic_library_books
import com.simon.harmonichackernews.resources.ic_refresh
import com.simon.harmonichackernews.resources.ic_search
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

internal const val SavedListTransitionDurationMillis = 220

data class StoryListStatusState(
    val loading: Boolean,
    val loadingFailed: Boolean,
    val serverError: Boolean,
    val failureMessage: String,
    val showCachedAction: Boolean,
    val showEmptySavedList: Boolean,
    val emptySavedListText: String,
    val emptySavedListIcon: DrawableResource,
    val showEmptySearch: Boolean,
    val emptySavedListHint: String? = null,
)

@Composable
fun StoryListStatus(
    state: StoryListStatusState,
    searchMode: Boolean,
    normalColor: Color,
    disabledColor: Color,
    fontFamily: FontFamily,
    loadingIndicator: @Composable () -> Unit = {
        HarmonicLoadingIndicator(modifier = Modifier.size(48.dp))
    },
    centerFailure: Boolean = false,
    showFailure: Boolean = true,
    onRetry: () -> Unit,
    onShowCached: () -> Unit,
    searchFilterCount: Int = 0,
    clearSearchFilters: () -> Unit = {},
) {
    @Composable
    fun failure(failureState: StoryListStatusState) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (centerFailure) Modifier.fillMaxSize() else Modifier)
                .padding(top = if (centerFailure) 0.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (centerFailure) Arrangement.Center else Arrangement.Top,
        ) {
            Icon(painterResource(Res.drawable.ic_cloud_off), null, Modifier.size(48.dp), tint = normalColor)
            Text(
                if (failureState.serverError) "Server error" else failureState.failureMessage,
                color = normalColor,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 22.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Column(
                Modifier.padding(
                    top = 8.dp,
                    bottom = if (failureState.showCachedAction && !searchMode) 12.dp else 0.dp,
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onRetry,
                    modifier = Modifier.height(48.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    ),
                ) {
                    Icon(
                        painter = painterResource(Res.drawable.ic_refresh),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Retry",
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                    )
                }
                if (failureState.showCachedAction && !searchMode) {
                    OutlinedButton(
                        onClick = onShowCached,
                        modifier = Modifier.height(48.dp),
                    ) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_library_books),
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Show cached stories",
                            fontFamily = fontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                        )
                    }
                }
            }
        }
    }

    var visibleHint by remember { mutableStateOf(state.emptySavedListHint) }
    var visibleEmptySavedListText by remember { mutableStateOf(state.emptySavedListText) }
    val failureVisible = showFailure && (state.loadingFailed || state.serverError)
    var retainedFailureState by remember { mutableStateOf(state) }
    LaunchedEffect(failureVisible, state) {
        if (failureVisible) retainedFailureState = state
    }
    // Keep the heading and cached action in the outgoing layout until it has fully collapsed.
    val failureState = if (failureVisible) state else retainedFailureState
    LaunchedEffect(state.showEmptySavedList, state.emptySavedListText, state.emptySavedListHint) {
        if (state.showEmptySavedList) visibleHint = state.emptySavedListHint
        visibleEmptySavedListText = retainedEmptySavedListText(
            current = visibleEmptySavedListText,
            next = state.emptySavedListText,
            visible = state.showEmptySavedList,
        )
    }
    if (searchMode) {
        // Retain the outgoing filter count and terminal message together.
        AnimatedContent(
            targetState = state to searchFilterCount,
            contentKey = { (page, _) ->
                when {
                    page.loading -> 1
                    page.loadingFailed || page.serverError -> 2
                    page.showEmptySearch -> 3
                    else -> 0
                }
            },
            transitionSpec = {
                (fadeIn(tween(130, 72)) togetherWith fadeOut(tween(90)))
                    .using(SizeTransform { _, _ -> tween(210) })
            },
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
            label = "Search results status",
        ) { (page, filters) ->
            when {
                page.loading -> {
                    Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) {
                        loadingIndicator()
                    }
                }
                showFailure && (page.loadingFailed || page.serverError) -> {
                    failure(page)
                }
                page.showEmptySearch -> {
                    EmptyState(
                        text = "No stories found",
                        hint = if (filters > 0) "Try searching without the filters." else null,
                        actionLabel = if (filters > 0) {
                            if (filters == 1) "Clear filter" else "Clear $filters filters"
                        } else null,
                        onAction = clearSearchFilters,
                        icon = Res.drawable.ic_search,
                        color = normalColor,
                        fontFamily = fontFamily,
                        large = true,
                    )
                }
                else -> Spacer(Modifier.fillMaxWidth())
            }
        }
        return
    }
    AnimatedVisibility(
        visible = state.loading,
        enter = fadeIn(tween(180)) + expandVertically(
            animationSpec = tween(220),
            expandFrom = Alignment.Top,
            clip = false,
        ),
        exit = fadeOut(tween(140)) + shrinkVertically(
            animationSpec = tween(180),
            shrinkTowards = Alignment.Top,
            clip = false,
        ),
    ) {
        Box(Modifier.fillMaxWidth().padding(top = 20.dp), contentAlignment = Alignment.Center) {
            loadingIndicator()
        }
    }
    AnimatedVisibility(
        failureVisible,
        enter = if (centerFailure) fadeIn(tween(180)) else fadeIn(tween(180)) + expandVertically(
            animationSpec = tween(220),
            expandFrom = Alignment.Top,
        ),
        exit = if (centerFailure) fadeOut(tween(140)) else fadeOut(tween(140)) + shrinkVertically(
            animationSpec = tween(220),
            shrinkTowards = Alignment.Top,
        ),
        modifier = if (centerFailure) Modifier.fillMaxSize() else Modifier,
    ) {
        failure(failureState)
    }
    AnimatedVisibility(
        state.showEmptySavedList,
        // Lazy rows keep drawing while animateItem runs its exit fade. Keep this header content at
        // zero height until that fade completes so the header background cannot cover the rows.
        enter = fadeIn(
            tween(
                durationMillis = 180,
                delayMillis = SavedListTransitionDurationMillis,
            ),
        ) + expandVertically(
            animationSpec = tween(
                durationMillis = 1,
                delayMillis = SavedListTransitionDurationMillis,
            ),
            expandFrom = Alignment.Top,
        ),
        exit = fadeOut(tween(140)) + shrinkVertically(
            animationSpec = tween(durationMillis = 1),
            shrinkTowards = Alignment.Top,
        ),
    ) {
        AnimatedContent(
            targetState = Triple(visibleEmptySavedListText, visibleHint, state.emptySavedListIcon),
            transitionSpec = {
                (fadeIn(tween(140, 80)) togetherWith fadeOut(tween(100)))
                    .using(SizeTransform { _, _ -> tween(210) })
            },
            label = "Saved list explanation",
        ) { (message, hint, symbol) ->
            EmptyState(
                text = message,
                hint = hint,
                icon = symbol,
                color = normalColor,
                fontFamily = fontFamily,
                large = true,
            )
        }
    }
}

internal fun retainedEmptySavedListText(
    current: String,
    next: String,
    visible: Boolean,
): String = if (visible) next else current

@Composable
internal fun EmptyState(
    text: String,
    icon: DrawableResource,
    color: Color,
    fontFamily: FontFamily,
    large: Boolean,
    hint: String? = null,
    actionLabel: String? = null,
    onAction: () -> Unit = {},
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = if (large) 56.dp else 32.dp, bottom = if (large) 36.dp else 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painterResource(icon), null, Modifier.size(44.dp),
            tint = if (hint == null) color else MaterialTheme.colorScheme.primary,
        )
        Text(
            text = text,
            color = color,
            fontFamily = fontFamily,
            fontSize = if (large) 24.sp else 14.sp,
            fontWeight = if (large) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.padding(top = if (large) 4.dp else 8.dp),
        )
        if (hint != null) {
            Text(
                text = hint, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = fontFamily,
                fontSize = 15.sp, lineHeight = 21.sp,
                modifier = Modifier.widthIn(max = 380.dp).padding(horizontal = 30.dp, vertical = 10.dp),
            )
        }
        if (actionLabel != null) {
            Button(onClick = onAction, modifier = Modifier.padding(top = 4.dp)) {
                Text(actionLabel, fontFamily = fontFamily, fontWeight = FontWeight.Medium)
            }
        }
    }
}
