package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import com.mecres.core.telemetry.InternalDevice
import com.mecres.core.telemetry.TelemetryEvent
import org.junit.After
import org.junit.Test

/** A fake sink: nothing reaches PostHog. */
class AnalyticsTest {
    private val sent = mutableListOf<Pair<String, Map<String, Any>>>()
    private val real = Analytics.sink

    @After fun tearDown() { Analytics.sink = real; InternalDevice.marked = false }

    @Test fun eventsFromInternalDevicesAreMarked() {
        Analytics.sink = { name, p -> sent.add(name to p) }
        InternalDevice.marked = true
        Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms"))
        assertThat(sent.single().first).isEqualTo("message_sent")
        assertThat(sent.single().second).containsEntry("is_internal", true)
    }

    @Test fun anUnlistedValueIsNeverSent() {
        Analytics.sink = { name, p -> sent.add(name to p) }
        Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "+15550100"))
        assertThat(sent).isEmpty()
    }

    @Test fun debugBuildsEmulatorsAndUsbDebuggingCountAsInternal() {
        assertThat(InternalDevice.isInternal(false, false, "qcom")).isFalse()
        assertThat(InternalDevice.isInternal(true, false, "qcom")).isTrue()
        assertThat(InternalDevice.isInternal(false, true, "qcom")).isTrue()
        assertThat(InternalDevice.isInternal(false, false, "ranchu")).isTrue()
    }
}
