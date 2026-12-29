package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/**
 * The category list Arif chose on 29 Dec 2026 (REQUESTS.md C2-01 to C2-09): 14 new categories, Travel shown as
 * Holiday/Vacation, and Ignore on any transaction.
 */
class CategoryListTest {
    private fun txn(id: Long, merchant: String?, direction: Direction = Direction.OUT, at: Long = id, minor: Long = 100) =
        Txn(id, 1, at, Money(minor, "INR"), direction, merchant)

    /** Stored ids never change: saved choices, budgets and community votes keep their meaning. */
    @Test fun existingIdsAndKeysStayTheSame() {
        val old = mapOf(
            SpendCategory.FOOD to (1L to "food_dining"), SpendCategory.GROCERIES to (2L to "groceries"), SpendCategory.SHOPPING to (3L to "shopping"),
            SpendCategory.TRANSPORT to (4L to "transport"), SpendCategory.BILLS to (5L to "bills"), SpendCategory.ENTERTAINMENT to (6L to "entertainment"),
            SpendCategory.HEALTH to (7L to "health"), SpendCategory.TRAVEL to (8L to "travel"), SpendCategory.OTHER to (9L to "other"),
            SpendCategory.TRANSFER to (10L to "transfer"),
        )
        for ((c, idKey) in old) assertThat(c.id to c.key).isEqualTo(idKey)
    }

    @Test fun theNewCategoriesExistWithUniqueIdsAndKeys() {
        val keys = setOf(
            "income", "housing", "loans_emi", "insurance", "education", "children", "gifts_donations", "taxes_fees",
            "cash_atm", "personal_care", "fitness", "pets", "business", "investment", "ignore",
        )
        assertThat(SpendCategory.entries.map { it.key }).containsAtLeastElementsIn(keys)
        assertThat(SpendCategory.entries.map { it.id }.toSet()).hasSize(SpendCategory.entries.size)
        assertThat(SpendCategory.entries.map { it.key }.toSet()).hasSize(SpendCategory.entries.size)
    }

    @Test fun indiaSpecificExtrasAreNotAddedYet() {
        assertThat(SpendCategory.entries.map { it.key }).containsNoneOf("recharge", "maintenance", "domestic_help", "gold", "sip", "lic", "fuel")
    }

    /** What money out can be filed under: spending categories, then Transfer and Ignore; never Income. */
    @Test fun moneyOutChoices() {
        assertThat(SpendCategory.debitChoices).doesNotContain(SpendCategory.INCOME)
        assertThat(SpendCategory.debitChoices.takeLast(2)).containsExactly(SpendCategory.TRANSFER, SpendCategory.IGNORE).inOrder()
        assertThat(SpendCategory.debitChoices).containsAtLeastElementsIn(SpendCategory.spendingCategories)
    }

    /** Budgets and the spending chart: real spending only. */
    @Test fun spendingCategoriesLeaveOutIncomeTransferAndIgnore() {
        assertThat(SpendCategory.spendingCategories).containsNoneOf(SpendCategory.INCOME, SpendCategory.TRANSFER, SpendCategory.IGNORE)
        assertThat(SpendCategory.spendingCategories).contains(SpendCategory.HOUSING)
        assertThat(SpendCategory.spendingCategories).contains(SpendCategory.INVESTMENT)
    }

    /** Ignore is for one transaction, and it wins over the sender's category. */
    @Test fun ignoreIsForOneTransactionAndWins() {
        val a = txn(1, "AMAZON", at = 10)
        val b = txn(2, "AMAZON", at = 20)
        val c = Categorizer(mapOf("amazon" to SpendCategory.SHOPPING.id, Categorizer.ignoreKey(a) to SpendCategory.IGNORE.id))
        assertThat(c.categoryOf(a)).isEqualTo(SpendCategory.IGNORE)
        assertThat(c.categoryOf(b)).isEqualTo(SpendCategory.SHOPPING)
    }

    @Test fun ignoredMoneyInOrOutIsNeverCounted() {
        val out = txn(1, "AMAZON", minor = 500)
        val inn = txn(2, "REFUND", Direction.IN, minor = 300)
        val kept = txn(3, "UBER", minor = 70)
        val c = Categorizer(mapOf(Categorizer.ignoreKey(out) to SpendCategory.IGNORE.id, Categorizer.ignoreKey(inn) to SpendCategory.IGNORE.id))
        val tagged = listOf(out, inn, kept).map { it.copy(categoryId = c.categoryOf(it).id) }
        assertThat(c.spending(tagged).map { it.id }).containsExactly(3L)
        val s = RecentTransactions.summarize(tagged, TimeRange(0, 1_000), "INR")
        assertThat(s.moneyIn).isEqualTo(Money.zero("INR"))
        assertThat(s.moneyOut).isEqualTo(Money(70, "INR"))
        assertThat(tagged[0].isIgnored).isTrue()
    }

    /** Money in filed as Income is money in, not spending. */
    @Test fun incomeIsMoneyIn() {
        val salary = txn(1, "ACME PAYROLL", Direction.IN, minor = 90_000)
        val c = Categorizer(mapOf("acme payroll" to SpendCategory.INCOME.id))
        val tagged = listOf(salary.copy(categoryId = c.categoryOf(salary).id))
        assertThat(c.spending(tagged)).isEmpty()
        assertThat(RecentTransactions.summarize(tagged, TimeRange(0, 1_000), "INR").moneyIn).isEqualTo(Money(90_000, "INR"))
    }

    /** A wrong Income choice on money out (an old choice for a shop) never makes it vanish from spending. */
    @Test fun incomeChosenForMoneyOutStillCountsAsSpendingUnderOther() {
        val c = Categorizer(mapOf("shop" to SpendCategory.INCOME.id))
        assertThat(c.spending(listOf(txn(1, "shop"))).single().categoryId).isEqualTo(SpendCategory.OTHER.id)
    }

    @Test fun anUnknownStoredIdFallsBackSafely() {
        assertThat(SpendCategory.of(999)).isNull()
        assertThat(Categorizer().categoryOf(txn(1, "COLA STORE").copy(categoryId = 999))).isEqualTo(SpendCategory.OTHER)
    }
}
