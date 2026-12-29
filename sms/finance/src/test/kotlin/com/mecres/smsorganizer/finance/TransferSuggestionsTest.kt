package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import java.util.concurrent.TimeUnit
import org.junit.Test

/**
 * Transfer suggestions (REQUESTS.md T-07, T-08): a payment out of one of the user's accounts and the same amount
 * into another within 3 days, a bank payment that pays a card bill, and a sender the user tagged before. Only ever
 * suggested; nothing here changes a category.
 */
class TransferSuggestionsTest {
    private val day = TimeUnit.DAYS.toMillis(1)
    private val t0 = 1_766_000_000_000L
    private val bank = 1L; private val savings = 2L; private val card = 3L
    private val types = mapOf(bank to AccountType.SAVINGS, savings to AccountType.SAVINGS, card to AccountType.CREDIT)

    private fun txn(id: Long, account: Long, at: Long, amount: Long, dir: Direction, merchant: String? = null, currency: String = "INR", category: Long? = null, owner: Owner = Owner.ME) =
        Txn(id, account, at, Money(amount, currency), dir, merchant, categoryId = category, owner = owner)

    private fun find(vararg t: Txn, choices: Map<String, Long> = emptyMap()) = TransferSuggestions.find(t.toList(), types, choices)

    @Test fun moneyOutOfOneAccountAndIntoAnotherIsSuggestedAsATransfer() {
        val s = find(txn(1, bank, t0, 25_000_00, Direction.OUT), txn(2, savings, t0 + 2 * 60_000, 25_000_00, Direction.IN)).single()
        assertThat(s.reason).isEqualTo(SuggestionReason.OWN_ACCOUNTS)
        assertThat(s.category).isEqualTo(SpendCategory.TRANSFER)
        assertThat(s.txnIds).containsExactly(1L, 2L).inOrder()
    }

    @Test fun theCreditMayComeBeforeTheDebitOrUpToThreeDaysApart() {
        assertThat(find(txn(1, bank, t0 + day, 5_000_00, Direction.OUT), txn(2, savings, t0, 5_000_00, Direction.IN))).hasSize(1)
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 3 * day, 5_000_00, Direction.IN))).hasSize(1)
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 3 * day + 1, 5_000_00, Direction.IN))).isEmpty()
    }

    @Test fun theSameAccountADifferentAmountOrCurrencyIsNoPair() {
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, bank, t0 + 60_000, 5_000_00, Direction.IN))).isEmpty()
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 60_000, 5_000_01, Direction.IN))).isEmpty()
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 60_000, 5_000_00, Direction.IN, currency = "USD"))).isEmpty()
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 60_000, 5_000_00, Direction.OUT))).isEmpty()
    }

    @Test fun aCardThatReceivesTheMoneyIsACardBill() {
        val s = find(txn(1, bank, t0, 12_340_00, Direction.OUT, "BILLDESK"), txn(2, card, t0 + day, 12_340_00, Direction.IN)).single()
        assertThat(s.reason).isEqualTo(SuggestionReason.CARD_BILL)
        assertThat(s.txnIds).containsExactly(1L, 2L).inOrder()
    }

    @Test fun aBankPaymentThatNamesACardBillIsSuggestedOnItsOwn() {
        for (m in listOf("HDFC CREDIT CARD", "CC BILL PAYMENT", "Card payment", "CRED", "cred.club@axisb")) {
            val s = find(txn(1, bank, t0, 9_000_00, Direction.OUT, m)).single()
            assertThat(s.reason).isEqualTo(SuggestionReason.CARD_BILL)
            assertThat(s.txnIds).containsExactly(1L)
        }
        assertThat(find(txn(1, bank, t0, 9_000_00, Direction.OUT, "GIFT CARD SHOP"))).isEmpty()
        assertThat(find(txn(1, bank, t0, 9_000_00, Direction.OUT, "Credited"))).isEmpty()
    }

    @Test fun moneyIntoACardWithNoShopIsACardBillButARefundIsNot() {
        assertThat(find(txn(1, card, t0, 9_000_00, Direction.IN)).single().reason).isEqualTo(SuggestionReason.CARD_BILL)
        assertThat(find(txn(1, card, t0, 900_00, Direction.IN, "AMAZON REFUND"))).isEmpty()
    }

    @Test fun eachPaymentIsInOnePairAndTheNearestWins() {
        val s = find(
            txn(1, bank, t0, 1_000_00, Direction.OUT),
            txn(2, savings, t0 + 2 * day, 1_000_00, Direction.IN),
            txn(3, card, t0 + 60_000, 1_000_00, Direction.IN),
        )
        assertThat(s.single().txnIds).containsExactly(1L, 3L).inOrder()
        val two = find(
            txn(1, bank, t0, 1_000_00, Direction.OUT), txn(2, bank, t0 + day, 1_000_00, Direction.OUT),
            txn(3, savings, t0 + day + 60_000, 1_000_00, Direction.IN), txn(4, savings, t0 + 60_000, 1_000_00, Direction.IN),
        )
        assertThat(two.map { it.txnIds }).containsExactly(listOf(1L, 4L), listOf(2L, 3L))
    }

    @Test fun alreadyTaggedIgnoredOrChosenPaymentsAreLeftAlone() {
        val out = txn(1, bank, t0, 5_000_00, Direction.OUT); val inn = txn(2, savings, t0 + 60_000, 5_000_00, Direction.IN)
        assertThat(find(out.copy(categoryId = SpendCategory.TRANSFER.id), inn)).isEmpty()
        assertThat(find(out, inn.copy(categoryId = SpendCategory.IGNORE.id))).isEmpty()
        assertThat(find(out, inn, choices = mapOf(Categorizer.pickKey(inn) to SpendCategory.INCOME.id))).isEmpty()
        assertThat(find(out, inn, choices = mapOf(Categorizer.ignoreKey(out) to SpendCategory.IGNORE.id))).isEmpty()
    }

    @Test fun notATransferIsNeverAskedAgain() {
        val out = txn(1, bank, t0, 5_000_00, Direction.OUT); val inn = txn(2, savings, t0 + 60_000, 5_000_00, Direction.IN)
        val s = find(out, inn).single()
        val after = find(out, inn, choices = TransferSuggestions.dismissals(s, listOf(out, inn)).associate { it.first to TransferSuggestions.DISMISSED })
        assertThat(after).isEmpty()
    }

    @Test fun keysDoNotDependOnRowIdsSoTheyOutliveARebuild() {
        val a = find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 60_000, 5_000_00, Direction.IN)).single()
        val rebuilt = listOf(txn(71, 9, t0, 5_000_00, Direction.OUT), txn(72, 8, t0 + 60_000, 5_000_00, Direction.IN))
        val b = TransferSuggestions.find(rebuilt, mapOf(9L to AccountType.SAVINGS, 8L to AccountType.SAVINGS), emptyMap()).single()
        assertThat(a.key).isEqualTo(b.key)
    }

    @Test fun aPartnersPaymentsAreNeverPaired() {
        assertThat(find(txn(1, bank, t0, 5_000_00, Direction.OUT), txn(2, savings, t0 + 60_000, 5_000_00, Direction.IN, owner = Owner.PARTNER))).isEmpty()
    }

    @Test fun aSenderTaggedBeforeIsSuggestedNotApplied() {
        val first = txn(1, bank, t0, 10_000_00, Direction.IN, "IB FUNDS TRANSFER")
        val later = txn(2, bank, t0 + 30 * day, 4_000_00, Direction.IN, "IB FUNDS TRANSFER")
        val later2 = txn(3, bank, t0 + 31 * day, 6_000_00, Direction.IN, "IB FUNDS TRANSFER")
        val choices = Categorizer.writesFor(first, SpendCategory.TRANSFER, SpendCategory.OTHER).associate { (k, v) -> k to v!! }
        val c = Categorizer(choices)
        assertThat(c.categoryOf(later)).isNotEqualTo(SpendCategory.TRANSFER)
        val txns = listOf(first, later, later2).map { it.copy(categoryId = c.categoryOf(it).id) }
        val s = TransferSuggestions.find(txns, types, choices).single()
        assertThat(s.reason).isEqualTo(SuggestionReason.SAME_SENDER)
        assertThat(s.category).isEqualTo(SpendCategory.TRANSFER)
        assertThat(s.txnIds).containsExactly(2L, 3L)
    }

    @Test fun incomeFromASenderIsSuggestedOnlyForMoneyIn() {
        val salary = txn(1, bank, t0, 80_000_00, Direction.IN, "ACME PAYROLL")
        val choices = Categorizer.writesFor(salary, SpendCategory.INCOME, SpendCategory.OTHER).associate { (k, v) -> k to v!! }
        val next = txn(2, bank, t0 + 30 * day, 80_000_00, Direction.IN, "ACME PAYROLL")
        val out = txn(3, bank, t0 + 31 * day, 100_00, Direction.OUT, "ACME PAYROLL")
        val s = TransferSuggestions.find(listOf(next, out), types, choices).single()
        assertThat(s.category).isEqualTo(SpendCategory.INCOME)
        assertThat(s.txnIds).containsExactly(2L)
    }

    @Test fun aSpendingChoiceForTheSenderStopsTheSuggestion() {
        val first = txn(1, bank, t0, 500_00, Direction.OUT, "RAHUL")
        val tagged = Categorizer.writesFor(first, SpendCategory.TRANSFER, SpendCategory.OTHER).associate { (k, v) -> k to v }
        val next = txn(2, bank, t0 + 5 * day, 300_00, Direction.OUT, "RAHUL")
        val spent = tagged + Categorizer.writesFor(next, SpendCategory.FOOD, SpendCategory.OTHER).associate { (k, v) -> k to v }
        val third = txn(3, bank, t0 + 9 * day, 200_00, Direction.OUT, "RAHUL")
        val choices = spent.filterValues { it != null }.mapValues { it.value!! }
        assertThat(TransferSuggestions.find(listOf(third), types, choices)).isEmpty()
    }

    @Test fun anOldSenderWideTransferChoiceIsOnlyASuggestionNow() {
        val choices = mapOf("ib funds transfer" to SpendCategory.TRANSFER.id)
        val t = txn(1, bank, t0, 10_000_00, Direction.IN, "IB FUNDS TRANSFER")
        assertThat(Categorizer(choices).categoryOf(t)).isEqualTo(SpendCategory.OTHER)
        val s = TransferSuggestions.find(listOf(t.copy(categoryId = SpendCategory.OTHER.id)), types, choices).single()
        assertThat(s.reason).isEqualTo(SuggestionReason.SAME_SENDER)
    }

    @Test fun manySameAmountsStayFast() {
        // 30,000 payments, a third of them the same amount within days of each other.
        val txns = (0 until 30_000).map { i ->
            txn(i.toLong(), (i % 3 + 1).toLong(), t0 + i * 600_000L, if (i % 3 == 0) 100_00 else (i * 7L), if (i % 2 == 0) Direction.OUT else Direction.IN)
        }
        val start = System.nanoTime()
        val s = TransferSuggestions.find(txns, types, emptyMap())
        val ms = (System.nanoTime() - start) / 1_000_000
        assertThat(ms).isLessThan(2_000)
        assertThat(s.flatMap { it.txnIds }.toSet()).hasSize(s.sumOf { it.txnIds.size })
    }

    @Test fun nothingIsSuggestedForNoPayments() = assertThat(find()).isEmpty()
}
