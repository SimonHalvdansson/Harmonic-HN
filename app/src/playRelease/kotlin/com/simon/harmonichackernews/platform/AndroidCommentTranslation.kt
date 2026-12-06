package com.simon.harmonichackernews.platform

import android.app.Activity
import android.content.Context
import com.google.android.play.core.splitinstall.SplitInstallManagerFactory
import com.google.android.play.core.splitinstall.SplitInstallRequest
import com.google.android.play.core.splitinstall.SplitInstallStateUpdatedListener
import com.google.android.play.core.splitinstall.model.SplitInstallSessionStatus
import java.util.Locale
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext

internal fun androidCommentTranslation(context: Context, currentActivity: () -> Activity?): CommentTranslationService =
    PlayCommentTranslation(context.applicationContext, currentActivity)

private const val moduleName = "translation_runtime"
private const val engineClass = "com.simon.harmonichackernews.platform.InstalledCommentTranslation"

private class PlayCommentTranslation(
    private val context: Context,
    private val currentActivity: () -> Activity?,
) : CommentTranslationService {
    override val requiresGoogleAttribution = true
    // Resume installation after Play finishes iterating its listeners. Immediate dispatch
    // could unregister our listener from inside that iteration.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val manager by lazy { SplitInstallManagerFactory.create(context) }
    private var installation: Deferred<Unit>? = null
    @Volatile private var engine: CommentTranslationService? = null

    // Settings needs the ML Kit target languages even before enabling translation.
    override suspend fun languageOptions(): TranslationLanguages {
        val codes = ("af ar be bg bn ca cs cy da de el en eo es et fa fi fr ga gl gu he hi hr ht hu id " +
            "is it ja ka kn ko lt lv mk mr ms mt nl no pl pt ro ru sk sl sq sv sw ta te th tl tr uk ur vi zh").split(' ')
        val names = codes.associateWith { Locale.forLanguageTag(it).displayLanguage }
        return TranslationLanguages(Locale.getDefault().toLanguageTag().substringBefore('-').takeIf { it in names } ?: "en", names)
    }

    override suspend fun prepare(onDownloading: () -> Unit) = withContext(Dispatchers.Main.immediate) {
        if (engine != null) return@withContext
        // Fused APKs and previously installed splits can load the engine immediately.
        val available = withContext(Dispatchers.IO) {
            try {
                context.classLoader.loadClass(engineClass)
            } catch (_: ClassNotFoundException) {
                null
            }
        }
        val task = installation?.takeUnless { it.isCancelled } ?: scope.async {
            if (available == null) install()
            engine = withContext(Dispatchers.IO) {
                val type = available ?: context.classLoader.loadClass(engineClass)
                type.getConstructor(Context::class.java).newInstance(context) as CommentTranslationService
            }
        }.also { installation = it }
        if (available == null && !task.isCompleted) onDownloading()
        task.await()
    }

    private suspend fun install() {
        val completed = CompletableDeferred<Unit>()
        var confirmationSession: Int? = null
        val listener = SplitInstallStateUpdatedListener { state ->
            if (moduleName !in state.moduleNames()) return@SplitInstallStateUpdatedListener
            when (state.status()) {
                SplitInstallSessionStatus.INSTALLED -> completed.complete(Unit)
                SplitInstallSessionStatus.CANCELED, SplitInstallSessionStatus.FAILED ->
                    completed.completeExceptionally(IllegalStateException("Translation delivery failed: ${state.errorCode()}"))
                SplitInstallSessionStatus.REQUIRES_USER_CONFIRMATION -> if (confirmationSession != state.sessionId()) {
                    confirmationSession = state.sessionId()
                    try {
                        val activity = checkNotNull(currentActivity())
                        check(manager.startConfirmationDialogForResult(state, activity, 7421))
                    } catch (failure: Exception) {
                        completed.completeExceptionally(failure)
                    }
                }
            }
        }
        manager.registerListener(listener)
        try {
            manager.startInstall(SplitInstallRequest.newBuilder().addModule(moduleName).build())
                .addOnSuccessListener { if (it == 0) completed.complete(Unit) }
                .addOnFailureListener { completed.completeExceptionally(it) }
            completed.await()
        } finally {
            manager.unregisterListener(listener)
        }
    }

    override suspend fun translate(html: String, targetLanguage: String): CommentTranslationResult {
        prepare {}
        return checkNotNull(engine).translate(html, targetLanguage)
    }
}
