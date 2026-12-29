package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/**
 * A transaction tagged Transfer (money between the user's own accounts, or a card bill paid) is neither money in nor
 * money out, and never spending (Arif, 29 Dec 2026; REQUESTS.md T-01 to T-06).
 */
class TransferTest {
    private val range = TimeRange(0, 1_000_000)
    private val t = SpendCategory.TRANSFER.id
    private val txns = listOf(
        Txn(1, 1, 10, Money(5_000, "INR"), Direction.IN, "SALARY"),
        Txn(2, 1, 20, Money(10_000, "INR"), Direction.IN, "IB FUNDS TRANSFER", categoryId = t),
        Txn(3, 2, 30, Money(10_000, "INR"), Direction.OUT, "TO OWN ACCOUNT", categoryId = t),
        Txn(4, 3, 40, Money(950, "INR"), Direction.OUT, "SHOP", categoryId = SpendCategory.SHOPPING.id),
        Txn(5, 3, 50, Money(20_000, "INR"), Direction.OUT, "CARD BILL PAID", categoryId = t),
    )

    @Test fun transfersAreLeftOutOfMoneyInAndMoneyOut() {
        val s = RecentTransactions.summarize(txns, range, "INR")
        assertThat(s.moneyIn).isEqualTo(Money(5_000, "INR"))
        assertThat(s.moneyOut).isEqualTo(Money(950, "INR"))
    }

    @Test fun transfersStillShowInTheList() {
        val s = RecentTransactions.summarize(txns, range, "INR")
        assertThat(s.items.map { it.id }).containsExactly(5L, 4L, 3L, 2L, 1L).inOrder()
        assertThat(s.count).isEqualTo(5)
    }

    @Test fun onlyTransfersMeansZeroInAndOut() {
        val s = RecentTransactions.summarize(txns.filter { it.categoryId == t }, range, "INR")
        assertThat(s.moneyIn).isEqualTo(Money.zero("INR"))
        assertThat(s.moneyOut).isEqualTo(Money.zero("INR"))
    }

    // Changed 29 Dec 2026 (Arif): a Transfer is for one payment; the sender only suggests it next time
    // (TransferSuggestionsTest), because one person can send both transfers and real income.
    @Test fun aTransferIsForThatOnePaymentNotTheWholeSender() {
        val credit = txns[1].copy(categoryId = null)
        val c = Categorizer(Categorizer.writesFor(credit, SpendCategory.TRANSFER, SpendCategory.OTHER).filter { it.second != null }.associate { it.first to it.second!! })
        assertThat(c.categoryOf(credit)).isEqualTo(SpendCategory.TRANSFER)
        assertThat(c.categoryOf(credit.copy(id = 9, postedAtMillis = credit.postedAtMillis + 86_400_000))).isNotEqualTo(SpendCategory.TRANSFER)
    }

    @Test fun transfersAreNeverSpendingButCardPurchasesAre() {
        val c = Categorizer()
        assertThat(c.spending(txns).map { it.id }).containsExactly(4L)
    }

    @Test fun isTransferHelper() {
        assertThat(txns[1].isTransfer).isTrue()
        assertThat(txns[0].isTransfer).isFalse()
    }
}
