package com.mecres.smsorganizer

import com.mecres.core.telemetry.PiiScrubber
import io.sentry.SentryLogEvent

/** Last step before a Sentry log leaves the device: scrub the text, keep only allow-listed attributes. */
object LogScrub {
    private val allowedAttributes = setOf(
        "sentry.sdk.name", "sentry.sdk.version", "sentry.environment", "sentry.release",
        "sentry.trace.parent_span_id", "sentry.message.template", "os.name", "os.version",
    )

    fun clean(log: SentryLogEvent): SentryLogEvent {
        log.body = PiiScrubber.scrub(log.body)
        log.attributes = log.attributes?.filterKeys { it in allowedAttributes }?.toMutableMap()
        return log
    }
}
