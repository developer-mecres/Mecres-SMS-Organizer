package com.mecres.smsorganizer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.SelfHealingText
import com.mecres.core.ui.str
import com.mecres.smsorganizer.finance.TxnOrder

/** The string key of each order's menu line, in menu order. */
internal val SORT_LABELS = listOf(
    TxnOrder.DATE_NEWEST to "sort_date_newest",
    TxnOrder.DATE_OLDEST to "sort_date_oldest",
    TxnOrder.AMOUNT_LOW_HIGH to "sort_amount_low_high",
    TxnOrder.AMOUNT_HIGH_LOW to "sort_amount_high_low",
)

/**
 * The top-right three dots of a Finance screen. When [order] is not null (the screen lists transactions) it opens with
 * "Sort by" and the four orders, the active one ticked; [onSettings], when given, adds Settings at the end. Choosing
 * closes the menu. In right-to-left languages the row is mirrored, so the dots sit top left, as Android expects.
 */
@Composable
internal fun TxnOverflowMenu(
    order: TxnOrder?,
    onOrder: (TxnOrder) -> Unit,
    onSettings: (() -> Unit)?,
    buttonTag: String,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.testTag(buttonTag)) {
            Icon(Icons.Filled.MoreVert, contentDescription = str("common_more_options"))
        }
        // A little wider than the longest English line, so a label never wraps or cuts by a rounding of its width.
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.widthIn(min = 220.dp)) {
            if (order != null) {
                Text(
                    str("sort_by"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("sort_title"),
                )
                for ((o, key) in SORT_LABELS) {
                    val active = o == order
                    DropdownMenuItem(
                        // Self-healing (wraps to a second line before it would cut), as the layout QA asks; a cut is reported.
                        text = { SelfHealingText(str(key), key, LocalTextStyle.current, Modifier.testTag("sort_label_${o.name}")) },
                        leadingIcon = { if (active) Icon(Icons.Filled.Check, contentDescription = null) else Spacer(Modifier.size(24.dp)) },
                        onClick = { open = false; if (!active) onOrder(o) },
                        modifier = Modifier.testTag("sort_${o.name}").semantics { selected = active; role = Role.RadioButton },
                    )
                }
                if (onSettings != null) HorizontalDivider()
            }
            if (onSettings != null) DropdownMenuItem(
                text = { Text(str("common_settings")) },
                onClick = { open = false; onSettings() },
                modifier = Modifier.testTag("menu_settings"),
            )
        }
    }
}

/**
 * Brings [state] back to the top when [order] changes, so the user sees the start of the newly sorted list. Not on
 * the first showing or after a rotation (the last order seen is saved), so the scroll position is kept then.
 */
@Composable
internal fun ScrollToTopOnOrderChange(state: LazyListState, order: TxnOrder) {
    var seen by rememberSaveable { mutableStateOf(order.name) }
    LaunchedEffect(order) {
        if (seen != order.name) {
            seen = order.name
            state.scrollToItem(0)
        }
    }
}
