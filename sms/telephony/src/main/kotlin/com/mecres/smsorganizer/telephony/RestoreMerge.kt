package com.mecres.smsorganizer.telephony

import com.mecres.smsorganizer.data.BudgetEntity
import com.mecres.smsorganizer.data.MerchantEntity
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import kotlinx.coroutines.flow.first

/**
 * Adds restored items to the database without ever overwriting a choice made on this phone, which is newer than any
 * backup. Shared by the passphrase backup file ([MessageBackup]) and Android's own backup ([UserDataBackup]), so both
 * restore the same way. Every function is safe to run twice: the second run adds nothing.
 */
internal object RestoreMerge {
    private val STATUSES = setOf("OPEN", "DONE", "PAID")
    private const val MAX_TEXT = 500

    /** Message ids differ on the restored phone, so a reminder's message reference is never restored. */
    suspend fun reminders(db: SmsDatabase, restored: List<ReminderEntity>) {
        val existing = db.reminderDao().all().first().toMutableList()
        for (r in restored) {
            if (r.status !in STATUSES || r.kind.isBlank() || r.kind.length > 32 || r.title.length > MAX_TEXT || (r.sourceKey?.length ?: 0) > MAX_TEXT) continue
            val entity = r.copy(id = 0, sourceMessageRef = null, notifiedDay = null)
            val same = existing.firstOrNull {
                if (entity.sourceKey != null) it.sourceKey == entity.sourceKey
                else it.sourceKey == null && it.kind == entity.kind && it.title == entity.title && it.dueDay == entity.dueDay
            }
            when {
                same == null -> { val id = db.reminderDao().insert(entity); if (id > 0) existing += entity.copy(id = id) }
                same.status == "OPEN" && entity.status != "OPEN" -> db.reminderDao().setStatus(same.id, entity.status)
            }
        }
    }

    /** Adds only what is missing: a limit chosen on this phone is newer than the file. */
    suspend fun budgets(db: SmsDatabase, restored: List<BudgetEntity>) {
        val have = db.financeDao().budgets().first().mapTo(HashSet()) { it.currency to it.categoryId }
        for (b in restored) {
            val valid = b.monthlyLimitMinor > 0 && b.currency.length in 1..8 &&
                (b.scope == "OVERALL" && b.categoryId == null || b.scope == "CATEGORY" && b.categoryId != null)
            if (valid && have.add(b.currency to b.categoryId)) {
                db.financeDao().upsertBudget(b.copy(id = 0, alert80SentMonth = null, alert100SentMonth = null))
            }
        }
    }

    /** A shop's category chosen on this phone wins. */
    suspend fun merchants(db: SmsDatabase, restored: List<MerchantEntity>) {
        val known = db.financeDao().merchants().first().mapTo(HashSet()) { it.nameNorm }
        for (m in restored) {
            if (m.categoryId == null || m.nameNorm.isBlank() || m.nameNorm.length > MAX_TEXT || m.display.length > MAX_TEXT) continue
            if (known.add(m.nameNorm)) db.financeDao().putMerchant(m.copy(id = 0))
        }
    }
}
