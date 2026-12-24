package com.mecres.core.common

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

/** A step under a [SelfHealingLock] ran past its limit and was cancelled. */
class StuckException(where: String) : IllegalStateException("stuck: $where")

/**
 * A coroutine mutex that cannot stay stuck.
 *
 * A holder running longer than [limitMillis] is cancelled, which frees the lock (this also ends a deadlock from
 * taking the same lock twice). A holder that ignores cancellation, such as a blocking call that never returns,
 * is abandoned: waiters move to a fresh lock. Both are reported.
 */
class SelfHealingLock(private val name: String, private val limitMillis: Long = 30_000, private val graceMillis: Long = 5_000) {
    @Volatile private var mutex = Mutex()
    /** Goes up each time the lock is taken, so a waiter can tell a stuck holder from a long queue. */
    @Volatile private var turns = 0L

    private class Done<T>(val value: T)

    suspend fun <T> withLock(block: suspend () -> T): T {
        val held = acquire()
        try {
            val done = withTimeoutOrNull(limitMillis) { Done(block()) }
            if (done != null) return done.value
            throw StuckException(name).also { ErrorReport.report("SelfHealingLock.$name", it) }
        } finally {
            held.unlock()
        }
    }

    private suspend fun acquire(): Mutex {
        while (true) {
            val current = mutex
            val seen = turns
            if (withTimeoutOrNull(limitMillis + graceMillis) { current.lock() } != null) {
                if (current === mutex) {
                    turns++
                    return current
                }
                current.unlock() // replaced while we waited
            } else if (turns == seen) {
                replace(current)
            }
        }
    }

    private fun replace(stuck: Mutex) = synchronized(this) {
        if (mutex === stuck) {
            mutex = Mutex()
            ErrorReport.report("SelfHealingLock.$name.abandoned", StuckException(name))
        }
    }
}
