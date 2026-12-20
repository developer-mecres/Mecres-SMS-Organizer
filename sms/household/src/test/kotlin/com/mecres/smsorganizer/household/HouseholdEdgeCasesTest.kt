package com.mecres.smsorganizer.household

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.GeneralSecurityException

/** Review 2026-12-19: security edge cases in pairing and sync. */
class HouseholdEdgeCasesTest {
    private val now = 1_766_163_420_000L

    @Test fun qrFromTheFutureIsTreatedAsExpired() {
        val qr = PairingQr.create("h_1", ByteArray(32), now + 24 * 3_600_000L)
        assertThat(qr.isExpired(now)).isTrue()
        // A small clock difference between the two phones is fine.
        assertThat(PairingQr.create("h_1", ByteArray(32), now + 60_000).isExpired(now)).isFalse()
    }

    @Test fun aCodeMismatchEventDoesNotUnlinkALinkedHousehold() {
        assertThat(HouseholdState.LINKED.next(HouseholdEvent.CODE_MISMATCH)).isEqualTo(HouseholdState.LINKED)
        assertThat(HouseholdState.PICK_JOINT_ACCOUNT.next(HouseholdEvent.CODE_MISMATCH)).isEqualTo(HouseholdState.PICK_JOINT_ACCOUNT)
        assertThat(HouseholdState.CONFIRM_SAFETY_CODE.next(HouseholdEvent.CODE_MISMATCH)).isEqualTo(HouseholdState.NONE)
        assertThat(HouseholdState.LINKED.next(HouseholdEvent.UNLINKED)).isEqualTo(HouseholdState.NONE)
    }

    @Test fun decryptedButInvalidPayloadIsRejected() {
        val key = SharedKey.generate()
        val bad = listOf(
            JointTxnPayload(100, "inr", "OUT", now, null, "A", "k"),
            JointTxnPayload(100, "INR", "SIDEWAYS", now, null, "A", "k"),
            JointTxnPayload(-5, "INR", "OUT", now, null, "A", "k"),
            JointTxnPayload(100, "INR", "OUT", now, null, "A", ""),
        )
        for (p in bad) {
            val blob = JointTxnEnvelope.seal(key, p, "h_1")
            assertThrows(GeneralSecurityException::class.java) { JointTxnEnvelope.open(key, blob, "h_1") }
        }
    }
}
