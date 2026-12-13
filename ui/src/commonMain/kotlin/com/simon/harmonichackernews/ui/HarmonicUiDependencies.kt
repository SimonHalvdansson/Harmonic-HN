package com.simon.harmonichackernews.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import com.simon.harmonichackernews.app.HarmonicAppComposition
import com.simon.harmonichackernews.app.HarmonicSceneComposition
import com.simon.harmonichackernews.presentation.UserProfileRuntime
import com.simon.harmonichackernews.presentation.UserProfileSession
import com.simon.harmonichackernews.network.ReferenceLinkPreviewRuntime
import com.simon.harmonichackernews.settings.DataSettingsRuntime
import com.simon.harmonichackernews.platform.LocalCalendarDate
import com.simon.harmonichackernews.summary.LocalSummarySettingsRuntime
import com.simon.harmonichackernews.resources.BundledHarmonicResources
import com.simon.harmonichackernews.settings.CommentTranslationProvider
import com.simon.harmonichackernews.translation.networkCommentTranslationService
import com.simon.harmonichackernews.ui.comments.LocalCommentTranslation
import com.simon.harmonichackernews.ui.common.AppDialogBackdropHost
import com.simon.harmonichackernews.ui.common.LocalHazePreferences
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Explicit application- and scene-scoped dependencies for shared and platform Compose surfaces.
 *
 * UI code reads this environment instead of recovering repositories from an Android Context.
 * Native contexts remain appropriate only for actual platform effects such as intents and images.
 */
class HarmonicUiDependencies(
    private val app: HarmonicAppComposition,
    val scene: HarmonicSceneComposition,
) {
    val network = app.network
    val metadata = app.metadata
    val navigation = scene.navigation
    val launches = scene.launches
    val links = scene.links
    val webContent = app.webContent
    val nowMillis = app.nowMillis
    val pdfDownloads = app.pdfDownloads
    val widgets = app.widgets
    val platform = app.platform
    val userSettings = app.userSettings
    val settings = app.settings
    val contentFilters = app.contentFilters
    val userTags = app.userTags
    val savedItems = app.savedItems
    val storyResourceTints = app.storyResourceTints
    val previewResources = app.previewResources
    val storyCache = app.storyCache
    val replyNotifications = app.replyNotifications
    val debugAccountIdentity = app.debugAccountIdentity
    val accountActivityUsername: String? get() = app.accountActivityUsername
    val aiSummarySettings = app.aiSummarySettings
    val aiModelDefaults = app.aiModelDefaults
    val localModels = app.localModels
    val articleCategorySettings = app.articleCategorySettings
    val articleCategories = app.articleCategories
    val articleCategoryTraining = app.articleCategoryTraining
    val articleCategoryHistory = app.articleCategoryHistory
    init {
        articleCategoryTraining.setDefaultLoader(BundledHarmonicResources::articleCategoryTraining)
    }
    val localSummaryEngine = app.localSummaryEngine
    val hackerNewsUser = app.hackerNewsUser
    val login = app.login
    val settingsReset = app.settingsReset
    val dataSettings = app.dataSettings
    val launchState = app.launchState
    val appearance = app.appearance
    val userMessages = scene.userMessages

    fun createUserProfileRuntime(username: String, monthNames: List<String>): UserProfileRuntime =
        app.createUserProfileRuntime(username, monthNames)

    fun createUserProfileSession(
        scope: CoroutineScope,
        username: String,
        monthNames: List<String>,
    ): UserProfileSession = app.createUserProfileSession(scope, username, monthNames)

    fun createReferenceLinkPreviewRuntime(scope: CoroutineScope): ReferenceLinkPreviewRuntime =
        app.createReferenceLinkPreviewRuntime(scope)

    fun createDataSettingsRuntime(
        scope: CoroutineScope,
        today: () -> LocalCalendarDate,
    ): DataSettingsRuntime = app.createDataSettingsRuntime(scope, today)

    fun createLocalSummarySettingsRuntime(scope: CoroutineScope): LocalSummarySettingsRuntime =
        app.createLocalSummarySettingsRuntime(scope)
}

val LocalHarmonicUiDependencies = staticCompositionLocalOf<HarmonicUiDependencies> {
    error("Harmonic UI dependencies were not provided by the host")
}

@Composable
fun ProvideHarmonicUiDependencies(
    dependencies: HarmonicUiDependencies,
    content: @Composable () -> Unit,
) {
    val accountState by dependencies.platform.accounts.accountState.collectAsStateWithLifecycle()
    val debugAccount by dependencies.debugAccountIdentity.state.collectAsStateWithLifecycle()
    LaunchedEffect(accountState, debugAccount) {
        if (accountState !is com.simon.harmonichackernews.platform.HackerNewsAccountState.Loading) {
            dependencies.replyNotifications?.let { runtime ->
                if (runtime.isEnabled && runtime.accountScoped && runtime.configuredUsername != dependencies.accountActivityUsername) runtime.disable()
            }
        }
    }
    LaunchedEffect(dependencies.articleCategories) { dependencies.articleCategories.start() }
    LaunchedEffect(dependencies.webContent) {
        dependencies.installBundledResources()
    }
    val settings = dependencies.settings
    // The active translation service follows the provider setting: the platform on-device
    // engine, or a network provider built on the shared HTTP client (which also makes
    // translation available on hosts with no on-device engine, e.g. FOSS and desktop).
    val translationPreferences by remember(settings) {
        settings.updates.map { it.comments.translation }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(
        initialValue = remember(settings) { settings.snapshot().comments.translation },
    )
    val commentTranslation = remember(
        translationPreferences.provider,
        translationPreferences.apiKey,
        translationPreferences.baseUrl,
        translationPreferences.model,
        dependencies.platform.commentTranslation,
        dependencies.network,
    ) {
        if (translationPreferences.provider == CommentTranslationProvider.OnDevice) {
            dependencies.platform.commentTranslation
        } else {
            networkCommentTranslationService(translationPreferences) {
                dependencies.network.transportClient
            }
        }
    }
    LaunchedEffect(settings, commentTranslation) {
        val service = commentTranslation ?: return@LaunchedEffect
        settings.updates.map { it.comments.translation.enabled }.distinctUntilChanged().collect { enabled ->
            if (enabled) {
                try {
                    service.prepare { dependencies.userMessages.show("Downloading comment translation…") }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    dependencies.userMessages.show("Could not download comment translation. Translate a comment to retry.")
                }
            }
        }
    }
    val surfaceEffects by remember(settings) {
        settings.updates.map { it.surfaceEffects }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = remember(settings) { settings.snapshot().surfaceEffects })
    CompositionLocalProvider(
        LocalHarmonicUiDependencies provides dependencies,
        LocalCommentTranslation provides commentTranslation,
        LocalHazePreferences provides surfaceEffects,
    ) {
        AppDialogBackdropHost(content)
    }
}

/** Installs large shared assets for Compose and native UI hosts that own this environment. */
suspend fun HarmonicUiDependencies.installBundledResources() {
    try {
        withContext(Dispatchers.Default) {
            webContent.adBlocklist.install(BundledHarmonicResources.adBlocklist())
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // The feature remains operational with an empty list if a host mispackages the asset.
    }
}
