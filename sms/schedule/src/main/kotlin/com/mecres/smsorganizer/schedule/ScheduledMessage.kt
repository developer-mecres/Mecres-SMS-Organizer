package com.mecres.smsorganizer.schedule

import kotlinx.serialization.Serializable

/**
 * Where a scheduled text stands. A text that has been handed to the phone's own sending is removed from the schedule:
 * from then on it is an ordinary message in the Sent box (or Not sent there, with the usual Retry).
 */
@Serializable
enum class ScheduleState {
    /** Waiting for its time. */
    PENDING,
    /** Claimed at its time and being handed to the sender. */
    SENDING,
    /** Its time came with no signal; sent as soon as there is service, for up to two hours. */
    WAITING_SERVICE,
    /** Its time passed while the phone was off; waits for the user's Send now or Don't send. */
    LATE_ASK,
    /** The SIM it was to go from is not in the phone; waits for the user to choose another SIM. */
    SIM_MISSING,
    /** It could not be sent; waits for Retry, Edit or Delete. */
    FAILED,
}

@Serializable
enum class FailReason { NO_SERVICE, NOT_STORED }

/**
 * One scheduled text to one person. A text for several people is one item each, sharing [batchId] and [batch], so
 * each person's copy can be sent, fail, be edited or deleted on its own (group messages go one by one, owner decision
 * 30 Dec 2026). [attachment] is the app's own copy of a picture (MMS, beta); [threadId] is the conversation it was
 * written in, when known. Times are epoch milliseconds.
 */
@Serializable
data class ScheduledMessage(
    val id: String,
    val batchId: String,
    val address: String,
    val batch: List<String>,
    val body: String,
    val attachment: String? = null,
    val subId: Int? = null,
    val threadId: Long? = null,
    val dueAt: Long,
    val createdAt: Long,
    val exact: Boolean,
    val state: ScheduleState = ScheduleState.PENDING,
    val waitingSince: Long? = null,
    val claimedAt: Long? = null,
    val failReason: FailReason? = null,
) {
    fun lateByMillis(now: Long): Long = now - dueAt
    /** Whether the user can still change it (not while it is being sent). */
    val editable: Boolean get() = state != ScheduleState.SENDING
}

/** What the composer asks for. [to] may repeat a person; each distinct one gets one text. */
data class NewSchedule(
    val to: List<String>,
    val body: String,
    val at: Long,
    val subId: Int?,
    val attachment: String?,
    val threadId: Long?,
    /** Whether exact timing ("Alarms and reminders") was allowed when it was scheduled; shown as "may go a few minutes late". */
    val exact: Boolean,
)

sealed interface ScheduleResult {
    data class Scheduled(val batchId: String, val items: List<ScheduledMessage>) : ScheduleResult
    data class Invalid(val check: TimeCheck) : ScheduleResult
    data object Empty : ScheduleResult
    data object NoRecipients : ScheduleResult
    data object TooLong : ScheduleResult
    data object TooMany : ScheduleResult
    /** One of the texts is being sent right now and cannot be changed. */
    data object Busy : ScheduleResult
    data object NotFound : ScheduleResult
    data object SaveFailed : ScheduleResult
}

/** The phone's state when an alarm fires. */
data class Conditions(
    /** Whether the SIM with this subscription id (null: the system default) has service now. */
    val serviceUp: (Int?) -> Boolean,
    /** Whether this subscription id is in the phone now; null always is. */
    val simPresent: (Int?) -> Boolean,
    val lateRule: LateRule,
)

enum class NoticeKind { LATE_ASK, SIM_MISSING, NOT_SENT_NO_SERVICE }

/** What the caller does after [ScheduleEngine.due]. */
sealed interface Step {
    /** Hand [item] to the sender, then call [ScheduleEngine.handedOver] or [ScheduleEngine.notHandedOver]. */
    data class Send(val item: ScheduledMessage) : Step
    /** Tell the user; [items] share one batch. */
    data class Notice(val kind: NoticeKind, val items: List<ScheduledMessage>) : Step
}
