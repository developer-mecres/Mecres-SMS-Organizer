package com.mecres.smsorganizer

import androidx.compose.runtime.Composable
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.Category

/** The categories a user can file a sender under; null is the automatic sorting. */
private val CHOICES = listOf(null, Category.PERSONAL, Category.TRANSACTIONS, Category.PROMOTIONS, Category.SERVICES, Category.GOVERNMENT)

@Composable
fun SenderCategoryDialog(sender: String, current: Category?, onPick: (Category?) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog(
        sender,
        CHOICES.map { c -> str(if (c == null) "sort_automatic" else "chip_${c.name.lowercase()}") to (c == current) },
        onPick = { onPick(CHOICES[it]) },
        onDismiss = onDismiss,
        note = str("choice_stays_note"),
    )
}
