package com.mecres.smsorganizer.parse.community

import java.security.SecureRandom
import java.util.Random

/**
 * When the community work runs (Arif, 29 Dec 2026): once every 24 hours, at a time of day each phone picks at random
 * the first time and keeps. Nothing about it is time critical, so the queued contributions go and the community's
 * updates come in one go a day, and phones spread out over the day instead of all calling the server at once.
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

    /** The next time after [now] that falls on this phone's time of day: always within the next 24 hours. */
    fun nextRun(now: Long, offset: Long): Long = now - Math.floorMod(now - offset, DAY) + DAY
}
