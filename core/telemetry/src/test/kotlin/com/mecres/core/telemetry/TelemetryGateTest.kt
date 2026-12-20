package com.mecres.core.telemetry

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff S7/S8/S9: on by default outside EU/EEA/UK; inside, off until the one-time opt-in. */
class TelemetryGateTest {
    @Test fun regionFromSimFirstThenLocale() {
        assertThat(ConsentRegion.resolve(simCountry = "DE", localeRegion = "IN")).isEqualTo("DE")
        assertThat(ConsentRegion.resolve(simCountry = null, localeRegion = "GB")).isEqualTo("GB")
        assertThat(ConsentRegion.resolve(simCountry = "", localeRegion = "us")).isEqualTo("US")
        assertThat(ConsentRegion.resolve(null, null)).isNull()
    }

    @Test fun euEeaAndUkNeedOptIn() {
        for (c in listOf("DE", "FR", "IE", "PL", "SE", "NO", "IS", "LI", "GB", "CY", "HR")) {
            assertThat(ConsentRegion.requiresOptIn(c)).isTrue()
        }
        for (c in listOf("IN", "US", "CA", "AE", "BR", "CH")) assertThat(ConsentRegion.requiresOptIn(c)).isFalse()
    }

    @Test fun unknownRegionIsTreatedAsNeedingOptIn() {
        assertThat(ConsentRegion.requiresOptIn(null)).isTrue()
    }

    @Test fun outsideEuSharingStartsOn() {
        val gate = TelemetryGate(region = "IN", choice = ConsentChoice.NOT_ASKED)
        assertThat(gate.canSend).isTrue()
        assertThat(gate.showOptInCard).isFalse()
    }

    @Test fun insideEuNothingIsSentBeforeOptIn() {
        val gate = TelemetryGate(region = "DE", choice = ConsentChoice.NOT_ASKED)
        assertThat(gate.canSend).isFalse()
        assertThat(gate.showOptInCard).isTrue()
    }

    @Test fun insideEuAfterOptIn() {
        assertThat(TelemetryGate("DE", ConsentChoice.ALLOWED).canSend).isTrue()
        assertThat(TelemetryGate("DE", ConsentChoice.ALLOWED).showOptInCard).isFalse()
    }

    @Test fun switchOffStopsEverywhere() {
        assertThat(TelemetryGate("IN", ConsentChoice.DENIED).canSend).isFalse()
        assertThat(TelemetryGate("GB", ConsentChoice.DENIED).canSend).isFalse()
        assertThat(TelemetryGate("GB", ConsentChoice.DENIED).showOptInCard).isFalse()
    }

    @Test fun switchPositionShownInSettings() {
        assertThat(TelemetryGate("IN", ConsentChoice.NOT_ASKED).switchOn).isTrue()
        assertThat(TelemetryGate("FR", ConsentChoice.NOT_ASKED).switchOn).isFalse()
    }
}
