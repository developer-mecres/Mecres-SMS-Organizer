package com.mecres.smsorganizer.telephony

import com.mecres.core.common.ErrorReport
import android.content.Context
import android.provider.Telephony.Sms
import com.mecres.smsorganizer.data.AccountEntity
import com.mecres.smsorganizer.data.AppDatabase
import com.mecres.smsorganizer.data.BalanceSnapshotEntity
import com.mecres.smsorganizer.data.DbState
import com.mecres.smsorganizer.data.MessageIndexEntity
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.data.TxnEntity
import com.mecres.smsorganizer.data.inTransaction
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.DedupeKey
import com.mecres.smsorganizer.finance.Deduper
import com.mecres.smsorganizer.finance.TxnCandidate
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.parse.TemplateFingerprint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import com.mecres.core.common.SelfHealingLock
import kotlinx.coroutines.withContext

/**
 * Reads the inbox texts the database has not seen (first scan, new texts, anything missed while the app was not
 * running) and stores what they say. Safe to run at any time: a second run changes nothing.
 */
@Singleton
class Ingest @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: AppDatabase,
    private val contacts: ContactNames,
) {
    /** The first run reads the whole inbox, so it gets as long as WorkManager gives a job. */
    private val lock = SelfHealingLock("ingest", limitMillis = 600_000)
    private val home: String by lazy { homeCountry(context) }
    private val extractor by lazy { FactExtractor(RulePackSet.loadBundled(), home) }

    private data class Row(val id: Long, val threadId: Long, val address: String, val body: String, val date: Long, val sent: Long, val subId: Int?)

    /** False when nothing could be read: no read access, no database, or no message provider. */
    suspend fun run(now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): Boolean = lock.withLock {
        withContext(Dispatchers.IO) {
            if (!DefaultSmsRole.canRead(context)) return@withContext false
            val db = (database.open() as? DbState.Ready)?.db ?: return@withContext false
            val inbox = inboxDates(now - TimeUnit.DAYS.toMillis(HISTORY_DAYS)) ?: return@withContext false
            val known = db.messageIndexDao().known().associateBy { it.providerId }
            val todo = inbox.filter { (id, date) -> known[id].let { it == null || it.date != date || it.parserVersion != VERSION } }.map { it.first }
            // Oldest first, so a cancellation is read after its booking.
            for (chunk in todo.chunked(100)) {
                val rows = rows(chunk)
                db.inTransaction { rows.forEach { store(db, it, now, zone) } }
            }
            val present = inbox.mapTo(HashSet()) { it.first }
            known.keys.filterNot(present::contains).chunked(500).forEach { db.messageIndexDao().deleteAll(it) }
            true
        }
    }

    private fun inboxDates(since: Long): List<Pair<Long, Long>>? =
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.DATE), "${Sms.TYPE} = ${Sms.MESSAGE_TYPE_INBOX} AND ${Sms.DATE} >= ?", arrayOf("$since"), "${Sms.DATE} ASC")
            ?.use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getLong(1)) } }

    private fun rows(ids: List<Long>): List<Row> =
        context.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.THREAD_ID, Sms.ADDRESS, Sms.BODY, Sms.DATE, Sms.DATE_SENT, Sms.SUBSCRIPTION_ID),
            "${Sms._ID} IN (${ids.joinToString(",")})", null, "${Sms.DATE} ASC",
        )?.use { c ->
            buildList {
                while (c.moveToNext()) add(Row(c.getLong(0), c.getLong(1), c.getString(2).orEmpty(), c.getString(3).orEmpty(), c.getLong(4), c.getLong(5), if (c.isNull(6)) null else c.getInt(6)))
            }
        }.orEmpty()

    private suspend fun store(db: SmsDatabase, row: Row, now: Long, zone: ZoneId) {
        val ref = "sms:${row.id}:${row.date}"
        val facts = try {
            extractor.extract(row.address, row.body, row.date, row.sent, now, zone, contacts.nameFor(row.address) != null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { ErrorReport.report("Ingest.1", e);
            MessageFacts() // one odd message must not stop the rest
        }
        val finance = db.financeDao()
        val reminders = db.reminderDao()
        finance.deleteTxnsOf(ref)
        finance.deleteBalancesOf(ref)
        // A card seen without any payment is kept only while nothing else is known about that bank.
        facts.account?.takeUnless { a ->
            facts.txn == null && facts.balance == null && a.type == AccountType.OTHER && finance.accountsOf(a.institution).isNotEmpty()
        }?.let { a ->
            val accountId = accountId(db, a)
            listOfNotNull(facts.txn, *facts.moreTxns.toTypedArray()).forEach { t ->
                val candidate = TxnCandidate(accountId, t.money, t.direction, t.postedAt, t.reference)
                val others = finance.similar(a.institution, a.last4, t.money.amountMinor, t.money.currency, t.direction.name, t.postedAt - DedupeKey.BUCKET_MILLIS, t.postedAt + DedupeKey.BUCKET_MILLIS)
                    .map { TxnCandidate(accountId, t.money, t.direction, it.postedAt, it.reference) }
                if (!Deduper.isDuplicate(candidate, others)) {
                    finance.insertTxn(
                        TxnEntity(
                            accountId = accountId, messageRef = ref, postedAt = t.postedAt, amountMinor = t.money.amountMinor, currency = t.money.currency,
                            direction = t.direction.name, merchantRaw = t.merchant, upiId = t.upiId, dedupeKey = DedupeKey.of(candidate), reference = t.reference,
                        ),
                    )
                }
            }
            facts.balance?.let { b ->
                finance.insertBalance(BalanceSnapshotEntity(accountId = accountId, asOf = b.asOf, availableMinor = b.available?.amountMinor, limitRemainingMinor = b.limitRemaining?.amountMinor, currency = a.currency, messageRef = ref))
            }
        }
        facts.cancelledKey?.let { reminders.closeOpen(it) }
        facts.reminder?.let { r ->
            reminders.moveOpen(r.sourceKey, r.dueDay)
            // A reminder already there, open or paid, is left as it is.
            reminders.insert(ReminderEntity(kind = r.kind.name, title = r.title, dueDay = r.dueDay, amountMinor = r.amount?.amountMinor, currency = r.amount?.currency, status = "OPEN", sourceMessageRef = ref, sourceKey = r.sourceKey))
        }
        db.messageIndexDao().upsert(
            MessageIndexEntity(
                providerId = row.id, kind = "SMS", threadId = row.threadId, addressNorm = SenderNormalizer.normalize(row.address, home).addressNorm,
                subId = row.subId, date = row.date, category = facts.category, categoryConf = 1f, isOtp = facts.isOtp, otpExpiresAt = null,
                isStarred = false, scamScore = 0f, templateHash = TemplateFingerprint.hash(row.body), parsedAt = now, parserVersion = VERSION,
            ),
        )
    }

    /** The same digits, or one a longer form of the other (3 or 4 are shown), is one account. */
    private suspend fun accountId(db: SmsDatabase, a: AccountFact): Long {
        val dao = db.financeDao()
        val same = dao.accountsOf(a.institution).filter { it.currency == a.currency }
        val found = same.firstOrNull { it.last4 == a.last4 }
            ?: same.filter { a.last4.isNotEmpty() && it.last4.isNotEmpty() && (it.last4.endsWith(a.last4) || a.last4.endsWith(it.last4)) }.singleOrNull()
            ?: return dao.insertAccount(AccountEntity(institution = a.institution, type = a.type.name, last4 = a.last4, currency = a.currency, country = a.country, isJoint = false, owner = "ME", manual = false))
        // A limit proves a credit card; anything beats "unknown".
        if (a.type.name != found.type && (a.type == AccountType.CREDIT || found.type == AccountType.OTHER.name)) dao.setAccountType(found.id, a.type.name)
        return found.id
    }

    companion object {
        /** Raise when rules or extraction change, so stored messages are read again. */
        const val VERSION = 6 // 2: more bank texts, several payments in one; 3: accounts without a payment, long account numbers; 4: credit cards by name; 5: languages other than English
        private const val HISTORY_DAYS = 550L
    }
}
