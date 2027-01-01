package com.mecres.smsorganizer.parse.community

/**
 * How often the community sync runs: send what is queued, then download the community's updates (Arif, 30 Dec 2026:
 * "reduce the window from 24 hrs to 4 hours for now ... I will increase the limit back to 24 hrs when adoption
 * increases"). The Worker sets it in its signed /v1/formats list (syncIntervalHours), so moving to 24 hours needs no
 * app update; the app keeps the last value it was told, within [MIN_HOURS] to [MAX_HOURS].
 *
 * The Worker's per-phone daily limit follows the same rule as [dailyRequests]: one request per window (a part window
 * counts) plus 2 retries. Thread-safe: [remember] is one compare-and-set under a lock.
 */
object SyncInterval {
    const val DEFAULT_HOURS = 4
    const val MIN_HOURS = 1
    const val MAX_HOURS = 24
    private const val KEY = "sync_hours"
    private const val HOUR = 3_600_000L
    private val lock = Any()

    /** Hours kept within the bounds. */
    fun bounded(hours: Long): Int = hours.coerceIn(MIN_HOURS.toLong(), MAX_HOURS.toLong()).toInt()

    /** The interval this phone follows now: the last one the Worker sent, or [DEFAULT_HOURS]. */
    fun hoursOf(kv: KeyValue): Int = kv.get(KEY)?.toLongOrNull()?.let(::bounded) ?: DEFAULT_HOURS

    /** Keeps the Worker's interval. True when it changed, so the caller schedules the work again. */
    fun remember(kv: KeyValue, hours: Int): Boolean = synchronized(lock) {
        val next = bounded(hours.toLong())
        if (kv.get(KEY)?.toLongOrNull()?.let(::bounded) == next) return false
        kv.put(KEY, next.toString())
        true
    }

    fun periodMillis(hours: Int): Long = bounded(hours.toLong()) * HOUR

    /** Requests a phone may send in a UTC day at this interval, as the Worker counts them (8 at 4 hours, 3 at 24). */
    fun dailyRequests(hours: Int): Int {
        val h = bounded(hours.toLong())
        return (24 + h - 1) / h + 2
    }
}
