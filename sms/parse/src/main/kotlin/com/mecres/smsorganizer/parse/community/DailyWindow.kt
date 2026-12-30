package com.mecres.smsorganizer.parse.community

import java.security.SecureRandom
import java.util.Random

/**
 * When the community work runs (Arif, 29 Dec 2026): once a period ([SyncInterval], 4 hours for now, 24 later), at a
 * time each phone picks at random the first time and keeps. Nothing about it is time critical, so the queued
 * contributions go and the community's updates come in one go a period, and phones spread out over each period
 * instead of all calling the server at once. The phone's time of day is kept; within a shorter period it is its
 * remainder, so a phone at 05:17 UTC runs at 01:17, 05:17, 09:17 ... every 4 hours.
 */
object DailyWindow {
    const val DAY = 86_400_000L
    private const val KEY = "daily_offset"
    private val lock = Any()

    /** This phone's time of day, in milliseconds after midnight UTC, picked once with [random] and kept in [kv]. */
    fun offsetOf(kv: KeyValue, random: Random = SecureRandom()): Long = synchronized(lock) {
        kv.get(KEY)?.toLongOrNull()?.takeIf { it in 0 until DAY }
            ?: (random.nextLong().let { Math.floorMod(it, DAY) }).also { kv.put(KEY, it.toString()) }
    }

    /** The next time after [now] that falls on this phone's time in each [period]: always within the next period. */
    fun nextRun(now: Long, offset: Long, period: Long = DAY): Long {
        require(period > 0) { "period" }
        return now - Math.floorMod(now - offset, period) + period
    }
}
