package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.core.common.Money
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

/**
 * Owner bug, 2026-12-29: changing one payment's category must change every payment to the same vendor at once, past and
 * future, even when the bank writes the vendor's name a little differently each time.
 */
class VendorChoiceTest {
    private var nextId = 1L
    private fun txn(merchant: String?, upi: String? = null, at: Long = nextId * 1000, amount: Long = 25_000, direction: Direction = Direction.OUT) =
        Txn(nextId++, 1, at, Money(amount, "INR"), direction, merchant, upiId = upi)

    /** What the database would hold after [changes], in write order (the row id order). */
    private class Store {
        val rows = mutableListOf<StoredChoice>()
        private var id = 0L
        fun current(keys: Collection<String>) = rows.filter { it.key in keys }
        fun apply(change: ChoiceChange) {
            rows.removeAll { it.key in change.delete || change.put.any { p -> p.key == it.key } }
            change.put.forEach { rows += it.copy(id = ++id) }
        }
        fun undo(undo: ChoiceUndo): Boolean {
            if (!VendorChoice.canUndo(undo, current(undo.expected.keys))) return false
            rows.removeAll { it.key in undo.expected.keys }
            undo.restore.forEach { rows += it }
            rows.sortBy { it.id }
            return true
        }
        fun categorizer() = Categorizer(rows.mapNotNull { r -> r.categoryId?.let { r.key to it } }.toMap())
        fun choose(t: Txn, c: SpendCategory): ChoiceChange =
            VendorChoice.plan(t, c, current(VendorChoice.keysTouched(t))).also(::apply)
    }

    @Test fun oneChangeRecategorisesEveryPastAndFuturePaymentToThatVendor() {
        val store = Store()
        val past = listOf(txn("BLOCK A GROCERY"), txn("BLOCK A GROCERY"), txn("Block A Grocery"))
        store.choose(past[0], SpendCategory.GROCERIES)
        val c = store.categorizer()
        past.forEach { assertThat(c.categoryOf(it)).isEqualTo(SpendCategory.GROCERIES) }
        // A text that arrives later inherits it with nothing else to do.
        assertThat(c.categoryOf(txn("block a  grocery"))).isEqualTo(SpendCategory.GROCERIES)
    }

    @Test fun theSameBrandWrittenDifferentlyIsOneVendor() {
        val store = Store()
        store.choose(txn("Amazon Pa"), SpendCategory.HEALTH)
        val c = store.categorizer()
        for (name in listOf("AMAZON", "Amazon", "Amazon In", "Amazon Pay Transaction", "AMAZON PAY INDIA PRIVA", "amazon.in")) {
            assertWithMessage(name).that(c.categoryOf(txn(name))).isEqualTo(SpendCategory.HEALTH)
        }
        store.choose(txn("SWIGGY FOOD"), SpendCategory.GROCERIES)
        val d = store.categorizer()
        for (name in listOf("Swiggy", "SWIGGY INDIA", "SWIGGY*ORDER 12345", "Swiggy Limited")) {
            assertWithMessage(name).that(d.categoryOf(txn(name))).isEqualTo(SpendCategory.GROCERIES)
        }
    }

    @Test fun orderNumbersCitiesLegalSuffixesAndCutOffNamesStillMatch() {
        val store = Store()
        store.choose(txn("CITY CAFE #10234"), SpendCategory.ENTERTAINMENT)
        store.choose(txn("Carnatic Cafe Gurgaon In"), SpendCategory.TRAVEL)
        store.choose(txn("NEXTBILLION TECHNOLOGY PRIVATE LIMI"), SpendCategory.BILLS)
        store.choose(txn("SAMPLE CAFE HOU"), SpendCategory.HEALTH)
        val c = store.categorizer()
        assertThat(c.categoryOf(txn("City Cafe"))).isEqualTo(SpendCategory.ENTERTAINMENT)
        assertThat(c.categoryOf(txn("CITY CAFE 778812"))).isEqualTo(SpendCategory.ENTERTAINMENT)
        assertThat(c.categoryOf(txn("CARNATIC CAFE"))).isEqualTo(SpendCategory.TRAVEL)
        assertThat(c.categoryOf(txn("Carnatic Cafe Bengaluru"))).isEqualTo(SpendCategory.TRAVEL)
        assertThat(c.categoryOf(txn("Nextbillion Technology Pvt Ltd"))).isEqualTo(SpendCategory.BILLS)
        // The bank cut the name short in one text and not the other: both directions.
        assertThat(c.categoryOf(txn("SAMPLE CAFE HOUSE"))).isEqualTo(SpendCategory.HEALTH)
        store.choose(txn("SAMPLE CAFE HOUSE"), SpendCategory.FOOD)
        assertThat(store.categorizer().categoryOf(txn("SAMPLE CAFE HOU"))).isEqualTo(SpendCategory.FOOD)
    }

    @Test fun aUpiIdAndTheNameBesideItAreOneVendor() {
        val store = Store()
        store.choose(txn("CHAI WALA", upi = "ChaiWala.99@OKAXIS"), SpendCategory.FOOD)
        val c = store.categorizer()
        assertThat(c.categoryOf(txn(null, upi = "chaiwala.99@okaxis"))).isEqualTo(SpendCategory.FOOD)
        assertThat(c.categoryOf(txn("Chai Wala"))).isEqualTo(SpendCategory.FOOD)
        // A UPI ID the bank wrote in the name field is still a UPI ID.
        assertThat(c.categoryOf(txn("chaiwala.99@okaxis"))).isEqualTo(SpendCategory.FOOD)
        // Choosing on a UPI-only payment reaches later payments that name it too.
        store.choose(txn(null, upi = "metro.card@ybl"), SpendCategory.TRANSPORT)
        assertThat(store.categorizer().categoryOf(txn("Metro Card", upi = "metro.card@ybl"))).isEqualTo(SpendCategory.TRANSPORT)
    }

    @Test fun otherVendorsAreLeftAlone() {
        val store = Store()
        store.choose(txn("Uber"), SpendCategory.TRAVEL)
        store.choose(txn("JOHN DOE"), SpendCategory.BILLS)
        store.choose(txn("Sharma Pharmacy"), SpendCategory.TRAVEL)
        val c = store.categorizer()
        assertThat(c.categoryOf(txn("UBER EATS"))).isEqualTo(SpendCategory.FOOD)
        assertThat(c.categoryOf(txn("JOHN SMITH"))).isEqualTo(SpendCategory.OTHER)
        assertThat(c.categoryOf(txn("Sharma Electronics"))).isEqualTo(SpendCategory.OTHER)
        assertThat(c.categoryOf(txn("SHARMA PHARMACY PVT LTD"))).isEqualTo(SpendCategory.TRAVEL)
        assertThat(c.categoryOf(txn("Swiggy"))).isEqualTo(SpendCategory.FOOD)
        assertThat(c.categoryOf(txn(null, upi = "someone@okicici"))).isEqualTo(SpendCategory.OTHER)
        // Short names are never matched as cut-off versions of longer ones.
        store.choose(txn("JSK"), SpendCategory.HEALTH)
        val d = store.categorizer()
        assertThat(d.categoryOf(txn("JSK FUEL STATION"))).isEqualTo(SpendCategory.TRANSPORT)
        assertThat(d.categoryOf(txn("JSKX TRADERS"))).isEqualTo(SpendCategory.OTHER)
    }

    @Test fun paymentsThatNameNobodyAreChangedOneAtATime() {
        val store = Store()
        val a = txn("UPI Payment")
        val b = txn("UPI Payment")
        val nameless = txn(null)
        store.choose(a, SpendCategory.HEALTH)
        store.choose(nameless, SpendCategory.BILLS)
        val c = store.categorizer()
        assertThat(c.categoryOf(a)).isEqualTo(SpendCategory.HEALTH)
        assertThat(c.categoryOf(b)).isEqualTo(SpendCategory.OTHER)
        assertThat(c.categoryOf(nameless)).isEqualTo(SpendCategory.BILLS)
        assertThat(c.categoryOf(txn(null))).isEqualTo(SpendCategory.OTHER)
    }

    @Test fun aChoiceForOnePaymentStaysWhenTheVendorChanges() {
        val store = Store()
        val special = txn("ACME TRADERS")
        // A choice remembered for that one payment (as a payment that names nobody gets).
        store.rows += StoredChoice(100, Categorizer.paymentKey(special), "x", SpendCategory.HEALTH.id)
        store.choose(txn("ACME TRADERS"), SpendCategory.SHOPPING)
        val c = store.categorizer()
        assertThat(c.categoryOf(special)).isEqualTo(SpendCategory.HEALTH)
        assertThat(c.categoryOf(txn("Acme Traders"))).isEqualTo(SpendCategory.SHOPPING)
        // Picking again on that very payment means it should follow the vendor from now on.
        store.choose(special, SpendCategory.BILLS)
        val d = store.categorizer()
        assertThat(d.categoryOf(special)).isEqualTo(SpendCategory.BILLS)
        assertThat(d.categoryOf(txn("ACME TRADERS"))).isEqualTo(SpendCategory.BILLS)
    }

    @Test fun changingAgainAndUndoingRestoreTheEarlierChoiceExactly() {
        val store = Store()
        val t = txn("GAME ON", upi = "gameon@ybl")
        val first = store.choose(t, SpendCategory.ENTERTAINMENT)
        val snapshot = store.rows.toList()
        val second = store.choose(t, SpendCategory.SHOPPING)
        assertThat(store.categorizer().categoryOf(txn("Game On"))).isEqualTo(SpendCategory.SHOPPING)
        assertThat(store.undo(second.undo)).isTrue()
        assertThat(store.rows).isEqualTo(snapshot)
        assertThat(store.categorizer().categoryOf(txn("Game On"))).isEqualTo(SpendCategory.ENTERTAINMENT)
        assertThat(store.undo(first.undo)).isTrue()
        assertThat(store.rows).isEmpty()
        assertThat(store.categorizer().categoryOf(txn("Game On"))).isEqualTo(SpendCategory.OTHER)
    }

    @Test fun anOldUndoDoesNotWipeANewerChoice() {
        val store = Store()
        val t = txn("GAME ON")
        val first = store.choose(t, SpendCategory.ENTERTAINMENT)
        store.choose(t, SpendCategory.SHOPPING)
        assertThat(store.undo(first.undo)).isFalse()
        assertThat(store.categorizer().categoryOf(t)).isEqualTo(SpendCategory.SHOPPING)
    }

    @Test fun choicesSavedByEarlierVersionsStillWorkAndTheNewestWins() {
        // Keys as the app wrote them before this fix: the bank's text, lower-cased.
        val old = linkedMapOf("swiggy bangalore" to SpendCategory.GROCERIES.id, "rahul@okaxis" to SpendCategory.BILLS.id, "upi payment" to SpendCategory.HEALTH.id)
        val c = Categorizer(old)
        assertThat(c.categoryOf(txn("Swiggy Bangalore"))).isEqualTo(SpendCategory.GROCERIES)
        assertThat(c.categoryOf(txn("SWIGGY"))).isEqualTo(SpendCategory.GROCERIES)
        assertThat(c.categoryOf(txn(null, upi = "RAHUL@okaxis"))).isEqualTo(SpendCategory.BILLS)
        assertThat(c.categoryOf(txn("UPI Payment"))).isEqualTo(SpendCategory.HEALTH)
        val newer = Categorizer(old + ("swiggy food" to SpendCategory.FOOD.id))
        assertThat(newer.categoryOf(txn("Swiggy Bangalore"))).isEqualTo(SpendCategory.FOOD)
    }

    @Test fun transferIsForThatOnePaymentAndOnlySuggestedForTheVendor() {
        // Arif, 29 Dec 2026: one person can send both transfers and real money, so Transfer never covers a vendor.
        val store = Store()
        val tagged = txn("MY SAVINGS POT")
        val change = store.choose(tagged, SpendCategory.TRANSFER)
        assertThat(change.vendorWide).isFalse()
        val c = store.categorizer()
        val later = txn("My Savings Pot")
        val spent = c.spending(listOf(tagged, later, txn("Corner Store")))
        assertThat(spent.map { it.merchantRaw }).containsExactly("My Savings Pot", "Corner Store")
        assertThat(c.hintOf(later)).isEqualTo(SpendCategory.TRANSFER)
        // A spending choice for the vendor afterwards ends the suggestion and leaves the tagged payment a transfer.
        store.choose(later, SpendCategory.SHOPPING)
        val d = store.categorizer()
        assertThat(d.hintOf(txn("MY SAVINGS POT"))).isNull()
        assertThat(d.categoryOf(tagged)).isEqualTo(SpendCategory.TRANSFER)
        assertThat(d.categoryOf(txn("MY SAVINGS POT"))).isEqualTo(SpendCategory.SHOPPING)
    }

    @Test fun ignoreAndItsUndoTouchOnlyThatPayment() {
        val store = Store()
        val a = txn("GAME ON"); val b = txn("GAME ON")
        store.choose(a, SpendCategory.ENTERTAINMENT)
        val ignore = store.choose(b, SpendCategory.IGNORE)
        var c = store.categorizer()
        assertThat(c.categoryOf(b)).isEqualTo(SpendCategory.IGNORE)
        assertThat(c.categoryOf(a)).isEqualTo(SpendCategory.ENTERTAINMENT)
        assertThat(store.undo(ignore.undo)).isTrue()
        c = store.categorizer()
        assertThat(c.categoryOf(b)).isEqualTo(SpendCategory.ENTERTAINMENT)
    }

    @Test fun storedRowsForOtherThingsAreNeverReadAsVendors() {
        // A "No" to a suggestion and per-payment rows must not turn into vendor names ("n:dismiss pair ...").
        val t = txn("DISMISS PAIR PICK OUT")
        val c = Categorizer(mapOf("dismiss:pair:pick:OUT|x|txn:1|2|INR" to 0L, "hint:OUT|n:other" to SpendCategory.TRANSFER.id))
        assertThat(c.userChoice(t)).isNull()
        assertThat(c.categoryOf(t)).isEqualTo(SpendCategory.OTHER)
    }

    @Test fun hostileOrHugeNamesAreHandledQuickly() {
        val store = Store()
        val huge = "A".repeat(100_000) + " " + "(".repeat(5_000) + "*".repeat(5_000)
        store.choose(txn(huge), SpendCategory.SHOPPING)
        val c = store.categorizer()
        val start = System.nanoTime()
        assertThat(c.categoryOf(txn(huge))).isEqualTo(SpendCategory.SHOPPING)
        assertThat(c.categoryOf(txn("\u0000\u202E\uFEFF"))).isEqualTo(SpendCategory.OTHER)
        assertThat(c.categoryOf(txn("   "))).isEqualTo(SpendCategory.OTHER)
        assertThat(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)).isLessThan(1_000)
        assertThat(VendorKey.name(huge)!!.length).isAtMost(VendorKey.MAX_LENGTH + 2)
    }

    @Test fun aFloodOfDistinctNamesKeepsGivingTheSameKeys() {
        val first = VendorKey.name("Carnatic Cafe Gurgaon In")
        repeat(10_000) { VendorKey.name("SHOP NUMBER ${it.toString().map { d -> 'a' + (d - '0') }.joinToString("")}") }
        assertThat(VendorKey.name("Carnatic Cafe Gurgaon In")).isEqualTo(first)
        assertThat(first).isEqualTo("n:carnatic cafe")
        assertThat(VendorKey.name("UPI Payment")).isNull()
        assertThat(VendorKey.name("UPI Payment")).isNull()
    }

    @Test fun aLargeHistoryIsRecategorisedFast() {
        val vendors = (1..2_000).map { "VENDOR NUMBER ${it.toString().map { d -> 'a' + (d - '0') }.joinToString("")} STORES" }
        val choices = vendors.associate { "n:" + VendorKey.name(it)!!.removePrefix("n:") to SpendCategory.SHOPPING.id }
        val txns = (0 until 50_000).map { i -> txn(vendors[i % vendors.size] + " #${100000 + i}") }
        val start = System.nanoTime()
        val c = Categorizer(choices)
        val spent = c.spending(txns)
        val ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        assertThat(spent).hasSize(50_000)
        assertThat(spent.all { it.categoryId == SpendCategory.SHOPPING.id }).isTrue()
        assertThat(ms).isLessThan(3_000)
    }

    @Test fun oneCategorizerIsSafeToShareBetweenThreads() {
        val store = Store()
        store.choose(txn("ZOMATO MEDIA PRI"), SpendCategory.GROCERIES)
        val c = store.categorizer()
        val names = listOf("Zomato", "ZOMATO MEDIA PRIVATE LIMITED", "zomato*order 9", "Uber", "Corner Store")
        val shown = names.map { txn(it) }
        val expected = shown.map { c.categoryOf(it) }
        val pool = Executors.newFixedThreadPool(8)
        val go = CountDownLatch(1)
        try {
            val jobs = (1..64).map { pool.submit(Callable { go.await(); (1..500).all { shown.map { t -> c.categoryOf(t) } == expected } }) }
            go.countDown()
            assertThat(jobs.all { it.get(30, TimeUnit.SECONDS) }).isTrue()
        } finally {
            pool.shutdownNow()
        }
        assertThat(expected.take(3).distinct()).containsExactly(SpendCategory.GROCERIES)
    }
}
