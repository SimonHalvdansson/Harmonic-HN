package com.simon.harmonichackernews

import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import com.simon.harmonichackernews.app.HarmonicAppComposition
import com.simon.harmonichackernews.presentation.ReadAloudState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = HarmonicApplication::class)
class ReadAloudServiceStartupTest {
    private val app = RuntimeEnvironment.getApplication() as HarmonicApplication
    private val original = ReflectionHelpers.getField<AndroidAppStartup<HarmonicAppComposition>>(app, "startup")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ready = CompletableDeferred<HarmonicAppComposition>()
    private val service = Robolectric.buildService(ReadAloudService::class.java)

    private fun finishStartup() {
        ready.complete(runBlocking { withTimeout(10_000) { original.await() } })
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Before
    fun delayStartup() {
        val startup = AndroidAppStartup(scope, Dispatchers.Main.immediate) { ready.await() }
        ReflectionHelpers.setField(app, "startup", startup)
        startup.start()
    }

    @After
    fun tearDown() {
        service.destroy()
        scope.cancel()
        ReflectionHelpers.setField(app, "startup", original)
        AndroidReadAloud.pending = null
        AndroidReadAloud.state.value = ReadAloudState()
    }

    @Test
    fun notificationResumeDuringColdStartupStopsCleanlyWithoutAnArticle() {
        val playback = service.create().get()
        playback.onStartCommand(Intent(app, ReadAloudService::class.java).setAction("play"), 0, 1)
        assertNotNull(shadowOf(playback).lastForegroundNotification)
        assertFalse(shadowOf(playback).isStoppedBySelf)

        finishStartup()

        assertTrue(shadowOf(playback).isStoppedBySelf)
        assertNull(shadowOf(playback.getSystemService(AudioManager::class.java)).lastAudioFocusRequest)
        assertFalse(AndroidReadAloud.state.value.playing)
        assertNull(AndroidReadAloud.state.value.error)
    }

    @Test
    fun commandsWaitForSettingsAndRunInOrder() {
        val playback = service.create().get()
        playback.command(buildJsonObject {
            put("action", "rate")
            put("rate", 1.5f)
        })
        AndroidReadAloud.pending = buildJsonObject {
            put("action", "start")
            put("text", "An article to read.")
        }
        playback.onStartCommand(Intent(app, ReadAloudService::class.java).setAction("pause"), 0, 1)
        assertEquals(1f, AndroidReadAloud.state.value.rate)
        assertEquals(0, AndroidReadAloud.state.value.count)

        finishStartup()

        assertEquals(1.5f, AndroidReadAloud.state.value.rate)
        assertEquals(1, AndroidReadAloud.state.value.count)
        assertFalse(AndroidReadAloud.state.value.playing)
        assertFalse(shadowOf(playback).isStoppedBySelf)
    }

    @Test
    fun queuedStartPreservesAudioFocusFailure() {
        val playback = service.create().get()
        shadowOf(playback.getSystemService(AudioManager::class.java))
            .setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        playback.command(buildJsonObject {
            put("action", "start")
            put("text", "An article to read.")
        })

        finishStartup()

        assertTrue(shadowOf(playback).isStoppedBySelf)
        assertNotNull(AndroidReadAloud.state.value.error)
    }

    @Test
    fun failedStartupStopsPlaybackAndReportsAnError() {
        val playback = service.create().get()
        playback.onStartCommand(Intent(app, ReadAloudService::class.java).setAction("play"), 0, 1)
        ready.completeExceptionally(IllegalStateException("Storage unavailable"))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(shadowOf(playback).isStoppedBySelf)
        assertNotNull(AndroidReadAloud.state.value.error)
    }
}
