package com.simon.harmonichackernews.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.datastore.preferences.core.*
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.work.*
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import com.simon.harmonichackernews.awaitHarmonicAppComposition
import com.simon.harmonichackernews.navigation.AppDestinationCodec
import com.simon.harmonichackernews.navigation.StoryDestination
import com.simon.harmonichackernews.navigation.toDestination
import com.simon.harmonichackernews.network.WidgetRefreshResult
import com.simon.harmonichackernews.network.FaviconUrlBuilder
import com.simon.harmonichackernews.settings.StoryPreviewMode
import com.simon.harmonichackernews.utils.HarmonicLog
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

internal object WidgetState {
    val content = stringPreferencesKey("stories")
    val error = stringPreferencesKey("error")
    val updated = longPreferencesKey("updated")
    val refreshing = booleanPreferencesKey("refreshing")
    val retryScheduled = booleanPreferencesKey("retryScheduled")
    val feed = stringPreferencesKey("feed")
    val revision = longPreferencesKey("revision")
    val width = intPreferencesKey("width")
    val debug = stringPreferencesKey("debug")
    val lastFailure = stringPreferencesKey("lastFailure")
    val debugInspection = longPreferencesKey("debugInspection")
}

/** Offline renders must not relabel saved stories and failures from another feed. */
internal fun MutablePreferences.reconcileWidgetFeed(feedUrl: String) {
    if (this[WidgetState.feed] == feedUrl) return
    listOf(WidgetState.content, WidgetState.debug, WidgetState.lastFailure, WidgetState.error).forEach(::remove)
    remove(WidgetState.updated)
    this[WidgetState.refreshing] = false
    this[WidgetState.retryScheduled] = false
    this[WidgetState.feed] = feedUrl
}

internal data class WidgetEntry(val destination: StoryDestination, val imagePath: String?, val tintPath: String?, val faviconPath: String?)

internal fun decodeWidgetEntries(value: String?): List<WidgetEntry> = try {
    val array = JSONArray(value ?: "[]")
    (0 until array.length()).mapNotNull { index ->
        val entry = array.getJSONObject(index)
        val destination = AppDestinationCodec.decode(entry.getString("destination")) as? StoryDestination
        destination?.let { WidgetEntry(it, entry.optString("image").takeIf(String::isNotEmpty), entry.optString("tint").takeIf(String::isNotEmpty), entry.optString("favicon").takeIf(String::isNotEmpty)) }
    }
} catch (_: Exception) { emptyList() }

/** Network work outlives receivers and configuration activities; a failed refresh retains content. */
class WidgetRefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val widgetId = inputData.getInt(WIDGET_ID, -1)
        if (widgetId < 0) return Result.failure()
        if (inputData.getBoolean(RESIZE_ONLY, false)) {
            return withWidgetRender(widgetId) { refresh(widgetId) }
        }
        return withWidgetStorage(widgetId) {
            if (AppWidgetManager.getInstance(applicationContext).getAppWidgetInfo(widgetId) == null) {
                return@withWidgetStorage Result.success()
            }
            try {
                withWidgetDiagnostics(widgetId) {
                    WidgetSchedulingDiagnostics(applicationContext, widgetId).recordStarted(id, runAttemptCount)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // Optional diagnostics must not prevent stories from refreshing.
                HarmonicLog.debug("Unable to record widget start: $error")
            }
            refresh(widgetId)
        }
    }

    private suspend fun refresh(widgetId: Int): Result {
        val context = applicationContext
        if (AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId) == null) return Result.success()
        val app = context.awaitHarmonicAppComposition()
        val glanceId = GlanceAppWidgetManager(context).getGlanceIdBy(widgetId)
        val configuration = app.widgets.configuration(widgetId)
        if (inputData.getBoolean(RESIZE_ONLY, false)) {
            val width = widgetWidth(context, widgetId)
            updateAppWidgetState(context, glanceId) {
                it.reconcileWidgetFeed(configuration.feedUrl)
                it[WidgetState.width] = width
            }
            StoriesGlanceWidget().update(context, glanceId)
            return Result.success()
        }
        val started = SystemClock.elapsedRealtime()
        fun diagnostics(outcome: String) = widgetRefreshDiagnostics(
            context, runAttemptCount, SystemClock.elapsedRealtime() - started, outcome,
        )
        try {
            updateAppWidgetState(context, glanceId) { state ->
                state.reconcileWidgetFeed(configuration.feedUrl)
                state[WidgetState.refreshing] = true
                state[WidgetState.retryScheduled] = false
                state.remove(WidgetState.error)
                state[WidgetState.debug] = diagnostics("started")
            }
            StoriesGlanceWidget().update(context, glanceId)
            app.widgets.setSkipFetch(widgetId, false)
            when (val result = app.widgetRefresh.refresh(widgetId, hasExistingStories = false)) {
                is WidgetRefreshResult.Loaded -> {
                    updateAppWidgetState(context, glanceId) {
                        it[WidgetState.debug] = diagnostics("loaded ${result.stories.size}/${result.availableStoryCount} · failed=${result.failedStoryCount} · timeout=${result.timedOut}")
                    }
                    val entries = result.stories.map { story ->
                        JSONObject().put("destination", AppDestinationCodec.encode(story.toDestination(showWebsite = story.isLink && !app.userSettings.story.alwaysOpenComments))).apply {
                            val image = File(imageDirectory(context, widgetId), "${story.id}-preview.png")
                            val favicon = File(imageDirectory(context, widgetId), "${story.id}-favicon.png")
                            if (image.exists()) put("image", image.absolutePath).put("tint", image.absolutePath)
                            if (favicon.exists()) {
                                put("favicon", favicon.absolutePath)
                                if (!image.exists()) put("tint", favicon.absolutePath)
                            }
                        }
                    }
                    // Publish text immediately; optional images must never turn a successful feed into an error.
                    publish(widgetId, entries, updated = System.currentTimeMillis())
                    val density = context.resources.displayMetrics.density
                    val previewSize = widgetPreviewImageSize(configuration.previewImageMode, density)
                    val faviconSize = widgetFaviconImageSize(density)
                    val bitmapBudget = widgetBitmapBudget(context, entries.size * 2)
                    val preferences = app.userSettings.story
                    if (preferences.automaticStoryPreviews != false &&
                        (configuration.previewImageMode != StoryPreviewMode.OFF || configuration.tint || preferences.showFavicons)
                    ) {
                        withTimeoutOrNull(25_000) {
                            result.stories.zip(entries).chunked(4).forEach { batch ->
                                if (app.userSettings.story.automaticStoryPreviews == false) return@withTimeoutOrNull
                                coroutineScope {
                                    batch.map { (story, entry) -> async {
                                        withTimeoutOrNull(6_000) {
                                            try {
                                                val image = if (configuration.previewImageMode != StoryPreviewMode.OFF || configuration.tint) {
                                                    story.url?.takeIf { story.isLink }?.let { url ->
                                                        withTimeoutOrNull(3_000) { app.previewResources.load(story.id, url, requireSummary = false).imageUrl }
                                                    }?.let { loadImage(widgetId, story.id, it, "preview", previewSize, bitmapBudget) }
                                                } else null
                                                if (image != null) {
                                                    entry.put("image", image)
                                                    entry.put("tint", image)
                                                }
                                                if ((configuration.tint || app.userSettings.story.showFavicons) && story.isLink) {
                                                    val favicon = FaviconUrlBuilder.faviconUrl(story.url.orEmpty(), app.userSettings.story.faviconProvider)
                                                    loadImage(widgetId, story.id, favicon, "favicon", faviconSize, bitmapBudget)?.let {
                                                        entry.put("favicon", it)
                                                        if (image == null) entry.put("tint", it)
                                                    }
                                                }
                                            } catch (error: CancellationException) {
                                                throw error
                                            } catch (error: Exception) {
                                                HarmonicLog.debug("Widget optional image failed item=${story.id}: $error")
                                            }
                                        }
                                    } }.awaitAll()
                                }
                            }
                        }
                        publish(widgetId, entries)
                    }
                    val retained = entries.flatMap { entry -> listOf("image", "tint", "favicon").map { entry.optString(it) } }.toSet()
                    imageDirectory(context, widgetId).listFiles()?.filterNot { it.absolutePath in retained }?.forEach { it.delete() }
                    return Result.success()
                }
                is WidgetRefreshResult.Failed -> {
                    val cause = result.cause
                    val retry = shouldRetryWidgetRefresh(cause, runAttemptCount)
                    HarmonicLog.debug("Widget refresh failed widgetId=$widgetId feed=${configuration.storyType}: $cause")
                    updateAppWidgetState(context, glanceId) { state ->
                        state[WidgetState.error] = widgetFailureDescription(cause)
                        state[WidgetState.retryScheduled] = retry
                        state[WidgetState.debug] = diagnostics(if (retry) "retry pending (network required)" else "failed; no retry")
                        state[WidgetState.lastFailure] = "${state[WidgetState.debug]}\n${widgetFailureDescription(cause)}"
                        state[WidgetState.refreshing] = false
                    }
                    StoriesGlanceWidget().update(context, glanceId)
                    return if (retry) Result.retry() else Result.failure()
                }
                WidgetRefreshResult.UseExisting -> return Result.success()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val retry = shouldRetryWidgetRefresh(error, runAttemptCount)
            HarmonicLog.debug("Widget refresh failed widgetId=$widgetId: $error")
            updateAppWidgetState(context, glanceId) {
                it[WidgetState.error] = widgetFailureDescription(error)
                it[WidgetState.retryScheduled] = retry
                it[WidgetState.debug] = diagnostics(if (retry) "retry pending (network required)" else "failed; no retry")
                it[WidgetState.lastFailure] = "${it[WidgetState.debug]}\n${widgetFailureDescription(error)}"
            }
            return if (retry) Result.retry() else Result.failure()
        } finally {
            // Clear durable loading state even when WorkManager cancels/replaces a run.
            withContext(NonCancellable) {
                if (AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId) != null) {
                    updateAppWidgetState(context, glanceId) { it[WidgetState.refreshing] = false }
                    StoriesGlanceWidget().update(context, glanceId)
                }
            }
        }
    }

    private suspend fun publish(widgetId: Int, entries: List<JSONObject>, updated: Long? = null) {
        updateAppWidgetState(applicationContext, GlanceAppWidgetManager(applicationContext).getGlanceIdBy(widgetId)) { state ->
            state[WidgetState.content] = JSONArray(entries).toString()
            updated?.let { state[WidgetState.updated] = it }
            state[WidgetState.revision] = System.currentTimeMillis()
            state[WidgetState.refreshing] = false
            state[WidgetState.retryScheduled] = false
            state.remove(WidgetState.error)
        }
        StoriesGlanceWidget().update(applicationContext, GlanceAppWidgetManager(applicationContext).getGlanceIdBy(widgetId))
    }

    private suspend fun loadImage(widgetId: Int, storyId: Int, url: String, kind: String, targetSize: WidgetImageSize, maxBytes: Long): String? {
        val target = targetSize.withinBudget(maxBytes) ?: return null
        val result = SingletonImageLoader.get(applicationContext).execute(
            ImageRequest.Builder(applicationContext).data(url)
                .size(target.widthPx, target.heightPx).scale(Scale.FILL).precision(Precision.EXACT)
                // Bound decoder allocations for extreme aspect ratios before the final crop.
                .maxBitmapSize(Size(target.widthPx * 2, target.heightPx * 2))
                .allowHardware(false).build(),
        ) as? SuccessResult ?: return null
        val bitmap = result.image.toBitmap().forWidgetImage(target, maxBytes) ?: return null
        val file = File(imageDirectory(applicationContext, widgetId), "$storyId-$kind.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return file.absolutePath
    }

    companion object {
        private const val WIDGET_ID = "widgetId"
        private const val RESIZE_ONLY = "resizeOnly"
        fun workName(widgetId: Int) = "stories-widget-$widgetId"
        fun resizeWorkName(widgetId: Int) = "stories-widget-resize-$widgetId"
        fun enqueueResize(context: Context, widgetId: Int) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                resizeWorkName(widgetId), ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
                    .setInputData(workDataOf(WIDGET_ID to widgetId, RESIZE_ONLY to true)).build(),
            )
        }
        fun enqueue(
            context: Context,
            widgetId: Int,
            source: String = "app",
            renderQueued: Boolean = true,
            androidUpdate: Long? = null,
        ) {
            val enqueuedAt = System.currentTimeMillis()
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
                .setInputData(workDataOf(WIDGET_ID to widgetId))
                // Let JobScheduler wait for network access for this app, including Doze.
                // Otherwise a run without a usable network consumes the DNS retry budget.
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, WIDGET_REFRESH_BACKOFF_SECONDS, TimeUnit.SECONDS)
                .build()
            WidgetSchedulingDiagnosticsWorker.enqueue(
                context, widgetId,
                WidgetSchedulingDiagnosticsWorker.request(widgetId, request.id, source, enqueuedAt, androidUpdate),
            )
            WorkManager.getInstance(context).enqueueUniqueWork(
                workName(widgetId), ExistingWorkPolicy.REPLACE,
                request,
            )
            // Publish queued diagnostics even when no Glance session is active and the
            // network-constrained refresh cannot start. This render needs no network.
            if (renderQueued) enqueueResize(context, widgetId)
        }
        internal fun imageDirectory(context: Context, widgetId: Int) = File(context.cacheDir, "widget-images/$widgetId")
    }
}
