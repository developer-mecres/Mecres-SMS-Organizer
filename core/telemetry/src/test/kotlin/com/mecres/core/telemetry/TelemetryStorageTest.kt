package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** REQUESTS.md O-09: events waiting offline are bounded, outside device backup, and deleted when sharing is off. */
class TelemetryStorageTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun purgeDeletesEverythingWaitingOffline() {
        val dir = TelemetryStorage.sentryDir(tmp.root)
        dir.resolve("outbox").mkdirs()
        dir.resolve("outbox/1.envelope").writeText("{}")
        dir.resolve("cached/2.envelope").apply { parentFile.mkdirs(); writeText("{}") }
        assertThat(TelemetryStorage.purge(dir)).isTrue()
        assertThat(dir.exists()).isFalse()
        assertThat(TelemetryStorage.purge(dir)).isTrue() // nothing there: fine
    }

    @Test fun cacheIsBoundedAndInItsOwnFolder() {
        assertThat(TelemetryStorage.MAX_CACHED_SENTRY_ENVELOPES).isIn(10..100)
        assertThat(TelemetryStorage.sentryDir(tmp.root).parentFile).isEqualTo(tmp.root)
        assertThat(TelemetryStorage.postHogDir(tmp.root)).isNotEqualTo(TelemetryStorage.sentryDir(tmp.root))
        assertThat(TelemetryStorage.MAX_QUEUED_POSTHOG_EVENTS).isIn(100..1000)
    }

    @Test fun bufferedEventsAreKeptOnlyWhileSharingIsAllowed() {
        assertThat(TelemetryStorage.keepBuffered(TelemetryGate("IN", ConsentChoice.NOT_ASKED))).isTrue()
        assertThat(TelemetryStorage.keepBuffered(TelemetryGate("IN", ConsentChoice.DENIED))).isFalse()
        assertThat(TelemetryStorage.keepBuffered(TelemetryGate("DE", ConsentChoice.NOT_ASKED))).isFalse()
        assertThat(TelemetryStorage.keepBuffered(TelemetryGate(null, ConsentChoice.NOT_ASKED))).isFalse()
    }

    /** What sits on disk while offline went through the same scrubber as what is sent. */
    @Test fun scrubberRemovesMessageDataBeforeAnythingIsBuffered() {
        val raw = "Parse failed for 'Rs 1,250 debited A/c XX1234 to swiggy@icici' from +91 98765 43210, OTP 482910"
        val out = PiiScrubber.scrub(raw)
        for (secret in listOf("1,250", "1234", "swiggy@icici", "98765", "482910")) assertThat(out).doesNotContain(secret)
    }
}
