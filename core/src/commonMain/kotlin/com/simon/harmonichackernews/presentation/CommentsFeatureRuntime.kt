package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.adapters.CommentDisplaySettings
import com.simon.harmonichackernews.data.canonicalize
import com.simon.harmonichackernews.data.Comment
import com.simon.harmonichackernews.data.PreparedCommentThread
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.network.CachedStoryHeader
import com.simon.harmonichackernews.network.AlgoliaCommentRequest
import com.simon.harmonichackernews.network.AlgoliaStorySummary
import com.simon.harmonichackernews.network.HackerNewsActionResult
import com.simon.harmonichackernews.network.LinkSummary
import com.simon.harmonichackernews.network.StoryPreviewResourceRequest
import com.simon.harmonichackernews.network.StoryPreviewResourceRuntime
import com.simon.harmonichackernews.network.StoryPreviewResourceService
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.network.StoryResourceTintKind
import com.simon.harmonichackernews.network.StoryResourceTintState
import com.simon.harmonichackernews.platform.ObservableHackerNewsAccountRepository
import com.simon.harmonichackernews.settings.AiSummaryMode
import com.simon.harmonichackernews.settings.AiSummarySettingsRepository
import com.simon.harmonichackernews.settings.ContentFilters
import com.simon.harmonichackernews.settings.ReadingPreferences
import com.simon.harmonichackernews.settings.StoryPreviewTintState
import com.simon.harmonichackernews.settings.UserSettings
import com.simon.harmonichackernews.summary.AiSummaryAvailabilityPolicy
import com.simon.harmonichackernews.summary.DiscussionSummaryRuntime
import com.simon.harmonichackernews.summary.DiscussionSummaryState
import com.simon.harmonichackernews.summary.mayHaveDiscussionText
import com.simon.harmonichackernews.summary.LOCAL_SUMMARY_ARTICLE_TOO_SHORT
import com.simon.harmonichackernews.summary.StorySummaryDiagnostics
import com.simon.harmonichackernews.summary.StorySummaryInput
import com.simon.harmonichackernews.summary.StorySummaryMode
import com.simon.harmonichackernews.summary.StorySummaryRuntime
import com.simon.harmonichackernews.summary.StorySummaryState
import com.simon.harmonichackernews.summary.StorySummaryStatus
import com.simon.harmonichackernews.summary.SUMMARY_ARTICLE_HTTP_UNAUTHORIZED
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface CommentsFeatureEffect {
    data class Platform(val effect: CommentsPlatformEffect) : CommentsFeatureEffect
    data class StateChanged(val refreshNavigation: Boolean = false) : CommentsFeatureEffect
    data class ShowCommentActions(val comment: PortableCommentItem) : CommentsFeatureEffect
    data class ThreadReady(
        val restoreScroll: Boolean,
        val headerChanged: Boolean,
    ) : CommentsFeatureEffect
    data class Diagnostic(val message: String, val cause: Throwable? = null) : CommentsFeatureEffect
    data class ActionFailed(val presentation: ActionFailurePresentation) : CommentsFeatureEffect
    data object RequestSummaryPageTextRetry : CommentsFeatureEffect
}

data class CommentsScrollRestoration(
    val commentId: Int,
    val offset: Int,
)

/** Host facts required to build portable comment presentation settings. */
data class CommentsPresentationCapabilities(
    val showInvertAction: Boolean,
    val isTablet: Boolean,
)

data class CommentsSettingsState(
    val displaySettings: CommentDisplaySettings,
    val reading: ReadingPreferences,
    val integratedWebView: Boolean,
    val smoothScroll: Boolean,
    val version: Long = 0L,
    val themeRefreshVersion: Long = 0L,
)

sealed interface CommentTargetResolution {
    data object None : CommentTargetResolution
    data class Found(val commentId: Int) : CommentTargetResolution
    data class NotFound(val commentId: Int) : CommentTargetResolution
}

/** Lifecycle-independent comments workflow used by every platform shell. */
class CommentsFeatureRuntime(
    private val scope: CoroutineScope,
    val sessionState: CommentsSessionState,
    val presenter: CommentsPresenter,
    private val archiveUrlResolver: ArchiveUrlResolver? = null,
    private val userSettings: UserSettings? = null,
    private val loadContentFilters: () -> ContentFilters = { ContentFilters() },
    private val accounts: ObservableHackerNewsAccountRepository? = null,
    private val summarySettings: AiSummarySettingsRepository? = null,
    private val localSummaryAvailable: () -> Boolean = { false },
    private val summaryRuntime: StorySummaryRuntime? = null,
    private val discussionRuntime: DiscussionSummaryRuntime? = null,
    private val canLoadArticleTextOnDemand: Boolean = false,
    private val loadCachedStoryHeader: suspend (Int) -> CachedStoryHeader? = { null },
    private val loadCommentParent: suspend (Int) -> Story? = { null },
    private val hasViewedComments: (Int) -> Boolean = { false },
    private val markCommentsViewed: suspend (Int) -> Unit = {},
    private val isThreadCached: (Int) -> Boolean = { false },
    private val loadCachedThread: suspend (Int) -> String? = { null },
    private val loadPreparedThread: (suspend (Int) -> PreparedCommentThread?)? = null,
    private val awaitInitialPresentation: suspend () -> Unit = {},
    private var openingRequest: AlgoliaCommentRequest? = null,
    private val storeCachedThread: suspend (Int, String, AlgoliaStorySummary?) -> Unit = { _, _, _ -> },
    private val publishStoryUpdate: (Story) -> Unit = {},
    previewResourceService: StoryPreviewResourceService? = null,
    private val storyResourceTints: StoryResourceTintStore = StoryResourceTintStore.None,
    private val restoreRichPreview: (Story) -> Unit = {},
    private val nowMillis: () -> Long,
) {
    private val mutableEffects = MutableSharedFlow<CommentsFeatureEffect>(extraBufferCapacity = 32)
    val effects: SharedFlow<CommentsFeatureEffect> = mutableEffects.asSharedFlow()

    val thread: CommentThreadStore get() = presenter.thread
    val comments: MutableList<Comment> get() = thread.filteredComments
    val allComments: MutableList<Comment> get() = thread.allComments
    val story: Story? get() = sessionState.story
    val state: CommentsPresenterState get() = presenter.state.value
    val savedItems: SavedItemStateReader get() = presenter.savedItemState
    private val mutableSettingsState = MutableStateFlow<CommentsSettingsState?>(null)
    val settingsState: StateFlow<CommentsSettingsState?> = mutableSettingsState.asStateFlow()
    private val previewResourceRuntime = previewResourceService?.let {
        StoryPreviewResourceRuntime(scope, it)
    }

    val headerPreviewResource: StoryPreviewResourceState?
        get() = story?.id?.let { previewResourceRuntime?.stateFor(it) }

    private var headerLoadJob: Job? = null
    private var parentLoadJob: Job? = null
    private var requestedParentId: Int? = null
    private var headerParent: Story? = null
    private var initialLoadJob: Job? = null
    private var headerGeneration = 0
    private var openedWithoutStoryHeader = false

    private var useAlgolia = true
    private var filteredUsers: Set<String> = emptySet()
    private var collapseTopLevel = false
    private var hasAccount = false
    private var presentationCapabilities: CommentsPresentationCapabilities? = null
    private var automaticSummaryRequested = false
    private var automaticSummaryDeferred = false
    private var summaryPageTextRetryAttempted = false
    private var summaryPageTextRetryPending = false

    var initialThreadCached: Boolean = false
        private set

    val accountUser: String?
        get() = accounts?.currentAccount?.username

    /** The parent of a standalone comment is outside the loaded thread. Hide downvote until known. */
    val canDownvoteHeader: Boolean
        get() {
            val item = story?.takeIf { it.isComment && it.parentId > 0 } ?: return false
            if (item.parentId == item.rootStoryId) return true
            val parent = headerParent?.takeIf { it.id == item.parentId } ?: return false
            return !parent.isComment || parent.by != accountUser
        }

    val summaryLoading: Boolean
        get() = summaryPageTextRetryPending ||
            summaryRuntime?.state?.value?.status is StorySummaryStatus.Running

    val summaryDiagnostics: StorySummaryDiagnostics?
        get() = summaryRuntime?.state?.value?.diagnostics

    val discussionSummary: DiscussionSummaryState
        get() = discussionRuntime?.state?.value ?: DiscussionSummaryState()

    val discussionRequestBlocked: Boolean
        get() = summaryLoading && summarySettings?.snapshot()?.mode == AiSummaryMode.LOCAL

    val canSummarizeDiscussion: Boolean
        get() = story?.isComment == false && discussionRuntime?.available() == true &&
            thread.state.value.allComments.let { comments ->
                (1 until comments.size).any { comments[it].mayHaveDiscussionText() }
            }

    fun openDiscussionSummary() {
        val current = story ?: return
        if (!canSummarizeDiscussion || discussionRequestBlocked) return
        discussionRuntime?.open(current.id, current.title, current.text, thread.state.value.allComments,
            presenter.state.value.showingCached)
    }

    val summaryPageTextRetryGeneration: Long?
        get() = summaryRuntime?.state?.value?.generation?.takeIf { summaryPageTextRetryPending }

    fun completeSummaryPageTextRetry(generation: Long, text: String?) {
        if (summaryPageTextRetryGeneration != generation) return
        startSummary(text?.takeIf(WebContentPageText::isReady))
    }

    init {
        scope.launch {
            presenter.effects.collect(::applyPresenterEffect)
        }
        userSettings?.let { settings ->
            scope.launch { settings.changes.collect { reconcileSettings() } }
        }
        accounts?.let { repository ->
            scope.launch { repository.accountState.drop(1).collect { reconcileSettings() } }
        }
        summarySettings?.let { repository ->
            scope.launch { repository.updates.collect { reconcileSettings() } }
        }
        summaryRuntime?.let { runtime ->
            scope.launch { runtime.state.collect(::applySummaryState) }
        }
        discussionRuntime?.let { runtime ->
            scope.launch {
                runtime.state.collect { state ->
                    state.error?.let { platform(CommentsPlatformEffect.ShowMessage(it)) }
                    if (!state.running && automaticSummaryDeferred) {
                        automaticSummaryDeferred = false
                        requestAutomaticSummaryIfEligible()
                    }
                    changed()
                }
            }
        }
        previewResourceRuntime?.let { runtime ->
            scope.launch { runtime.states.drop(1).collect { changed() } }
        }
    }

    fun initialize(
        initialStory: Story,
        showWebsite: Boolean,
        scrollToCommentId: Int,
        sorting: String,
        restoring: Boolean,
        restoredSorting: String? = null,
    ) {
        cancelPendingHeader()
        initialThreadCached = !sessionState.commentsLoaded && isThreadCached(initialStory.id)
        openedWithoutStoryHeader = !initialStory.loaded
        if (!restoring) {
            automaticSummaryDeferred = false
            discussionRuntime?.reset()
            automaticSummaryRequested = false
            summaryPageTextRetryAttempted = false
            summaryPageTextRetryPending = false
            restoreRichPreview(initialStory)
            sessionState.story = initialStory
            sessionState.showWebsite = showWebsite
            sessionState.scrollToCommentId = scrollToCommentId
            presenter.dispatch(
                CommentsAction.ResetThread(
                    initialStory,
                    Comment(),
                    restoredSorting?.takeIf(String::isNotBlank) ?: sorting,
                ),
            )
        }
        sessionState.initialized = true
        restoreCachedStoryInformation()
        reconcileSettings()
    }

    fun initializeFromSettings(
        initialStory: Story,
        showWebsite: Boolean,
        scrollToCommentId: Int,
        restoring: Boolean,
        restoredSorting: String? = null,
    ) = initialize(
        initialStory = initialStory,
        showWebsite = showWebsite,
        scrollToCommentId = scrollToCommentId,
        sorting = userSettings?.comments?.sorting?.storedValue ?: "Default",
        restoring = restoring,
        restoredSorting = restoredSorting,
    )

    fun configure(
        hasAccount: Boolean,
        useAlgolia: Boolean,
        filteredUsers: Set<String>,
        collapseTopLevel: Boolean,
    ) {
        this.hasAccount = hasAccount
        this.useAlgolia = useAlgolia
        this.filteredUsers = filteredUsers
        this.collapseTopLevel = collapseTopLevel
    }

    fun configure(
        settings: UserSettings,
        filters: ContentFilters,
        hasAccount: Boolean,
    ) = configure(
        hasAccount = hasAccount,
        useAlgolia = settings.reading.useAlgoliaApi,
        filteredUsers = filters.users,
        collapseTopLevel = settings.comments.collapseTopLevel,
    )

    fun updatePresentationCapabilities(capabilities: CommentsPresentationCapabilities) {
        if (presentationCapabilities == capabilities) return
        presentationCapabilities = capabilities
        reconcileSettings()
    }

    /** Reconciles settings, account state, filters, summary availability and shared UI settings. */
    fun reconcileSettings() {
        resolveCommentHeaderParent()
        val settings = userSettings ?: return
        val capabilities = presentationCapabilities ?: return
        configure(
            settings = settings,
            filters = loadContentFilters(),
            hasAccount = accountUser != null,
        )
        thread.setHideDelayedComments(settings.comments.hideDelayedComments)
        thread.setHideDeadComments(settings.comments.hideDeadComments)
        thread.setHideFlaggedComments(settings.comments.hideFlaggedComments)
        thread.setAccountUser(accountUser)
        val aiSnapshot = summarySettings?.snapshot()
        val canProvideSummary = settings.debug.mockAiAnswers || (aiSnapshot?.let { snapshot ->
            AiSummaryAvailabilityPolicy.canProvideSummary(
                explicitlyEnabled = snapshot.explicitlyEnabled,
                mode = snapshot.mode.storedValue,
                localAvailable = localSummaryAvailable(),
                cloudApiKeyAvailable = snapshot.apiKey.isNotBlank(),
            )
        } ?: false)
        val previous = mutableSettingsState.value
        val display = CommentDisplaySettings.from(
            preferences = settings.comments,
            showInvert = capabilities.showInvertAction,
            isTablet = capabilities.isTablet,
            hasAccountDetails = hasAccount,
            canProvideSummary = story?.isLink == true && canProvideSummary,
            canAsk = canProvideSummary,
            showAdditionalSummaryInfo = aiSnapshot?.showAdditionalInfo ?: false,
            enableSummaryBoldFormatting = aiSnapshot?.enableBoldFormatting ?: true,
        )
        val reading = settings.reading
        val next = CommentsSettingsState(
            displaySettings = display,
            reading = reading,
            integratedWebView = shouldUseIntegratedWebView(reading.integratedWebView),
            smoothScroll = settings.comments.smoothScroll,
            version = (previous?.version ?: -1L) + 1L,
            themeRefreshVersion = (previous?.themeRefreshVersion ?: 0L) +
                if (previous != null && previous.displaySettings.theme != display.theme) 1L else 0L,
        )
        if (previous?.displaySettings == display && previous.reading == reading &&
            previous.integratedWebView == next.integratedWebView &&
            previous.smoothScroll == next.smoothScroll
        ) {
            requestHeaderPreview()
            return
        }
        mutableSettingsState.value = next
        requestHeaderPreview()
        changed(refreshNavigation = true)
    }

    private fun resolveCommentHeaderParent() {
        val parentId = story?.takeIf {
            it.isComment && it.parentId > 0 && it.parentId != it.rootStoryId && accountUser != null
        }?.parentId
        if (requestedParentId == parentId) return
        parentLoadJob?.cancel()
        requestedParentId = parentId
        if (parentId == null || parentId == headerParent?.id) return
        parentLoadJob = scope.launch {
            val parent = try {
                loadCachedStoryHeader(parentId)?.let { cached ->
                    Story().takeIf { cached.applyTo(it) && it.id == parentId && !it.by.isNullOrBlank() }
                } ?: loadCommentParent(parentId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            if (requestedParentId != parentId) return@launch
            if (parent?.id != parentId) {
                requestedParentId = null // Allow another attempt on refresh.
                return@launch
            }
            headerParent = parent
            changed()
        }
    }

    fun requestHeaderPreview() {
        val currentStory = story ?: return
        val settings = settingsState.value?.displaySettings ?: return
        if (!currentStory.isLink || currentStory.url.isNullOrBlank()) return
        if (!settings.showHeaderPreviewImage && !settings.showHeaderSummary) return
        previewResourceRuntime?.request(
            StoryPreviewResourceRequest(
                storyId = currentStory.id,
                pageUrl = currentStory.url.orEmpty(),
                loadImage = settings.showHeaderPreviewImage,
                loadSummary = settings.showHeaderSummary,
                knownImageUrl = currentStory.previewImageUrl,
                imageUrlAlreadyResolved = currentStory.previewImageUrlResolved,
                knownSummary = currentStory.linkSummaryDescription
                    ?.takeIf { currentStory.linkSummaryLoaded }
                    ?.let {
                        LinkSummary(
                            description = it,
                            imageUrl = currentStory.previewImageUrl.orEmpty(),
                        )
                    },
            ),
        )
    }

    fun completeHeaderPreviewImageLoad(imageUrl: String, success: Boolean) {
        val currentStory = story ?: return
        previewResourceRuntime?.completeImageLoad(
            currentStory.id,
            currentStory.url.orEmpty(),
            imageUrl,
            success,
        )
    }

    fun recordHeaderPreviewTint(
        sourceUrl: String,
        baseColorArgb: Int,
        paletteConfigKey: String,
        tintColorArgb: Int,
    ): Int? {
        val currentStory = story ?: return null
        val candidate = StoryResourceTintState(
            sourceUrl = sourceUrl,
            baseColorArgb = baseColorArgb,
            paletteConfigKey = StoryPreviewTintState.storedMode(paletteConfigKey),
            tintColorArgb = tintColorArgb,
        )
        var canonicalTint: StoryResourceTintState? = null
        previewResourceRuntime?.recordTint(
            currentStory.id,
            currentStory.url.orEmpty(),
            StoryResourceTintKind.PREVIEW_IMAGE,
            candidate,
        ) {
            storyResourceTints.canonicalize(currentStory.id, StoryResourceTintKind.PREVIEW_IMAGE, it)
                .also { resolved -> canonicalTint = resolved }
        }
        return canonicalTint?.tintColorArgb
    }

    fun resume() {
        reconcileSettings()
        userSettings?.let { evaluateUpdate(it.story.alwaysShowTapToRefresh) }
    }

    fun load(
        cachedResponse: String?,
        restoreScrollFromCache: Boolean = false,
        refreshing: Boolean = false,
        loadCachedResponse: (suspend () -> String?)? = null,
        beforeApplyCachedResponse: (suspend () -> Unit)? = null,
        loadPreparedResponse: (suspend () -> PreparedCommentThread?)? = null,
        initialRequest: AlgoliaCommentRequest? = null,
    ) {
        cancelPendingHeader()
        val story = story ?: return
        presenter.dispatch(CommentsAction.SetRefreshing(refreshing))
        presenter.dispatch(CommentsAction.BeginThreadLoad(nowMillis()))
        presenter.dispatch(
            CommentsAction.LoadThread(
                story = story,
                useAlgolia = useAlgolia,
                filteredUsers = filteredUsers,
                sorting = sorting,
                collapseTopLevel = collapseTopLevel,
                previousResponse = cachedResponse,
                restoreScrollFromCache = restoreScrollFromCache,
                loadPreviousResponse = loadCachedResponse,
                beforeApplyCachedResponse = beforeApplyCachedResponse,
                loadPreparedThread = loadPreparedResponse,
                openingRequest = initialRequest,
                userInitiated = refreshing,
                // Cached Algolia headers can restore a title and ranking but have no dead bit.
                resolveModerationStatus = settingsState.value?.displaySettings?.canModerate == true &&
                    (openedWithoutStoryHeader || refreshing || story.kids == null),
                cachedCommentsPreviouslyViewed = hasViewedComments(story.id),
            ),
        )
        presenter.dispatch(CommentsAction.LoadPollOptions(story, forceRefresh = refreshing))
        changed()
    }

    fun loadInitial(restoreScrollFromCache: Boolean) {
        // Preserve cached ranking before preparing the thread. The navigation request lease
        // already owns the early HTTP transfer, which continues while this header is read.
        val current = story ?: return
        initialLoadJob?.cancel()
        val pendingHeader = headerLoadJob
        if (pendingHeader?.isActive != true) {
            loadInitialAfterHeader(current.id, restoreScrollFromCache)
            return
        }
        val generation = headerGeneration
        initialLoadJob = scope.launch {
            pendingHeader.join()
            if (headerGeneration != generation || story !== current) return@launch
            initialLoadJob = null
            loadInitialAfterHeader(current.id, restoreScrollFromCache)
        }
    }

    private fun loadInitialAfterHeader(storyId: Int, restoreScrollFromCache: Boolean) {
        load(
            cachedResponse = null,
            restoreScrollFromCache = restoreScrollFromCache,
            loadCachedResponse = { loadCachedThread(storyId) },
            beforeApplyCachedResponse = awaitInitialPresentation,
            loadPreparedResponse = loadPreparedThread?.let { load -> { load(storyId) } },
            initialRequest = openingRequest.also { openingRequest = null },
        )
        platform(CommentsPlatformEffect.ReloadLinkPreviews)
    }

    fun retry(cachedResponse: String? = null) = load(cachedResponse, refreshing = true)

    fun reloadPollOptions(forceRefresh: Boolean = false) {
        story?.let { presenter.dispatch(CommentsAction.LoadPollOptions(it, forceRefresh)) }
    }

    fun shouldUseIntegratedWebView(preferred: Boolean): Boolean =
        preferred && story?.isLink == true

    private fun restoreCachedStoryInformation() {
        val target = story?.takeIf { it.id > 0 } ?: return
        if (target.loaded && target.kids?.isNotEmpty() == true) return
        val generation = headerGeneration
        headerLoadJob = scope.launch {
            val header = try {
                loadCachedStoryHeader(target.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null // Cache failures cannot prevent a fresh load or leave the screen loading.
            }
            if (headerGeneration != generation || story !== target || header?.storyId != target.id) return@launch
            if (!target.loaded) {
                header.applyTo(target)
                restoreRichPreview(target)
            } else {
                // Keep newer feed/search metadata and fill only missing IDs.
                header.applyPollMetadata(target)
                if (target.kids?.isNotEmpty() != true && header.topLevelCommentIds.isNotEmpty()) {
                    target.kids = header.topLevelCommentIds.toIntArray()
                }
            }
            thread.setStory(target)
            reconcileSettings()
            platform(CommentsPlatformEffect.ReloadLinkPreviews)
            changed(refreshNavigation = true)
        }
    }

    private fun cancelPendingHeader() {
        headerGeneration++
        headerLoadJob?.cancel()
        headerLoadJob = null
        initialLoadJob?.cancel()
        initialLoadJob = null
    }

    fun canSwitchStoryView(storyId: Int): Boolean =
        story?.id == storyId && settingsState.value?.integratedWebView == true

    fun comment(commentId: Int): PortableCommentItem? =
        thread.state.value.allComments.firstOrNull { it.id == commentId }

    fun evaluateUpdate(alwaysShow: Boolean) {
        presenter.dispatch(
            CommentsAction.EvaluateUpdateAvailability(
                nowMillis = nowMillis(),
                alwaysShow = alwaysShow,
                storyTimeEpochSeconds = story?.createdAtEpochSeconds ?: 0,
            ),
        )
        changed()
    }

    fun toggleExpanded(commentId: Int) {
        presenter.dispatch(CommentsAction.ToggleExpanded(commentId))
        changed(refreshNavigation = true)
    }

    fun expandParents(commentId: Int) {
        presenter.dispatch(CommentsAction.ExpandParents(commentId))
        changed(refreshNavigation = true)
    }

    private fun restoreCollapsedComments(ids: Set<Int>) {
        presenter.dispatch(CommentsAction.RestoreCollapsedComments(ids))
        changed(refreshNavigation = true)
    }

    /** Restores portable thread state and returns only the visual scroll command for the host. */
    fun restoreScrollProgress(): CommentsScrollRestoration? {
        val progress = sessionState.scrollProgress
        if (!progress.initialized || progress.storyId != story?.id) return null
        restoreCollapsedComments(progress.collapsedIDs.toSet())
        return CommentsScrollRestoration(progress.topCommentId, progress.topCommentOffset)
    }

    /** Consumes the route's comment target and expands its parents before the host scrolls. */
    fun consumeCommentTarget(): CommentTargetResolution {
        val commentId = sessionState.scrollToCommentId
        if (commentId <= 0) return CommentTargetResolution.None
        val comment = thread.findComment(commentId)
        if (comment == null && (state.loadingOfficialBranches || state.failedOfficialBranches > 0)) {
            return CommentTargetResolution.None
        }
        sessionState.scrollToCommentId = -1
        if (comment == null) return CommentTargetResolution.NotFound(commentId)
        expandParents(comment.id)
        return CommentTargetResolution.Found(commentId)
    }

    fun setSearchQuery(query: String) {
        presenter.dispatch(CommentsAction.SetSearchQuery(query))
        changed()
    }

    fun recordScrollPosition(commentId: Int, offset: Int) {
        val progress = sessionState.scrollProgress
        progress.initialized = true
        progress.storyId = story?.id ?: 0
        progress.topCommentId = commentId
        progress.topCommentOffset = -offset
    }

    fun captureCollapsedComments() {
        val progress = sessionState.scrollProgress
        progress.initialized = true
        progress.storyId = story?.id ?: 0
        progress.collapsedIDs.clear()
        comments.asSequence()
            .filter { !it.expanded }
            .mapTo(progress.collapsedIDs) { it.id }
    }

    fun setSorting(sorting: String) {
        presenter.dispatch(CommentsAction.SetSorting(sorting))
        changed(refreshNavigation = true)
    }

    fun votePollOption(optionId: Int) =
        presenter.dispatch(CommentsAction.VotePollOption(optionId))

    fun openHeaderLink() {
        story?.takeIf { it.isLink }?.url?.takeIf(String::isNotBlank)?.let { url ->
            platform(CommentsPlatformEffect.OpenExternalLink(url))
        }
    }

    fun handleHeaderAction(action: CommentsHeaderAction) {
        val story = story ?: return
        if (action == CommentsHeaderAction.REFRESH) {
            retry()
            platform(CommentsPlatformEffect.ReloadLinkPreviews)
            return
        }
        execute(CommentsUiOrchestrator.header(action, CommentsHeaderContext(
            story, hasAccount, savedItems.isUpvoted(story.id, story.isComment), story.id in state.downvotedCommentIds,
            canDownvote = canDownvoteHeader,
        )))
    }

    /** Validates the portable summary policy before asking the host to extract article text. */
    fun requestSummary() {
        val currentStory = story ?: return
        val snapshot = summarySettings?.snapshot() ?: return
        if (snapshot.mode == AiSummaryMode.LOCAL && discussionSummary.running) return
        if (currentStory.url.isNullOrBlank()) return
        if (userSettings?.debug?.mockAiAnswers == true) {
            startSummary(null)
            return
        }
        if (!AiSummaryAvailabilityPolicy.isEnabled(
                explicitlyEnabled = snapshot.explicitlyEnabled,
                localAvailable = localSummaryAvailable(),
                cloudApiKeyAvailable = snapshot.apiKey.isNotBlank(),
            )
        ) return
        summaryPageTextRetryAttempted = false
        summaryPageTextRetryPending = false
        if (summaryRuntime?.restoreRecent(currentStory.url.orEmpty()) == true) return
        platform(CommentsPlatformEffect.Summarize)
    }

    fun startSummary(articleText: String?) {
        if (summaryPageTextRetryPending && articleText.isNullOrBlank()) {
            // A failed browser recovery must expose the original useful failure, rather than
            // repeating the same HTTP extraction or submitting empty input to an AI provider.
            summaryPageTextRetryPending = false
            summaryRuntime?.state?.value?.let(::applySummaryState)
            return
        }
        val currentStory = story ?: return
        val mode = when (summarySettings?.snapshot()?.mode ?: return) {
            AiSummaryMode.LOCAL -> StorySummaryMode.LOCAL
            AiSummaryMode.CLOUD -> StorySummaryMode.CLOUD
        }
        summaryPageTextRetryPending = false
        summaryRuntime?.start(
            mode = mode,
            input = StorySummaryInput(
                articleUrl = currentStory.url.orEmpty(),
                articleText = articleText,
            ),
            currentText = currentStory.aiSummaryText,
        )
    }

    fun handleShareAction(action: CommentsShareAction) {
        story?.let { platform(CommentsUiOrchestrator.share(action, it)) }
    }

    fun handleMoreAction(action: CommentsMoreAction) {
        val story = story ?: return
        if (action == CommentsMoreAction.REFRESH) {
            retry()
            platform(CommentsPlatformEffect.ReloadLinkPreviews)
            return
        }
        CommentsUiOrchestrator.archiveProvider(action)?.let {
            resolveArchive(it)
            return
        }
        val threadState = thread.state.value
        execute(
            CommentsUiOrchestrator.more(
                action,
                story,
                threadState.opThreadFilterEnabled,
                threadState.userThreadFilterEnabled,
                hasAccount,
            ),
        )
    }

    fun handleSheetAction(action: CommentsSheetAction) = platform(CommentsUiOrchestrator.sheet(action))

    fun commentAction(
        action: CommentMenuAction,
        comment: PortableCommentItem,
        voteLoading: Boolean,
        downvoted: Boolean,
    ) {
        execute(
            CommentsUiOrchestrator.comment(
                action = action,
                context = CommentActionContext(
                    comment = comment.comment,
                    storyTitle = story?.title,
                    rootStoryId = story?.let { if (it.isComment) it.rootStoryId else it.id } ?: -1,
                    hasAccount = hasAccount,
                    voteLoading = voteLoading,
                    upvoted = savedItems.isUpvoted(comment.id, true),
                    downvoted = downvoted,
                    nowMillis = nowMillis(),
                    canDownvote = !comment.isDirectReplyTo(accountUser),
                ),
            ),
        )
    }

    fun dispose() {
        cancelPendingHeader()
        parentLoadJob?.cancel()
        openingRequest?.close()
        openingRequest = null
        presenter.dispatch(CommentsAction.CancelThreadLoad)
        presenter.dispatch(CommentsAction.CancelPollOptionsLoad)
        presenter.dispatch(CommentsAction.CancelPollVote)
        previewResourceRuntime?.dispose()
        summaryRuntime?.dispose()
        discussionRuntime?.reset()
    }

    private fun execute(decision: FeatureDecision<CommentsAction, CommentsPlatformEffect>) {
        decision.actions.forEach { action ->
            // Recheck at dispatch in case a preference changed while a confirmation was open.
            if (action !is CommentsAction.ModerateItem || settingsState.value?.displaySettings?.canModerate == true) {
                presenter.dispatch(action)
            }
        }
        if (decision.refreshState || decision.refreshNavigation) {
            changed(decision.refreshNavigation)
        }
        decision.effects.forEach { effect ->
            if (effect == CommentsPlatformEffect.Summarize) requestSummary() else platform(effect)
        }
    }

    private fun platform(effect: CommentsPlatformEffect) {
        mutableEffects.tryEmit(CommentsFeatureEffect.Platform(effect))
    }

    private fun resolveArchive(provider: ArchiveProvider) {
        val resolver = archiveUrlResolver
        val articleUrl = story?.url.orEmpty()
        if (resolver == null) {
            platform(CommentsPlatformEffect.ShowMessage("Archive lookup is unavailable"))
            return
        }
        if (articleUrl.isBlank()) return
        if (provider == ArchiveProvider.ORG) {
            platform(CommentsPlatformEffect.ShowMessage("Contacting archive.org API..."))
        }
        scope.launch {
            try {
                platform(CommentsPlatformEffect.OpenExternalLink(resolver.resolve(provider, articleUrl)))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                platform(
                    CommentsPlatformEffect.ShowMessage(
                        "Error: ${error.message ?: "Couldn't open archive"}",
                    ),
                )
            }
        }
    }

    private fun changed(refreshNavigation: Boolean = false) {
        mutableEffects.tryEmit(CommentsFeatureEffect.StateChanged(refreshNavigation))
    }

    private suspend fun applyPresenterEffect(effect: CommentsPresenterEffect) {
        when (effect) {
            is CommentsPresenterEffect.ShowCommentActions ->
                mutableEffects.tryEmit(CommentsFeatureEffect.ShowCommentActions(effect.comment))
            is CommentsPresenterEffect.ThreadApplied -> {
                if (!presenter.isCurrentThreadLoad(effect.requestId, effect.storyId) ||
                    story?.id != effect.storyId
                ) return
                if (effect.broadcastStoryUpdate) {
                    story?.let(publishStoryUpdate)
                }
                if (effect.contentApplied) {
                    discussionRuntime?.invalidateIfSourceChanged(story?.title, story?.text, thread.state.value.allComments)
                    if (!presenter.isCurrentThreadLoad(effect.requestId, effect.storyId)) return
                    reconcileSettings()
                    platform(CommentsPlatformEffect.ReloadLinkPreviews)
                    reloadPollOptions()
                    changed(refreshNavigation = true)
                    mutableEffects.tryEmit(
                        CommentsFeatureEffect.ThreadReady(
                            restoreScroll = effect.restoreScroll,
                            headerChanged = effect.headerChanged,
                        ),
                    )
                    if (!effect.incompleteOfficialThread) {
                        story?.let { current ->
                            discussionRuntime?.open(current.id, current.title, current.text,
                                thread.state.value.allComments, presenter.state.value.showingCached, recentOnly = true)
                        }
                        requestAutomaticSummaryIfEligible()
                    }
                }
                // Ready/state effects must reach the host without waiting for cache hashing or
                // disk writes. Keep writes in this collector to preserve their existing order.
                effect.responseToCache?.let { response ->
                    storeCachedThread(effect.storyId, response, effect.cacheSummary)
                }
                if (effect.contentApplied) markCommentsViewed(effect.storyId)
            }
            is CommentsPresenterEffect.ThreadFailed -> {
                mutableEffects.tryEmit(
                    CommentsFeatureEffect.Diagnostic(
                        message = "${effect.result.source} comments load failed for " +
                            "storyId=${effect.storyId}, noInternet=${effect.result.noInternet}",
                        cause = effect.result.cause,
                    ),
                )
                changed()
            }
            is CommentsPresenterEffect.PollOptionsChanged -> {
                effect.failedOptionId?.let { failedId ->
                    mutableEffects.tryEmit(
                        CommentsFeatureEffect.Diagnostic("Poll option request failed for id=$failedId"),
                    )
                }
                if (story?.id == effect.storyId) changed()
            }
            is CommentsPresenterEffect.PollOptionsLookupFailed -> {
                if (story?.id == effect.storyId) {
                    mutableEffects.tryEmit(
                        CommentsFeatureEffect.Diagnostic(
                            "Poll lookup failed for id=${effect.storyId}",
                            effect.cause,
                        ),
                    )
                }
            }
            is CommentsPresenterEffect.PollVoteStarted -> changed()
            is CommentsPresenterEffect.PollVoteCompleted -> {
                changed()
                when (val outcome = effect.outcome) {
                    PollVoteOutcome.Success -> {
                        reloadPollOptions(forceRefresh = true)
                        platform(CommentsPlatformEffect.ShowMessage("Poll vote successful"))
                    }
                    is PollVoteOutcome.Failure -> mutableEffects.tryEmit(
                        CommentsFeatureEffect.ActionFailed(
                            ActionFailurePresentation(
                                result = outcome.result,
                                message = "Vote unsuccessful, see dialog for response",
                                showDetails = true,
                                requestLoginIfMissing = true,
                            ),
                        ),
                    )
                }
            }
            is CommentsPresenterEffect.ModerationCompleted -> {
                val presentation = ItemModerationPresentation.failure(
                    effect.moderationAction,
                    effect.result,
                )
                if (presentation == null) {
                    platform(CommentsPlatformEffect.ShowMessage(ItemModerationPresentation.successMessage(effect.moderationAction)))
                } else {
                    mutableEffects.tryEmit(CommentsFeatureEffect.ActionFailed(presentation))
                }
            }
            is CommentsPresenterEffect.ModerationStartFailed -> mutableEffects.tryEmit(
                CommentsFeatureEffect.ActionFailed(
                    ActionFailurePresentation(
                        result = HackerNewsActionResult.Failure(
                            summary = "Moderation failed",
                            detail = effect.cause.message,
                        ),
                        message = "Couldn't send the moderation action",
                        showDetails = false,
                    ),
                ),
            )
            is CommentsPresenterEffect.SavedItemActionStarted -> changed()
            is CommentsPresenterEffect.SavedItemActionStartFailed -> {
                changed()
                mutableEffects.tryEmit(
                    CommentsFeatureEffect.ActionFailed(
                        ActionFailurePresentation(
                            result = HackerNewsActionResult.Failure(
                                summary = "Saved-item update failed",
                                detail = effect.cause.message,
                            ),
                            message = "Couldn't update saved items",
                            showDetails = false,
                            requestLoginIfMissing = false,
                        ),
                    ),
                )
            }
            is CommentsPresenterEffect.SavedItemActionCompleted -> {
                changed()
                val unsuccessful = when (val outcome = effect.outcome) {
                    is SavedItemActionOutcome.Failure ->
                        Triple(outcome.action, outcome.result, false)
                    is SavedItemActionOutcome.Indeterminate ->
                        Triple(outcome.action, outcome.result, true)
                    is SavedItemActionOutcome.Success -> null
                }
                unsuccessful?.let { (action, result, indeterminate) ->
                    when (effect.request) {
                        is CommentsSavedItemRequest.CommentFavorite,
                        is CommentsSavedItemRequest.StoryFavorite,
                        -> mutableEffects.tryEmit(
                            CommentsFeatureEffect.ActionFailed(
                                ActionFailurePresentation(
                                    result = result,
                                    message = if (indeterminate) {
                                        "Favorite sent, but HN confirmation was interrupted"
                                    } else if (!action.previousPresent) {
                                        "Couldn't add favorite"
                                    } else {
                                        "Couldn't update favorite"
                                    },
                                    showDetails = indeterminate || action.previousPresent,
                                    requestLoginIfMissing = true,
                                ),
                            ),
                        )
                        is CommentsSavedItemRequest.CommentVote,
                        is CommentsSavedItemRequest.StoryVote,
                        -> mutableEffects.tryEmit(
                            CommentsFeatureEffect.ActionFailed(
                                ActionFailurePresentation(
                                    result = result,
                                    message = if (indeterminate) {
                                        "Vote sent, but HN confirmation was interrupted"
                                    } else {
                                        "Vote unsuccessful, see dialog for response"
                                    },
                                    showDetails = true,
                                    requestLoginIfMissing = true,
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun applySummaryState(state: StorySummaryState) {
        if (state.generation == 0L) return
        val currentStory = story ?: return
        val failure = state.status as? StorySummaryStatus.Failure
        if (canLoadArticleTextOnDemand && !summaryPageTextRetryAttempted &&
            (failure?.canRetryWithBrowser == true ||
                (summarySettings?.snapshot()?.mode == AiSummaryMode.LOCAL &&
                    (failure?.message?.endsWith(LOCAL_SUMMARY_ARTICLE_TOO_SHORT) == true ||
                        failure?.message?.endsWith(SUMMARY_ARTICLE_HTTP_UNAUTHORIZED) == true)))
        ) {
            summaryPageTextRetryAttempted = true
            summaryPageTextRetryPending = true
            // Keep the existing action's loading indicator visible without replacing the summary
            // surface with a browser-status sentence while the hidden WebView is working.
            currentStory.aiSummaryText = null
            currentStory.aiSummaryTruncated = false
            currentStory.summaryGeneratedSuccessfully = false
            changed()
            mutableEffects.tryEmit(CommentsFeatureEffect.RequestSummaryPageTextRetry)
            return
        }
        currentStory.aiSummaryText = state.text
        currentStory.aiSummarySourceText = state.sourceInput
        currentStory.aiSummaryTruncated = state.truncated
        when (state.status) {
            StorySummaryStatus.Idle,
            StorySummaryStatus.Running,
            -> Unit
            StorySummaryStatus.Success -> currentStory.summaryGeneratedSuccessfully = !state.truncated
            is StorySummaryStatus.Failure -> currentStory.summaryGeneratedSuccessfully = false
        }
        changed()
    }

    private fun requestAutomaticSummaryIfEligible() {
        val currentStory = story ?: return
        val snapshot = summarySettings?.snapshot() ?: return
        val canProvideSummary = userSettings?.debug?.mockAiAnswers == true || AiSummaryAvailabilityPolicy.canProvideSummary(
            explicitlyEnabled = snapshot.explicitlyEnabled,
            mode = snapshot.mode.storedValue,
            localAvailable = localSummaryAvailable(),
            cloudApiKeyAvailable = snapshot.apiKey.isNotBlank(),
        )
        if (canProvideSummary && currentStory.isLink && !currentStory.summaryGeneratedSuccessfully &&
            !summaryLoading && summaryRuntime?.restoreRecent(currentStory.url.orEmpty()) == true
        ) return
        if (!AiSummaryAvailabilityPolicy.shouldAutomaticallySummarize(
                automaticSummariesEnabled = snapshot.autoSummarizeArticles,
                requestAlreadyMade = automaticSummaryRequested,
                isArticle = currentStory.isLink && !currentStory.url.isNullOrBlank(),
                hasSuccessfulSummary = currentStory.summaryGeneratedSuccessfully,
                canProvideSummary = canProvideSummary,
            )
        ) return
        if (snapshot.mode == AiSummaryMode.LOCAL && discussionSummary.running) {
            automaticSummaryDeferred = true
            return
        }
        automaticSummaryRequested = true
        requestSummary()
    }

    private val sorting: String
        get() = thread.state.value.sorting
}
