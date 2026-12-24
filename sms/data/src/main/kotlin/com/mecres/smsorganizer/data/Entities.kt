package com.mecres.smsorganizer.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** Index over the Telephony provider (the provider stays the source of truth; handoff 5). */
@Entity(
    tableName = "message_index",
    primaryKeys = ["kind", "providerId"],
    indices = [Index("threadId", "date"), Index("category", "date"), Index("templateHash"), Index("isOtp", "otpExpiresAt")],
)
data class MessageIndexEntity(
    val providerId: Long,
    val kind: String,
    val threadId: Long,
    val addressNorm: String,
    val subId: Int?,
    val date: Long,
    val category: String,
    val categoryConf: Float,
    val isOtp: Boolean,
    val otpExpiresAt: Long?,
    val isStarred: Boolean,
    val scamScore: Float,
    val templateHash: String,
    val parsedAt: Long,
    val parserVersion: Int,
)

@Entity(tableName = "sender", indices = [Index(value = ["addressNorm"], unique = true)])
data class SenderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val addressNorm: String,
    val displayName: String?,
    val country: String?,
    val headerType: String?,
    val categoryOverride: String?,
    val isBlocked: Boolean,
    val orgId: String?,
)

@Entity(tableName = "template_rule", indices = [Index(value = ["templateHash"], unique = true)])
data class TemplateRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val templateHash: String,
    val senderPattern: String?,
    val category: String,
    val extractJson: String,
    val source: String,
    val confidence: Float,
    val hits: Int,
)

@Entity(tableName = "user_rule", indices = [Index("senderPattern")])
data class UserRuleEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val senderPattern: String, val matchKind: String, val category: String, val createdAt: Long)

@Entity(tableName = "account", indices = [Index(value = ["institution", "last4"], unique = true)])
data class AccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val institution: String, val type: String,
    /** "" when the message gave no digits: NULLs would not be unique. */
    val last4: String, val currency: String, val country: String,
    val isJoint: Boolean, val owner: String, val manual: Boolean,
)

@Entity(tableName = "balance_snapshot", indices = [Index("accountId", "asOf"), Index(value = ["messageRef"], unique = true)])
data class BalanceSnapshotEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long, val asOf: Long, val availableMinor: Long?, val limitRemainingMinor: Long?, val currency: String, val messageRef: String?,
)

/** Money is Long minor units + ISO 4217 currency; never Double. */
@Entity(
    tableName = "txn",
    indices = [Index("messageRef"), Index("accountId", "postedAt"), Index(value = ["dedupeKey"], unique = true), Index("categoryId", "postedAt"), Index("upiId")],
)
data class TxnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val accountId: Long,
    val messageRef: String?,
    val postedAt: Long,
    val amountMinor: Long,
    val currency: String,
    val direction: String,
    val merchantRaw: String? = null,
    val merchantId: Long? = null,
    val upiId: String? = null,
    val categoryId: Long? = null,
    val owner: String = "me",
    val isJointShared: Boolean = false,
    val dedupeKey: String,
    val reference: String? = null,
)

@Entity(tableName = "merchant", indices = [Index(value = ["nameNorm"], unique = true)])
data class MerchantEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val nameNorm: String, val display: String, val categoryId: Long?)

@Entity(tableName = "upi_tag", indices = [Index(value = ["upiId"], unique = true)])
data class UpiTagEntity(@PrimaryKey val upiId: String, val label: String, val categoryId: Long, val createdAt: Long)

@Entity(tableName = "category", indices = [Index(value = ["key"], unique = true)])
data class CategoryEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val key: String, val icon: String, val isUser: Boolean)

@Entity(tableName = "budget", indices = [Index("scope", "categoryId")])
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scope: String, val categoryId: Long?, val monthlyLimitMinor: Long, val currency: String,
    val alert80SentMonth: String?, val alert100SentMonth: String?,
)

/** [dueDay] is an epoch day, so travelling cannot shift a date. [sourceKey] stops a re-scan from re-creating a reminder. */
@Entity(tableName = "reminder", indices = [Index("status", "dueDay"), Index(value = ["sourceKey"], unique = true), Index("sourceMessageRef")])
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val kind: String, val title: String, val dueDay: Long, val amountMinor: Long?, val currency: String?,
    val status: String, val sourceMessageRef: String?, val sourceKey: String?, val notifiedDay: Long? = null,
)

@Entity(tableName = "outbox", indices = [Index("state")])
data class OutboxEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val threadId: Long?, val addresses: String, val body: String, val mmsPartsUri: String?, val subId: Int?,
    val state: String, val attempts: Int, val providerId: Long?,
)

@Entity(tableName = "household")
data class HouseholdEntity(
    @PrimaryKey val id: Int = 1, // single row
    val householdId: String?, val partnerDeviceId: String?, val sharedAccountId: Long?, val keyRef: String?, val lastPullSeq: Long, val state: String,
)

@Entity(tableName = "household_outbox", indices = [Index("acked")])
data class HouseholdOutboxEntity(@PrimaryKey(autoGenerate = true) val id: Long = 0, val ciphertext: ByteArray, val createdAt: Long, val acked: Boolean)
