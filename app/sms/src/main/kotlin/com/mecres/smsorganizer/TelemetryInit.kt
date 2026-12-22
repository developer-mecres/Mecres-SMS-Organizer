package com.mecres.smsorganizer

import android.content.Context
import com.mecres.core.telemetry.ConsentChoice
import com.mecres.core.telemetry.ConsentRegion
import com.mecres.core.telemetry.PiiScrubber
import com.mecres.core.telemetry.TelemetryGate
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import io.sentry.android.core.SentryAndroid

/**
 * Sentry + PostHog behind TelemetryGate (handoff S9). Nothing starts before consent is known; the switch off closes both.
 * Keys are Gradle properties (see app/sms/build.gradle.kts). CHECK: "Discard client IP data" is on in the PostHog project.
 */
object TelemetryInit {
    private const val PREFS = "telemetry"
    private var postHogStarted = false

    fun gate(context: Context): TelemetryGate {
        val tm = context.getSystemService(android.telephony.TelephonyManager::class.java)
        val region = ConsentRegion.resolve(tm?.simCountryIso, context.resources.configuration.locales[0].country)
        return TelemetryGate(region, readChoice(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("choice", null)))
    }

    /** A damaged or unknown stored value means "not asked": it must never crash Application.onCreate. */
    fun readChoice(stored: String?): ConsentChoice = ConsentChoice.entries.firstOrNull { it.name == stored } ?: ConsentChoice.NOT_ASKED

    fun setChoice(context: Context, choice: ConsentChoice) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("choice", choice.name).apply()
        applyCurrentConsent(context)
    }

    fun applyCurrentConsent(context: Context) {
        if (!gate(context).canSend) {
            io.sentry.Sentry.close()
            if (postHogStarted) PostHog.optOut()
            return
        }
        startPostHog(context)
        if (BuildConfig.SENTRY_DSN.isBlank()) return
        SentryAndroid.init(context) { o ->
            o.dsn = BuildConfig.SENTRY_DSN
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

    /** Starts PostHog (EU) once consent allows it. No identify(), no autocapture, no replay, no person profiles. */
    private fun startPostHog(context: Context) {
        if (BuildConfig.POSTHOG_KEY.isBlank()) return
        if (postHogStarted) { PostHog.optIn(); return }
        val c = PostHogAndroidConfig(BuildConfig.POSTHOG_KEY, BuildConfig.POSTHOG_HOST).apply {
            captureApplicationLifecycleEvents = false
            captureDeepLinks = false
            captureScreenViews = false
            sessionReplay = false
            personProfiles = com.posthog.PersonProfiles.NEVER
        }
        PostHogAndroid.setup(context, c)
        postHogStarted = true
    }
}
