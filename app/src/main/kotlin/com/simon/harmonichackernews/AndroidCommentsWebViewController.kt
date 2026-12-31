package com.simon.harmonichackernews

import android.annotation.SuppressLint
import android.animation.ValueAnimator
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.Log
import android.view.MotionEvent
import android.view.View
import android.view.View.OnTouchListener
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.CustomViewCallback
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.core.view.isGone
import androidx.navigationevent.NavigationEvent
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewAssetLoader
import com.simon.harmonichackernews.ui.comments.WebContentOverlayState
import com.simon.harmonichackernews.data.Story
import com.simon.harmonichackernews.linkpreview.LinkPreviewController
import com.simon.harmonichackernews.platform.AndroidExternalLinkLauncher
import com.simon.harmonichackernews.platform.ExternalLinkRequest
import com.simon.harmonichackernews.presentation.WebContentFailure
import com.simon.harmonichackernews.presentation.WebContentAssets
import com.simon.harmonichackernews.presentation.WebContentPageKind
import com.simon.harmonichackernews.presentation.WebContentPagePolicy
import com.simon.harmonichackernews.presentation.WebContentPlatformUrls
import com.simon.harmonichackernews.presentation.WebContentPolicy
import com.simon.harmonichackernews.presentation.WebPreloadEnvironment
import com.simon.harmonichackernews.presentation.ReaderModePageDecision
import com.simon.harmonichackernews.presentation.ReaderModeStateChange
import com.simon.harmonichackernews.presentation.ReaderModeToggleDecision
import com.simon.harmonichackernews.presentation.WebContentRuntime
import com.simon.harmonichackernews.presentation.WebContentCopy
import com.simon.harmonichackernews.presentation.WebContentPageText
import com.simon.harmonichackernews.presentation.EmbeddedWebContentPage
import com.simon.harmonichackernews.presentation.EmbeddedWebContentSession
import com.simon.harmonichackernews.presentation.WebContentDriver
import com.simon.harmonichackernews.presentation.WebContentDriverState
import com.simon.harmonichackernews.presentation.WebContentTiming
import com.simon.harmonichackernews.network.PdfDownloadService
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.settings.AndroidSettingsResources
import com.simon.harmonichackernews.settings.ReadingPreferences
import com.simon.harmonichackernews.settings.WebViewPreferences
import com.simon.harmonichackernews.settings.WebViewPreloadMode
import com.simon.harmonichackernews.utils.AndroidActivityTheme
import com.simon.harmonichackernews.utils.AndroidNetworkStatus
import com.simon.harmonichackernews.cache.StoryCacheService
import com.simon.harmonichackernews.presentation.UserMessageDuration
import com.simon.harmonichackernews.utils.HarmonicLog
import java.io.ByteArrayInputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.asStateFlow

/** The lifecycle state the WebView island needs from its owning comments surface. */
internal interface CommentsWebViewHostGateway {
    val context: Context?
    val isAttached: Boolean
}

internal class AndroidCommentsWebViewController(
    private val hostGateway: CommentsWebViewHostGateway,
    private val story: Story?,
    private val linkPreviewController: LinkPreviewController,
    webContentRuntime: WebContentRuntime,
    private val storyCache: StoryCacheService,
    private val pdfDownloads: PdfDownloadService,
    private val coroutineScope: CoroutineScope,
    private val callbacks: Callbacks,
    private val startWebView: suspend (Context) -> Unit = ::awaitAndroidWebViewStartup,
) {

    internal interface Callbacks {
        fun onWebViewInitialized() = Unit

        fun onPdfPageChanged() = Unit

        fun openExternalLink(url: String)

        fun showMessage(
            message: String?,
            duration: UserMessageDuration = UserMessageDuration.SHORT,
        )

        fun setFullscreenSystemBarsHidden(hidden: Boolean)

        fun syncOnBackPressedCallbackEnabledState()

        fun onReaderModeChanged(enabled: Boolean)

        fun onReaderModeAvailabilityChanged(available: Boolean)

        fun onFullscreenChanged(fullscreen: Boolean)
    }

    internal fun interface PageTextCallback {
        fun onResult(text: String?)
    }

    private val webViewHandler = Handler(Looper.getMainLooper())
    private var webView: WebView? = null
    private var webViewContainer: FrameLayout? = null
    private var webPage: FrameLayout? = null
    private var initializeOverlay: (() -> Unit)? = null
    private var overlayState: WebContentOverlayState? = null
    private var coveredByComments = false
    private var hostStarted = true
    private var webViewPaused = false
    private val loadingUi = CommentsWebViewLoadingUi()
    private val fullscreen = CommentsWebViewFullscreen { visible ->
        updateWebViewVisibility()
        callbacks.onFullscreenChanged(visible)
        callbacks.setFullscreenSystemBarsHidden(visible)
        callbacks.syncOnBackPressedCallbackEnabledState()
    }
    private var showWebsite = false
    private var integratedWebview = true
    private var preloadWebview = WebViewPreloadMode.NEVER
    private var preloadWebviewMinimumBattery = WebViewPreferences.DEFAULT_MINIMUM_BATTERY
    private var matchWebviewTheme = true
    private lateinit var readingPreferences: ReadingPreferences
    private val webContentDriver = AndroidWebContentDriver()
    private val webContentSession = EmbeddedWebContentSession(webContentRuntime, webContentDriver)
    private val webContentController = webContentSession.controller
    private val readAloudEnabled = MutableStateFlow(true)
    private var readAloudJob: Job? = null
    private var readerApplyJob: Job? = null
    private var readerApplyRequest = 0
    private var readerAvailabilityJob: Job? = null
    private val readerModeResources = AndroidReaderModeResources
    private val pdfWebViewSession = AndroidPdfWebViewSession()
    private val readerModeFeatureEnabled: Boolean get() = webContentSession.readerState.featureEnabled
    var isBlockingAds: Boolean = true
        private set
    private var startedLoading = false
    private var initializedWebView = false
    private var startupJob: Job? = null
    private var recoveryUrl: String? = null
    private var recoveryPdfPath: String? = null
    private val startupCallbacks = mutableListOf<(Boolean) -> Unit>()
    private val showingErrorPage: Boolean
        get() = webContentSession.state.page == EmbeddedWebContentPage.ERROR
    private val showingCachedArticlePage: Boolean
        get() = webContentSession.state.page == EmbeddedWebContentPage.CACHED_CONTENT
    private var clearWebViewHistoryOnNextFinish = false
    private val webContentLoad = webContentRuntime.load
    private val adBlocklist = webContentRuntime.adBlocklist
    private var pendingSummaryCallback: PageTextCallback? = null
    private var lastPageFinishedGeneration = -1
    private var cachedArticleJob: Job? = null
    private var cachedArticleSourceUrl: String? = null

    private var pdfDownloadJob: Job? = null
    private var downloadedPdfUrl: String? = null
    var isPdfPage: Boolean = isKnownPdfPage(story?.url, story)
        private set(value) {
            if (field == value) return
            field = value
            callbacks.onPdfPageChanged()
        }
    val isReaderModeAvailable: Boolean get() = webContentSession.readerState.available
    private val readerModeEnabled: Boolean get() = webContentSession.readerState.enabled
    private var touchGestureStartScrollX = 0
    private var touchGestureStartScrollY = 0
    private var touchGestureStartScrollCaptured = false
    private var predictiveBackScrollX = 0
    private var predictiveBackScrollY = 0
    private var predictiveBackScrollFrozen = false
    private var historyPreview: CommentsWebViewHistoryPreview? = null

    fun bindViews(host: CommentsWebViewHost) {
        clearHistoryPreview()
        cancelCachedArticleLoad()
        cancelPdfDownload()
        loadingUi.bind(host.overlayState, host.webViewBackdrop)
        fullscreen.bind(host.webViewContainer, host.fullscreenContainer)
        webView = null
        overlayState = host.overlayState
        webViewContainer = host.webViewContainer
        webPage = host.webPage
        initializeOverlay = host::ensureOverlay
    }

    fun configure(
        showWebsite: Boolean,
        integratedWebview: Boolean,
        readingPreferences: ReadingPreferences,
        blockAds: Boolean
    ) {
        this.showWebsite = showWebsite
        this.integratedWebview = integratedWebview
        this.readingPreferences = readingPreferences
        readAloudEnabled.value = readingPreferences.readAloudEnabled
        this.preloadWebview = readingPreferences.preloadWebViewMode
        this.preloadWebviewMinimumBattery = readingPreferences.preloadWebViewMinimumBattery
        this.matchWebviewTheme = readingPreferences.matchWebViewTheme
        applyReaderModeChange(
            webContentSession.configureReader(
                readingPreferences.readerModeEnabled,
                integratedWebview,
                readingPreferences.readerModeDefault,
            ),
        )
        this.isBlockingAds = blockAds
        updateErrorPageTheme()
        updateWebViewVisibility()
    }

    /** Update the already loaded error document; never reload its failed URL or WebView. */
    fun updateErrorPageTheme() {
        val currentWebView = webView ?: return
        if (!isErrorPageUrl(currentWebView.url)) return
        val context = hostGateway.context ?: return
        val theme = if (AndroidActivityTheme.isDarkMode(context)) "dark" else "light"
        currentWebView.evaluateJavascript(
            "window.HarmonicErrorPage && window.HarmonicErrorPage.setTheme('$theme');",
            null,
        )
    }

    fun setIntegratedWebview(integratedWebview: Boolean) {
        this.integratedWebview = integratedWebview
        applyReaderModeChange(webContentSession.setReaderIntegrated(integratedWebview))
        updateWebViewVisibility()
    }

    /** Compose covering a View does not make it invisible to WebView's renderer. */
    fun setCoveredByComments(covered: Boolean) {
        if (coveredByComments == covered) return
        coveredByComments = covered
        updateWebViewVisibility()
    }

    fun setHostStarted(started: Boolean) {
        if (hostStarted == started) return
        hostStarted = started
        updateWebViewVisibility()
    }

    private fun updateWebViewVisibility() {
        val fullscreenVisible = fullscreen.isShowing
        val pageVisible = integratedWebview && !coveredByComments
        if (!pageVisible || !hostStarted || fullscreenVisible) clearHistoryPreview()
        if (!fullscreenVisible) {
            // Retain the viewport, DOM, history and scroll position while removing the live
            // WebView draw from the app's RenderThread. Alpha/Compose occlusion is insufficient.
            webViewContainer?.visibility = if (pageVisible) View.VISIBLE else View.INVISIBLE
        }
        val view = webView ?: return
        val pause = !hostStarted || (!pageVisible && !fullscreenVisible && pendingSummaryCallback == null)
        if (webViewPaused == pause) return
        webViewPaused = pause
        // pauseTimers() is process-wide and would also suspend other visible browser panes.
        if (pause) view.onPause() else view.onResume()
    }

    fun initializeForVisibleWebsite() {
        initialize { ready ->
            if (ready && !startedLoading) {
                startedLoading = true
                loadUrl(story?.url)
            }
        }
    }

    /** Starts configured background loading only after the destination has drawn once. */
    fun initializeAfterFirstDraw() {
        val context = hostGateway.context ?: return
        val shouldStartLoading = showWebsite || shouldPreloadStoryUrl(context) ||
            linkPreviewController.shouldInitializeWebViewForPreview(context)
        if (!shouldStartLoading) return
        initializeForVisibleWebsite()
    }

    fun hasWebView(): Boolean {
        return webView != null
    }

    fun getLoadedPageText(callback: PageTextCallback) {
        webContentController.readPageText(callback::onResult)
    }

    fun canGoBack(): Boolean = webContentDriver.currentState().canGoBack

    fun updateHistoryPreview(event: NavigationEvent, started: Boolean) {
        if (started) {
            clearHistoryPreview()
            val browser = webView?.takeIf { it.isShown && it.canGoBack() } ?: return
            val page = webPage ?: return
            val overlay = overlayState ?: return
            if (!ValueAnimator.areAnimatorsEnabled() || event.swipeEdge == NavigationEvent.EDGE_NONE) return
            beginPredictiveBackScrollFreeze()
            // WebView only exposes history metadata. Preview the host once per gesture, never
            // the page title, credentials, path or query, and don't start a speculative load.
            val history = browser.copyBackForwardList()
            val index = history.currentIndex + backOffset(browser)
            val url = if (index >= 0) history.getItemAtIndex(index)?.url else null
            val host = url?.takeIf { WebContentPagePolicy.classify(it, WEB_CONTENT_URLS) == WebContentPageKind.CONTENT }
                ?.let(::historyPreviewHost)
            historyPreview = CommentsWebViewHistoryPreview(page, overlay, event.swipeEdge, host)
        } else {
            maintainPredictiveBackScrollFreeze()
        }
        historyPreview?.update(event.progress)
    }

    fun cancelHistoryPreview() {
        endPredictiveBackScrollFreeze()
        historyPreview?.finish(committed = false)
    }

    private fun clearHistoryPreview() {
        val preview = historyPreview ?: return
        if (preview.isInProgress) endPredictiveBackScrollFreeze()
        preview.reset()
        historyPreview = null
    }

    private fun backOffset(page: WebView) = if (showingErrorPage && page.canGoBackOrForward(-2)) -2 else -1

    val isShowingCustomView: Boolean
        get() = fullscreen.isShowing

    fun beginPredictiveBackScrollFreeze() {
        val currentWebView = webView ?: return
        if (predictiveBackScrollFrozen) {
            restorePredictiveBackScroll()
            return
        }
        predictiveBackScrollX = if (touchGestureStartScrollCaptured)
            touchGestureStartScrollX
        else
            currentWebView.scrollX
        predictiveBackScrollY = if (touchGestureStartScrollCaptured)
            touchGestureStartScrollY
        else
            currentWebView.scrollY
        predictiveBackScrollFrozen = true
        // The back gesture begins with the same edge drag that WebView would otherwise continue
        // interpreting as page input. Cancel its active gesture, then consume the remaining
        // stream in the touch listener until predictive back settles.
        val now = SystemClock.uptimeMillis()
        val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, 0f, 0f, 0)
        currentWebView.onTouchEvent(cancel)
        cancel.recycle()
        touchGestureStartScrollCaptured = false
        restorePredictiveBackScroll()
    }

    fun maintainPredictiveBackScrollFreeze() {
        if (predictiveBackScrollFrozen) {
            restorePredictiveBackScroll()
        }
    }

    fun endPredictiveBackScrollFreeze() {
        if (!predictiveBackScrollFrozen) {
            return
        }
        restorePredictiveBackScroll()
        predictiveBackScrollFrozen = false
        touchGestureStartScrollCaptured = false
    }

    private fun restorePredictiveBackScroll() {
        val currentWebView = webView ?: return
        if (currentWebView.scrollX != predictiveBackScrollX ||
            currentWebView.scrollY != predictiveBackScrollY
        ) {
            currentWebView.scrollTo(predictiveBackScrollX, predictiveBackScrollY)
        }
    }

    val isShowingOfflineOrCachedPage: Boolean
        get() = showingErrorPage || showingCachedArticlePage

    fun hasLastFailedUrl(): Boolean {
        return !TextUtils.isEmpty(webContentSession.state.lastFailedUrl)
    }

    fun isReaderModeEnabled(): Boolean {
        return readerModeEnabled
    }

    fun setContainerVisibility(visibility: Int) {
        webViewContainer?.visibility = visibility
    }

    fun setContainerPadding(left: Int, top: Int, right: Int, bottom: Int) {
        webViewContainer?.setPadding(left, top, right, bottom)
    }

    fun setContainerLayoutParams(params: ViewGroup.LayoutParams?) {
        webViewContainer?.layoutParams = params
    }

    fun setContainerBackgroundColor(color: Int) {
        webViewContainer?.setBackgroundColor(color)
    }

    fun goBackFromVisibleWebView() {
        endPredictiveBackScrollFreeze()
        historyPreview?.finish(committed = true)
        val currentWebView = webView?.takeIf { it.canGoBack() } ?: return
        cancelCachedArticleLoad()
        cancelPdfDownload()
        if (overlayState?.onDownload != null && currentWebView.isGone) {
            currentWebView.isGone = false
            overlayState?.dismissDownload()
        } else {
            val offset = backOffset(currentWebView)
            if (showingErrorPage) webContentSession.showContent()
            if (offset == -1) currentWebView.goBack() else currentWebView.goBackOrForward(offset)
        }
    }

    fun retryLastFailedUrl() {
        val failedUrl = webContentSession.beginRetry() ?: return
        webContentController.load(failedUrl, readingPreferences.archiveRedirectDomains)
    }

    fun reload() {
        webContentController.reload()
    }

    private fun displayedWebUrl(view: WebView? = webView): String? =
        if (showingCachedArticlePage) {
            WebContentPagePolicy.cachedArticleDisplayUrl(view?.url, cachedArticleSourceUrl)
        } else view?.url

    fun openCurrentOrStoryUrlInBrowser() {
        val currentUrl = displayedWebUrl()
        val url = WebContentPagePolicy.externalBrowserUrl(
            currentUrl = if (isPdfViewerUrl(currentUrl)) downloadedPdfUrl else currentUrl,
            storyUrl = story?.url,
            platformUrls = WEB_CONTENT_URLS,
        )
        if (url == null) callbacks.showMessage(WebContentCopy.OPEN_URL_FAILED)
        else callbacks.openExternalLink(url)
    }

    fun disableAdBlockAndReload() {
        isBlockingAds = false
        val currentWebView = webView ?: return
        cancelCachedArticleLoad()
        cancelPdfDownload()
        currentWebView.reload()

        callbacks.showMessage(WebContentCopy.AD_BLOCK_DISABLED)
    }

    fun toggleReaderMode() {
        if (!readerModeFeatureEnabled) {
            return
        }
        if (webView == null) {
            initialize { ready -> if (ready) toggleReaderMode() }
            return
        }
        hostGateway.context ?: return
        val currentWebView = webView ?: return
        if (!hostGateway.isAttached) return

        val currentUrl = currentWebView.url
        if (showingErrorPage ||
            !WebContentPagePolicy.isReaderEligible(currentUrl, WEB_CONTENT_URLS)
        ) {
            callbacks.showMessage(WebContentCopy.READER_UNAVAILABLE_FOR_PAGE)
            return
        }

        val pageReady = startedLoading && !currentUrl.isNullOrEmpty() &&
            !(currentWebView.progress < 100 && webContentLoad.state.inProgress)
        val toggle = webContentSession.toggleReaderMode(
            pageEligible = true,
            pageReady = pageReady,
            storyUrlAvailable = !story?.url.isNullOrEmpty(),
        )
        applyReaderModeChange(toggle.change)
        when (val decision = toggle.decision) {
            ReaderModeToggleDecision.Unavailable -> {
                callbacks.showMessage(WebContentCopy.READER_UNAVAILABLE_FOR_PAGE)
                return
            }
            ReaderModeToggleDecision.LoadThenEnable -> {
                if (!startedLoading) {
                    startedLoading = true
                    loadUrl(story?.url)
                }
                callbacks.showMessage(WebContentCopy.READER_PENDING)
                return
            }
            is ReaderModeToggleDecision.Apply -> applyReaderMode(decision.enabled)
        }
    }

    fun disableReaderMode() {
        val result = webContentSession.disableReaderMode() ?: return
        applyReaderModeChange(result.change)
        val decision = result.decision as? ReaderModeToggleDecision.Apply ?: return
        applyReaderMode(decision.enabled)
    }

    private fun applyReaderMode(enable: Boolean, showFeedback: Boolean = true) {
        if (!readerModeFeatureEnabled) return
        val context = hostGateway.context ?: return
        val targetWebView = webView ?: return
        if (!hostGateway.isAttached) return

        val generation = webContentLoad.state.generation
        readerApplyJob?.cancel()
        val request = ++readerApplyRequest
        readerApplyJob = coroutineScope.launch {
            val script = readerModeResources.script(context)
            val theme = readerModeResources.theme(context, readingPreferences)
            if (targetWebView !== webView || generation != webContentLoad.state.generation || !hostGateway.isAttached) return@launch
            if (TextUtils.isEmpty(script)) {
                applyReaderModeChange(webContentSession.setReaderUnavailableNow())
                if (showFeedback) {
                    callbacks.showMessage(WebContentCopy.READER_UNAVAILABLE)
                }
                return@launch
            }

            webContentController.evaluateReaderMode(
                script = script.orEmpty(),
                theme = theme,
                enabled = enable,
                readAloudEnabled = readingPreferences.readAloudEnabled,
            ) { status ->
                val callbackContext = hostGateway.context
                if (callbackContext == null || request != readerApplyRequest || targetWebView !== webView || generation != webContentLoad.state.generation || !hostGateway.isAttached) {
                    return@evaluateReaderMode
                }

                val result = webContentSession.applyReaderModeEvaluation(
                    status = status,
                    generation = generation,
                    nowMillis = SystemClock.uptimeMillis(),
                    showFeedback = showFeedback,
                )
                applyReaderModeChange(result.change)
                result.delayedUnavailableMillis?.let {
                    scheduleDelayedReaderModeUnavailable(generation, it)
                }
                result.message?.let { callbacks.showMessage(it) }
            }
        }
    }

    private fun checkReaderModeAvailability(view: WebView, generation: Int) {
        val context = hostGateway.context
        if (!canCheckReaderModeAvailability(view, generation, context)) {
            applyReaderModeChange(webContentSession.setReaderUnavailableNow())
            return
        }

        readerAvailabilityJob?.cancel()
        readerAvailabilityJob = coroutineScope.launch {
            val script = readerModeResources.script(checkNotNull(context))
            if (!canCheckReaderModeAvailability(view, generation, hostGateway.context)) return@launch
            if (TextUtils.isEmpty(script)) {
                applyReaderModeChange(webContentSession.setReaderUnavailableNow())
                return@launch
            }

            webContentController.evaluateReaderModeAvailability(script.orEmpty()) { available ->
                val callbackContext = hostGateway.context
                if (!canCheckReaderModeAvailability(view, generation, callbackContext)) {
                    return@evaluateReaderModeAvailability
                }
                val result = webContentSession.applyReaderAvailability(
                    available = available,
                    generation = generation,
                    nowMillis = SystemClock.uptimeMillis(),
                )
                applyReaderModeChange(result.change)
                result.delayedUnavailableMillis?.let {
                    scheduleDelayedReaderModeUnavailable(generation, it)
                }
                if (result.scheduleRecheck) {
                    scheduleReaderModeAvailabilityRecheck(view, generation)
                }
            }
        }
    }

    private fun canCheckReaderModeAvailability(
        view: WebView,
        generation: Int,
        context: Context?
    ): Boolean {
        if (!readerModeFeatureEnabled || !integratedWebview || view !== webView || generation != webContentLoad.state.generation || context == null || !hostGateway.isAttached) {
            return false
        }

        val currentUrl = view.getUrl()
        return !showingErrorPage &&
            WebContentPagePolicy.isReaderEligible(currentUrl, WEB_CONTENT_URLS)
    }

    private fun scheduleDelayedReaderModeUnavailable(generation: Int, delayMillis: Long) {
        webViewHandler.postDelayed(Runnable {
            webContentSession.applyDelayedReaderUnavailable(generation)
                ?.let(::applyReaderModeChange)
        }, delayMillis)
    }

    private fun scheduleReaderModeAvailabilityRecheck(view: WebView, generation: Int) {
        if (view !== webView) return

        webViewHandler.postDelayed(Runnable {
            if (view === webView &&
                webContentSession.shouldRunReaderAvailabilityRecheck(generation)
            ) {
                checkReaderModeAvailability(view, generation)
            }
        }, WebContentTiming.READER_AVAILABILITY_RECHECK_DELAY_MILLIS)
    }

    private fun applyReaderModeChange(change: ReaderModeStateChange) {
        if (change.availabilityChanged) {
            callbacks.onReaderModeAvailabilityChanged(change.current.available)
        }
        if (change.enabledChanged) {
            callbacks.onReaderModeChanged(change.current.enabled)
            callbacks.syncOnBackPressedCallbackEnabledState()
        }
    }

    fun toggleDarkMode() {
        val currentWebView = webView ?: return
        val settings = currentWebView.settings
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(
                settings,
                !WebSettingsCompat.isAlgorithmicDarkeningAllowed(settings)
            )
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            if (WebSettingsCompat.getForceDark(settings) == WebSettingsCompat.FORCE_DARK_ON) {
                WebSettingsCompat.setForceDark(
                    settings,
                    WebSettingsCompat.FORCE_DARK_OFF
                )
            } else {
                WebSettingsCompat.setForceDark(
                    settings,
                    WebSettingsCompat.FORCE_DARK_ON
                )
            }
        }
    }

    fun initialize(onReady: (Boolean) -> Unit = {}) {
        if (initializedWebView) {
            onReady(true)
            return
        }
        val context = hostGateway.context
        if (context == null || !hostGateway.isAttached || webViewContainer == null) {
            onReady(false)
            return
        }
        startupCallbacks += onReady
        if (startupJob != null) return
        val job = coroutineScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            val ready = try {
                startWebView(context.applicationContext)
                ensureActive()
                if (hostGateway.isAttached && webViewContainer != null) initializeStartedWebView()
                initializedWebView
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.e("MY_APP_TAG", "The embedded browser failed to start", error)
                callbacks.showMessage(
                    "Embedded browser unavailable. Check Android System WebView and try again",
                )
                false
            }
            startupJob = null
            val pending = startupCallbacks.toList()
            startupCallbacks.clear()
            if (ready) callbacks.onWebViewInitialized()
            pending.forEach { it(ready) }
        }
        startupJob = job
        job.start()
    }

    @SuppressLint("RequiresFeature", "SetJavaScriptEnabled")
    private fun initializeStartedWebView() {
        val context = hostGateway.context ?: return
        val currentWebView = orInflateWebView ?: return
        webView = currentWebView
        initializedWebView = true

        val client = MyWebViewClient(AndroidPdfWebViewAssets.loader(context))
        currentWebView.webViewClient = client

        currentWebView.settings.apply {
            builtInZoomControls = true
            displayZoomControls = false
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
        }

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOWNLOAD_FAVICONS_ENABLED)) {
            WebSettingsCompat.setDownloadFaviconsEnabled(currentWebView.settings, false)
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(currentWebView, true)

        currentWebView.setDownloadListener(object : DownloadListener {
            override fun onDownloadStart(
                url: String, userAgent: String?,
                contentDisposition: String?, mimetype: String?,
                contentLength: Long
            ) {
                if (!isCurrentWebViewCallback(currentWebView)) return
                if (!TextUtils.isEmpty(mimetype) && mimetype == PDF_MIME_TYPE && (url.startsWith("http://") || url.startsWith(
                        "https://"
                    ))
                ) {
                    // WebView also reports PDFs loaded by iframes as downloads. Only a
                    // top-level navigation may replace the article with our PDF viewer.
                    if (!client.isMainFrameDownload(url)) return
                    downloadPdf(url, contentDisposition, mimetype, currentWebView.context)
                } else {
                    showDownloadButton(url, contentDisposition, mimetype)
                }
            }
        })

        currentWebView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (hostGateway.context == null || !hostGateway.isAttached) {
                    callback.onCustomViewHidden()
                    return
                }
                fullscreen.show(view, callback)
            }

            override fun onHideCustomView() {
                hideCustomView(false)
            }

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                updateWebViewProgress(view, newProgress)
            }
        }

        if (matchWebviewTheme && AndroidActivityTheme.isDarkMode(context)) {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WebSettingsCompat.setAlgorithmicDarkeningAllowed(currentWebView.settings, true)
            } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
                WebSettingsCompat.setForceDark(
                    currentWebView.settings,
                    WebSettingsCompat.FORCE_DARK_ON
                )
            }
        }

        currentWebView.setBackgroundColor(Color.TRANSPARENT)

        val recoveredUrl = recoveryUrl
        val recoveredPdfPath = recoveryPdfPath
        recoveryUrl = null
        recoveryPdfPath = null
        if (recoveredUrl != null) {
            loadUrl(recoveredUrl, recoveredPdfPath)
            startedLoading = true
        } else if (shouldPreloadStoryUrl(context) || showWebsite || linkPreviewController.shouldInitializeWebViewForPreview(
                context
            )
        ) {
            loadUrl(story?.url)
            startedLoading = true
        }
    }

    private fun shouldPreloadStoryUrl(context: Context): Boolean {
        return WebContentPolicy.shouldPreload(
            preloadWebview,
            preloadWebviewMinimumBattery,
            WebPreloadEnvironment(
                unmeteredConnection = AndroidNetworkStatus.isUnmetered(context),
                batteryPercent = AndroidSettingsResources.batteryPercent(context),
            ),
        )
    }

    private fun archiveRedirectUrl(url: String?): String? =
        WebContentPolicy.resolveUrl(url, readingPreferences.archiveRedirectDomains)
            ?.takeIf { it.archiveRedirected }
            ?.loadUrl

    private fun isCurrentWebViewCallback(view: WebView?): Boolean {
        return view != null && view === webView && hostGateway.context != null && hostGateway.isAttached && loadingUi.isBound
    }

    private fun beginWebViewLoad(view: WebView, url: String?) {
        if (view !== webView || hostGateway.context == null || !hostGateway.isAttached) {
            return
        }
        cancelCachedArticleLoad()
        cancelPdfDownload()

        isPdfPage = isKnownPdfPage(url, story)

        if (!isPdfViewerUrl(url)) {
            pdfWebViewSession.revokeBridge(view)
        }

        val loadStart = webContentSession.onLoadStarted(
            pageEligible = WebContentPagePolicy.isReaderEligible(url, WEB_CONTENT_URLS),
            nowMillis = SystemClock.uptimeMillis(),
        )
        val generation = loadStart.generation
        lastPageFinishedGeneration = -1
        applyReaderModeChange(loadStart.readerMode)
        webContentDriver.publish(url = url, loading = true, pageReady = false)

        if (overlayState?.onDownload != null) view.visibility = View.VISIBLE
        loadingUi.beginLoad()

        webViewHandler.postDelayed(
            Runnable { handleWebViewLoadTimeout(view, url, generation) },
            WebContentTiming.LOAD_TIMEOUT_MILLIS
        )
    }

    private fun handleWebViewLoadTimeout(view: WebView, url: String?, generation: Int) {
        if (view !== webView || !webContentLoad.isActive(generation)) {
            return
        }

        if (webContentLoad.state.committedVisible) {
            finishWebViewLoadUi(view, generation, false)
            return
        }

        showCustomErrorPage(
            view,
            if (!TextUtils.isEmpty(url)) url else view.getUrl(),
            WebContentFailure.GENERIC
        )
    }

    private fun scheduleVisibleCommitSettle(view: WebView) {
        val generation = webContentLoad.state.generation
        webViewHandler.postDelayed(Runnable {
            if (webContentLoad.shouldSettleCommittedLoad(generation)) {
                finishWebViewLoadUi(view, generation, false)
            }
        }, WebContentTiming.VISIBLE_LOAD_GRACE_MILLIS)
    }

    private fun updateWebViewProgress(view: WebView, newProgress: Int) {
        if (view !== webView || hostGateway.context == null || !hostGateway.isAttached || !loadingUi.isBound) {
            return
        }
        loadingUi.updateProgress(newProgress)
        if (newProgress >= 100) {
            finishWebViewLoadUi(view, webContentLoad.state.generation, true)
        } else if (!webContentLoad.state.uiSettled) {
            loadingUi.showProgress()
        }
    }

    private fun finishWebViewLoadUi(view: WebView, generation: Int, completeProgress: Boolean) {
        if (view !== webView || cachedArticleJob?.isActive == true ||
            !webContentController.onLoadFinished(generation)
        ) {
            return
        }
        webContentDriver.publish(
            url = displayedWebUrl(view),
            loading = false,
            pageReady = true,
            canGoBack = view.canGoBack(),
            showingError = showingErrorPage,
            showingCachedContent = showingCachedArticlePage,
        )

        view.setBackgroundColor(Color.WHITE)
        loadingUi.finishLoad(completeProgress)
    }

    private fun showCustomErrorPage(
        view: WebView?,
        failingUrl: String?,
        errorPageType: WebContentFailure
    ) {
        val currentWebView = view
        if (!isCurrentWebViewCallback(currentWebView) ||
            currentWebView == null ||
            showingErrorPage ||
            showingCachedArticlePage ||
            cachedArticleJob?.isActive == true
        ) {
            return
        }
        linkPreviewController.onWebViewOfflineFallback(hostGateway.context)
        val failure = webContentSession.planFailure(
            failure = errorPageType,
            failingUrl = failingUrl,
            currentUrl = currentWebView.url?.takeUnless(::isErrorPageUrl),
        )
        fun showErrorPage() {
            currentWebView.stopLoading()
            finishWebViewLoadUi(currentWebView, webContentLoad.state.generation, false)
            clearWebViewHistoryOnNextFinish = !currentWebView.canGoBack()
            webContentSession.showError(failure)
            val theme = if (AndroidActivityTheme.isDarkMode(currentWebView.context)) "dark" else "light"
            // Apply the app theme before first paint, then keep it current through the live hook.
            val errorUrl = Uri.parse(WebContentPagePolicy.errorPageUrl(errorPageType, WEB_CONTENT_URLS))
                .buildUpon().appendQueryParameter("theme", theme).build().toString()
            loadUrl(errorUrl)
        }
        if (failure.tryCachedArticle &&
            loadCachedArticleSnapshot(currentWebView, failure.failedUrl, ::showErrorPage)
        ) return
        showErrorPage()
    }

    fun hideCustomView(notifyCallback: Boolean) {
        fullscreen.hide(notifyCallback)
    }

    private fun isErrorPageUrl(url: String?): Boolean {
        return WebContentPagePolicy.classify(url, WEB_CONTENT_URLS) ==
            WebContentPageKind.ERROR_PAGE
    }

    private fun loadUrl(url: String?, pdfFilePath: String? = null) {
        var targetUrl = url
        var targetPdfFilePath = pdfFilePath
        val context = hostGateway.context
        if (webView == null && integratedWebview) {
            initialize { ready -> if (ready) loadUrl(url, pdfFilePath) }
            return
        }
        val targetWebView = webView ?: return
        if (context == null || !hostGateway.isAttached || targetUrl.isNullOrEmpty()) return

        val archiveRedirectUrl = archiveRedirectUrl(targetUrl)
        if (archiveRedirectUrl != null) {
            targetUrl = archiveRedirectUrl
        }

        val route = WebContentPagePolicy.route(
            url = targetUrl,
            requestedPdfReference = targetPdfFilePath,
            currentPdfReference = pdfWebViewSession.currentFilePath,
            platformUrls = WEB_CONTENT_URLS,
        ) ?: run {
            webContentSession.finishRetry()
            return
        }
        targetUrl = route.url
        targetPdfFilePath = route.pdfReference

        if (route.kind != WebContentPageKind.ERROR_PAGE) {
            webContentSession.recordRequestedUrl(targetUrl)
            if (route.kind != WebContentPageKind.PDF_VIEWER) {
                pdfWebViewSession.clearCurrentFileReference()
            }
        }
        if (route.kind == WebContentPageKind.PDF_VIEWER) {
            val resolvedPdfFilePath = checkNotNull(targetPdfFilePath)
            applyReaderModeChange(webContentSession.setReaderUnavailableNow())
            pdfWebViewSession.attach(targetWebView, resolvedPdfFilePath)
        } else {
            pdfWebViewSession.revokeBridge(targetWebView)
        }

        targetUrl = linkPreviewController.prepareWebViewLoad(context, targetWebView, targetUrl)
        if (targetUrl.isEmpty()) {
            pdfWebViewSession.revokeBridge(targetWebView)
            return
        }
        beginWebViewLoad(targetWebView, targetUrl)
        targetWebView.loadUrl(targetUrl)
        if (WebContentPagePolicy.classify(targetUrl, WEB_CONTENT_URLS) ==
            WebContentPageKind.ERROR_PAGE
        ) {
            webContentSession.showError()
        }
    }

    private val orInflateWebView: WebView?
        get() {
            if (webView != null) {
                return webView
            }
            if (webViewContainer == null) {
                return null
            }
            val createdWebView = try {
                WebView(checkNotNull(webViewContainer).context).apply {
                    id = R.id.comments_webview
                }
            } catch (exception: RuntimeException) {
                Log.e("MY_APP_TAG", "The embedded browser is unavailable", exception)
                callbacks.showMessage(
                    "Embedded browser unavailable. Check Android System WebView and try again",
                )
                return null
            }
            webView = createdWebView
            webViewPaused = false
            attachWebView(createdWebView)
            return createdWebView
        }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachWebView(view: WebView) {
        val container = webPage ?: return
        view.setOnTouchListener(OnTouchListener { ignored: View?, event: MotionEvent? ->
            if (event == null) return@OnTouchListener false
            if (predictiveBackScrollFrozen) {
                restorePredictiveBackScroll()
                return@OnTouchListener true
            }
            when (event.getActionMasked()) {
                MotionEvent.ACTION_DOWN -> {
                    touchGestureStartScrollX = view.getScrollX()
                    touchGestureStartScrollY = view.getScrollY()
                    touchGestureStartScrollCaptured = true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    touchGestureStartScrollCaptured = false
                }
            }
            false
        })
        container.addView(
            view,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        initializeOverlay?.invoke()
        updateWebViewVisibility()
    }

    private fun downloadPdf(
        url: String?,
        contentDisposition: String?,
        mimetype: String?,
        ctx: Context?
    ) {
        if (ctx == null) return
        val targetWebView = webView ?: return
        isPdfPage = true
        val generation = webContentLoad.state.generation
        cancelPdfDownload()
        val job = coroutineScope.launch(start = CoroutineStart.LAZY) {
            try {
                val filePath = pdfDownloads.download(url)
                currentCoroutineContext().ensureActive()
                if (!isCurrentWebViewCallback(targetWebView) ||
                    generation != webContentLoad.state.generation
                ) return@launch

                // The viewer starts a new navigation. Release this job first so that navigation
                // cancels only an older transfer, never its own successful completion.
                pdfDownloadJob = null
                downloadedPdfUrl = url
                loadUrl(PDF_LOADER_URL, filePath)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                if (isCurrentWebViewCallback(targetWebView) &&
                    generation == webContentLoad.state.generation
                ) showDownloadButton(url, contentDisposition, mimetype)
            } finally {
                if (pdfDownloadJob === currentCoroutineContext()[Job]) pdfDownloadJob = null
            }
        }
        pdfDownloadJob = job
        job.start()
    }

    private fun cancelPdfDownload() {
        pdfDownloadJob?.cancel()
        pdfDownloadJob = null
    }

    private fun showDownloadButton(url: String?, contentDisposition: String?, mimetype: String?) {
        val currentWebView = webView ?: return
        val currentOverlay = overlayState ?: return
        val context = hostGateway.context ?: return
        currentWebView.visibility = View.GONE
        currentOverlay.showDownload {
            coroutineScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        val request = DownloadManager.Request(Uri.parse(url))
                        request.allowScanningByMediaScanner()
                        request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                        request.setDestinationInExternalPublicDir(
                            Environment.DIRECTORY_DOWNLOADS,
                            URLUtil.guessFileName(url, contentDisposition, mimetype)
                        )
                        val dm = context
                            .getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        dm.enqueue(request)
                    }
                    callbacks.showMessage("Downloading...", UserMessageDuration.LONG)
                } catch (error: CancellationException) {
                    throw error
                } catch (e: Exception) {
                    callbacks.showMessage(
                        "Failed to download, opening in browser",
                        UserMessageDuration.LONG,
                    )
                    if (!AndroidExternalLinkLauncher.openExternalBrowser(
                            context,
                            ExternalLinkRequest(
                                url.orEmpty(),
                                preferInApp = false,
                            ),
                        )
                    ) {
                        callbacks.showMessage(WebContentCopy.DOWNLOAD_LINK_FAILED)
                    }
                }
            }
        }
    }

    fun requestSummary(callback: PageTextCallback) {
        if (webView == null) {
            initialize { ready ->
                if (ready) requestSummary(callback) else callback.onResult(null)
            }
            return
        }
        if (!startedLoading) {
            startedLoading = true
            loadUrl(story?.url)
        }

        if (webView == null) {
            webViewHandler.post { callback.onResult(null) }
            return
        }

        pendingSummaryCallback = callback
        updateWebViewVisibility()
        val requestGeneration = webContentSession.beginPageTextRequest()
        // Bound the whole recovery, including page load, redirects and JS verification.
        webViewHandler.postDelayed(
            { finishPendingSummary(requestGeneration, null, null) },
            WebContentTiming.SUMMARY_LOAD_TIMEOUT_MILLIS,
        )

        val currentWebView = webView
        if (lastPageFinishedGeneration == webContentLoad.state.generation) {
            completePendingSummaryIfReady(currentWebView)
        }
    }

    private fun completePendingSummaryIfReady(targetWebView: WebView?) {
        val callback = pendingSummaryCallback
        if (callback == null || targetWebView == null || targetWebView !== webView) {
            return
        }

        val generation = webContentSession.currentPageTextRequestGeneration()
        webContentSession.readRequestedPageText(generation) { result ->
            if (WebContentPageText.isReady(result) || showingErrorPage) {
                finishPendingSummary(generation, result.takeIf { WebContentPageText.isReady(it) }, callback)
            } else if (webContentSession.allowPageTextRetry(generation)) {
                webViewHandler.postDelayed({
                    if (webContentSession.isCurrentPageTextRequest(generation)) completePendingSummaryIfReady(webView)
                }, 250L)
            }
        }
    }

    private fun canReadLoadedPageText(targetWebView: WebView?): Boolean {
        return targetWebView != null && targetWebView === webView && startedLoading
                && !webContentLoad.state.inProgress && targetWebView.getProgress() >= 100 && !showingErrorPage && !TextUtils.isEmpty(
            targetWebView.getUrl()
        ) && !isErrorPageUrl(targetWebView.getUrl())
    }

    private fun finishPendingSummary(
        generation: Int,
        pageText: String?,
        completedCallback: PageTextCallback?
    ) {
        val callback = completedCallback ?: pendingSummaryCallback
        if (callback == null || !webContentSession.claimPageTextRequest(generation)) {
            return
        }
        pendingSummaryCallback = null
        updateWebViewVisibility()
        webViewHandler.post { callback.onResult(pageText) }
    }

    private fun getCustomErrorPageType(errorCode: Int): WebContentFailure? {
        when (errorCode) {
            WebViewClient.ERROR_HOST_LOOKUP -> return WebContentFailure.DNS
            WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT -> return WebContentFailure.OFFLINE
            WebViewClient.ERROR_FAILED_SSL_HANDSHAKE -> return WebContentFailure.SSL
            WebViewClient.ERROR_AUTHENTICATION, WebViewClient.ERROR_BAD_URL, WebViewClient.ERROR_FILE, WebViewClient.ERROR_FILE_NOT_FOUND, WebViewClient.ERROR_IO, WebViewClient.ERROR_PROXY_AUTHENTICATION, WebViewClient.ERROR_REDIRECT_LOOP, WebViewClient.ERROR_UNKNOWN, WebViewClient.ERROR_TOO_MANY_REQUESTS, WebViewClient.ERROR_UNSUPPORTED_AUTH_SCHEME, WebViewClient.ERROR_UNSUPPORTED_SCHEME -> return WebContentFailure.GENERIC
            else -> return null
        }
    }

    /** Returns whether a fallback read was started; completion is tied to this page generation. */
    private fun loadCachedArticleSnapshot(
        view: WebView,
        failingUrl: String?,
        onMissing: () -> Unit,
    ): Boolean {
        val currentStory = story
        if (!isCurrentWebViewCallback(view) ||
            currentStory == null || !currentStory.isLink || currentStory.id <= 0
        ) return false

        val storyId = currentStory.id
        val storyUrl = currentStory.url
        val generation = webContentLoad.state.generation
        val job = coroutineScope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
            try {
                view.stopLoading()
                val snapshot = withContext(Dispatchers.IO) {
                    val html = storyCache.loadArticle(storyId)?.takeUnless(String::isEmpty)
                        ?: return@withContext null
                    val baseUrl = WebContentPagePolicy.cachedArticleBaseUrl(
                        storedSourceUrl = storyCache.articleUrl(storyId),
                        failingUrl = failingUrl,
                        storyUrl = storyUrl,
                    ) ?: return@withContext null
                    baseUrl to WebContentPagePolicy.cachedArticleHtml(html, baseUrl)
                }
                if (!isCurrentWebViewCallback(view) || generation != webContentLoad.state.generation ||
                    showingErrorPage || showingCachedArticlePage
                ) return@launch

                // Rendering starts another page load; release ownership before its callbacks can
                // cancel this job. Navigation/destruction during the read cancels it instead.
                cachedArticleJob = null
                if (snapshot == null) {
                    onMissing()
                } else {
                    val (baseUrl, html) = snapshot
                    cachedArticleSourceUrl = baseUrl
                    webContentSession.showCachedContent(failingUrl, baseUrl)
                    clearWebViewHistoryOnNextFinish = true
                    callbacks.showMessage(WebContentCopy.SHOWING_CACHED_CONTENT)
                    // A null base grants an opaque origin. <base> only resolves links/resources;
                    // cached HTML must never inherit a live website's cookies or DOM storage.
                    view.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                }
            } finally {
                if (cachedArticleJob === currentCoroutineContext()[Job]) cachedArticleJob = null
            }
        }
        cachedArticleJob = job
        job.start()
        return true
    }

    private fun cancelCachedArticleLoad() {
        cachedArticleJob?.cancel()
        cachedArticleJob = null
    }

    fun destroy() {
        destroy(false)
    }

    private fun cancelStartup() {
        startupJob?.cancel()
        startupJob = null
        startupCallbacks.clear()
    }

    private fun destroy(rendererProcessGone: Boolean) {
        predictiveBackScrollFrozen = false
        clearHistoryPreview()
        cancelStartup()
        readAloudJob?.cancel()
        recoveryUrl = null
        recoveryPdfPath = null
        initializedWebView = false
        readerApplyRequest++
        readerApplyJob?.cancel()
        readerAvailabilityJob?.cancel()
        cancelCachedArticleLoad()
        cancelPdfDownload()
        downloadedPdfUrl = null
        startedLoading = false
        loadingUi.cancelAnimations()
        pdfWebViewSession.release(webView, removeJavascriptInterface = !rendererProcessGone)
        webContentSession.reset()
        webContentDriver.publish(WebContentDriverState())
        pendingSummaryCallback = null
        lastPageFinishedGeneration = -1
        webViewHandler.removeCallbacksAndMessages(null)
        linkPreviewController.cancelPendingNitterLinkPreviewRead()
        if (webView != null) {
            val webViewToDestroy = webView ?: return
            webView = null
            webViewPaused = false
            initializedWebView = false

            if (!rendererProcessGone) {
                webViewToDestroy.setWebChromeClient(null)
                webViewToDestroy.setDownloadListener(null)
            }

            if (webViewToDestroy.getParent() is ViewGroup) {
                (webViewToDestroy.getParent() as ViewGroup).removeView(webViewToDestroy)
            }

            try {
                if (!rendererProcessGone) {
                    webViewToDestroy.stopLoading()
                    // WebView's resource cache is shared by every browser in this app. Keep it
                    // across article closes so revisits and other retained panes can reuse it.
                    webViewToDestroy.onPause()
                    webViewToDestroy.removeAllViews()
                    webViewToDestroy.destroyDrawingCache()
                }
                webViewToDestroy.destroy()
            } catch (e: RuntimeException) {
                Log.e("MY_APP_TAG", "Failed to destroy WebView cleanly", e)
            }
        }
    }

    private fun isPdfViewerUrl(url: String?): Boolean = isTrustedPdfViewerUrl(url, PDF_LOADER_URL)

    private fun restartWebView(url: String?, pdfPath: String?, pdfSourceUrl: String?) {
        val context = hostGateway.context
        if (context == null || !hostGateway.isAttached || webViewContainer == null) {
            destroy(true)
            return
        }

        recoveryUrl = url
        recoveryPdfPath = pdfPath
        downloadedPdfUrl = pdfSourceUrl
        initialize()
    }

    fun onDestroyView(rootView: View?) {
        hideCustomView(false)

        overlayState?.dismissDownload()
        destroy()
    }

    fun clearViewReferences() {
        clearHistoryPreview()
        cancelStartup()
        initializedWebView = false
        cancelCachedArticleLoad()
        cancelPdfDownload()
        pdfWebViewSession.release(webView, removeJavascriptInterface = true)
        webView = null
        webViewContainer = null
        webPage = null
        initializeOverlay = null
        overlayState?.reset()
        overlayState = null
        loadingUi.release()
        fullscreen.release()
        webContentDriver.publish(WebContentDriverState())
    }

    /** Native WebView adapter for the shared web-content controller. */
    private inner class AndroidWebContentDriver : WebContentDriver {
        private val mutableState = MutableStateFlow(WebContentDriverState())
        override val state: StateFlow<WebContentDriverState> = mutableState.asStateFlow()

        override fun load(url: String) = loadUrl(url)

        override fun reload() {
            cancelCachedArticleLoad()
            cancelPdfDownload()
            if (showingCachedArticlePage) retryLastFailedUrl() else webView?.reload()
        }

        override fun goBack(): Boolean {
            val view = webView?.takeIf { it.canGoBack() } ?: return false
            cancelCachedArticleLoad()
            cancelPdfDownload()
            view.goBack()
            return true
        }

        override fun evaluateJavaScript(script: String, onResult: (String?) -> Unit) {
            webView?.evaluateJavascript(script, ValueCallback { onResult(it) }) ?: onResult(null)
        }

        override fun readPageText(onResult: (String?) -> Unit) {
            val targetWebView = webView
            if (!canReadLoadedPageText(targetWebView)) {
                onResult(null)
                return
            }
            val generation = webContentLoad.state.generation
            checkNotNull(targetWebView).evaluateJavascript(
                WebContentPageText.READ_COMMAND,
            ) { result ->
                if (generation != webContentLoad.state.generation ||
                    !canReadLoadedPageText(targetWebView)
                ) {
                    onResult(null)
                } else {
                    onResult(WebContentPageText.decode(result))
                }
            }
        }

        fun currentState(): WebContentDriverState = mutableState.value.copy(
            currentUrl = displayedWebUrl(),
            canGoBack = webView?.canGoBack() == true,
            showingError = showingErrorPage,
            showingCachedContent = showingCachedArticlePage,
        )

        fun publish(state: WebContentDriverState) {
            mutableState.value = state
        }

        fun publish(
            url: String? = currentState().currentUrl,
            loading: Boolean = currentState().loading,
            pageReady: Boolean = currentState().pageReady,
            canGoBack: Boolean = currentState().canGoBack,
            showingError: Boolean = currentState().showingError,
            showingCachedContent: Boolean = currentState().showingCachedContent,
        ) {
            mutableState.value = WebContentDriverState(
                currentUrl = url,
                loading = loading,
                pageReady = pageReady,
                canGoBack = canGoBack,
                showingError = showingError,
                showingCachedContent = showingCachedContent,
            )
        }
    }

    // The AndroidX detector does not recognize this Kotlin override further below.
    @SuppressLint("MissingOnRenderProcessGone")
    private inner class MyWebViewClient(
        private val pdfAssets: WebViewAssetLoader,
    ) : WebViewClient() {
        // shouldInterceptRequest runs off the UI thread; download callbacks run on it.
        @Volatile
        private var mainFrameRequestUrl: String? = null

        fun isMainFrameDownload(url: String): Boolean =
            mainFrameRequestUrl == url.substringBefore('#')

        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, url, isReload)
            // Same-document navigation (pushState, anchors) may have no page-finished callback.
            if (isCurrentWebViewCallback(view)) callbacks.syncOnBackPressedCallbackEnabledState()
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            val currentView = view
            if (!isCurrentWebViewCallback(currentView) || currentView == null) {
                return
            }
            beginWebViewLoad(currentView, url)
            if (!isErrorPageUrl(url)) {
                val preserveCachedPage = showingCachedArticlePage &&
                    url?.substringBefore('#') == "about:blank"
                webContentSession.recordRequestedUrl(
                    if (preserveCachedPage) cachedArticleSourceUrl else url,
                    preservePage = preserveCachedPage,
                )
            }
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            super.onPageCommitVisible(view, url)
            val currentView = view
            if (!isCurrentWebViewCallback(currentView) || currentView == null || cachedArticleJob?.isActive == true) {
                return
            }
            webContentController.onPageCommitVisible()
            scheduleVisibleCommitSettle(currentView)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            val currentView = view
            // stopLoading can finish the failed native page while the cache read is suspended.
            // Only the eventual cached/error page may publish readiness or start text extraction.
            if (!isCurrentWebViewCallback(currentView) || currentView == null || cachedArticleJob?.isActive == true) {
                return
            }
            updateErrorPageTheme()
            val finishedGeneration = webContentLoad.state.generation
            lastPageFinishedGeneration = finishedGeneration
            finishWebViewLoadUi(currentView, finishedGeneration, true)

            callbacks.syncOnBackPressedCallbackEnabledState()

            if (clearWebViewHistoryOnNextFinish) {
                clearWebViewHistoryOnNextFinish = false
                currentView.post {
                    if (isCurrentWebViewCallback(currentView)) {
                        currentView.clearHistory()
                        callbacks.syncOnBackPressedCallbackEnabledState()
                    }
                }
            }

            linkPreviewController.onWebViewPageFinished(hostGateway.context, view, url)

            val pageEligible = !showingErrorPage &&
                WebContentPagePolicy.isReaderEligible(url, WEB_CONTENT_URLS)
            readAloudJob?.cancel()
            if (pageEligible) readAloudJob = coroutineScope.launch {
                val script = readerModeResources.script(currentView.context) ?: return@launch
                readAloudEnabled.collectLatest { enabled ->
                    com.simon.harmonichackernews.presentation.ReadAloudWebSession.run(
                        enabled = enabled,
                        script = com.simon.harmonichackernews.presentation.ReaderModeScriptProtocol.readAloudCommand(
                            script, readerModeResources.theme(currentView.context, readingPreferences),
                        ),
                        evaluate = { source ->
                            if (currentView !== webView || finishedGeneration != webContentLoad.state.generation) throw CancellationException("Page changed")
                            kotlinx.coroutines.withTimeoutOrNull(5000) {
                                kotlinx.coroutines.suspendCancellableCoroutine { continuation ->
                                    currentView.evaluateJavascript(source) { value ->
                                        if (continuation.isActive) continuation.resumeWith(Result.success(
                                            value.takeIf { currentView === webView && finishedGeneration == webContentLoad.state.generation },
                                        ))
                                    }
                                }
                            }
                        },
                        state = { AndroidReadAloud.state.value },
                        command = { AndroidReadAloud.command(currentView.context.applicationContext, it) },
                        // showWebsite is the initial destination, not the live sheet visibility.
                        visible = { hostStarted && integratedWebview && !coveredByComments },
                    )
                }
            }
            val readerResult = webContentSession.onPageFinished(pageEligible)
            applyReaderModeChange(readerResult.change)
            when (val decision = readerResult.decision) {
                is ReaderModePageDecision.Apply -> view.post(Runnable {
                    if (isCurrentWebViewCallback(view)) {
                        applyReaderMode(decision.enabled, decision.showFeedback)
                    }
                })
                ReaderModePageDecision.CheckAvailability ->
                    view.post(Runnable { checkReaderModeAvailability(view, finishedGeneration) })
                ReaderModePageDecision.None -> Unit
            }
            webViewHandler.postDelayed(
                Runnable {
                    if (lastPageFinishedGeneration == finishedGeneration) {
                        completePendingSummaryIfReady(currentView)
                    }
                },
                WebContentTiming.SUMMARY_PAGE_TEXT_SETTLE_MILLIS,
            )
        }

        override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean {
            if (!isPdfViewerUrl(url)) {
                pdfWebViewSession.revokeBridge(view)
            }

            if (url.startsWith("intent://")) {
                try {
                    val context = view.getContext()
                    val intent = Intent.parseUri(url, Intent.URI_INTENT_SCHEME)

                    val fallbackUrl = intent.getStringExtra("browser_fallback_url")
                    if (fallbackUrl != null) {
                        val archiveRedirectUrl =
                            archiveRedirectUrl(fallbackUrl)
                        loadUrl(if (archiveRedirectUrl != null) archiveRedirectUrl else fallbackUrl)
                        return true
                    } else {
                        if (intent.resolveActivity(context.getPackageManager()) != null) {
                            context.startActivity(intent)
                            return true
                        }
                    }
                } catch (e: Exception) {
                    return false
                }
            }

            val archiveRedirectUrl = archiveRedirectUrl(url)
            if (archiveRedirectUrl != null) {
                loadUrl(archiveRedirectUrl)
                return true
            }

            return false
        }

        override fun shouldOverrideUrlLoading(
            view: WebView,
            request: WebResourceRequest?
        ): Boolean {
            if (request?.isForMainFrame == true) {
                // Includes redirect destinations, which shouldInterceptRequest does not see.
                mainFrameRequestUrl = request.url.toString().substringBefore('#')
                cancelPdfDownload()
            }
            return request != null && request.getUrl() != null && shouldOverrideUrlLoading(
                view,
                request.getUrl().toString()
            )
        }

        override fun shouldInterceptRequest(
            view: WebView?,
            request: WebResourceRequest
        ): WebResourceResponse? {
            if (request.isForMainFrame) {
                // Includes app-initiated loadUrl and POST requests, which bypass override.
                mainFrameRequestUrl = request.url.toString().substringBefore('#')
            }
            pdfAssets.shouldInterceptRequest(request.url)?.let { return it }
            if (!this@AndroidCommentsWebViewController.isBlockingAds) {
                return super.shouldInterceptRequest(view, request)
            }
            val EMPTY = ByteArrayInputStream("".toByteArray())
            if (!adBlocklist.hosts.value.isEmpty) {
                val host = request.getUrl().getHost()
                if (host != null && adBlocklist.contains(host)) {
                    HarmonicLog.debug("Blocked: " + request.getUrl())
                    return WebResourceResponse("text/plain", "utf-8", EMPTY)
                }
            }

            return super.shouldInterceptRequest(view, request)
        }

        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail): Boolean {
            val wasCurrentWebView = view === webView
            // Read our retained state, not the dead WebView. This also restores a page reached
            // after following links, cached articles, and the current PDF document.
            val recoveryTarget = webContentSession.state.let { state ->
                state.lastFailedUrl.takeIf { showingErrorPage || showingCachedArticlePage }
                    ?: state.lastRequestedUrl
                    ?: story?.url.takeIf { startedLoading }
            }
            val pdfPath = pdfWebViewSession.currentFilePath
            val pdfSourceUrl = downloadedPdfUrl
            if (wasCurrentWebView) {
                destroy(true)
            }

            if (hostGateway.context == null || !hostGateway.isAttached || webViewContainer == null) {
                return true
            }

            if (!detail.didCrash()) {
                Log.e(
                    "MY_APP_TAG", "System killed the WebView rendering process " +
                            "to reclaim memory. Recreating..."
                )

                if (wasCurrentWebView) {
                    restartWebView(recoveryTarget, pdfPath, pdfSourceUrl)
                }

                return true
            }
            val context = hostGateway.context
            if (context != null && wasCurrentWebView) {
                callbacks.showMessage("WebView crashed, reinitializing")
                restartWebView(recoveryTarget, pdfPath, pdfSourceUrl)
            }

            Log.e("MY_APP_TAG", "The WebView rendering process crashed!")
            return true
        }

        @Deprecated("Use onReceivedError(WebView, WebResourceRequest, WebResourceError) instead.")
        override fun onReceivedError(
            view: WebView?,
            errorCode: Int,
            description: String?,
            failingUrl: String?
        ) {
            val errorPageType = getCustomErrorPageType(errorCode)
            if (errorPageType != null) {
                showCustomErrorPage(view, failingUrl, errorPageType)
            } else {
                super.onReceivedError(view, errorCode, description, failingUrl)
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            val errorPageType = getCustomErrorPageType(error.getErrorCode())
            if (request.isForMainFrame() && errorPageType != null) {
                showCustomErrorPage(
                    view,
                    if (request.getUrl() != null) request.getUrl().toString() else null,
                    errorPageType
                )
            } else {
                super.onReceivedError(view, request, error)
            }
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?
        ) {
            if (request != null && request.isForMainFrame()) {
                val failingUrl = if (request.getUrl() != null) request.getUrl().toString() else null
                val statusCode = if (errorResponse != null) errorResponse.getStatusCode() else -1
                Log.w("MY_APP_TAG", "WebView HTTP error " + statusCode + " for " + failingUrl)
                // Sites can return an HTML browser challenge with an error status (e.g. 403).
                // Preserve that document so its scripts can complete navigation.
                val mimeType = errorResponse?.mimeType?.substringBefore(';')?.trim()
                if (mimeType.equals("text/html", ignoreCase = true) ||
                    mimeType.equals("application/xhtml+xml", ignoreCase = true)
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    return
                }
                showCustomErrorPage(view, failingUrl, WebContentFailure.GENERIC)
            } else {
                super.onReceivedHttpError(view, request, errorResponse)
            }
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError?) {
            handler.cancel()
            val failingUrl = if (error != null) error.getUrl() else null
            if (!TextUtils.isEmpty(failingUrl) && !TextUtils.equals(
                    failingUrl,
                    webContentSession.state.lastRequestedUrl
                ) && !TextUtils.equals(failingUrl, view.getUrl())
            ) {
                return
            }
            showCustomErrorPage(view, failingUrl, WebContentFailure.SSL)
        }
    }

    companion object {
        // Seed the action before the first composition, then apply the same hints on navigation.
        fun isKnownPdfPage(url: String?, story: Story?): Boolean =
            !url.isNullOrBlank() && (
                isTrustedPdfViewerUrl(url, PDF_LOADER_URL) ||
                    url.substringBefore('#').substringBefore('?').endsWith(".pdf", ignoreCase = true) ||
                    (url == story?.url && !story.pdfTitle.isNullOrEmpty())
                )

        private const val PDF_MIME_TYPE = "application/pdf"
        private const val PDF_LOADER_URL = AndroidPdfWebViewAssets.VIEWER_URL
        private val OFFLINE_PAGE_URL = Res.getUri(sharedWebResource(WebContentAssets.OFFLINE_PAGE))
        private val WEB_CONTENT_URLS = WebContentPlatformUrls(PDF_LOADER_URL, OFFLINE_PAGE_URL)

        private fun sharedWebResource(path: String): String = "files/web/$path"
    }
}
