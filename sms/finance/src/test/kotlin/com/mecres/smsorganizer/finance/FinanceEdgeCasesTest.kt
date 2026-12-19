package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** Review 2026-12-19: edge cases found in the functionality and thread-safety review. */
class FinanceEdgeCasesTest {
    private val inr = { r: Long -> Money(r * 100, "INR") }

    @Test fun budgetLimitMustBeAboveZero() {
        assertThrows(IllegalArgumentException::class.java) { Budget(1, BudgetScope.OVERALL, null, Money.zero("INR")) }
        assertThrows(IllegalArgumentException::class.java) { Budget(1, BudgetScope.OVERALL, null, Money(-100, "INR")) }
        assertThrows(IllegalArgumentException::class.java) { Budget(1, BudgetScope.CATEGORY, null, inr(100)) }
    }

    @Test fun referenceIsComparedTrimmedAndIgnoringCase() {
        val a = TxnCandidate(1, inr(100), Direction.OUT, 0, " ABC123 ")
        val b = TxnCandidate(1, inr(100), Direction.OUT, 99_000_000, "abc123")
        assertThat(DedupeKey.of(a)).isEqualTo(DedupeKey.of(b))
        assertThat(Deduper.isDuplicate(b, listOf(a))).isTrue()
    }

    @Test fun blankReferenceCountsAsNoReference() {
        val a = TxnCandidate(1, inr(100), Direction.OUT, 0, "")
        val b = TxnCandidate(1, inr(100), Direction.OUT, 1_000, "  ")
        val c = TxnCandidate(1, inr(250), Direction.OUT, 1_000, "")
        assertThat(Deduper.isDuplicate(b, listOf(a))).isTrue()
        assertThat(Deduper.isDuplicate(c, listOf(a))).isFalse()
        assertThat(DedupeKey.of(a)).isEqualTo(DedupeKey.of(TxnCandidate(1, inr(100), Direction.OUT, 0, null)))
    }

    @Test fun initialsHandleEmojiAndClashingLetters() {
        assertThat(HouseholdView.initialOf("😀Ali")).isEqualTo("😀")
        assertThat(HouseholdView.initialOf("  ")).isEqualTo("?")
        assertThat(HouseholdView.distinctInitials("Arif", "Ayesha")).isEqualTo("AR" to "AY")
        assertThat(HouseholdView.distinctInitials("Arif", "Sana")).isEqualTo("A" to "S")
        assertThat(HouseholdView.distinctInitials("Ali", "Ali")).isEqualTo("A1" to "A2")
    }

    @Test fun customRangeWithDaysSwappedStillWorks() {
        val z = ZoneId.of("Asia/Kolkata")
        val r = RecentTransactions.custom(LocalDate.of(2026, 12, 19), LocalDate.of(2026, 12, 1), z)
        assertThat(r).isEqualTo(RecentTransactions.custom(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 19), z))
    }

    @Test fun merchantNamesMatchWholeWordsIgnoringCaseAndPreferTheLongest() {
        val t = UpiTagger(mapOf("Ola" to 1L, "amazon" to 2L, "Amazon Pay" to 3L))
        fun cat(m: String) = t.resolve(Txn(1, 1, 0, inr(10), Direction.OUT, merchantRaw = m)).categoryId
        assertThat(cat("OLA CABS")).isEqualTo(1L)
        assertThat(cat("COCA-COLA STORE")).isNull()
        assertThat(cat("AMAZON PAY INDIA")).isEqualTo(3L)
        assertThat(cat("amazon retail")).isEqualTo(2L)
    }

    @Test fun invalidUpiIdCannotBeTagged() {
        assertThrows(IllegalArgumentException::class.java) { UpiTagger().tag(UpiTag("not a upi id", "x", 1), emptyList()) }
    }

    @Test fun taggingFromManyThreadsAtOnceIsSafe() = runBlocking {
        val t = UpiTagger()
        (1..2_000).map { i -> async(Dispatchers.Default) { t.tag(UpiTag("shop$i@okaxis", "Shop $i", i.toLong()), emptyList()) } }.awaitAll()
        (1..2_000 step 97).forEach { i ->
            assertThat(t.resolve(Txn(1, 1, 0, inr(1), Direction.OUT, upiId = "SHOP$i@OKAXIS")).categoryId).isEqualTo(i.toLong())
        }
    }
}
