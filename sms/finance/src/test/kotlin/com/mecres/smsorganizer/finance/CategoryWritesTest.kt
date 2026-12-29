package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/** What one choice in the picker writes, and how the next read sees it (REQUESTS.md T-08, T-09). */
class CategoryWritesTest {
    private val out = Txn(1, 1, 1_000, Money(500_00, "INR"), Direction.OUT, "HDFC CREDIT CARD")
    private val inn = Txn(2, 1, 1_000, Money(500_00, "INR"), Direction.IN, "HDFC CREDIT CARD")

    private fun apply(choices: Map<String, Long>, writes: List<Pair<String, Long?>>): Map<String, Long> =
        choices.toMutableMap().apply { writes.forEach { (k, v) -> if (v == null) remove(k) else put(k, v) } }

    @Test fun transferOnMoneyOutIsForThatPaymentWithTheSenderAsAHint() {
        val w = Categorizer.writesFor(out, SpendCategory.TRANSFER, SpendCategory.OTHER)
        assertThat(w).containsExactly(Categorizer.pickKey(out) to SpendCategory.TRANSFER.id, Categorizer.hintKey(out)!! to SpendCategory.TRANSFER.id)
        assertThat(Categorizer(apply(emptyMap(), w)).categoryOf(out)).isEqualTo(SpendCategory.TRANSFER)
    }

    @Test fun aDebitAndACreditAtTheSameMomentHaveTheirOwnChoice() {
        val c = Categorizer(apply(emptyMap(), Categorizer.writesFor(out, SpendCategory.TRANSFER, SpendCategory.OTHER)))
        assertThat(c.categoryOf(inn)).isNotEqualTo(SpendCategory.TRANSFER)
        assertThat(Categorizer.pickKey(out)).isNotEqualTo(Categorizer.pickKey(inn))
    }

    @Test fun aSpendingChoiceUndoesTheTransferAndTheHint() {
        val tagged = apply(emptyMap(), Categorizer.writesFor(out, SpendCategory.TRANSFER, SpendCategory.OTHER))
        val after = apply(tagged, Categorizer.writesFor(out, SpendCategory.SHOPPING, SpendCategory.TRANSFER))
        assertThat(Categorizer(after).categoryOf(out)).isEqualTo(SpendCategory.SHOPPING)
        assertThat(after).doesNotContainKey(Categorizer.hintKey(out))
        assertThat(after).doesNotContainKey(Categorizer.pickKey(out))
    }

    @Test fun ignoreStaysOneTransactionAndAnyOtherChoiceUndoesIt() {
        val ignored = apply(emptyMap(), Categorizer.writesFor(out, SpendCategory.IGNORE, SpendCategory.OTHER))
        assertThat(Categorizer(ignored).categoryOf(out)).isEqualTo(SpendCategory.IGNORE)
        val back = apply(ignored, Categorizer.writesFor(out, SpendCategory.TRANSFER, SpendCategory.IGNORE))
        assertThat(Categorizer(back).categoryOf(out)).isEqualTo(SpendCategory.TRANSFER)
    }

    @Test fun moneyInBackToPlainMoneyInClearsTheTransferAndTheHint() {
        val tagged = apply(emptyMap(), Categorizer.writesFor(inn, SpendCategory.TRANSFER, SpendCategory.OTHER))
        val after = apply(tagged, Categorizer.writesFor(inn, SpendCategory.OTHER, SpendCategory.TRANSFER))
        assertThat(Categorizer(after).categoryOf(inn)).isEqualTo(SpendCategory.OTHER)
        assertThat(after).doesNotContainKey(Categorizer.hintKey(inn))
    }

    @Test fun aSpendingChoiceStillCoversTheWholeShop() {
        val w = Categorizer.writesFor(out.copy(merchantRaw = "Swiggy"), SpendCategory.FOOD, SpendCategory.OTHER)
        val c = Categorizer(apply(emptyMap(), w))
        assertThat(c.categoryOf(out.copy(id = 7, merchantRaw = "SWIGGY", postedAtMillis = 9_999))).isEqualTo(SpendCategory.FOOD)
    }

    @Test fun aPaymentThatNamesNobodyHasNoHint() {
        val nobody = out.copy(merchantRaw = null)
        assertThat(Categorizer.hintKey(nobody)).isNull()
        assertThat(Categorizer.writesFor(nobody, SpendCategory.TRANSFER, SpendCategory.OTHER)).containsExactly(Categorizer.pickKey(nobody) to SpendCategory.TRANSFER.id)
    }

    // Found by CI: two payments of the same amount at the same moment to different people are two choices.
    @Test fun twoPaymentsAtTheSameMomentToDifferentPeopleHaveTheirOwnChoice() {
        val other = out.copy(id = 3, merchantRaw = "UBER")
        val c = Categorizer(apply(emptyMap(), Categorizer.writesFor(out, SpendCategory.TRANSFER, SpendCategory.OTHER)))
        assertThat(c.categoryOf(out)).isEqualTo(SpendCategory.TRANSFER)
        assertThat(c.categoryOf(other)).isEqualTo(SpendCategory.TRANSPORT)
    }
}
