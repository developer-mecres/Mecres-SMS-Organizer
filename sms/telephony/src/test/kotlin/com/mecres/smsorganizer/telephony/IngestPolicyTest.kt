package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IngestPolicyTest {
    @Test fun blockedSendersAreDroppedBeforeWriting() {
        assertThat(IngestPolicy.decide(holdsRole = true, senderBlocked = true)).isEqualTo(IngestDecision.DROP)
    }

    @Test fun withoutTheRoleNothingIsWritten() {
        assertThat(IngestPolicy.decide(holdsRole = false, senderBlocked = false)).isEqualTo(IngestDecision.IGNORE_NOT_DEFAULT)
    }

    @Test fun otherwiseStoreAndProcess() {
        assertThat(IngestPolicy.decide(true, false)).isEqualTo(IngestDecision.STORE)
    }

    @Test fun deltaSyncStartsAfterTheHighestKnownId() {
        val (where, args) = DeltaSync.selection(lastMaxId = 120)
        assertThat(where).isEqualTo("_id > ?")
        assertThat(args).asList().containsExactly("120") // arrays compare by identity inside a Pair
    }

    @Test fun simChoiceAsksOnlyWhenSettingIsAskAndTwoSimsExist() {
        assertThat(SimChooser.choose(activeSubIds = listOf(1, 2), defaultSim = null)).isEqualTo(SimChoice.Ask)
        assertThat(SimChooser.choose(listOf(1, 2), defaultSim = 2)).isEqualTo(SimChoice.Use(2))
        assertThat(SimChooser.choose(listOf(1), null)).isEqualTo(SimChoice.Use(1))
        assertThat(SimChooser.choose(emptyList(), null)).isEqualTo(SimChoice.SystemDefault)
        assertThat(SimChooser.choose(listOf(1, 2), defaultSim = 9)).isEqualTo(SimChoice.Ask) // removed SIM
    }

    @Test fun sendRetriesThreeTimesWithBackoff() {
        assertThat(SendRetry.shouldRetry(attempts = 1)).isTrue()
        assertThat(SendRetry.shouldRetry(attempts = 3)).isFalse()
        assertThat(SendRetry.backoffMillis(1)).isLessThan(SendRetry.backoffMillis(2))
    }
}
