package com.mecres.smsorganizer

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.semantics.Role
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.designsystem.MecresColorTokens
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.isIgnored
import com.mecres.smsorganizer.finance.isTransfer

/*
 * Money in green, money out red, transfers grey (Arif, 29 Dec 2026). Colour is never the only cue: amounts keep their
 * + / − sign, and a transfer has a labelled icon. The colours are the theme's own ok/danger tokens, which pass 4.5:1 on
 * every row background in both themes (AmountColourContrastTest).
 */

/** "credit", "debit" or "transfer": lets tests (and accessibility tools) see which colour an amount was given. */
val AmountToneKey = SemanticsPropertyKey<String>("AmountTone")
var SemanticsPropertyReceiver.amountTone by AmountToneKey

/** The theme colour for money in ([credit]) or money out. */
fun amountColor(c: MecresColorTokens, credit: Boolean): Color = if (credit) c.ok else c.danger

enum class AmountTone(val label: String) { CREDIT("credit"), DEBIT("debit"), TRANSFER("transfer"), IGNORED("ignored") }

fun toneOf(t: Txn): AmountTone = when {
    t.isIgnored -> AmountTone.IGNORED
    t.isTransfer -> AmountTone.TRANSFER
    t.direction == Direction.IN -> AmountTone.CREDIT
    else -> AmountTone.DEBIT
}

@Composable
fun toneColor(tone: AmountTone): Color = when (tone) {
    AmountTone.CREDIT -> amountColor(LocalMecresColors.current, credit = true)
    AmountTone.DEBIT -> amountColor(LocalMecresColors.current, credit = false)
    AmountTone.TRANSFER, AmountTone.IGNORED -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** The small grey note under lists of amounts read from texts. */
@Composable
fun SmsDisclaimer(modifier: Modifier = Modifier) {
    Text(
        str("fin_sms_disclaimer"),
        modifier.padding(horizontal = 16.dp, vertical = 4.dp).testTag("sms_disclaimer"),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Only money out with a spending category is ever offered to the community; money in and transfers never are. */
fun shareableChoice(t: Txn, category: SpendCategory): Boolean = t.direction == Direction.OUT && category in SpendCategory.spendingCategories

/**
 * For money in: Income, a transfer between the user's own accounts (or a card bill paid), Ignore, or plain money in
 * ([SpendCategory.OTHER], which also undoes the others). The current answer is selected.
 */
@Composable
fun CreditKindDialog(current: SpendCategory?, onPick: (SpendCategory) -> Unit, onDismiss: () -> Unit) {
    val options = listOf(
        Choice("credit_choice_income", "fin_cat_income", null, SpendCategory.INCOME),
        Choice("credit_choice_transfer", "fin_transfer_option", "fin_transfer_option_sub", SpendCategory.TRANSFER),
        Choice("credit_choice_ignore", "fin_cat_ignore", "fin_ignore_sub", SpendCategory.IGNORE),
        Choice("credit_choice_money_in", "fin_money_in_option", null, SpendCategory.OTHER),
    )
    val selected = current?.takeIf { it in SpendCategory.creditChoices } ?: SpendCategory.OTHER
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(str("fin_transfer_choice_title")) },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(rememberScrollState())) {
                for (o in options) {
                    androidx.compose.foundation.layout.Row(
                        Modifier.fillMaxWidth().selectable(selected == o.category, role = Role.RadioButton) { onPick(o.category) }
                            .padding(vertical = 12.dp).testTag(o.tag),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        androidx.compose.material3.RadioButton(selected = selected == o.category, onClick = null)
                        androidx.compose.foundation.layout.Column(Modifier.padding(start = 12.dp)) {
                            Text(str(o.title))
                            if (o.sub != null) Text(str(o.sub), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(str("common_cancel")) } },
    )
}

private data class Choice(val tag: String, val title: String, val sub: String?, val category: SpendCategory)
