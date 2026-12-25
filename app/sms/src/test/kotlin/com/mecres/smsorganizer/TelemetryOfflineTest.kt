package com.mecres.smsorganizer

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.telemetry.ConsentChoice
import com.mecres.core.telemetry.TelemetryStorage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** REQUESTS.md O-09: crash events waiting offline are deleted when sharing is switched off, so they are never sent. */
@RunWith(RobolectricTestRunner::class)
class TelemetryOfflineTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val cache get() = TelemetryStorage.sentryDir(ctx.noBackupFilesDir)

    @org.junit.Before fun runSdkWorkInline() { TelemetryInit.sdkExecutor = java.util.concurrent.Executor { it.run() } }

    private fun bufferSomething() {
        cache.resolve("outbox").mkdirs()
        cache.resolve("outbox/crash.envelope").writeText("{\"scrubbed\":true}")
    }

    @Test fun testsNeverStartTheRealSdks() {
        TelemetryInit.setChoice(ctx, ConsentChoice.ALLOWED)
        assertThat(TelemetryInit.underTest).isTrue()
        assertThat(io.sentry.Sentry.isEnabled()).isFalse()
    }

    @Test fun switchingSharingOffDeletesEventsWaitingOffline() {
        bufferSomething()
        TelemetryInit.setChoice(ctx, ConsentChoice.DENIED)
        assertThat(cache.exists()).isFalse()
    }

    @Test fun startingWithSharingOffAlsoDeletesThem() {
        TelemetryInit.setChoice(ctx, ConsentChoice.DENIED)
        bufferSomething() // left by an older run
        TelemetryInit.applyCurrentConsent(ctx)
        assertThat(cache.exists()).isFalse()
    }

    @Test fun sharingOnKeepsThemForWhenTheNetworkIsBack() {
        bufferSomething()
        TelemetryInit.setChoice(ctx, ConsentChoice.ALLOWED)
        assertThat(cache.resolve("outbox/crash.envelope").exists()).isTrue()
    }

    @Test fun cacheIsOutsideDeviceBackupAndTheClearableCache() {
        assertThat(cache.absolutePath).startsWith(ctx.noBackupFilesDir.absolutePath)
        assertThat(cache.absolutePath).doesNotContain(ctx.cacheDir.absolutePath)
    }

    /** Ported from Security Advisor: closing Sentry offline can wait seconds, so the switch only queues the work. */
    @Test fun switchingOffDoesTheSdkWorkOffTheCallingThread() {
        val queued = mutableListOf<Runnable>()
        TelemetryInit.sdkExecutor = java.util.concurrent.Executor { queued += it }
        bufferSomething()
        TelemetryInit.setChoice(ctx, ConsentChoice.DENIED)
        assertThat(cache.exists()).isTrue() // not done on this thread
        assertThat(queued).hasSize(1)
        queued.single().run()
        assertThat(cache.exists()).isFalse()
    }

    /** PostHog starts after the first screen, on the same thread: an event from before that waits its turn. */
    @Test fun usageEventsQueueBehindTheStart() {
        val queued = mutableListOf<Runnable>()
        TelemetryInit.sdkExecutor = java.util.concurrent.Executor { queued += it }
        TelemetryInit.capture("app_opened", emptyMap())
        assertThat(queued).hasSize(1)
        queued.single().run() // PostHog was never started in a test, so nothing is sent
    }

    @Test fun aRefusingExecutorNeverCrashesTheSwitch() {
        TelemetryInit.sdkExecutor = java.util.concurrent.Executor { throw java.util.concurrent.RejectedExecutionException() }
        TelemetryInit.setChoice(ctx, ConsentChoice.DENIED)
    }

    @Test fun postHogEventsWaitingOfflineAreDeletedWhenSharingIsOff() {
        val q = TelemetryStorage.postHogDir(ctx.noBackupFilesDir)
        q.mkdirs(); q.resolve("event-1").writeText("{}")
        TelemetryInit.setChoice(ctx, ConsentChoice.DENIED)
        assertThat(q.exists()).isFalse()
        assertThat(q.absolutePath).startsWith(ctx.noBackupFilesDir.absolutePath)
    }
}
