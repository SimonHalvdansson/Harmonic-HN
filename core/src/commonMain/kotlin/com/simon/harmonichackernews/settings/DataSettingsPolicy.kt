package com.simon.harmonichackernews.settings

import com.simon.harmonichackernews.data.HiddenPostsStore
import com.simon.harmonichackernews.cache.StoryCacheService
import com.simon.harmonichackernews.data.SavedItemCodec
import com.simon.harmonichackernews.data.SavedItemSource
import com.simon.harmonichackernews.data.SavedItemsRepository
import com.simon.harmonichackernews.data.StoryResourceTintStore
import com.simon.harmonichackernews.network.StoryPreviewRepository
import com.simon.harmonichackernews.platform.ObservableHackerNewsAccountRepository
import com.simon.harmonichackernews.platform.ObservableHistoryStore
import com.simon.harmonichackernews.summary.LocalModelService
import com.simon.harmonichackernews.summary.formatDecimalBytes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class DataSettingsSnapshot(
    val bookmarksEnabled: Boolean,
    val bookmarkCount: Int,
    val loggedIn: Boolean,
    val historyCount: Int,
    val postCacheCount: Int,
    val tintCacheCount: Int,
    val showChangelog: Boolean,
    val aiModelBytes: Long? = null,
    val aiModelNames: List<String> = emptyList(),
    val hiddenPostCount: Int = 0,
)

data class DataSettingsCounts(
    val bookmarks: Int,
    val history: Int,
    val postCache: Int,
    val tintCache: Int,
    val aiModelsBytes: Long? = null,
    val aiModelNames: List<String> = emptyList(),
    val hiddenPostCount: Int = 0,
)

/** Expensive storage totals are refreshed independently from dialog and preference state. */
data class DataSettingsStorageCounts(
    val posts: Int = 0,
    val tints: Int = 0,
    val modelBytes: Long? = null,
    val modelNames: List<String> = emptyList(),
)

sealed interface BookmarkExportDecision {
    data object Empty : BookmarkExportDecision
    data object Ready : BookmarkExportDecision
}

object DataSettingsPolicy {
    fun snapshot(
        settings: AppSettings,
        counts: DataSettingsCounts,
        loggedIn: Boolean,
    ): DataSettingsSnapshot = DataSettingsSnapshot(
        bookmarksEnabled = settings.general.bookmarksEnabled,
        bookmarkCount = counts.bookmarks.coerceAtLeast(0),
        loggedIn = loggedIn,
        historyCount = counts.history.coerceAtLeast(0),
        hiddenPostCount = counts.hiddenPostCount.coerceAtLeast(0),
        postCacheCount = counts.postCache.coerceAtLeast(0),
        tintCacheCount = counts.tintCache.coerceAtLeast(0),
        showChangelog = settings.general.showChangelog,
        aiModelBytes = counts.aiModelsBytes?.coerceAtLeast(0L),
        aiModelNames = counts.aiModelNames,
    )

    fun exportDecision(bookmarkCount: Int): BookmarkExportDecision =
        if (bookmarkCount > 0) BookmarkExportDecision.Ready else BookmarkExportDecision.Empty

    fun clearedItemsMessage(count: Int, singular: String, plural: String): String? =
        count.takeIf { it > 0 }?.let { "Cleared $it ${if (it == 1) singular else plural}" }

    fun bookmarksFilename(year: Int, month: Int, day: Int): String =
        "HarmonicBookmarks$year-$month-$day.txt"
}

sealed interface BookmarkImportResult {
    data object Empty : BookmarkImportResult
    data class Imported(val count: Int, val overwroteExisting: Boolean) : BookmarkImportResult
}

/**
 * Portable Data-settings workflow. Document selection and OS app-link settings are intentionally
 * left to the host; all repository reads, import/export policy and destructive actions live here.
 */
class DataSettingsService(
    private val settings: AppSettingsRepository,
    private val settingsReset: SettingsResetUseCase,
    private val savedItems: SavedItemsRepository,
    private val accounts: ObservableHackerNewsAccountRepository,
    private val history: ObservableHistoryStore?,
    private val storyCache: StoryCacheService,
    private val previewResources: StoryPreviewRepository,
    private val storyResourceTints: StoryResourceTintStore,
    private val localModels: LocalModelService?,
    private val settingsTransfer: SettingsTransfer? = null,
    private val hiddenPosts: HiddenPostsStore? = null,
    private val clearRichPreviews: () -> Unit = {},
) {
    fun storageCounts(): DataSettingsStorageCounts = DataSettingsStorageCounts(
        posts = storyCache.itemCount(),
        tints = storyResourceTints.count(),
        modelBytes = localModels?.storedModelBytes(),
        modelNames = localModels?.storedModelNames().orEmpty(),
    )

    fun snapshot(storage: DataSettingsStorageCounts = storageCounts()): DataSettingsSnapshot = DataSettingsPolicy.snapshot(
        settings = settings.snapshot(),
        counts = DataSettingsCounts(
            bookmarks = bookmarkCount(),
            history = history?.size ?: 0,
            hiddenPostCount = hiddenPosts?.ids?.value?.size ?: 0,
            postCache = storage.posts,
            tintCache = storage.tints,
            aiModelsBytes = storage.modelBytes,
            aiModelNames = storage.modelNames,
        ),
        loggedIn = accounts.currentAccount != null,
    )

    fun bookmarkCount(): Int = savedItems.loadItems(SavedItemSource.BOOKMARKS).size

    fun bookmarkIdsByNewest(): List<Int> = savedItems.loadItems(
        source = SavedItemSource.BOOKMARKS,
        sortedByCreated = true,
    ).map { it.id }

    fun exportBookmarks(): String? = savedItems.loadItems(SavedItemSource.BOOKMARKS)
        .takeIf { it.isNotEmpty() }
        ?.let(SavedItemCodec::encode)

    suspend fun initializeHistory() { history?.awaitHistories() }

    suspend fun exportReadingHistory(): String? = history?.awaitHistories()
        ?.takeIf { it.isNotEmpty() }
        ?.let(ReadingHistoryExport::csv)

    suspend fun importBookmarks(content: String, overwrite: Boolean): BookmarkImportResult {
        val result = savedItems.importBookmarksAtomic(content, overwrite)
            ?: return BookmarkImportResult.Empty
        return BookmarkImportResult.Imported(result.importedCount, overwrite)
    }

    suspend fun initializeHiddenPosts() { hiddenPosts?.initialize() }

    suspend fun clearHiddenPosts() { hiddenPosts?.clear() }

    suspend fun clearHistory(): String? {
        val count = history?.size ?: 0
        history?.clearHistory()
        return DataSettingsPolicy.clearedItemsMessage(count, "entry", "entries")
    }

    suspend fun clearPostCache(): String? {
        val count = storyCache.clear()
        previewResources.clear()
        clearRichPreviews()
        return DataSettingsPolicy.clearedItemsMessage(count, "cached post", "cached posts")
    }

    fun clearTintCache() {
        storyResourceTints.clear()
    }

    suspend fun clearAiModels(): String {
        val models = localModels ?: return "AI model storage is not available"
        val bytes = withContext(Dispatchers.Default) { models.storedModelBytes() }
        return if (models.clearStoredModels()) {
            if (bytes > 0L) "Cleared ${formatDecimalBytes(bytes)} of AI models"
            else "No AI models to clear"
        } else {
            "Could not clear AI models"
        }
    }

    fun exportSettings(): String? = settingsTransfer?.export()

    fun importSettings(content: String): SettingsImportResult =
        settingsTransfer?.import(content) ?: SettingsImportResult.Invalid

    suspend fun resetSettings() = settingsReset.execute()
}

/** Resets settings while deliberately preserving user content and Hacker News login credentials. */
class SettingsResetUseCase(
    private val defaultSettings: KeyValueStore,
    private val globalSettings: KeyValueStore,
    private val aiSummarySettings: AiSummarySettingsRepository,
) {
    suspend fun execute() {
        defaultSettings.clear()
        aiSummarySettings.clearApiKey()
        globalSettings.remove(NighttimeScheduleKeys.FROM_HOUR)
        globalSettings.remove(NighttimeScheduleKeys.FROM_MINUTE)
        globalSettings.remove(NighttimeScheduleKeys.TO_HOUR)
        globalSettings.remove(NighttimeScheduleKeys.TO_MINUTE)
    }
}
