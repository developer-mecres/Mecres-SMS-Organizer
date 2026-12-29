package com.mecres.smsorganizer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.CategorySuggestion
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.SuggestionReason
import com.mecres.smsorganizer.finance.Txn

/**
 * One transfer suggestion as a question with Yes and No (REQUESTS.md T-07, T-08). It changes nothing by itself: only
 * [onAccept] files its payments, and [onDismiss] means it is never asked again.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SuggestionCard(s: CategorySuggestion, txns: List<Txn>, accountNames: Map<Long, String>, index: Int, onAccept: () -> Unit, onDismiss: () -> Unit) {
    val mine = txns.filter { it.id in s.txnIds }.sortedBy { it.postedAtMillis }
    val first = mine.firstOrNull() ?: return
    fun account(t: Txn) = accountNames[t.accountId] ?: ""
    fun amount(t: Txn) = moneyText(t.money.amountMinor, t.money.currency).orEmpty()
    val title = when (s.reason) {
        SuggestionReason.OWN_ACCOUNTS -> str("fin_sugg_own_title")
        SuggestionReason.CARD_BILL -> str("fin_sugg_card_title")
        SuggestionReason.SAME_SENDER -> if (s.category == SpendCategory.INCOME) str("fin_sugg_sender_income_title") else str("fin_sugg_sender_transfer_title")
    }
    val debit = mine.firstOrNull { it.direction == Direction.OUT }
    val credit = mine.firstOrNull { it.direction == Direction.IN }
    val body = when {
        s.reason == SuggestionReason.SAME_SENDER -> {
            val who = first.merchantRaw ?: first.upiId ?: ""
            if (mine.size == 1) str("fin_sugg_sender_one", who) else str("fin_sugg_sender_many", mine.size, who)
        }
        debit != null && credit != null -> str("fin_sugg_pair_body", amount(debit), account(debit), account(credit))
        debit != null -> str("fin_sugg_out_body", amount(debit), account(debit))
        else -> str("fin_sugg_in_body", amount(first), account(first))
    }
    val yes = if (s.category == SpendCategory.INCOME) str("fin_sugg_yes_income") else str("fin_sugg_yes_transfer")
    Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("suggestion_$index")) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
            // Wraps to a second line with large text, so neither button is ever cut.
            FlowRow(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, androidx.compose.ui.Alignment.End)) {
                TextButton(onClick = onDismiss, modifier = Modifier.testTag("suggestion_dismiss_$index")) { Text(str("fin_sugg_no")) }
                FilledTonalButton(onClick = onAccept, modifier = Modifier.testTag("suggestion_accept_$index")) { Text(yes) }
            }
        }
    }
}

/** "Don't see your category? Suggest one", at the bottom of the category picker (REQUESTS.md F-02). */
@Composable
fun SuggestCategoryLink(onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag("suggest_category_link")) { Text(str("fin_suggest_category")) }
}
