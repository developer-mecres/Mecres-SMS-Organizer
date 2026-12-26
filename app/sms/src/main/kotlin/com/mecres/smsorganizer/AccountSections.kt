package com.mecres.smsorganizer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.AccountRow
import com.mecres.smsorganizer.finance.RecentTransactions
import com.mecres.smsorganizer.finance.TimeRange

/**
 * The overview's account list: bank accounts with the money available, credit cards with what was spent on them in
 * [period] (and the limit left, when the bank says), then retirement savings.
 */
internal fun LazyListScope.accountSections(rows: List<AccountRow>, finance: FinanceState, period: TimeRange, onOpen: (Long) -> Unit) {
    val (cards, others) = rows.partition { it.account.type.isCredit }
    val (retirement, banks) = others.partition { it.account.type.isRetirement }
    for ((title, list) in listOf("fin_bank_accounts" to banks, "fin_credit_cards" to cards, "fin_retirement" to retirement)) {
        if (list.isEmpty()) continue
        item("head_$title") { ListItem(headlineContent = { Text(str(title), style = MaterialTheme.typography.titleMedium) }, modifier = Modifier.testTag("head_$title")) }
        itemsIndexed(list, key = { _, row -> row.account.id }) { index, row ->
            val account = row.account
            val latest = row.latest
            val card = account.type.isCredit
            val amount = if (card) {
                RecentTransactions.summarize(finance.txns.filter { it.accountId == account.id }, period, account.currency).moneyOut
            } else latest?.available
            ListItem(
                colors = rowColors(index),
                modifier = Modifier.clickable { onOpen(account.id) }.testTag("account_${account.id}"),
                headlineContent = { Text(finance.accountNames[account.id].orEmpty()) },
                supportingContent = latest?.let {
                    {
                        val left = it.limitRemaining?.takeIf { card }?.let { m -> "${str("fin_credit_left")}: ${moneyText(m.amountMinor, m.currency)}" }
                        Text(listOfNotNull(left, str("fin_as_of", dateOf(it.asOfMillis))).joinToString(" · "))
                    }
                },
                overlineContent = if (card) ({ Text(str("card_spent")) }) else null,
                trailingContent = { Text(amount?.let { moneyText(it.amountMinor, it.currency) }.orEmpty(), style = MaterialTheme.typography.titleMedium) },
            )
        }
    }
}
