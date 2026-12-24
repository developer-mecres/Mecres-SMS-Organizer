package com.mecres.core.common

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException

/**
 * Where caught exceptions go, so that handling one never hides it from crash reporting. The app sets [sink] once at
 * start. Only the exception's type and stack are passed on: messages can quote a text message or a file. Thread safe.
 */
object ErrorReport {
    private const val REPEAT_AFTER_MILLIS = 60 * 60 * 1000L

    /** What is sent: [where] caught an exception of [type] at [error]'s stack. */
    class Caught(val where: String, type: String, stack: Array<StackTraceElement>) : Exception("$type caught in $where") {
        init { stackTrace = stack }
    }

    private val sink = AtomicReference<(Caught) -> Unit> {}
    private val last = ConcurrentHashMap<String, Long>()
    @Volatile var clock: () -> Long = System::currentTimeMillis

    fun setSink(value: (Caught) -> Unit) { sink.set(value); last.clear() }

    /** The same failure in the same place is sent once an hour, so a failing loop cannot flood or drain the phone. */
    fun report(where: String, error: Throwable) {
        if (error is CancellationException) return
        val type = error.javaClass.name
        val now = clock()
        var due = false
        last.compute("$where|$type") { _, before -> if (before == null || now - before >= REPEAT_AFTER_MILLIS) now.also { due = true } else before }
        // Reporting must never become a second failure.
        if (due) runCatching { sink.get()(Caught(where, type, error.stackTrace)) }
    }
}

/** [runCatching] that also reports what it caught. */
inline fun <T> reporting(where: String, block: () -> T): Result<T> = runCatching(block).onFailure { ErrorReport.report(where, it) }
