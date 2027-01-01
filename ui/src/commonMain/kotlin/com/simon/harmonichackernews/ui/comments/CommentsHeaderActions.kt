@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.simon.harmonichackernews.ui.comments

import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import com.simon.harmonichackernews.settings.CommentsHeaderButton
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.key
import com.simon.harmonichackernews.ui.content.ContentMotionEasing
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import kotlin.time.Duration.Companion.milliseconds

import com.simon.harmonichackernews.resources.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.network.HackerNewsModerationAction
import com.simon.harmonichackernews.presentation.CommentsHeaderAction
import com.simon.harmonichackernews.presentation.CommentsMoreAction
import com.simon.harmonichackernews.presentation.CommentsShareAction
import com.simon.harmonichackernews.presentation.DomainSubmissionsPolicy
import com.simon.harmonichackernews.presentation.ItemModerationPolicy
import com.simon.harmonichackernews.ui.content.HarmonicSelectableMenuItem
import com.simon.harmonichackernews.ui.content.HarmonicDropdownMenu
import com.simon.harmonichackernews.ui.content.HarmonicMenuText
import com.simon.harmonichackernews.ui.common.AnimatedBookmarkIcon
import com.simon.harmonichackernews.ui.common.HarmonicTooltip
import com.simon.harmonichackernews.utils.AgePolicy
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringArrayResource

@Composable
fun CommentsHeaderActions(
    controller: CommentsScreenController,
    settings: CommentDisplaySettings,
    contentVersion: Int,
    bookmarksEnabled: Boolean,
    previewCommentActions: Boolean = false,
    onButtonsOverflowChanged: (List<CommentsHeaderButton>) -> Unit = {},
) {
    val story = controller.story
    val articleSummaryAvailable = story.isLink && settings.canProvideSummary && !story.summaryGeneratedSuccessfully
    val discussion = controller.discussionSummary
    val discussionSummaryAvailable = controller.canSummarizeDiscussion && (discussion.running || discussion.text.isBlank())
    val hasAccount = settings.hasAccountDetails
    val canReply = hasAccount && !AgePolicy.isOlderThanTwoWeeks(story.createdAtEpochSeconds)
    val combineActions = hasAccount && settings.combineHeaderActions
    var shareExpanded by remember { mutableStateOf(false) }
    var moreExpanded by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    var archiveExpanded by remember { mutableStateOf(false) }
    var choices by remember(story.id) { mutableStateOf<CommentsHeaderButton?>(null) }
    var domainSubmissions by remember(story.id) { mutableStateOf<String?>(null) }
    val storyDomain = remember(story.id, story.url, story.isLink) {
        DomainSubmissionsPolicy.domainFor(story.url, story.isLink)
    }
    val dismissMenus = {
        choices = null
        shareExpanded = false
        moreExpanded = false
    }
    LaunchedEffect(moreExpanded) {
        if (!moreExpanded) {
            // Keep the submenu composed through DropdownMenu's exit animation. Resetting it in the
            // same frame briefly reveals the parent menu behind the fading popup.
            delay(500.milliseconds)
            sortExpanded = false
            archiveExpanded = false
        }
    }
    val menuVisible = shareExpanded || moreExpanded || choices != null
    // The desktop window receives an unconsumed Escape after Compose dismisses a dropdown. Keep
    // the host-facing flag synchronized after composition so that same key cannot also navigate
    // away from the story.
    LaunchedEffect(menuVisible) {
        controller.updateHeaderMenuVisibility(menuVisible)
    }
    LaunchedEffect(controller.headerMenuDismissRequestVersion) {
        if (controller.headerMenuDismissRequestVersion > 0) dismissMenus()
    }
    DisposableEffect(controller) {
        onDispose { controller.updateHeaderMenuVisibility(false) }
    }
    val upvoted = controller.isUpvoted(story.id, story.isComment)
    val upvote = CommentVoteButton.up(upvoted)
    val downvote = CommentVoteButton.down(controller.headerDownvoted)
    val favorited = controller.isFavorited(story.id)
    val bookmarked = remember(contentVersion, story.id) {
        controller.isBookmarked(story.id)
    }
    // Keep the same keyed button compositions as availability and placement change.
    val actions = CommentsHeaderButton.entries.map { button ->
        val commentVote = when (button) {
            CommentsHeaderButton.VOTE -> upvote.takeIf { story.isComment }
            CommentsHeaderButton.DOWNVOTE -> downvote
            else -> null
        }
        val available = when (button) {
            CommentsHeaderButton.USER -> !combineActions
            CommentsHeaderButton.COMMENT -> canReply && !combineActions
            CommentsHeaderButton.VOTE -> hasAccount && !combineActions
            CommentsHeaderButton.DOWNVOTE -> controller.showHeaderDownvote && hasAccount && !combineActions
            CommentsHeaderButton.FAVORITE -> hasAccount
            CommentsHeaderButton.BOOKMARK -> bookmarksEnabled
            CommentsHeaderButton.SUMMARIZE -> articleSummaryAvailable || discussionSummaryAvailable
            CommentsHeaderButton.SIDE_BY_SIDE -> controller.sideBySideAvailable
            CommentsHeaderButton.OPEN_PARENT -> story.isComment && story.parentId > 0
            CommentsHeaderButton.OPEN_TOP_LEVEL -> story.isComment && story.rootStoryId > 0
            CommentsHeaderButton.SEARCH -> previewCommentActions || controller.comments.size > 1
            CommentsHeaderButton.SORT -> previewCommentActions || controller.comments.size > 2
            CommentsHeaderButton.COMMENTS_BY_OP -> previewCommentActions ||
                (!controller.opThreadFilterEnabled && controller.hasCommentsByOp)
            CommentsHeaderButton.COMMENTS_BY_ME -> previewCommentActions ||
                (!controller.userThreadFilterEnabled && controller.hasCommentsByUser)
            CommentsHeaderButton.DISABLE_AD_BLOCK -> controller.adBlockActive
            CommentsHeaderButton.ARCHIVE -> story.isLink
            else -> true
        }
        val label = commentVote?.label ?: when (button) {
            CommentsHeaderButton.COMMENT -> if (story.isComment) "Reply to comment" else "Reply to post"
            CommentsHeaderButton.VOTE -> if (upvoted) "Remove vote" else "Upvote"
            CommentsHeaderButton.FAVORITE -> if (favorited) "Remove favorite" else "Favorite"
            CommentsHeaderButton.BOOKMARK -> if (bookmarked) "Remove bookmark" else "Bookmark"
            CommentsHeaderButton.SIDE_BY_SIDE -> if (controller.sideBySideActive) "Exit side by side" else button.label
            CommentsHeaderButton.SUMMARIZE -> if (articleSummaryAvailable) button.label
                else "Summarize discussion"
            CommentsHeaderButton.COMMENTS_BY_OP -> story.by?.takeIf(String::isNotBlank)?.let { "Threads with $it" }
                ?: "Threads with the author"
            CommentsHeaderButton.COMMENTS_BY_ME -> "Threads with me"
            else -> button.label
        }
        val icon = commentVote?.icon ?: when {
            button == CommentsHeaderButton.VOTE && upvoted -> Res.drawable.ic_thumb_up_filled
            button == CommentsHeaderButton.FAVORITE && favorited -> Res.drawable.ic_star_filled
            button == CommentsHeaderButton.BOOKMARK && bookmarked -> Res.drawable.ic_bookmark_filled
            button == CommentsHeaderButton.SUMMARIZE && !articleSummaryAvailable -> Res.drawable.ic_assistant
            else -> button.icon
        }
        val loading = when (button) {
            CommentsHeaderButton.VOTE, CommentsHeaderButton.DOWNVOTE -> controller.storyVoteLoading &&
                (commentVote == null || controller.commentActionVoteLoadingAction == commentVote.action)
            CommentsHeaderButton.FAVORITE -> controller.storyFavoriteLoading
            CommentsHeaderButton.SUMMARIZE -> if (articleSummaryAvailable) controller.storySummaryLoading else discussion.running
            CommentsHeaderButton.REFRESH -> controller.refreshButtonInProgress
            else -> false
        }
        HeaderAction(icon, label, button, loading, available,
            enabled = commentVote == null || !controller.storyVoteLoading,
            active = button == CommentsHeaderButton.SIDE_BY_SIDE && controller.sideBySideActive)
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(CommentsHeaderActionButtonSize)) {
        // Animate absolute positions once, including the Large-details inset. Animating the
        // parent inset too would continually retarget the buttons and prolong their motion.
        val inset = if (combineActions) 16f else 0f
        val contentWidth = maxWidth.value - inset * 2
        val capacity = (contentWidth / 48f).toInt().coerceAtLeast(2)
        val inline = settings.headerButtons.inlineButtons(actions.filter { it.available }.map { it.action },
            capacity, hasAccount, combineActions)
        val overflow = actions.filter { it.available && it.action !in inline }
        val selectedOverflow = overflow.filter {
            settings.headerButtons.isShown(it.action, hasAccount, combineActions)
        }.map { it.action }
        SideEffect { onButtonsOverflowChanged(selectedOverflow) }
        val count = inline.size + 1
        val padding = commentActionPadding(contentWidth, count)
        val buttonWidth = commentActionButtonWidth(contentWidth, count)
        val gap = ((contentWidth - padding * 2 - count * buttonWidth) / (count + 1)).coerceAtLeast(0f)
        fun position(index: Int) = (inset + padding + gap + index * (buttonWidth + gap)).dp
        val onAction: (CommentsHeaderButton) -> Unit = { button ->
            // Bookmark remains open so its changed state is visible in the menu.
            if (button != CommentsHeaderButton.BOOKMARK) dismissMenus()
            when (button) {
                CommentsHeaderButton.USER -> controller.listener.onHeaderAction(CommentsHeaderAction.USER)
                CommentsHeaderButton.COMMENT -> controller.listener.onHeaderAction(CommentsHeaderAction.REPLY)
                CommentsHeaderButton.VOTE -> controller.listener.onHeaderAction(if (story.isComment) upvote.headerAction else CommentsHeaderAction.VOTE)
                CommentsHeaderButton.DOWNVOTE -> controller.listener.onHeaderAction(downvote.headerAction)
                CommentsHeaderButton.FAVORITE -> controller.listener.onHeaderAction(CommentsHeaderAction.FAVORITE)
                CommentsHeaderButton.BOOKMARK -> controller.listener.onHeaderAction(CommentsHeaderAction.BOOKMARK)
                CommentsHeaderButton.SUMMARIZE -> if (articleSummaryAvailable) {
                    controller.listener.onHeaderAction(CommentsHeaderAction.SUMMARIZE)
                } else {
                    controller.listener.onSummarizeDiscussion()
                }
                CommentsHeaderButton.SHARE -> shareExpanded = true
                CommentsHeaderButton.REFRESH -> {
                    controller.beginHeaderRefresh(showProgressInButton = button in inline)
                    controller.listener.onHeaderAction(CommentsHeaderAction.REFRESH)
                }
                CommentsHeaderButton.SIDE_BY_SIDE -> controller.toggleSideBySide()
                CommentsHeaderButton.SORT -> { sortExpanded = true; archiveExpanded = false; moreExpanded = true }
                CommentsHeaderButton.ARCHIVE -> { archiveExpanded = true; sortExpanded = false; moreExpanded = true }
                else -> controller.listener.onMoreAction(when (button) {
                    CommentsHeaderButton.OPEN_PARENT -> CommentsMoreAction.OPEN_PARENT
                    CommentsHeaderButton.OPEN_TOP_LEVEL -> CommentsMoreAction.OPEN_TOP_LEVEL
                    CommentsHeaderButton.SEARCH -> CommentsMoreAction.SEARCH
                    CommentsHeaderButton.COMMENTS_BY_OP -> CommentsMoreAction.COMMENTS_BY_OP
                    CommentsHeaderButton.COMMENTS_BY_ME -> CommentsMoreAction.COMMENTS_BY_ME
                    CommentsHeaderButton.OPEN_BROWSER -> CommentsMoreAction.OPEN_BROWSER
                    CommentsHeaderButton.DISABLE_AD_BLOCK -> CommentsMoreAction.DISABLE_AD_BLOCK
                })
            }
        }
        // Pane transfers remeasure this retained header at a different width. Start placement
        // and visibility at that pane's layout instead of replaying the other pane's motion.
        actions.forEach { action -> key(maxWidth, action.action) {
            val index = inline.indexOf(action.action)
            // Retained buttons keep moving while additions gently fade into their new slots.
            val lastPosition = remember { mutableStateOf(position(index.coerceAtLeast(0))) }
            if (index >= 0) lastPosition.value = position(index)
            val x by key(index >= 0) {
                animateDpAsState(lastPosition.value, tween(220, delayMillis = 80, easing = ContentMotionEasing), label = "${action.action} position")
            }
            AnimatedVisibility(
                visible = index >= 0,
                modifier = Modifier.offset { IntOffset(x.roundToPx(), 0) },
                enter = fadeIn(tween(180, delayMillis = 120)) +
                    scaleIn(tween(180, delayMillis = 120), initialScale = 0.85f),
                exit = fadeOut(tween(80)),
            ) {
                Box {
                    val hasStoryVoteMenu = action.action == CommentsHeaderButton.VOTE && !story.isComment
                    HeaderActionButton(action, Modifier.width(buttonWidth.dp).height(CommentsHeaderActionButtonSize), story.id,
                        onLongClick = if (hasStoryVoteMenu || action.action == CommentsHeaderButton.SUMMARIZE) {
                            { choices = action.action }
                        } else null,
                    ) { onAction(action.action) }
                    if (hasStoryVoteMenu) {
                        StoryVoteMenu(choices == action.action, dismissMenus, upvoted, controller.listener::onHeaderAction)
                    }
                    if (action.action == CommentsHeaderButton.SUMMARIZE) {
                        HarmonicDropdownMenu(expanded = choices == action.action, onDismiss = dismissMenus) {
                            if (articleSummaryAvailable) {
                                HeaderChoice("Summarize article", Res.drawable.ic_auto_awesome, !controller.storySummaryLoading) {
                                    dismissMenus()
                                    controller.listener.onHeaderAction(CommentsHeaderAction.SUMMARIZE)
                                }
                            }
                            if (discussionSummaryAvailable) {
                                HeaderChoice("Summarize discussion", Res.drawable.ic_assistant,
                                    !discussion.running && !controller.discussionRequestBlocked) {
                                    dismissMenus()
                                    controller.listener.onSummarizeDiscussion()
                                }
                            }
                        }
                    }
                    if (action.action == CommentsHeaderButton.SHARE) {
                        ShareMenu(shareExpanded, story.isLink, { shareExpanded = false }, controller.listener::onShareAction)
                    }
                }
            }
        } }
        val moreX by key(maxWidth) {
            animateDpAsState(position(inline.size), tween(220, delayMillis = 80, easing = ContentMotionEasing), label = "More position")
        }
        Box(Modifier.offset { IntOffset(moreX.roundToPx(), 0) }.width(buttonWidth.dp).height(CommentsHeaderActionButtonSize)) {
            HarmonicTooltip("More options") {
                IconButton(onClick = {
                    sortExpanded = false
                    archiveExpanded = false
                    moreExpanded = true
                }, modifier = Modifier.width(buttonWidth.dp).height(CommentsHeaderActionButtonSize)) {
                    Icon(painterResource(Res.drawable.ic_more_vert), "More options", Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (CommentsHeaderButton.SHARE !in inline) {
                ShareMenu(shareExpanded, story.isLink, { shareExpanded = false }, controller.listener::onShareAction)
            }
            MoreMenu(
                expanded = moreExpanded,
                sortExpanded = sortExpanded,
                archiveExpanded = archiveExpanded,
                controller = controller,
                canModerate = settings.canModerate && story.loaded,
                overflowActions = overflow.filterNot {
                    it.action == CommentsHeaderButton.SUMMARIZE && !articleSummaryAvailable
                },
                showDiscussionSummary = !previewCommentActions && discussionSummaryAvailable,
                storyDomain = storyDomain,
                onShowDomainSubmissions = { domain ->
                    moreExpanded = false
                    domainSubmissions = domain
                },
                onAction = onAction,
                onDismiss = dismissMenus,
                onSubmenuBack = { sortExpanded = false; archiveExpanded = false },
            )
        }
    }
    domainSubmissions?.let { domain ->
        DomainSubmissionsSheet(
            domain = domain,
            excludedStoryId = story.id,
            onDismiss = { domainSubmissions = null },
        )
    }
}

private val CommentsHeaderActionButtonSize = 54.dp

private data class HeaderAction(
    val icon: DrawableResource,
    val label: String,
    val action: CommentsHeaderButton,
    val loading: Boolean = false,
    val available: Boolean = true,
    val active: Boolean = false,
    val enabled: Boolean = true,
)

private data class HeaderActionVisual(
    val icon: DrawableResource,
    val label: String,
    val loading: Boolean,
)

@Composable
private fun HeaderActionButton(
    action: HeaderAction,
    modifier: Modifier,
    itemId: Int,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    HarmonicTooltip(action.label, enabled = onLongClick == null) {
        val content: @Composable () -> Unit = content@{
            if (action.action == CommentsHeaderButton.BOOKMARK) {
                AnimatedBookmarkIcon(
                    bookmarked = action.icon == Res.drawable.ic_bookmark_filled,
                    itemId = itemId,
                )
                return@content
            }
            AnimatedContent(
                targetState = HeaderActionVisual(action.icon, action.label, action.loading),
                transitionSpec = {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(150))
                },
                // Keep the 28dp spinner and 24dp icon centered while the content size animates.
                contentAlignment = Alignment.Center,
                label = "${action.label} loading transition",
            ) { visual ->
                if (visual.loading) {
                    HarmonicLoadingIndicator(
                        modifier = Modifier
                            .size(28.dp)
                            .semantics { contentDescription = visual.label },
                    )
                } else {
                    Icon(
                        painterResource(visual.icon),
                        contentDescription = visual.label,
                        modifier = Modifier.size(24.dp),
                        tint = if (action.active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (onLongClick == null) {
            IconButton(onClick = onClick, enabled = action.enabled && !action.loading, modifier = modifier) { content() }
        } else {
            Box(
                modifier.clip(CircleShape).combinedClickable(
                    enabled = action.enabled && !action.loading,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClickLabel = if (action.action == CommentsHeaderButton.SUMMARIZE) "Summary options" else "Voting options",
                    onLongClick = onLongClick,
                ),
                contentAlignment = Alignment.Center,
            ) { content() }
        }
    }
}


@Composable
internal fun StoryVoteMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    upvoted: Boolean,
    onAction: (CommentsHeaderAction) -> Unit,
) {
    fun select(action: CommentsHeaderAction) {
        onDismiss()
        onAction(action)
    }
    HarmonicDropdownMenu(expanded = expanded, onDismiss = onDismiss) {
        HeaderChoice("Upvote", Res.drawable.ic_thumb_up, !upvoted) { select(CommentsHeaderAction.UPVOTE) }
        HeaderChoice("Unvote", Res.drawable.ic_thumbs_up_down_unvote, upvoted) { select(CommentsHeaderAction.UNVOTE) }
    }
}

@Composable
private fun HeaderChoice(label: String, icon: DrawableResource, enabled: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { HarmonicMenuText(label, color = LocalContentColor.current) },
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(24.dp)) },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun ShareMenu(
    expanded: Boolean,
    isLink: Boolean,
    onDismiss: () -> Unit,
    onAction: (CommentsShareAction) -> Unit,
) {
    HarmonicDropdownMenu(expanded = expanded, onDismiss = onDismiss) {
        var title by remember { mutableStateOf(false) }
        @Composable fun action(label: String, id: CommentsShareAction, icon: DrawableResource) {
            DropdownMenuItem(
                text = { CommentsMenuText(label) },
                leadingIcon = { Icon(painterResource(icon), null, Modifier.size(22.dp)) },
                onClick = {
                    onDismiss()
                    onAction(id)
                },
            )
        }
        if (isLink) {
            action("Article", if (title) CommentsShareAction.ARTICLE_WITH_TITLE else CommentsShareAction.ARTICLE, Res.drawable.ic_public)
        }
        action("Discussion", if (title) CommentsShareAction.HN_WITH_TITLE else CommentsShareAction.HN, Res.drawable.ic_forum)
        if (isLink) {
            action("Both links", if (title) CommentsShareAction.ARTICLE_AND_HN else CommentsShareAction.BOTH_LINKS, Res.drawable.ic_link)
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Row(
            modifier = Modifier.fillMaxWidth()
                .toggleable(value = title, role = Role.Checkbox) { title = it }
                .heightIn(min = 48.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = title, onCheckedChange = null, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            CommentsMenuText("Include title")
        }
    }
}

@Composable
private fun MoreMenu(
    expanded: Boolean,
    sortExpanded: Boolean,
    archiveExpanded: Boolean,
    controller: CommentsScreenController,
    overflowActions: List<HeaderAction>,
    showDiscussionSummary: Boolean,
    storyDomain: String?,
    onShowDomainSubmissions: (String) -> Unit,
    canModerate: Boolean,
    onAction: (CommentsHeaderButton) -> Unit,
    onDismiss: () -> Unit,
    onSubmenuBack: () -> Unit,
) {
    val story = controller.story
    val page = when {
        sortExpanded -> MoreMenuPage.Sort
        archiveExpanded -> MoreMenuPage.Archive
        else -> MoreMenuPage.Root
    }
    HarmonicDropdownMenu(
        expanded = expanded,
        onDismiss = onDismiss,
        // Parent and submenu labels used to change the popup width mid-animation, shifting both
        // popup edges diagonally. A stable width keeps the anchor and transform origin fixed.
        modifier = Modifier.width(248.dp),
    ) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.fillMaxWidth(),
            transitionSpec = {
                val forward = initialState == MoreMenuPage.Root && targetState != MoreMenuPage.Root
                val direction = if (forward) 1 else -1
                val duration = if (forward) 220 else 190
                val fadeThroughDelay = if (forward) 80 else 70
                val enter = slideInHorizontally(
                    animationSpec = tween(duration, easing = FastOutSlowInEasing),
                    initialOffsetX = { width -> direction * (width / 7).coerceAtLeast(1) },
                ) + fadeIn(
                    tween(
                        durationMillis = duration - fadeThroughDelay,
                        delayMillis = fadeThroughDelay,
                    ),
                )
                val exit = slideOutHorizontally(
                    animationSpec = tween(duration - 40, easing = FastOutSlowInEasing),
                    targetOffsetX = { width -> -direction * (width / 7).coerceAtLeast(1) },
                ) + fadeOut(tween(fadeThroughDelay))
                (enter togetherWith exit).using(
                    SizeTransform(clip = true) { _, _ ->
                        tween(duration, easing = FastOutSlowInEasing)
                    },
                )
            },
            label = "comments more submenu",
        ) { visiblePage ->
            Column(Modifier.fillMaxWidth()) {
                when (visiblePage) {
                    MoreMenuPage.Sort -> {
                        SubmenuHeader("Sort comments", onSubmenuBack)
                        Spacer(Modifier.height(8.dp))
                        val options = stringArrayResource(Res.array.comment_sorting)
                        options.forEach { option ->
                            HarmonicSelectableMenuItem(
                                selected = option == controller.currentSorting,
                                text = { CommentsMenuText(option) },
                                selectedLeadingIcon = {
                                    Icon(
                                        painterResource(Res.drawable.ic_check), null, Modifier.size(24.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                onClick = {
                                    onDismiss()
                                    controller.listener.onSortComments(option)
                                },
                            )
                        }
                    }

                    MoreMenuPage.Archive -> {
                        SubmenuHeader("View on archive", onSubmenuBack)
                        @Composable fun archive(label: String, action: CommentsMoreAction) {
                            DropdownMenuItem(
                                text = { CommentsMenuText(label) },
                                onClick = {
                                    onDismiss()
                                    controller.listener.onMoreAction(action)
                                },
                            )
                        }
                        archive("archive.org", CommentsMoreAction.ARCHIVE_ORG)
                        archive("archive.is", CommentsMoreAction.ARCHIVE_IS)
                        archive("archive.today", CommentsMoreAction.ARCHIVE_TODAY)
                        archive("archive.ph", CommentsMoreAction.ARCHIVE_PH)
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        archive("wallhop.io", CommentsMoreAction.ARCHIVE_WALLHOP)
                        archive("unwall.app", CommentsMoreAction.ARCHIVE_UNWALL)
                    }

                    MoreMenuPage.Root -> {
                        if (showDiscussionSummary) {
                            DropdownMenuItem(
                                text = { CommentsMenuText("Summarize discussion") },
                                leadingIcon = { Icon(painterResource(Res.drawable.ic_assistant), null) },
                                enabled = !controller.discussionRequestBlocked && !controller.discussionSummary.running,
                                onClick = {
                                    onDismiss()
                                    controller.listener.onSummarizeDiscussion()
                                },
                            )
                        }
                        @Composable fun latest() {
                            if (controller.comments.size <= 2) return
                            DropdownMenuItem(
                                text = { CommentsMenuText("Latest replies") },
                                leadingIcon = { Icon(painterResource(Res.drawable.ic_schedule), null) },
                                onClick = {
                                    onDismiss()
                                    controller.showLatestReplies()
                                },
                            )
                        }
                        val lastDiscussion = overflowActions.indexOfLast {
                            it.action == CommentsHeaderButton.SORT || it.action == CommentsHeaderButton.SEARCH
                        }
                        if (lastDiscussion < 0) latest()
                        overflowActions.forEachIndexed { index, item ->
                            DropdownMenuItem(
                                text = { CommentsMenuText(
                                    if (item.action == CommentsHeaderButton.SUMMARIZE) "Summarize article" else item.label,
                                ) },
                                leadingIcon = {
                                    if (item.action == CommentsHeaderButton.BOOKMARK) {
                                        AnimatedBookmarkIcon(item.icon == Res.drawable.ic_bookmark_filled, story.id, description = null)
                                    } else if (item.loading) HarmonicLoadingIndicator(Modifier.size(24.dp))
                                    else Icon(painterResource(item.icon), null)
                                },
                                trailingIcon = if (item.action in listOf(CommentsHeaderButton.SHARE,
                                        CommentsHeaderButton.SORT, CommentsHeaderButton.ARCHIVE)) {
                                    { Icon(painterResource(Res.drawable.ic_chevron_right), null) }
                                } else null,
                                enabled = item.enabled && !item.loading,
                                onClick = { onAction(item.action) },
                            )
                            if (index == lastDiscussion) latest()
                        }
                        if (storyDomain != null) {
                            DropdownMenuItem(
                                text = {
                                    val label = "More from $storyDomain"
                                    HarmonicMenuText(
                                        "More from " + storyDomain.withHostBreaks(),
                                        Modifier.clearAndSetSemantics { text = AnnotatedString(label) },
                                    )
                                },
                                leadingIcon = { Icon(painterResource(Res.drawable.ic_public), null) },
                                onClick = {
                                    onDismiss()
                                    onShowDomainSubmissions(storyDomain)
                                },
                            )
                        }
                        ItemModerationPolicy.availableActions(
                            hasAccount = canModerate,
                            isDead = story.isDead,
                        ).forEach { moderationAction ->
                            DropdownMenuItem(
                                text = { CommentsMenuText(moderationAction.label) },
                                leadingIcon = { Icon(painterResource(moderationAction.drawable), null) },
                                onClick = {
                                    onDismiss()
                                    controller.listener.onMoreAction(moderationAction.moreAction)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

private enum class MoreMenuPage { Root, Sort, Archive }

@Composable
private fun SubmenuHeader(title: String, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { CommentsMenuText(title) },
        leadingIcon = {
            Icon(
                painterResource(Res.drawable.ic_arrow_back),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        onClick = onClick,
    )
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun CommentsMenuText(text: String) {
    HarmonicMenuText(text)
}

/** Reduce only the width when the normal targets would force another row. */
internal fun commentActionButtonWidth(width: Float, actionCount: Int): Float =
    if (width >= actionCount * CommentsHeaderActionButtonSize.value) {
        CommentsHeaderActionButtonSize.value
    } else {
        48f
    }

/** Cap SpaceEvenly gaps at 24dp, centering the actions once they reach that spacing. */
internal fun commentActionPadding(width: Float, actionCount: Int): Float {
    val maxRowWidth = actionCount * CommentsHeaderActionButtonSize.value + (actionCount + 1) * 24f
    return ((width - maxRowWidth) / 2f).coerceAtLeast(0f)
}

private val HackerNewsModerationAction.drawable: DrawableResource
    get() = when (this) {
        HackerNewsModerationAction.FLAG -> Res.drawable.ic_flag
        HackerNewsModerationAction.VOUCH -> Res.drawable.ic_verified
    }

private val HackerNewsModerationAction.label: String
    get() = when (this) {
        HackerNewsModerationAction.FLAG -> "Flag post"
        HackerNewsModerationAction.VOUCH -> "Vouch for post"
    }

private val HackerNewsModerationAction.moreAction: CommentsMoreAction
    get() = when (this) {
        HackerNewsModerationAction.FLAG -> CommentsMoreAction.FLAG
        HackerNewsModerationAction.VOUCH -> CommentsMoreAction.VOUCH
    }
