package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

class OverviewTest {
    private val savings = Account(1, "HDFC Bank", AccountType.SAVINGS, "1234", "INR", "IN")
    private val checking = Account(2, "ICICI Bank", AccountType.CHECKING, "7788", "INR", "IN")
    private val card = Account(3, "Axis Bank", AccountType.CREDIT, "9012", "INR", "IN")
    private val pf = Account(4, "EPFO", AccountType.PF, null, "INR", "IN", manual = false)
    private val k401 = Account(5, "Fidelity", AccountType.RETIREMENT_401K, null, "USD", "US", manual = true)
    private val usChecking = Account(6, "Chase", AccountType.CHECKING, "7712", "USD", "US")

    private fun snap(acct: Long, at: Long, avail: Long? = null, limit: Long? = null, cur: String = "INR") =
        BalanceSnapshot(acct, at, avail?.let { Money(it, cur) }, limit?.let { Money(it, cur) })

    private val accounts = listOf(savings, checking, card, pf, k401, usChecking)
    private val snaps = listOf(
        snap(1, 10, avail = 1_000_000), snap(1, 20, avail = 1_845_025), // latest wins
        snap(2, 15, avail = 6_241_050),
        snap(3, 5, limit = 10_000_000), snap(3, 25, limit = 11_230_000),
        snap(4, 30, avail = 34_567_800),
        snap(5, 30, avail = 5_000_000, cur = "USD"),
        snap(6, 30, avail = 120_455, cur = "USD"),
    )

    @Test fun totalBankBalanceUsesLatestCheckingAndSavingsPerCurrency() {
        val o = FinanceOverview.compute(accounts, snaps)
        assertThat(o.totalBankBalance).containsExactly("INR", Money(1_845_025 + 6_241_050, "INR"), "USD", Money(120_455, "USD"))
    }

    @Test fun totalRemainingCreditUsesLatestCardLimit() {
        val o = FinanceOverview.compute(accounts, snaps)
        assertThat(o.totalRemainingCredit).containsExactly("INR", Money(11_230_000, "INR"))
    }

    @Test fun retirementIsSeparateFromBankBalance() {
        val o = FinanceOverview.compute(accounts, snaps)
        assertThat(o.totalRetirement).containsExactly("INR", Money(34_567_800, "INR"), "USD", Money(5_000_000, "USD"))
    }

    @Test fun oneRowPerAccountWithAlternatingBands() {
        val o = FinanceOverview.compute(accounts, snaps)
        assertThat(o.rows.map { it.account.id }).containsExactly(1L, 2L, 3L, 6L, 4L, 5L).inOrder()
        assertThat(o.rows.map { it.band }).containsExactly(0, 1, 0, 1, 0, 1).inOrder()
    }

    @Test fun accountsWithoutSnapshotsStillShow() {
        val o = FinanceOverview.compute(listOf(savings), emptyList())
        assertThat(o.rows.single().latest).isNull()
        assertThat(o.totalBankBalance).isEmpty()
    }

    @Test fun retirementTypesCoverTheFourCountries() {
        assertThat(AccountType.entries.filter { it.isRetirement }).containsExactly(
            AccountType.RETIREMENT_401K, AccountType.PF, AccountType.GRATUITY, AccountType.UK_PENSION, AccountType.CA_RRSP,
        )
    }
}
