package com.mecres.smsorganizer

import android.content.Context
import com.mecres.core.telemetry.ConsentChoice
import com.mecres.core.telemetry.ConsentRegion
import com.mecres.core.telemetry.PiiScrubber
import com.mecres.core.telemetry.TelemetryGate
import com.mecres.core.telemetry.TelemetryStorage
import io.sentry.android.core.SentryAndroid
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Sentry + PostHog behind TelemetryGate (handoff S9). Nothing starts before consent is known; the switch off closes both.
 * CHECK AT BUILD: Sentry DSN and PostHog key (public by design), PostHog EU host, "Discard client IP data" on.
 */
object TelemetryInit {
    private const val PREFS = "telemetry"

    fun gate(context: Context): TelemetryGate {
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
        val region = ConsentRegion.resolve(tm?.simCountryIso, context.resources.configuration.locales[0].country)
        return TelemetryGate(region, readChoice(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("choice", null)))
    }

    /** A damaged or unknown stored value means "not asked": it must never crash Application.onCreate. */
    fun readChoice(stored: String?): ConsentChoice = ConsentChoice.entries.firstOrNull { it.name == stored } ?: ConsentChoice.NOT_ASKED

    /**
     * Runs SDK start/stop in order on one background thread. Switching sharing off closes Sentry, which waits up to
     * its shutdown timeout for the network: with no network that froze the caller (the Settings switch) for seconds.
     * Ported from Mecres Security Advisor core/telemetry (offline review 2026-12-21). Tests replace it.
     */
    @Volatile var sdkExecutor: Executor = Executors.newSingleThreadExecutor { r -> Thread(r, "telemetry-sdk").apply { isDaemon = true } }

    /** The choice is saved at once (nothing new is let through); the SDK work runs on [sdkExecutor]. */
    fun setChoice(context: Context, choice: ConsentChoice) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("choice", choice.name).apply()
        val app = context.applicationContext
        runCatching { sdkExecutor.execute { runCatching { applyCurrentConsent(app) } } }
    }

    fun applyCurrentConsent(context: Context) {
        val cache = TelemetryStorage.sentryDir(context.noBackupFilesDir)
        if (!TelemetryStorage.keepBuffered(gate(context))) {
            // Switched off, or never allowed: stop, and delete events still waiting offline (offline review O-09).
            io.sentry.Sentry.close()
            TelemetryStorage.purge(cache)
            return
        }
        if (BuildConfig.SENTRY_DSN.isBlank()) return
        SentryAndroid.init(context) { o ->
            o.dsn = BuildConfig.SENTRY_DSN
            // Offline: Sentry keeps scrubbed events here (beforeSend runs first) and sends them when back online.
            o.cacheDirPath = cache.absolutePath
            o.maxCacheItems = TelemetryStorage.MAX_CACHED_SENTRY_ENVELOPES
            o.isSendDefaultPii = false
            o.isAttachScreenshot = false
            o.isAttachViewHierarchy = false
            o.tracesSampleRate = 0.1
            o.setBeforeSend { event, _ ->
                event.user = null
                event.request = null
                event.extras?.keys?.toList()?.forEach { k -> event.extras?.get(k)?.let { v -> event.setExtra(k, PiiScrubber.scrub(v.toString())) } }
                event.message?.let { m -> m.formatted = m.formatted?.let(PiiScrubber::scrub); m.message = m.message?.let(PiiScrubber::scrub) }
                event.exceptions?.forEach { ex -> ex.value = ex.value?.let(PiiScrubber::scrub) }
                event
            }
            o.setBeforeBreadcrumb { b, _ ->
                b.message = b.message?.let(PiiScrubber::scrub)
                val kept = PiiScrubber.scrubData(b.data.mapValues { it.value.toString() })
                b.data.clear(); b.data.putAll(kept)
                b
            }
        }
        // TODO(M0): PostHog init here (offline review O-09: PostHog keeps its own disk queue; when wired, set
        // maxQueueSize, and on opt-out call optOut() and delete that queue as for Sentry above) with personProfiles = identified_only, no identify(), no autocapture of text,
        // and only TelemetryEvents.build(...) events. CHECK AT BUILD: posthog-android API version.
    }
}
