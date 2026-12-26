package com.mecres.smsorganizer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.mecres.core.common.Money
import com.mecres.core.common.sum
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.Budget
import com.mecres.smsorganizer.finance.BudgetEngine
import com.mecres.smsorganizer.finance.BudgetScope
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.parse.AmountParser
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The budget rows of one currency: this month against the limits, then the months before. [onEdit] null = overall. */
fun LazyListScope.budgetRows(spending: List<Txn>, budgets: List<Budget>, currency: String, month: YearMonth, zone: ZoneId, onEdit: (SpendCategory?) -> Unit) {
    val months = BudgetEngine.monthlySpend(spending, month, zone, currency)
    val thisMonth = spending.filter { it.money.currency == currency && YearMonth.from(java.time.Instant.ofEpochMilli(it.postedAtMillis).atZone(zone)) == month }
    val limits = budgets.filter { it.monthlyLimit.currency == currency }
    item("budget_total") {
        SpendRow(0, "budget_overall", str("budget_overall"), months.last().spent, limits.firstOrNull { it.scope == BudgetScope.OVERALL }) { onEdit(null) }
    }
    item("budget_header") { ListItem(headlineContent = { Text(str("fin_category_limits"), style = MaterialTheme.typography.titleMedium) }) }
    val byCategory = thisMonth.groupBy { it.categoryId }
    // Biggest spend first; categories with nothing spent stay in their fixed order below.
    val categories = SpendCategory.entries.filter { it != SpendCategory.TRANSFER }
        .map { c -> c to byCategory[c.id].orEmpty().map { it.money }.sum(currency) }
        .sortedByDescending { it.second.amountMinor }
    itemsIndexed(categories, key = { _, it -> "cat_${it.first.id}" }) { i, (c, spent) ->
        SpendRow(i, "budget_${c.key}", str("fin_cat_${c.key}"), spent, limits.firstOrNull { it.categoryId == c.id }) { onEdit(c) }
    }
    val label = DateTimeFormatter.ofPattern("MMM yyyy")
    val average = Money(months.sumOf { it.spent.amountMinor } / months.size, currency)
    item("budget_months") {
        ListItem(headlineContent = {
            Text(str("fin_monthly_spending", months.first().month.format(label), months.last().month.format(label), amountText(average)), style = MaterialTheme.typography.titleMedium)
        })
    }
    itemsIndexed(months.asReversed(), key = { _, m -> "month_${m.month}" }) { i, m ->
        ListItem(colors = rowColors(i), headlineContent = { Text(m.month.format(label)) }, trailingContent = { Text(amountText(m.spent)) })
    }
}

private fun amountText(m: Money) = moneyText(m.amountMinor, m.currency).orEmpty()

@Composable
private fun SpendRow(index: Int, tag: String, title: String, spent: Money, budget: Budget?, onClick: () -> Unit) {
    val progress = budget?.let { BudgetEngine.progress(it, spent) }
    ListItem(
        colors = rowColors(index),
        headlineContent = { Text(title) },
        supportingContent = {
            Column {
                Text(if (budget == null) amountText(spent) else str("fin_of_limit", amountText(spent), amountText(budget.monthlyLimit)))
                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { (progress.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        color = if (progress.over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    )
                    if (progress.over) Text(str("fin_over_limit"), color = MaterialTheme.colorScheme.error)
                }
            }
        },
        modifier = Modifier.testTag(tag).clickable(onClick = onClick),
    )
}

/** Sets or removes one monthly limit. */
@Composable
fun LimitDialog(category: SpendCategory?, currency: String, current: Money?, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var amount by rememberSaveable { mutableStateOf(current?.toDecimalString().orEmpty()) }
    val money = AmountParser.parseNumber(amount, currency)?.takeIf { it.amountMinor > 0 }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str(if (category == null) "budget_overall" else "fin_cat_${category.key}")) },
        text = {
            Column {
                OutlinedTextField(
                    amount, { amount = it }, Modifier.fillMaxWidth().testTag("limit_amount"), prefix = { Text("$currency ") },
                    isError = amount.isNotBlank() && money == null, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                if (current != null) TextButton(onClick = { onSave(null) }) { Text(str("budget_remove")) }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(money?.amountMinor) }, enabled = money != null, modifier = Modifier.testTag("limit_save")) { Text(str("common_save")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(str("common_cancel")) } },
    )
}
