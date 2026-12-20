package com.mecres.smsorganizer.telephony

enum class IngestDecision { STORE, DROP, IGNORE_NOT_DEFAULT }

/** Handoff 4: blocked senders are dropped before writing; without the SMS role nothing is written or read. */
object IngestPolicy {
    fun decide(holdsRole: Boolean, senderBlocked: Boolean): IngestDecision = when {
        !holdsRole -> IngestDecision.IGNORE_NOT_DEFAULT
        senderBlocked -> IngestDecision.DROP
        else -> IngestDecision.STORE
    }
}

/**
 * The radio can deliver the same SMS twice (lost acknowledgement). A copy is the same sender, the same body and
 * the same sent time (from the PDU) seen in the last few minutes; it is not written again.
 */
object DuplicateDelivery {
    const val WINDOW_MILLIS = 5 * 60_000L

    data class Recent(val address: String, val body: String, val sentAtMillis: Long, val receivedAtMillis: Long)

    fun isDuplicate(address: String, body: String, sentAtMillis: Long, nowMillis: Long, recent: List<Recent>): Boolean =
        sentAtMillis > 0 && recent.any { r ->
            r.address == address && r.body == body && r.sentAtMillis == sentAtMillis && nowMillis - r.receivedAtMillis in 0..WINDOW_MILLIS
        }
}

/** Catches provider changes made while the app was not running (delta by MAX(_id)). */
object DeltaSync {
    fun selection(lastMaxId: Long): Pair<String, Array<String>> = "_id > ?" to arrayOf(lastMaxId.toString())
}

sealed interface SimChoice {
    data object Ask : SimChoice
    data class Use(val subscriptionId: Int) : SimChoice
    data object SystemDefault : SimChoice
}

/** Default SIM setting: Ask every time (default) or a fixed SIM; a removed SIM falls back to asking. */
object SimChooser {
    fun choose(activeSubIds: List<Int>, defaultSim: Int?): SimChoice = when {
        activeSubIds.isEmpty() -> SimChoice.SystemDefault
        activeSubIds.size == 1 -> SimChoice.Use(activeSubIds.single())
        defaultSim != null && defaultSim in activeSubIds -> SimChoice.Use(defaultSim)
        else -> SimChoice.Ask
    }
}

/** Failed sends retry up to 3 times with backoff, then "Not sent, tap to retry" (handoff 12). */
object SendRetry {
    const val MAX_ATTEMPTS = 3
    fun shouldRetry(attempts: Int) = attempts < MAX_ATTEMPTS
    fun backoffMillis(attempt: Int): Long = 30_000L shl (attempt - 1).coerceIn(0, 5)
}
