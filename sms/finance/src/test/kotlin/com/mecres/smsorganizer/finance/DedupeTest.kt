package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/** Handoff 9: banks often send two texts per payment. */
class DedupeTest {
    private val min = 60_000L
    private fun t(at: Long, amount: Long = 125_000, ref: String? = null, dir: Direction = Direction.OUT, acct: Long = 1) =
        TxnCandidate(accountId = acct, money = Money(amount, "INR"), direction = dir, postedAtMillis = at, reference = ref)

    @Test fun sameReferenceIsTheSameTransaction() {
        assertThat(DedupeKey.of(t(0, ref = "634512987654"))).isEqualTo(DedupeKey.of(t(9 * min, ref = "634512987654")))
    }

    @Test fun withoutReferenceUsesTenMinuteBuckets() {
        assertThat(DedupeKey.of(t(1 * min))).isEqualTo(DedupeKey.of(t(4 * min)))
        assertThat(DedupeKey.of(t(1 * min))).isNotEqualTo(DedupeKey.of(t(31 * min)))
    }

    @Test fun differentAmountDirectionOrAccountIsDifferent() {
        assertThat(DedupeKey.of(t(0))).isNotEqualTo(DedupeKey.of(t(0, amount = 125_001)))
        assertThat(DedupeKey.of(t(0))).isNotEqualTo(DedupeKey.of(t(0, dir = Direction.IN)))
        assertThat(DedupeKey.of(t(0))).isNotEqualTo(DedupeKey.of(t(0, acct = 2)))
    }

    @Test fun deduperCatchesPairsAcrossABucketEdge() {
        val existing = listOf(t(9 * min + 50_000)) // 9:50
        assertThat(Deduper.isDuplicate(t(10 * min + 20_000), existing)).isTrue() // 10:20, other bucket
        assertThat(Deduper.isDuplicate(t(25 * min), existing)).isFalse()
    }

    @Test fun differentReferencesAreNeverDuplicates() {
        val existing = listOf(t(0, ref = "A1"))
        assertThat(Deduper.isDuplicate(t(60_000, ref = "B2"), existing)).isFalse()
    }

    @Test fun keyIsStableHex() {
        assertThat(DedupeKey.of(t(0))).matches("[0-9a-f]{64}")
    }
}
