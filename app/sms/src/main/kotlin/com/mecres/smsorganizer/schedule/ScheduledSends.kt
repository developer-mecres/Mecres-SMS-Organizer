package com.mecres.smsorganizer.schedule

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.content.Context
import android.provider.Telephony
import android.telephony.ServiceState
import android.telephony.TelephonyManager
import com.mecres.core.common.ErrorReport
import com.mecres.core.common.SelfHealingLock
import com.mecres.core.common.reporting
import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.smsorganizer.Analytics
import com.mecres.smsorganizer.MessageSender
import com.mecres.smsorganizer.telephony.MmsTransport
import com.mecres.smsorganizer.telephony.Recipients
import com.mecres.smsorganizer.telephony.Sims
import com.mecres.smsorganizer.telephony.SmsSender
import com.mecres.smsorganizer.telephony.homeCountry
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/**
 * Scheduled sending (owner request, 30 Dec 2026): keeps the [ScheduleEngine], sets its alarm, and at each alarm hands
 * what is due to the same senders as Send, one text per person. From then on a text is an ordinary message: the
 * existing retries and "Not sent, tap to retry" cover it. Before that, this class waits for service (up to two hours),
 * asks about late texts and missing SIMs, and tells the user what did not go ([ScheduleNotices]).
 *
 * [run] is serialised, so an alarm, a restart and a tap at the same moment hand each text over once.
 */
@Singleton
class ScheduledSends @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sms: SmsSender,
    private val mms: MmsTransport,
    private val notices: ScheduleNotices,
) {
    val engine = ScheduleEngine(EncryptedScheduleStore(context), System::currentTimeMillis)
    val items: StateFlow<List<ScheduledMessage>> get() = engine.items
    private val sender = MessageSender(context, sms, mms)
    private val runs = SelfHealingLock("schedule-run", limitMillis = 60_000)
    private val prefs = context.getSharedPreferences("scheduled", Context.MODE_PRIVATE)
    private val files get() = File(context.noBackupFilesDir, "scheduled-media").apply { mkdirs() }

    /** "If a scheduled text is late". */
    var lateRule: LateRule
        get() = LateRule.entries.firstOrNull { it.name == prefs.getString("late", null) } ?: LateRule.SEND_IF_UNDER_HOUR
        set(value) { prefs.edit().putString("late", value.name).apply() }

    /** "Tell me when one is sent" (on by default; a text that did not go is always told). */
    var notifySent: Boolean
        get() = prefs.getBoolean("notify_sent", true)
        set(value) { prefs.edit().putBoolean("notify_sent", value).apply() }

    /** Whether the user was already asked for "Alarms and reminders"; asked once, the first time they schedule. */
    var exactAsked: Boolean
        get() = prefs.getBoolean("exact_asked", false)
        set(value) { prefs.edit().putBoolean("exact_asked", value).apply() }

    fun shouldAskExact(): Boolean = !exactAsked && !ScheduleAlarm.canBeExact(context) && ScheduleAlarm.permissionIntent(context) != null

    /**
     * Schedules [body] (and [photo], a picture message in beta) to each of [to] at [at]. Addresses are checked as for
     * Send; the photo is copied, so the draft can be cleared.
     */
    suspend fun schedule(to: List<String>, body: String, at: Long, subId: Int?, photo: File?, threadId: Long?, quick: Boolean): ScheduleResult {
        val home = homeCountry(context)
        val numbers = to.map { Recipients.sendable(it, home) ?: return ScheduleResult.NoRecipients }.distinct()
        val copy = photo?.let { source ->
            withContext(Dispatchers.IO) { reporting("ScheduledSends.copy") { File(files, UUID.randomUUID().toString()).also { source.copyTo(it) } }.getOrNull() }
                ?: return ScheduleResult.SaveFailed
        }
        val exact = ScheduleAlarm.canBeExact(context)
        val result = engine.schedule(NewSchedule(numbers, body, at, subId, copy?.path, threadId, exact))
        if (result is ScheduleResult.Scheduled) {
            Analytics.track(
                TelemetryEvent.SCHEDULED_MESSAGE_CREATED,
                mapOf("pick" to if (quick) "quick" else "custom", "people" to if (numbers.size > 1) "several" else "one", "exact" to if (exact) "yes" else "no"),
            )
        } else copy?.delete()
        arm()
        return result
    }

    /** What the alarm, a restart, a time change and the app opening all call. */
    suspend fun run() = runs.withLock {
        engine.load()
        engine.recoverStale(::alreadySent)
        for (step in engine.due(conditions())) when (step) {
            is Step.Send -> hand(step.item, early = false)
            is Step.Notice -> notices.show(step).also { track(step) }
        }
        cleanUp()
        arm()
    }

    /** Send now, Retry, or Send now on a late text. */
    suspend fun sendNow(ids: Collection<String>) = runs.withLock {
        for (item in engine.sendNow(ids)) hand(item, early = item.dueAt > System.currentTimeMillis())
        cleanUp()
        arm()
    }

    suspend fun cancel(ids: Collection<String>): Int = engine.cancel(ids).also { cleanUp(); arm() }
    suspend fun edit(ids: Collection<String>, body: String): Int = engine.edit(ids, body)
    suspend fun changeSim(ids: Collection<String>, subId: Int?): Int = engine.changeSim(ids, subId).also { arm() }
    suspend fun reschedule(ids: Collection<String>, at: Long): ScheduleResult = engine.reschedule(ids, at).also { arm() }

    /** Sets the alarm for what is left. Called after every change. */
    fun arm() = ScheduleAlarm.set(context, engine.nextWake())

    private suspend fun hand(item: ScheduledMessage, early: Boolean) {
        val thread = threadFor(item)
        val stored = try {
            val photo = item.attachment
            if (photo == null) sms.send(item.address, item.body, item.subId, thread)
            else {
                // The sender deletes the file it sent, and the batch shares one copy.
                val temp = withContext(Dispatchers.IO) { reporting("ScheduledSends.temp") { File(files, "send-" + item.id).also { File(photo).copyTo(it, overwrite = true) } }.getOrNull() }
                temp?.let { sender.send(listOf(item.address), item.body, it, item.subId, thread) }.also { if (it == null) temp?.delete() }
            }
        } catch (e: Exception) { ErrorReport.report("ScheduledSends.hand", e); null }
        if (stored != null) {
            val done = engine.handedOver(item.id) ?: item
            val timing = when {
                early -> "early"
                done.lateByMillis(System.currentTimeMillis()) > ScheduleRules.ON_TIME_GRACE_MILLIS -> "late"
                else -> "on_time"
            }
            Analytics.track(TelemetryEvent.SCHEDULED_MESSAGE_SENT, mapOf("timing" to timing))
            if (notifySent) notices.sent(done, late = timing == "late")
        } else {
            val failed = engine.notHandedOver(item.id) ?: item
            Analytics.track(TelemetryEvent.SCHEDULED_MESSAGE_NOT_SENT, mapOf("reason" to "not_stored"))
            notices.show(Step.Notice(NoticeKind.NOT_SENT_NO_SERVICE, listOf(failed)), notStored = true)
        }
    }

    private fun track(step: Step.Notice) {
        val reason = when (step.kind) { NoticeKind.LATE_ASK -> "late_ask"; NoticeKind.SIM_MISSING -> "sim_missing"; NoticeKind.NOT_SENT_NO_SERVICE -> "no_service" }
        Analytics.track(TelemetryEvent.SCHEDULED_MESSAGE_NOT_SENT, mapOf("reason" to reason))
    }

    /** Written in a conversation: that one. For several people: their group conversation, as Send does. */
    private fun threadFor(item: ScheduledMessage): Long? = item.threadId?.takeIf { it > 0 }
        ?: if (item.batch.size > 1) reporting("ScheduledSends.thread") { Telephony.Threads.getOrCreateThreadId(context, item.batch.toSet()) }.getOrNull() else null

    private fun conditions(): Conditions {
        val active = Sims.active(context).map { it.subId }.toSet()
        return Conditions(
            serviceUp = ::inService,
            // Without the phone permission the SIMs cannot be listed; then the chosen one is assumed to be there.
            simPresent = { sub -> sub == null || active.isEmpty() || sub in active },
            lateRule = lateRule,
        )
    }

    /**
     * Unknown counts as in service: the sender's own retries then handle a failure. Reading the service state needs
     * READ_PHONE_STATE (checked here); without location access Android returns it with the cell details removed,
     * which is all this needs, so the app does not ask for location.
     */
    @SuppressLint("MissingPermission") // READ_PHONE_STATE is checked just above the call; location is not needed
    private fun inService(subId: Int?): Boolean {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return true
        val state = reporting("ScheduledSends.service") {
            val phone = context.getSystemService(TelephonyManager::class.java) ?: return@reporting null
            (if (subId != null) phone.createForSubscriptionId(subId) else phone).serviceState?.state
        }.getOrNull() ?: return true
        return state == ServiceState.STATE_IN_SERVICE
    }

    /** Whether a text cut off mid-send reached the phone's message store: true, false, or null when it cannot tell. */
    private fun alreadySent(item: ScheduledMessage): Boolean? = reporting("ScheduledSends.sentBox") {
        val since = (item.claimedAt ?: item.dueAt) - 5_000
        if (item.attachment == null) {
            context.contentResolver.query(
                Telephony.Sms.CONTENT_URI, arrayOf(android.provider.BaseColumns._ID),
                "${Telephony.TextBasedSmsColumns.ADDRESS} = ? AND ${Telephony.TextBasedSmsColumns.BODY} = ? AND ${Telephony.TextBasedSmsColumns.DATE} >= ? " +
                    "AND ${Telephony.TextBasedSmsColumns.TYPE} <> ${Telephony.TextBasedSmsColumns.MESSAGE_TYPE_INBOX}",
                arrayOf(item.address, item.body, "$since"), null,
            )?.use { it.count > 0 }
        } else {
            // Picture messages store no address in the row; any outgoing one since the claim may be it, so ask.
            val any = context.contentResolver.query(
                Telephony.Mms.CONTENT_URI, arrayOf(android.provider.BaseColumns._ID),
                "${Telephony.BaseMmsColumns.MESSAGE_BOX} <> ${Telephony.BaseMmsColumns.MESSAGE_BOX_INBOX} AND ${Telephony.BaseMmsColumns.DATE} >= ?", arrayOf("${since / 1000}"), null,
            )?.use { it.count > 0 }
            if (any == false) false else null
        }
    }.getOrNull()

    /** Deletes picture copies no scheduled text uses any more. */
    private suspend fun cleanUp() = withContext(Dispatchers.IO) {
        val used = engine.items.value.mapNotNull { it.attachment }.toSet()
        val old = System.currentTimeMillis() - 10 * 60_000L
        // A "send-" copy belongs to a send under way; it is left alone until it is clearly abandoned.
        reporting("ScheduledSends.cleanUp") {
            files.listFiles()?.filter { it.path !in used && (!it.name.startsWith("send-") || it.lastModified() < old) }?.forEach { it.delete() }
        }
    }
}
