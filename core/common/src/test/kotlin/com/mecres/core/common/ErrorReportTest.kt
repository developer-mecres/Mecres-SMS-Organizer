package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException
import org.junit.After
import org.junit.Before
import org.junit.Test

/** A fake sink: nothing reaches Sentry. */
class ErrorReportTest {
    private val sent = CopyOnWriteArrayList<ErrorReport.Caught>()
    private var time = 0L

    @Before fun setUp() { ErrorReport.clock = { time }; ErrorReport.setSink { sent.add(it) } }
    @After fun tearDown() { ErrorReport.clock = System::currentTimeMillis; ErrorReport.setSink {} }

    @Test fun reportsTypeAndPlaceButNeverTheMessage() {
        assertThat(reporting("send") { error("OTP 123456") }.isFailure).isTrue()
        assertThat(sent.single().message).isEqualTo("java.lang.IllegalStateException caught in send")
        assertThat(sent.single().cause).isNull()
    }

    @Test fun repeatsAreHeldForAnHourAndCancellationIsNotAnError() {
        repeat(3) { ErrorReport.report("a", RuntimeException()) }
        ErrorReport.report("a", CancellationException())
        time += 60 * 60 * 1000L
        ErrorReport.report("a", RuntimeException())
        assertThat(sent).hasSize(2)
    }

    @Test fun manyThreadsSendOneReport() {
        List(16) { thread { repeat(200) { ErrorReport.report("b", RuntimeException()) } } }.forEach { it.join() }
        assertThat(sent).hasSize(1)
    }

    @Test fun aFailingSinkDoesNotThrow() {
        ErrorReport.setSink { throw IllegalStateException() }
        ErrorReport.report("c", RuntimeException())
    }
}
