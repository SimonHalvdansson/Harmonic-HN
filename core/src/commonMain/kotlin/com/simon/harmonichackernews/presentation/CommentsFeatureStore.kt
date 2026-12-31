package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.network.ReferenceLinkPreviewRuntime
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.presentationSnapshot
import com.simon.harmonichackernews.data.toSnapshot
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.summary.StorySummaryDiagnostics
import com.simon.harmonichackernews.summary.DiscussionSummaryState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

/** Complete immutable comments feature state shared by Android, desktop, and iOS hosts. */
data class CommentsState(
    val story: StoryListItemSnapshot? = null,
    val showWebsite: Boolean = false,
    val accountUser: String? = null,
    val initialThreadCached: Boolean = false,
    val presenter: CommentsPresenterState = CommentsPresenterState(),
    val settings: CommentsSettingsState? = null,
    val summaryLoading: Boolean = false,
    val summaryDiagnostics: StorySummaryDiagnostics? = null,
    val discussionSummary: DiscussionSummaryState = DiscussionSummaryState(),
    val canSummarizeDiscussion: Boolean = false,
    val discussionRequestBlocked: Boolean = false,
    val headerPreviewResource: StoryPreviewResourceState? = null,
    /** The signed-in user has commented on the opened story. */
    val commented: Boolean = false,
    val canDownvoteHeader: Boolean = false,
    /** Story-scoped debug presentation; never changes the stored read baseline. */
    val debugMarkAllCommentsNew: Boolean = false,
) {
    val thread: PortableCommentThreadState get() = presenter.thread
}

sealed interface CommentsIntent {
    data class ToggleComment(val commentId: Int) : CommentsIntent
    data class RecordScrollPosition(val commentId: Int, val offset: Int) : CommentsIntent
    data class CommentAction(
        val comment: PortableCommentItem,
        val action: CommentMenuAction,
    ) : CommentsIntent
    data object OpenHeaderLink : CommentsIntent
    data class HeaderPreviewImageResult(val imageUrl: String, val success: Boolean) : CommentsIntent
    data class HeaderAction(val action: CommentsHeaderAction) : CommentsIntent
    data object RetryOfficialBranches : CommentsIntent
    data object SummarizeDiscussion : CommentsIntent
    data class ShareAction(val action: CommentsShareAction) : CommentsIntent
    data class MoreAction(val action: CommentsMoreAction) : CommentsIntent
    data class ExpandParents(val commentId: Int) : CommentsIntent
    data class SearchQuery(val query: String) : CommentsIntent
    data class SearchActive(val active: Boolean) : CommentsIntent
    data class Sort(val sorting: String) : CommentsIntent
    data class SheetAction(val action: CommentsSheetAction) : CommentsIntent
    data class PollOption(val optionId: Int) : CommentsIntent
}

/** Canonical owner for Comments state, intents, effects, and retained workflow state. */
class CommentsFeatureStore internal constructor(
    private val scope: CoroutineScope,
    private val runtime: CommentsFeatureRuntime,
    val referencePreview: ReferenceLinkPreviewRuntime? = null,
    private val commentedStoryIds: StateFlow<Set<Int>>? = null,
    private val newAccounts: NewAccountTracker? = null,
) : FeatureStore<CommentsIntent, CommentsState, CommentsFeatureEffect> {
    private var debugMarkAllCommentsNew = false
    private val mutableState = MutableStateFlow(snapshot())
    override val state: StateFlow<CommentsState> = mutableState.asStateFlow()
    private val mutableEffects = MutableSharedFlow<CommentsFeatureEffect>(extraBufferCapacity = 64)
    override val effects: SharedFlow<CommentsFeatureEffect> = mutableEffects.asSharedFlow()
    private val jobs = mutableListOf<Job>()
    private var openingAuthors: Job? = null
    private var observing = false
    private var closed = false

    val savedItemState: SavedItemStateReader get() = runtime.savedItems

    /** Whether an item is already loaded in this thread, so a reveal can scroll to it. */
    fun hasComment(commentId: Int): Boolean =
        state.value.thread.allComments.any { it.id == commentId }

    fun start(
        initialStory: Story,
        showWebsite: Boolean,
        scrollToCommentId: Int,
        restoring: Boolean,
        restoredSorting: String?,
        debugMarkAllCommentsNew: Boolean = false,
    ) {
        if (closed) return
        this.debugMarkAllCommentsNew = debugMarkAllCommentsNew
        observeOnce()
        runtime.initializeFromSettings(
            initialStory = initialStory,
            showWebsite = showWebsite,
            scrollToCommentId = scrollToCommentId,
            restoring = restoring,
            restoredSorting = restoredSorting,
        )
        openingAuthors?.cancel()
        openingAuthors = newAccounts?.let { tracker ->
            scope.launch {
                tracker.startSession()
                if (showWebsite) return@launch
                // Start before row composition. Only warm the opening rows, once per thread.
                val rows = runtime.thread.state.first { it.visibleComments.isNotEmpty() }.visibleComments
                val settings = runtime.settingsState.filterNotNull().first().displaySettings
                if (!settings.showNewAccountBadges) return@launch
                val target = scrollToCommentId.takeIf { it > 0 } ?: runtime.sessionState.scrollProgress.topCommentId
                val start = if (target > 0) rows.indexOfFirst { it.comment.id == target }.coerceAtLeast(0) else 0
                val opening = rows.subList(start, minOf(start + 5, rows.size))
                opening.mapNotNull {
                    tracker.authorForBadge(it.comment, runtime.accountUser, settings.showNewAccountBadges)
                }.distinct().forEach { author ->
                    launch { tracker.resolve(author) }
                }
            }
        }
        publish()
    }

    fun onResume() {
        runtime.resume()
        publish()
    }

    fun reconcileSettings() {
        runtime.reconcileSettings()
        publish()
    }

    fun startSummary(articleText: String?) {
        runtime.startSummary(articleText)
        publish()
    }

    val summaryPageTextRetryGeneration: Long? get() = runtime.summaryPageTextRetryGeneration

    fun completeSummaryPageTextRetry(generation: Long, text: String?) {
        runtime.completeSummaryPageTextRetry(generation, text)
        publish()
    }

    fun updatePresentationCapabilities(capabilities: CommentsPresentationCapabilities) {
        runtime.updatePresentationCapabilities(capabilities)
        publish()
    }

    /** Rebuilds the immutable UI snapshot after a story-scoped service mutates presentation data. */
    fun refreshStoryPresentation() {
        if (closed) return
        publish()
    }

    fun loadInitial(restoreScrollFromCache: Boolean) =
        runtime.loadInitial(restoreScrollFromCache).also { publish() }

    fun captureCollapsedComments() = runtime.captureCollapsedComments()
    fun restoreScrollProgress(): CommentsScrollRestoration? = runtime.restoreScrollProgress()
        .also { publish() }
    fun consumeCommentTarget(): CommentTargetResolution = runtime.consumeCommentTarget()
        .also { publish() }
    fun comment(commentId: Int): PortableCommentItem? = runtime.comment(commentId)
    fun canSwitchStoryView(storyId: Int): Boolean = runtime.canSwitchStoryView(storyId)

    fun recordHeaderPreviewTint(
        sourceUrl: String,
        baseColorArgb: Int,
        paletteConfigKey: String,
        tintColorArgb: Int,
    ): Int? = runtime.recordHeaderPreviewTint(
        sourceUrl,
        baseColorArgb,
        paletteConfigKey,
        tintColorArgb,
    ).also { publish() }

    override fun accept(intent: CommentsIntent) {
        if (closed) return
        when (intent) {
            is CommentsIntent.ToggleComment -> runtime.toggleExpanded(intent.commentId)
            is CommentsIntent.RecordScrollPosition -> {
                runtime.recordScrollPosition(intent.commentId, intent.offset)
                // Scroll restoration lives in CommentsSessionState, not CommentsState. Publishing
                // here rebuilt the complete immutable story snapshot for every scroll offset even
                // though collectors could not observe a state change.
                return
            }
            is CommentsIntent.CommentAction -> runtime.commentAction(
                action = intent.action,
                comment = intent.comment,
                voteLoading = runtime.state.commentVoteLoadingId == intent.comment.id,
                downvoted = intent.comment.id in runtime.state.downvotedCommentIds,
            )
            CommentsIntent.OpenHeaderLink -> runtime.openHeaderLink()
            is CommentsIntent.HeaderPreviewImageResult ->
                runtime.completeHeaderPreviewImageLoad(intent.imageUrl, intent.success)
            is CommentsIntent.HeaderAction -> runtime.handleHeaderAction(intent.action)
            CommentsIntent.RetryOfficialBranches -> runtime.presenter.dispatch(CommentsAction.RetryOfficialBranches)
            CommentsIntent.SummarizeDiscussion -> runtime.openDiscussionSummary()
            is CommentsIntent.ShareAction -> runtime.handleShareAction(intent.action)
            is CommentsIntent.MoreAction -> runtime.handleMoreAction(intent.action)
            is CommentsIntent.ExpandParents -> runtime.expandParents(intent.commentId)
            is CommentsIntent.SearchQuery -> runtime.setSearchQuery(intent.query)
            is CommentsIntent.SearchActive -> runtime.presenter.dispatch(CommentsAction.SetSearchActive(intent.active))
            is CommentsIntent.Sort -> runtime.setSorting(intent.sorting)
            is CommentsIntent.SheetAction -> runtime.handleSheetAction(intent.action)
            is CommentsIntent.PollOption -> runtime.votePollOption(intent.optionId)
        }
        publish()
    }

    override fun close() {
        if (closed) return
        closed = true
        referencePreview?.dispose()
        jobs.forEach(Job::cancel)
        jobs.clear()
        runtime.dispose()
        scope.cancel()
    }

    private fun observeOnce() {
        if (observing) return
        observing = true
        jobs += scope.launch {
            runtime.effects.collect { effect ->
                mutableEffects.emit(effect)
                publish()
            }
        }
        jobs += scope.launch { runtime.presenter.state.collect { publish() } }
        jobs += scope.launch { runtime.thread.state.collect { publish() } }
        jobs += scope.launch {
            runtime.settingsState.collect {
                if (it?.displaySettings?.showNewAccountBadges == false) openingAuthors?.cancel()
                publish()
            }
        }
        commentedStoryIds?.let { ids -> jobs += scope.launch { ids.collect { publish() } } }
    }

    private fun publish() {
        mutableState.value = snapshot()
    }

    private fun snapshot(): CommentsState = CommentsState(
        story = runtime.story?.let { StoryListItemSnapshot(it.toSnapshot(), it.presentationSnapshot()) },
        showWebsite = runtime.sessionState.showWebsite,
        accountUser = runtime.accountUser,
        initialThreadCached = runtime.initialThreadCached,
        presenter = runtime.presenter.state.value,
        settings = runtime.settingsState.value,
        summaryLoading = runtime.summaryLoading,
        summaryDiagnostics = runtime.summaryDiagnostics,
        discussionSummary = runtime.discussionSummary,
        canSummarizeDiscussion = runtime.canSummarizeDiscussion,
        discussionRequestBlocked = runtime.discussionRequestBlocked,
        headerPreviewResource = runtime.headerPreviewResource,
        commented = runtime.story?.let { !it.isComment && it.id in commentedStoryIds?.value.orEmpty() } == true,
        canDownvoteHeader = runtime.canDownvoteHeader,
        debugMarkAllCommentsNew = debugMarkAllCommentsNew,
    )
}
