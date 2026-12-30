package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** Handoff section 18: typed catalogue. No event carries sender, number, amount, text, account, link or a message's category. */
class TelemetryEventsTest {
    @Test fun catalogueHasExactlyTheApprovedEvents() {
        assertThat(TelemetryEvent.entries.map { it.wireName }).containsExactly(
            "app_opened", "default_sms_set", "default_sms_declined", "first_scan_done", "onboarding_done",
            "message_sent", "otp_copied", "otp_read_aloud", "filter_tapped", "search_used",
            "scam_warning_shown", "scam_link_opened_anyway", "reminder_marked_done", "budget_set",
            "backup_enabled", "household_linked", "classifier_unsure_asked",
            "scheduled_message_created", "scheduled_message_sent", "scheduled_message_not_sent",
        )
    }

    @Test fun scheduledEventsCarryNoTimeTextOrPeople() {
        val e = TelemetryEvents.build(TelemetryEvent.SCHEDULED_MESSAGE_CREATED, mapOf("pick" to "quick", "people" to "several", "exact" to "no"))
        assertThat(e.properties.keys).containsExactly("pick", "people", "exact")
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.SCHEDULED_MESSAGE_CREATED, mapOf("at" to "1798600000000")) }
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.SCHEDULED_MESSAGE_SENT, mapOf("timing" to "3h")) }
        TelemetryEvents.build(TelemetryEvent.SCHEDULED_MESSAGE_NOT_SENT, mapOf("reason" to "no_service"))
    }

    @Test fun firstScanDoneOnlyCarriesABucket() {
        val e = TelemetryEvents.build(TelemetryEvent.FIRST_SCAN_DONE, mapOf("message_count_bucket" to "1k-10k"))
        assertThat(e.properties).containsExactly("message_count_bucket", "1k-10k")
        assertThrows(IllegalArgumentException::class.java) {
            TelemetryEvents.build(TelemetryEvent.FIRST_SCAN_DONE, mapOf("message_count" to 1234))
        }
    }

    @Test fun messageSentKindMustBeSmsOrMms() {
        TelemetryEvents.build(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms"))
        TelemetryEvents.build(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "mms"))
        // Group messages go to each person; the app reports them as these two kinds.
        TelemetryEvents.build(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms_group"))
        TelemetryEvents.build(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "mms_group"))
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "rcs")) }
    }

    @Test fun otpCopiedVia() {
        for (v in listOf("overlay", "notification", "in_app")) TelemetryEvents.build(TelemetryEvent.OTP_COPIED, mapOf("via" to v))
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.OTP_COPIED, mapOf("via" to "482910")) }
    }

    @Test fun filterTappedOnlyAcceptsKnownFilters() {
        TelemetryEvents.build(TelemetryEvent.FILTER_TAPPED, mapOf("filter" to "transactions"))
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.FILTER_TAPPED, mapOf("filter" to "HDFC Bank")) }
    }

    @Test fun unknownPropertiesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.SCAM_WARNING_SHOWN, mapOf("sender" to "VM-HDFCBK")) }
        assertThrows(IllegalArgumentException::class.java) { TelemetryEvents.build(TelemetryEvent.SCAM_LINK_OPENED_ANYWAY, mapOf("url" to "http://x.y")) }
    }

    @Test fun noEventAllowsForbiddenPropertyNames() {
        val forbidden = setOf("sender", "number", "phone", "amount", "text", "body", "account", "link", "url", "category", "email", "otp", "package")
        for (e in TelemetryEvent.entries) assertThat(e.allowedProperties.keys.intersect(forbidden)).isEmpty()
    }

    @Test fun messageCountBuckets() {
        assertThat(MessageCountBucket.of(0)).isEqualTo("0")
        assertThat(MessageCountBucket.of(1)).isEqualTo("1-99")
        assertThat(MessageCountBucket.of(99)).isEqualTo("1-99")
        assertThat(MessageCountBucket.of(100)).isEqualTo("100-999")
        assertThat(MessageCountBucket.of(1000)).isEqualTo("1k-10k")
        assertThat(MessageCountBucket.of(9_999)).isEqualTo("1k-10k")
        assertThat(MessageCountBucket.of(10_000)).isEqualTo("10k-50k")
        assertThat(MessageCountBucket.of(50_000)).isEqualTo("50k+")
    }
}
