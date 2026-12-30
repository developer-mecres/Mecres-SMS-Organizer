package com.mecres.smsorganizer.schedule

/** Which scheduled texts belong where on screen. Addresses are compared as given: the app stores them normalised. */
object ScheduleMatch {
    /**
     * The scheduled texts to show in the conversation [threadId] with [people], one list per batch, soonest first:
     * those written in it, and those written in New message for exactly the same people.
     */
    fun forConversation(items: List<ScheduledMessage>, threadId: Long, people: Set<String>): List<List<ScheduledMessage>> =
        items.filter { item ->
            when {
                item.threadId != null -> item.threadId == threadId
                people.size == 1 -> item.batch.size == 1 && item.address in people
                else -> item.batch.toSet() == people
            }
        }.groupBy { it.batchId }.values.sortedBy { batch -> batch.minOf { it.dueAt } }

    /** One entry per batch for the Scheduled messages list: those that need the user first, then by time. */
    fun forList(items: List<ScheduledMessage>): List<List<ScheduledMessage>> =
        items.groupBy { it.batchId }.values.sortedWith(compareBy({ batch -> if (batch.any { it.needsUser }) 0 else 1 }, { batch -> batch.minOf { it.dueAt } }))
}

/** Waiting for the user's answer: late, SIM missing or not sent. */
val ScheduledMessage.needsUser: Boolean
    get() = state == ScheduleState.LATE_ASK || state == ScheduleState.SIM_MISSING || state == ScheduleState.FAILED
