package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

class CategoriesTest {
    private fun txn(merchant: String?, direction: Direction = Direction.OUT, category: Long? = null, upi: String? = null) =
        Txn(1, 1, 0, Money(100, "INR"), direction, merchant, upiId = upi, categoryId = category)

    @Test fun knownNamesMatchWholeWordsOnly() {
        val c = Categorizer()
        assertThat(c.categoryOf(txn("SWIGGY BANGALORE"))).isEqualTo(SpendCategory.FOOD)
        assertThat(c.categoryOf(txn(null, upi = "uber@axis"))).isEqualTo(SpendCategory.TRANSPORT)
        assertThat(c.categoryOf(txn("COLA STORE"))).isEqualTo(SpendCategory.OTHER)
        assertThat(c.categoryOf(txn(null))).isEqualTo(SpendCategory.OTHER)
    }

    // Found in the merge review: rent and insurance were still filed under Bills after PR 10 added their own categories.
    @Test fun rentAndInsuranceGoToTheirOwnCategories() {
        val c = Categorizer()
        assertThat(c.categoryOf(txn("NOBROKER RENT"))).isEqualTo(SpendCategory.HOUSING)
        assertThat(c.categoryOf(txn("LIC OF INDIA"))).isEqualTo(SpendCategory.INSURANCE)
        assertThat(c.categoryOf(txn("STAR HEALTH INSURANCE"))).isEqualTo(SpendCategory.INSURANCE)
        assertThat(c.categoryOf(txn("PUBLIC PARKING"))).isEqualTo(SpendCategory.TRANSPORT)
        assertThat(c.categoryOf(txn("AIRTEL"))).isEqualTo(SpendCategory.BILLS)
    }

    @Test fun theUsersChoiceWins() {
        val c = Categorizer(mapOf("swiggy bangalore" to SpendCategory.GROCERIES.id))
        assertThat(c.categoryOf(txn("  Swiggy   Bangalore "))).isEqualTo(SpendCategory.GROCERIES)
        assertThat(c.categoryOf(txn(null, category = SpendCategory.HEALTH.id))).isEqualTo(SpendCategory.HEALTH)
        assertThat(c.categoryOf(txn("uber", category = 999))).isEqualTo(SpendCategory.TRANSPORT)
    }

    @Test fun transfersAndMoneyInAreNotSpending() {
        val self = txn("self")
        val c = Categorizer(mapOf(Categorizer.pickKey(self) to SpendCategory.TRANSFER.id))
        val spent = c.spending(listOf(self, txn("uber", Direction.IN), txn("uber")))
        assertThat(spent.map { it.categoryId }).containsExactly(SpendCategory.TRANSPORT.id)
    }
}
