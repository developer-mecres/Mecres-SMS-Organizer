package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

class SelfHealingLockTest {
    private val lock = SelfHealingLock("test", limitMillis = 1_000, graceMillis = 100)

    @Test fun aHungStepIsCancelledAndTheNextOneRuns() = runTest {
        val hung = async { runCatching { lock.withLock { awaitCancellation() } } }
        assertThat(lock.withLock { "next" }).isEqualTo("next")
        assertThat(hung.await().exceptionOrNull()).isInstanceOf(StuckException::class.java)
    }

    @Test fun takingItTwiceEndsInsteadOfDeadlocking() = runTest {
        val result = runCatching { lock.withLock { lock.withLock { } } }
        assertThat(result.exceptionOrNull()).isInstanceOf(StuckException::class.java)
        assertThat(lock.withLock { 1 }).isEqualTo(1)
    }

    @Test fun aStepThatIgnoresCancellationIsAbandoned() = runTest {
        val wedged = launch { runCatching { lock.withLock { withContext(NonCancellable) { delay(60_000) } } } }
        testScheduler.runCurrent()
        assertThat(lock.withLock { "through" }).isEqualTo("through")
        assertThat(testScheduler.currentTime).isLessThan(3_000L)
        wedged.join()
    }

    @Test fun aLongQueueStillRunsOneAtATime() = runTest {
        var inside = 0
        var most = 0
        val out = List(20) { n -> async { lock.withLock { most = maxOf(most, ++inside); delay(500); inside--; n } } }.awaitAll()
        assertThat(out).isEqualTo((0..19).toList())
        assertThat(most).isEqualTo(1)
    }

    /** A null result is a result, not a timeout. */
    @Test fun nullIsReturned() = runTest { assertThat(lock.withLock<String?> { null }).isNull() }
}
