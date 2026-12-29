package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test
import kotlin.random.Random

/**
 * Arif's request (29 Dec 2026): sort transaction lists by amount (low to high, high to low) or by date (newest first,
 * oldest first). Written before [TxnSort].
 */
class TxnSortTest {
    private fun txn(id: Long, at: Long, minor: Long, currency: String = "INR", dir: Direction = Direction.OUT) =
        Txn(id = id, accountId = 1, postedAtMillis = at, money = Money(minor, currency), direction = dir)

    private fun ids(list: List<Txn>) = list.map { it.id }

    private val list = listOf(
        txn(1, 1_000, 50_000),
        txn(2, 4_000, 500_000, dir = Direction.IN),
        txn(3, 3_000, 20_000),
        txn(4, 2_000, 99_900),
    )

    @Test fun thereAreExactlyFourOrdersAndNewestFirstIsTheDefault() {
        assertThat(TxnOrder.entries).containsExactly(TxnOrder.DATE_NEWEST, TxnOrder.DATE_OLDEST, TxnOrder.AMOUNT_LOW_HIGH, TxnOrder.AMOUNT_HIGH_LOW).inOrder()
        assertThat(TxnOrder.DEFAULT).isEqualTo(TxnOrder.DATE_NEWEST)
    }

    @Test fun dateNewestFirst() = assertThat(ids(TxnSort.sort(list, TxnOrder.DATE_NEWEST))).containsExactly(2L, 3L, 4L, 1L).inOrder()

    @Test fun dateOldestFirst() = assertThat(ids(TxnSort.sort(list, TxnOrder.DATE_OLDEST))).containsExactly(1L, 4L, 3L, 2L).inOrder()

    @Test fun amountLowToHigh() = assertThat(ids(TxnSort.sort(list, TxnOrder.AMOUNT_LOW_HIGH))).containsExactly(3L, 1L, 4L, 2L).inOrder()

    @Test fun amountHighToLow() = assertThat(ids(TxnSort.sort(list, TxnOrder.AMOUNT_HIGH_LOW))).containsExactly(2L, 4L, 1L, 3L).inOrder()

    @Test fun emptyAndSingleLists() {
        for (o in TxnOrder.entries) {
            assertThat(TxnSort.sort(emptyList(), o)).isEmpty()
            assertThat(ids(TxnSort.sort(listOf(txn(7, 1, 1)), o))).containsExactly(7L)
        }
    }

    @Test fun equalAmountsFallBackToNewestFirstThenId() {
        val same = listOf(txn(1, 1_000, 500), txn(2, 3_000, 500), txn(3, 2_000, 500), txn(4, 3_000, 500))
        // Same amount: newest first; same amount and same time: the later id (recorded later) first.
        assertThat(ids(TxnSort.sort(same, TxnOrder.AMOUNT_LOW_HIGH))).containsExactly(4L, 2L, 3L, 1L).inOrder()
        assertThat(ids(TxnSort.sort(same, TxnOrder.AMOUNT_HIGH_LOW))).containsExactly(4L, 2L, 3L, 1L).inOrder()
    }

    @Test fun sameTimestampIsDecidedById() {
        val same = listOf(txn(5, 1_000, 10), txn(2, 1_000, 30), txn(9, 1_000, 20))
        assertThat(ids(TxnSort.sort(same, TxnOrder.DATE_NEWEST))).containsExactly(9L, 5L, 2L).inOrder()
        assertThat(ids(TxnSort.sort(same, TxnOrder.DATE_OLDEST))).containsExactly(2L, 5L, 9L).inOrder()
    }

    @Test fun creditsAndDebitsAreSortedBySizeTogether() {
        val mixed = listOf(txn(1, 1, 900), txn(2, 2, 500, dir = Direction.IN), txn(3, 3, 100), txn(4, 4, 700, dir = Direction.IN))
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_LOW_HIGH))).containsExactly(3L, 2L, 4L, 1L).inOrder()
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_HIGH_LOW))).containsExactly(1L, 4L, 2L, 3L).inOrder()
    }

    @Test fun amountsInDifferentCurrenciesAreNeverComparedWithEachOther() {
        // 1,000 JPY (no decimals) must not land between rupee amounts as if it were 10.00.
        val mixed = listOf(
            txn(1, 1, 50_000, "INR"), txn(2, 2, 1_000, "JPY"), txn(3, 3, 20_000, "INR"),
            txn(4, 4, 99, "USD"), txn(5, 5, 300, "JPY"), txn(6, 6, 10_000, "USD"),
        )
        // The phone's currency first, the rest by currency code.
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_LOW_HIGH, firstCurrency = "USD"))).containsExactly(4L, 6L, 3L, 1L, 5L, 2L).inOrder()
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_HIGH_LOW, firstCurrency = "USD"))).containsExactly(6L, 4L, 1L, 3L, 2L, 5L).inOrder()
        // No preferred currency: by currency code only.
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_LOW_HIGH))).containsExactly(3L, 1L, 5L, 2L, 4L, 6L).inOrder()
        // A preferred currency with no transactions changes nothing.
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.AMOUNT_LOW_HIGH, firstCurrency = "EUR"))).containsExactly(3L, 1L, 5L, 2L, 4L, 6L).inOrder()
    }

    @Test fun dateOrdersMixCurrenciesByTimeAlone() {
        val mixed = listOf(txn(1, 3, 5, "INR"), txn(2, 1, 5, "JPY"), txn(3, 2, 5, "USD"))
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.DATE_NEWEST, firstCurrency = "USD"))).containsExactly(1L, 3L, 2L).inOrder()
        assertThat(ids(TxnSort.sort(mixed, TxnOrder.DATE_OLDEST, firstCurrency = "USD"))).containsExactly(2L, 3L, 1L).inOrder()
    }

    @Test fun extremeAmountsDoNotOverflow() {
        val extreme = listOf(txn(1, 1, Long.MAX_VALUE), txn(2, 2, 0), txn(3, 3, Long.MIN_VALUE), txn(4, 4, -5))
        // Sizes: 1 and 3 are both the largest possible; 2 is zero; 4 is 5.
        assertThat(ids(TxnSort.sort(extreme, TxnOrder.AMOUNT_LOW_HIGH))).containsExactly(2L, 4L, 3L, 1L).inOrder()
        assertThat(ids(TxnSort.sort(extreme, TxnOrder.AMOUNT_HIGH_LOW))).containsExactly(3L, 1L, 4L, 2L).inOrder()
    }

    @Test fun theInputIsNotChangedAndTheResultDoesNotDependOnInputOrder() {
        val rnd = Random(29)
        val base = (1L..300L).map { txn(it, rnd.nextLong(0, 50), rnd.nextLong(0, 20) * 100, listOf("INR", "USD", "JPY")[rnd.nextInt(3)]) }
        val copy = base.toList()
        for (o in TxnOrder.entries) {
            val expected = TxnSort.sort(base, o, "INR")
            repeat(5) { assertThat(TxnSort.sort(base.shuffled(rnd), o, "INR")).isEqualTo(expected) }
            assertThat(expected).hasSize(base.size)
            assertThat(expected.toSet()).isEqualTo(base.toSet())
        }
        assertThat(base).isEqualTo(copy)
    }

    @Test fun aVeryLargeListSortsQuickly() {
        val rnd = Random(7)
        val big = (1L..200_000L).map { txn(it, rnd.nextLong(0, 1_000_000_000), rnd.nextLong(0, 10_000_000), if (it % 10 == 0L) "USD" else "INR") }
        for (o in TxnOrder.entries) {
            val start = System.nanoTime()
            val sorted = TxnSort.sort(big, o, "INR")
            val ms = (System.nanoTime() - start) / 1_000_000
            assertThat(sorted).hasSize(big.size)
            // Generous so a slow CI machine passes; an O(n^2) sort would take minutes.
            assertThat(ms).isLessThan(3_000L)
        }
        val high = TxnSort.sort(big, TxnOrder.AMOUNT_HIGH_LOW, "INR")
        val inr = high.takeWhile { it.money.currency == "INR" }
        assertThat(inr.zipWithNext().all { (a, b) -> a.money.amountMinor >= b.money.amountMinor }).isTrue()
        assertThat(high.drop(inr.size).all { it.money.currency == "USD" }).isTrue()
    }

    @Test fun storedNamesReadBackAndUnknownOnesMeanTheDefault() {
        for (o in TxnOrder.entries) assertThat(TxnOrder.fromName(o.name)).isEqualTo(o)
        for (bad in listOf(null, "", "date_newest", "AMOUNT", "DROP TABLE")) assertThat(TxnOrder.fromName(bad)).isEqualTo(TxnOrder.DEFAULT)
    }
}
