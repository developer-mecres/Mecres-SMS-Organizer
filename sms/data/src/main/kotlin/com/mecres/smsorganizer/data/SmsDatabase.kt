package com.mecres.smsorganizer.data

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert

@Dao
interface MessageIndexDao {
    @Upsert suspend fun upsert(row: MessageIndexEntity)
    @Query("SELECT COUNT(*) FROM message_index") suspend fun count(): Int
    @Query("SELECT * FROM message_index WHERE kind = :kind AND providerId = :id") suspend fun get(kind: String, id: Long): MessageIndexEntity?
    @Query("SELECT * FROM message_index WHERE isOtp = 1 AND isStarred = 0 AND otpExpiresAt IS NOT NULL AND otpExpiresAt <= :now")
    suspend fun expiredOtps(now: Long): List<MessageIndexEntity>
    @Query("SELECT MAX(providerId) FROM message_index WHERE kind = 'SMS'") suspend fun maxSmsId(): Long?
    @Query("DELETE FROM message_index WHERE kind = :kind AND providerId = :id") suspend fun delete(kind: String, id: Long)
}

@Dao
interface FinanceDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertTxn(t: TxnEntity): Long
    @Upsert suspend fun upsertUpiTag(t: UpiTagEntity)
    @Query("SELECT * FROM upi_tag WHERE upiId = :upiId") suspend fun upiTag(upiId: String): UpiTagEntity?
    @Query("UPDATE txn SET categoryId = :categoryId WHERE upiId = :upiId") suspend fun retagUpi(upiId: String, categoryId: Long): Int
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
}
