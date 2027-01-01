package com.mecres.smsorganizer.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface MessageIndexDao {
    @Upsert suspend fun upsert(row: MessageIndexEntity)
    @Query("SELECT COUNT(*) FROM message_index") suspend fun count(): Int
    @Query("SELECT * FROM message_index WHERE kind = :kind AND providerId = :id") suspend fun get(kind: String, id: Long): MessageIndexEntity?
    @Query("SELECT * FROM message_index WHERE isOtp = 1 AND isStarred = 0 AND otpExpiresAt IS NOT NULL AND otpExpiresAt <= :now")
    suspend fun expiredOtps(now: Long): List<MessageIndexEntity>
    @Query("SELECT MAX(providerId) FROM message_index WHERE kind = 'SMS'") suspend fun maxSmsId(): Long?
    @Query("DELETE FROM message_index WHERE kind = :kind AND providerId = :id") suspend fun delete(kind: String, id: Long)
    @Query("SELECT providerId, date, parserVersion FROM message_index WHERE kind = 'SMS'") suspend fun known(): List<IndexKey>
    @Query("DELETE FROM message_index WHERE kind = 'SMS' AND providerId IN (:ids)") suspend fun deleteAll(ids: List<Long>)
}

data class IndexKey(val providerId: Long, val date: Long, val parserVersion: Int)

@Dao
interface FinanceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTxn(t: TxnEntity): Long
    @Upsert suspend fun upsertUpiTag(t: UpiTagEntity)
    @Query("SELECT * FROM upi_tag WHERE upiId = :upiId") suspend fun upiTag(upiId: String): UpiTagEntity?
    @Query("UPDATE txn SET categoryId = :categoryId WHERE upiId = :upiId") suspend fun retagUpi(upiId: String, categoryId: Long): Int

    @Query("SELECT * FROM account ORDER BY institution, last4") fun accounts(): Flow<List<AccountEntity>>
    @Query("SELECT * FROM balance_snapshot ORDER BY asOf, id") fun balances(): Flow<List<BalanceSnapshotEntity>>
    @Query("SELECT * FROM txn WHERE postedAt >= :from AND postedAt < :to ORDER BY postedAt DESC") fun txns(from: Long, to: Long): Flow<List<TxnEntity>>
    @Query("SELECT * FROM account WHERE institution = :institution") suspend fun accountsOf(institution: String): List<AccountEntity>
    @Insert suspend fun insertAccount(a: AccountEntity): Long
    @Query("UPDATE account SET type = :type WHERE id = :id") suspend fun setAccountType(id: Long, type: String)
    /** Possible copies of one payment reported twice: same bank and amount, close in time, and the same or unknown digits. */
    @Query(
        "SELECT t.* FROM txn t JOIN account a ON a.id = t.accountId WHERE a.institution = :institution AND (a.last4 = :last4 OR a.last4 = '' OR :last4 = '') " +
            "AND t.amountMinor = :amountMinor AND t.currency = :currency AND t.direction = :direction AND t.postedAt > :from AND t.postedAt < :to",
    )
    suspend fun similar(institution: String, last4: String, amountMinor: Long, currency: String, direction: String, from: Long, to: Long): List<TxnEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertBalance(b: BalanceSnapshotEntity): Long
    @Query("DELETE FROM txn WHERE messageRef = :ref") suspend fun deleteTxnsOf(ref: String)
    @Query("DELETE FROM balance_snapshot WHERE messageRef = :ref") suspend fun deleteBalancesOf(ref: String)

    @Query("SELECT * FROM budget ORDER BY id") fun budgets(): Flow<List<BudgetEntity>>
    @Upsert suspend fun upsertBudget(b: BudgetEntity)
    /** An update, not an upsert: a limit removed meanwhile must stay removed. */
    @Query("UPDATE budget SET alert80SentMonth = :alert80, alert100SentMonth = :alert100 WHERE id = :id")
    suspend fun markBudget(id: Long, alert80: String?, alert100: String?)
    /** [categoryKey] is 0 for the overall budget. */
    @Query("DELETE FROM budget WHERE currency = :currency AND IFNULL(categoryId, 0) = :categoryKey")
    suspend fun deleteBudget(currency: String, categoryKey: Long)
    @Query("SELECT * FROM merchant ORDER BY id") fun merchants(): Flow<List<MerchantEntity>>
    /** One row per name: the newest choice replaces the old one. */
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun putMerchant(m: MerchantEntity)
    /** The rows for these keys, read inside the transaction that changes them. */
    @Query("SELECT * FROM merchant WHERE nameNorm IN (:keys) ORDER BY id") suspend fun merchantsByKey(keys: List<String>): List<MerchantEntity>
    @Query("DELETE FROM merchant WHERE nameNorm = :key") suspend fun deleteMerchant(key: String)
    @Query("UPDATE txn SET categoryId = :categoryId WHERE id = :id") suspend fun setTxnCategory(id: Long, categoryId: Long)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminder WHERE status = 'OPEN' ORDER BY dueDay, id") fun open(): Flow<List<ReminderEntity>>
    @Query("SELECT * FROM reminder ORDER BY id") fun all(): Flow<List<ReminderEntity>>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insert(r: ReminderEntity): Long
    @Query("UPDATE reminder SET status = :status WHERE id = :id") suspend fun setStatus(id: Long, status: String)
    @Query("UPDATE reminder SET dueDay = :dueDay, notifiedDay = NULL WHERE sourceKey = :sourceKey AND status = 'OPEN' AND dueDay <> :dueDay")
    suspend fun moveOpen(sourceKey: String, dueDay: Long)
    /** Removes a reminder still open; one already paid or done stays, so it is not made again. */
    @Query("DELETE FROM reminder WHERE sourceKey = :sourceKey AND status = 'OPEN'") suspend fun deleteOpen(sourceKey: String)
    @Query("UPDATE reminder SET status = 'DONE' WHERE sourceKey = :sourceKey AND status = 'OPEN'") suspend fun closeOpen(sourceKey: String)
    @Query("DELETE FROM reminder WHERE sourceMessageRef = :ref AND status = 'OPEN'") suspend fun deleteOpenOf(ref: String)
    @Query("SELECT * FROM reminder WHERE status = 'OPEN' AND dueDay BETWEEN :fromDay AND :toDay AND (notifiedDay IS NULL OR notifiedDay <> :today)")
    suspend fun toNotify(fromDay: Long, toDay: Long, today: Long): List<ReminderEntity>
    @Query("UPDATE reminder SET notifiedDay = :day WHERE id IN (:ids)") suspend fun markNotified(ids: List<Long>, day: Long)
}

/**
 * Room + SQLCipher (handoff 5). exportSchema = true; every version bump ships a Migration + a MigrationTestHelper
 * test; destructive migration is never allowed.
 */
@Database(
    version = 1,
    exportSchema = true,
    entities = [
        MessageIndexEntity::class, SenderEntity::class, TemplateRuleEntity::class, UserRuleEntity::class, AccountEntity::class,
        BalanceSnapshotEntity::class, TxnEntity::class, MerchantEntity::class, UpiTagEntity::class, CategoryEntity::class,
        BudgetEntity::class, ReminderEntity::class, OutboxEntity::class, HouseholdEntity::class, HouseholdOutboxEntity::class,
    ],
)
abstract class SmsDatabase : RoomDatabase() {
    abstract fun messageIndexDao(): MessageIndexDao
    abstract fun financeDao(): FinanceDao
    abstract fun reminderDao(): ReminderDao
}
