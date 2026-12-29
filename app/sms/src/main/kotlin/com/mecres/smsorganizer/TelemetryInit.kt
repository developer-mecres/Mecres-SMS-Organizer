package com.mecres.smsorganizer

import android.content.Context
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import com.mecres.core.telemetry.InternalDevice
import com.mecres.core.telemetry.ConsentChoice
import com.mecres.core.telemetry.ConsentRegion
import com.mecres.core.telemetry.PiiScrubber
import com.mecres.core.telemetry.TelemetryGate
import com.mecres.core.telemetry.TelemetryStorage
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import io.sentry.android.core.SentryAndroid
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Sentry + PostHog behind TelemetryGate (handoff S9). Nothing starts before consent is known; the switch off closes both.
 * Keys are Gradle properties (see app/sms/build.gradle.kts). CHECK: "Discard client IP data" is on in the PostHog project.
 */
object TelemetryInit {
    private const val PREFS = "telemetry"
    @Volatile private var postHogStarted = false
    val underTest: Boolean = android.os.Build.FINGERPRINT == "robolectric"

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

    /**
     * With [postHogLater] (app start) PostHog starts on [sdkExecutor], so the first screen does not wait for it.
     * Sentry always starts at once: a crash during the start must be reported.
     */
    fun applyCurrentConsent(context: Context, postHogLater: Boolean = false) {
        val cache = TelemetryStorage.sentryDir(context.noBackupFilesDir)
        val postHogQueue = TelemetryStorage.postHogDir(context.noBackupFilesDir)
        if (!TelemetryStorage.keepBuffered(gate(context))) {
            // Switched off, or never allowed: stop both SDKs, and delete events still waiting offline so they are
            // never sent later (offline review O-09).
            io.sentry.Sentry.close()
            if (postHogStarted) { PostHog.optOut(); PostHog.close(); postHogStarted = false }
            TelemetryStorage.purge(cache)
            TelemetryStorage.purge(postHogQueue)
            return
        }
        // Automated tests never start the real SDKs: nothing from a test may reach the dashboards.
        if (underTest) return
        if (postHogLater) {
            val app = context.applicationContext
            reporting("TelemetryInit.1") { sdkExecutor.execute { reporting("TelemetryInit.2") { startPostHog(app, postHogQueue) } } }
        } else {
            startPostHog(context, postHogQueue)
        }
        if (BuildConfig.SENTRY_DSN.isBlank()) return
        SentryAndroid.init(context) { o ->
            o.dsn = BuildConfig.SENTRY_DSN
            o.environment = if (InternalDevice.marked) "internal" else "production"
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
            // Logs follow the same consent gate (Sentry.close() above on opt-out) and are scrubbed, attributes allow-listed.
            o.logs.isEnabled = true
            o.logs.setBeforeSend { log -> LogScrub.clean(log) }
            o.setBeforeBreadcrumb { b, _ ->
                b.message = b.message?.let(PiiScrubber::scrub)
                val kept = PiiScrubber.scrubData(b.data.mapValues { it.value.toString() })
                b.data.clear(); b.data.putAll(kept)
                b
            }
        }
    }

    /** Sends one catalogue event, if consent allowed PostHog to start. Use [Analytics.track]. */
    fun capture(name: String, properties: Map<String, Any>) {
        // On the thread that starts PostHog, so an event of the first moments waits for the start.
        sdkExecutor.execute { reporting("TelemetryInit.3") { if (postHogStarted) PostHog.capture(event = name, properties = properties) } }
    }

    /** How many times [newAnalyticsId] ran in this process (tests check that a delete asks for one). */
    @Volatile var analyticsIdResets = 0
        private set

    /**
     * Gives analytics a new random id, so nothing sent after a "Delete my shared data" can be linked to what was sent
     * before. PostHog keeps no person profile and never had a name or number for this phone; Sentry has no user set.
     */
    fun newAnalyticsId() {
        analyticsIdResets++
        sdkExecutor.execute { reporting("TelemetryInit.4") { if (postHogStarted) PostHog.reset() } }
    }

    /** Marks internal devices and connects caught errors to Sentry. Call before anything can fail. */
    fun prepare(context: Context) {
        val usb = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.ADB_ENABLED, 0) == 1
        InternalDevice.marked = InternalDevice.isInternal(BuildConfig.DEBUG, usb, android.os.Build.HARDWARE)
        ErrorReport.setSink { io.sentry.Sentry.captureException(it) }
    }

    /** Starts PostHog (EU) once consent allows it. No identify(), no autocapture, no replay, no person profiles. */
    private fun startPostHog(context: Context, queueDir: java.io.File) {
        if (BuildConfig.POSTHOG_KEY.isBlank()) return
        if (postHogStarted) { PostHog.optIn(); return }
        val c = PostHogAndroidConfig(BuildConfig.POSTHOG_KEY, BuildConfig.POSTHOG_HOST).apply {
            captureApplicationLifecycleEvents = false
            captureDeepLinks = false
            captureScreenViews = false
            sessionReplay = false
            personProfiles = com.posthog.PersonProfiles.NEVER
            // Offline: events wait in this folder (outside device backup and the clearable cache), at most this many.
            storagePrefix = queueDir.absolutePath
            maxQueueSize = TelemetryStorage.MAX_QUEUED_POSTHOG_EVENTS
        }
        PostHogAndroid.setup(context, c)
        postHogStarted = true
        // setup() restores a saved opt-out; we only get here with consent, so clear it.
        PostHog.optIn()
    }
}
