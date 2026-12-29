package com.mecres.smsorganizer

import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.data.inTransaction
import com.mecres.smsorganizer.finance.Categorizer
import com.mecres.smsorganizer.finance.ChoiceChange
import com.mecres.smsorganizer.finance.ChoiceUndo
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.finance.StoredChoice
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.finance.VendorChoice
import kotlinx.coroutines.flow.first

/**
 * The one place a category choice is written, from Finance, from a suggestion and from the pop-up after a payment text. Each change and
 * each undo is read and written in one database transaction, so two taps, an undo and a text being parsed at the same
 * time cannot leave a half-made choice. Finance shows the change at once because it observes the merchant table.
 */
internal object CategoryChoices {
    /** [shown] is what [txn] shows now (Finance passes the payment as shown); it decides which old one-payment rows go. */
    suspend fun apply(db: SmsDatabase, txn: Txn, category: SpendCategory, shown: SpendCategory = SpendCategory.of(txn.categoryId) ?: SpendCategory.OTHER): ChoiceChange = db.inTransaction {
        val dao = db.financeDao()
        val change = VendorChoice.plan(txn, category, dao.merchantsByKey(VendorChoice.keysTouched(txn)).map(::stored), shown)
        change.delete.forEach { dao.deleteMerchant(it) }
        change.put.forEach { dao.putMerchant(MerchantEntity(nameNorm = it.key, display = it.display, categoryId = it.categoryId)) }
        change
    }

    /** False when the choice was changed again since, which is then kept. */
    suspend fun undo(db: SmsDatabase, undo: ChoiceUndo): Boolean = db.inTransaction {
        val dao = db.financeDao()
        if (!VendorChoice.canUndo(undo, dao.merchantsByKey(undo.expected.keys.toList()).map(::stored))) return@inTransaction false
        undo.expected.keys.forEach { dao.deleteMerchant(it) }
        undo.restore.forEach { dao.putMerchant(MerchantEntity(id = it.id, nameNorm = it.key, display = it.display, categoryId = it.categoryId)) }
        true
    }

    /** Whether the user already picked a category that covers [txn] (any spelling of the vendor). */
    suspend fun isChosen(db: SmsDatabase, txn: Txn): Boolean = categorizer(db).userChoice(txn) != null

    suspend fun categorizer(db: SmsDatabase, shared: Map<String, Long> = emptyMap()): Categorizer =
        Categorizer(db.financeDao().merchants().first().mapNotNull { m -> m.categoryId?.let { m.nameNorm to it } }.toMap(), shared)

    private fun stored(m: MerchantEntity) = StoredChoice(m.id, m.nameNorm, m.display, m.categoryId)
}
