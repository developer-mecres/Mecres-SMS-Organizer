package com.mecres.smsorganizer

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.scam.LinkPolicy
import com.mecres.smsorganizer.telephony.FactExtractor
import com.mecres.smsorganizer.telephony.MessageSorter
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Anyone can send this phone any text, so no text may make reading it slow (a pattern that backtracks would freeze
 * the list and drain the battery). The limit is generous for a slow build machine; a healthy run takes milliseconds.
 */
@RunWith(RobolectricTestRunner::class)
class HostileTextSpeedTest {
    private val long = 20_000
    private val inputs = listOf(
        "a.".repeat(long / 2), "a-".repeat(long / 2), "1".repeat(long), "1,".repeat(long / 2), " ".repeat(long), "Rs.".repeat(long / 3),
        "http://" + "a".repeat(long), "call " + "+1".repeat(long / 2), "your account ".repeat(long / 13), "debited 1 ".repeat(long / 10),
        "due on 01/".repeat(long / 10), "OTP ".repeat(long / 4), "www." + "a.".repeat(long / 2) + "com", "\u0915".repeat(long),
    )

    private fun timed(what: String, work: () -> Unit) {
        val start = System.nanoTime()
        try { work() } catch (e: StackOverflowError) { throw AssertionError("$what overflowed") }
        assertWithMessage(what).that((System.nanoTime() - start) / 1_000_000).isLessThan(2_000L)
    }

    @Test fun linksSortingAndFactsStayFast() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sorter = MessageSorter(context)
        val facts = FactExtractor(RulePackSet.loadBundled(), "IN")
        runBlocking { sorter.sort(0, "AD-HDFCBK", "warm up", false) }
        inputs.forEachIndexed { n, text ->
            val label = "input $n (${text.take(12)})"
            timed("code $label") { com.mecres.smsorganizer.otp.OtpDetector.detect(text) }
            timed("links $label") { LinkPolicy.segments(text, true) }
            timed("sorting $label") { runBlocking { sorter.sort(n + 1L, "AD-HDFCBK", text, false) } }
            timed("facts $label") { facts.extract("AD-HDFCBK", text, 0, 0, 0, ZoneId.of("UTC"), false) }
        }
    }
}
