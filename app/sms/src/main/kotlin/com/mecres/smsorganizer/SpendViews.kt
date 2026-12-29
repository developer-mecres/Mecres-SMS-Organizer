package com.mecres.smsorganizer

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.CategorySpend
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn

/**
 * One horizontal bar per spending category, drawn against the biggest one. Tapping a bar lists its payments under it
 * ([open] names the bar that is open); [onCategorize] is asked to change a payment's category.
 */
fun LazyListScope.spendBars(
    bars: List<CategorySpend>,
    currency: String,
    accountNames: Map<Long, String>,
    open: String?,
    onOpen: (String?) -> Unit,
    onCategorize: (Long) -> Unit,
) {
    item("spend_$currency") {
        ListItem(headlineContent = { Text("${str("fin_spending_by_category")} · $currency", style = MaterialTheme.typography.titleMedium) })
    }
    val biggest = bars.maxOfOrNull { it.total.amountMinor } ?: 0L
    for ((index, bar) in bars.withIndex()) {
        val key = "$currency:${bar.category.key}"
        item("bar_$key") {
            ListItem(
                colors = rowColors(index),
                headlineContent = { Text(str("fin_cat_${bar.category.key}")) },
                supportingContent = {
                    LinearProgressIndicator(
                        progress = { if (biggest > 0) (bar.total.amountMinor.toFloat() / biggest).coerceIn(0f, 1f) else 0f },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    )
                },
                trailingContent = { Text(moneyText(bar.total.amountMinor, currency).orEmpty(), style = MaterialTheme.typography.titleMedium) },
                modifier = Modifier.testTag("bar_${bar.category.key}").clickable { onOpen(if (open == key) null else key) },
            )
        }
        if (open == key) itemsIndexed(bar.items, key = { _, t -> "spent_${t.id}" }) { i, t -> TxnRow(t, accountNames, i) { onCategorize(t.id) } }
    }
}

/** One payment with its category as a tag. A long press (or a tap) offers another category; money in has none. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TxnRow(t: Txn, accountNames: Map<Long, String>, index: Int = 0, onCategorize: () -> Unit) {
    val spent = t.direction == Direction.OUT
    val category = SpendCategory.of(t.categoryId)?.takeIf { spent }
    ListItem(
        colors = rowColors(index),
        headlineContent = { Text(t.merchantRaw ?: t.upiId ?: accountNames[t.accountId].orEmpty()) },
        supportingContent = {
            Column {
                Text(listOfNotNull(dateOf(t.postedAtMillis), accountNames[t.accountId]).joinToString(" · "))
                if (category != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.padding(top = 4.dp).testTag("tag_${t.id}"),
                    ) {
                        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            // The handshake: grey when the community suggested it, teal with an arrow when the user shared it.
                            com.mecres.smsorganizer.messages.CommunityMark(t.categoryOrigin, Modifier.padding(end = 4.dp))
                            Text(str("fin_cat_${category.key}"), style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        },
        modifier = Modifier.testTag("txn_${t.id}").combinedClickable(
            enabled = spent, onLongClickLabel = str("budget_category"), onLongClick = onCategorize, onClick = onCategorize,
        ),
        trailingContent = {
            Text((if (spent) "−" else "+") + moneyText(t.money.amountMinor, t.money.currency).orEmpty(), style = MaterialTheme.typography.titleMedium)
        },
    )
}
