package com.mecres.smsorganizer

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a balance looks like while balances are switched off. */
internal const val HIDDEN = "*****"

/** Day and month only, in the order the language writes them, e.g. "29 Dec". */
internal fun shortDate(millis: Long, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "dMMM"), locale)
        .format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

/** "Show balance" with its note. The whole row is the switch. */
@Composable
internal fun BalanceSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = onChange).testTag("show_balance").padding(16.dp, 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(str("fin_show_balance"), style = MaterialTheme.typography.titleMedium)
            Text(str("fin_show_balance_sub"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
internal fun RecentlyUpdated() {
    Row(Modifier.padding(16.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp), tint = Color(0xFF4C8C0F))
        Spacer(Modifier.width(8.dp))
        Text(str("fin_updated"), style = MaterialTheme.typography.bodyMedium)
    }
}

/** Icon, name and line above each group of accounts. [key] is the string key of the name. */
@Composable
internal fun SectionHeader(key: String) {
    val icon = when (key) {
        "fin_credit_cards" -> Icons.Filled.CreditCard
        "fin_retirement" -> Icons.Filled.Savings
        else -> Icons.Filled.AccountBalance
    }
    Column(Modifier.fillMaxWidth().padding(16.dp, 14.dp, 16.dp, 4.dp).testTag("head_$key")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null)
            Spacer(Modifier.width(16.dp))
            Text(str(key), style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider(Modifier.padding(top = 8.dp))
    }
}

/** Pinned under the overview. Says what leaves the phone, which depends on the sharing setting. */
@Composable
internal fun PrivacyFooter(shares: Boolean) {
    Row(Modifier.fillMaxWidth().padding(16.dp, 8.dp).testTag("privacy_footer"), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(12.dp))
        Text(str(if (shares) "fin_privacy_shared_all" else "fin_privacy_local"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
