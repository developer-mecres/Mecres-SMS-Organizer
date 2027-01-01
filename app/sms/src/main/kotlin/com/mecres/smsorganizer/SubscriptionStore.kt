package com.mecres.smsorganizer

import android.content.Context
import android.provider.Telephony
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.data.ReminderEntity
import com.mecres.smsorganizer.data.SmsDatabase
import com.mecres.smsorganizer.finance.SubNotice
import com.mecres.smsorganizer.finance.Subscription
import com.mecres.smsorganizer.finance.SubscriptionChoices
import com.mecres.smsorganizer.finance.SubscriptionText
import com.mecres.smsorganizer.finance.Subscriptions
import com.mecres.smsorganizer.parse.SenderKind
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.reminders.ReminderKind
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.homeCountry
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The subscriptions found, and which of them the user does not want to be reminded of. */
data class SubscriptionList(val items: List<Subscription> = emptyList(), val remindersOff: Set<String> = emptySet())

/**
 * Reads the phone's texts for subscriptions, keeps the user's answers, and puts each coming charge into Reminders.
 * Everything stays on the phone. Shared by the screen and the background workers; one lock, never held while
 * another is taken, so it cannot deadlock.
 */
object SubscriptionStore {
    private const val PREFS = "subscriptions"
    private const val IGNORED = "ignored"
    private const val CONFIRMED = "confirmed"
    private const val REMINDERS_OFF = "reminders_off"
    private const val SOURCE = "SUB|"
    /** Enough for yearly plans. */
    private val LOOK_BACK = TimeUnit.DAYS.toMillis(400)
    private const val MAX_TEXTS = 20_000
    private const val REMIND_AHEAD_DAYS = 31

    private val lock = Mutex()
    private val _version = MutableStateFlow(0)
    /** Goes up when an answer changes. */
    val version: StateFlow<Int> = _version

    /** The last reading of the inbox, reused while no text has come or gone. */
    private var cache: Pair<String, List<SubNotice>>? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun set(context: Context, key: String) = prefs(context).getStringSet(key, null).orEmpty().toSet()

    @Synchronized
    private fun change(context: Context, key: String, item: String, present: Boolean) {
        val next = set(context, key).let { if (present) it + item else it - item }
        prefs(context).edit().putStringSet(key, next).apply()
        _version.update { it + 1 }
    }

    fun ignore(context: Context, key: String) = change(context, IGNORED, key, true)
    fun confirm(context: Context, key: String) = change(context, CONFIRMED, key, true)
    fun setReminder(context: Context, key: String, on: Boolean) = change(context, REMINDERS_OFF, key, !on)

    /**
     * Finds the subscriptions and brings their reminders up to date. Null when the texts cannot be read, so that
     * nothing is removed because of a missing permission or a failed query.
     */
    suspend fun refresh(context: Context, db: SmsDatabase, now: Long = System.currentTimeMillis()): SubscriptionList? = withContext(Dispatchers.IO) {
        if (!DefaultSmsRole.canRead(context)) return@withContext null
        lock.withLock {
            val zone = ZoneId.systemDefault()
            val home = homeCountry(context)
            val stamp = stamp(context) ?: return@withLock null
            val notices = cache?.takeIf { it.first == "$stamp|$home" }?.second
                ?: read(context, home, zone, now)?.also { cache = "$stamp|$home" to it }
                ?: return@withLock null
            val found = Subscriptions.find(notices, now, zone, SubscriptionChoices(set(context, IGNORED), set(context, CONFIRMED)))
            val off = set(context, REMINDERS_OFF)
            reporting("SubscriptionStore.1") { remind(db, found.filter { it.sure && it.key !in off }, now, zone) }
            SubscriptionList(found, off)
        }
    }

    /** Changes whenever a text arrives or is deleted. */
    private fun stamp(context: Context): String? = reporting("SubscriptionStore.2") {
        context.contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms._ID), null, null, "${Telephony.Sms._ID} DESC")
            ?.use { c -> "${c.count}:${if (c.moveToFirst()) c.getLong(0) else 0}" }
    }.getOrNull()

    private suspend fun read(context: Context, home: String, zone: ZoneId, now: Long): List<SubNotice>? = withContext(Dispatchers.IO) {
        reporting("SubscriptionStore.3") {
            context.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI, arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                "${Telephony.Sms.DATE} >= ?", arrayOf((now - LOOK_BACK).toString()), "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                val found = ArrayList<SubNotice>()
                var read = 0
                while (read++ < MAX_TEXTS && c.moveToNext()) {
                    ensureActive()
                    val address = c.getString(0) ?: continue
                    val body = c.getString(1) ?: continue
                    val notice = SubscriptionText.read(address, body, c.getLong(2), home, zone) ?: continue
                    // A person writing about Netflix is not a charge.
                    val kind = SenderNormalizer.normalize(address, home).kind
                    if (kind != SenderKind.PHONE && kind != SenderKind.EMAIL) found.add(notice)
                }
                found
            }
        }.getOrNull()
    }

    /** One open reminder for each coming charge; those that no longer apply are removed. */
    internal suspend fun remind(db: SmsDatabase, wanted: List<Subscription>, now: Long, zone: ZoneId) {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()
        val due = wanted.filter { it.nextDay in today..today + REMIND_AHEAD_DAYS }.associateBy { "$SOURCE${it.key}|${it.nextDay}" }
        val all = db.reminderDao().all().first()
        all.filter { it.status == "OPEN" && it.sourceKey?.startsWith(SOURCE) == true && it.sourceKey !in due }
            .forEach { db.reminderDao().deleteOpen(it.sourceKey!!) }
        val known = all.mapNotNull { it.sourceKey }.toSet()
        // The same charge may already be there from the bank's "due" text.
        val other = all.filter { it.sourceKey?.startsWith(SOURCE) != true }.map { it.dueDay to it.amountMinor }.toSet()
        due.filter { (key, s) -> key !in known && (s.nextDay to s.amount.amountMinor) !in other }.forEach { (key, s) ->
            db.reminderDao().insert(
                ReminderEntity(
                    kind = ReminderKind.BILL.name, title = s.name, dueDay = s.nextDay, amountMinor = s.amount.amountMinor,
                    currency = s.amount.currency, status = "OPEN", sourceMessageRef = null, sourceKey = key,
                ),
            )
        }
    }
}
