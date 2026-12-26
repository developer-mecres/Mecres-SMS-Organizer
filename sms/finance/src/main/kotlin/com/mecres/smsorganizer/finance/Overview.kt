package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money

data class AccountRow(val account: Account, val latest: BalanceSnapshot?, val band: Int)

data class Overview(
    val totalBankBalance: Map<String, Money>,
    val totalRemainingCredit: Map<String, Money>,
    val totalRetirement: Map<String, Money>,
    val rows: List<AccountRow>,
)

/** Finance Overview (handoff 9): totals per currency; one row per account in alternating bands, no grid lines. */
object FinanceOverview {
    fun compute(accounts: List<Account>, snapshots: List<BalanceSnapshot>): Overview {
        val latest = snapshots.groupBy { it.accountId }.mapValues { (_, s) -> s.maxBy { it.asOfMillis } }
        fun total(filter: (Account) -> Boolean, pick: (BalanceSnapshot) -> Money?): Map<String, Money> =
            accounts.filter(filter).mapNotNull { a -> latest[a.id]?.let(pick) }
                .groupBy { it.currency }.mapValues { (c, list) -> list.fold(Money.zero(c)) { x, y -> x + y } }
        // A bank named without digits or a balance is the same bank as its numbered accounts, not one more account.
        val numbered = accounts.filter { it.last4 != null }.map { it.institution }.toSet()
        val listed = accounts.filter { it.last4 != null || it.institution !in numbered || latest[it.id] != null }
        val ordered = listed.filter { !it.type.isRetirement } + listed.filter { it.type.isRetirement }
        return Overview(
            totalBankBalance = total({ it.type.isBank }) { it.available },
            totalRemainingCredit = total({ it.type.isCredit }) { it.limitRemaining },
            totalRetirement = total({ it.type.isRetirement }) { it.available },
            rows = ordered.mapIndexed { i, a -> AccountRow(a, latest[a.id], i % 2) },
        )
    }
}
