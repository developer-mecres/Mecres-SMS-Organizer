package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/** Handoff 15: combined joint-account view with per-person totals; each txn tagged with its owner's initial. */
class HouseholdViewTest {
    private fun t(id: Long, owner: Owner, amount: Long, dir: Direction = Direction.OUT, at: Long = id) =
        Txn(id, 1, at, Money(amount, "INR"), dir, owner = owner, isJointShared = true)

    @Test fun combinesAndTotalsPerPerson() {
        val mine = listOf(t(1, Owner.ME, 10_000), t(2, Owner.ME, 5_000))
        val partner = listOf(t(3, Owner.PARTNER, 7_000), t(4, Owner.PARTNER, 50_000, Direction.IN))
        val v = HouseholdView.combine(mine, partner, myInitial = "A", partnerInitial = "S", currency = "INR")
        assertThat(v.items.map { it.initial }).containsExactly("S", "S", "A", "A").inOrder() // newest first
        assertThat(v.spentByMe).isEqualTo(Money(15_000, "INR"))
        assertThat(v.spentByPartner).isEqualTo(Money(7_000, "INR"))
        assertThat(v.totalSpent).isEqualTo(Money(22_000, "INR"))
    }

    @Test fun duplicateSeenOnBothPhonesCountsOnce() {
        val mine = listOf(t(1, Owner.ME, 10_000).copy(dedupeKey = "k1"))
        val partner = listOf(t(2, Owner.PARTNER, 10_000).copy(dedupeKey = "k1"))
        val v = HouseholdView.combine(mine, partner, "A", "S", "INR")
        assertThat(v.items).hasSize(1)
    }

    @Test fun initialsComeFromNames() {
        assertThat(HouseholdView.initialOf("Arif")).isEqualTo("A")
        assertThat(HouseholdView.initialOf("  sara ")).isEqualTo("S")
        assertThat(HouseholdView.initialOf("")).isEqualTo("?")
    }
}
