package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.ErrorReport
import com.mecres.smsorganizer.model.Category
import java.io.File
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SortCacheTest {
    @get:Rule val folder = TemporaryFolder()
    private val file by lazy { File(folder.root, "sorted.bin") }
    private val otp = Sorted(Category.OTP, "482913", isScam = false)
    private val scam = Sorted(Category.SERVICES, null, isScam = true)
    private val reported = mutableListOf<String>()

    /** A local sink: nothing from a test reaches Sentry. */
    @Before fun catchReports() = ErrorReport.setSink { reported += it.where }
    @After fun stopCatching() = ErrorReport.setSink { }

    private fun open(stamp: String = "1|IN") = SortCache(file, stamp)
    private fun SortCache.put(body: String, value: Sorted) { this[key("AD-BANK", body, false)] = value }
    private fun SortCache.find(body: String) = this[key("AD-BANK", body, false)]

    @Test fun resultsSurviveARestartWithoutTheCode() {
        open().apply { put("one", otp); put("two", scam); save(complete = true) }
        val again = open()
        assertThat(again.startedEmpty()).isFalse()
        assertThat(again.find("one")).isEqualTo(Sorted(Category.OTP, null, isScam = false, isOtp = true))
        assertThat(again.find("two")).isEqualTo(scam)
        assertThat(again.find("three")).isNull()
        assertThat(String(file.readBytes(), Charsets.ISO_8859_1)).doesNotContain("482913")
    }

    @Test fun anotherVersionOfTheRulesStartsAgain() {
        open("1|IN").apply { put("one", otp); save(complete = true) }
        assertThat(open("2|IN").find("one")).isNull()
        assertThat(reported).isEmpty()
    }

    @Test fun aDamagedFileIsReportedAndReplaced() {
        open().apply { put("one", otp); save(complete = true) }
        file.writeBytes(file.readBytes().copyOf(file.length().toInt() - 3))
        val damaged = open()
        assertThat(damaged.find("one")).isNull()
        assertThat(reported).containsExactly("SortCache.1")
        damaged.put("one", otp)
        damaged.save(complete = true)
        assertThat(open().find("one")?.isOtp).isTrue()
    }

    @Test fun senderContactAndTextAllCount() {
        val cache = open()
        val keys = listOf(cache.key("ab", "c", false), cache.key("a", "bc", false), cache.key("ab", "c", true), cache.key("ab", "d", false))
        assertThat(keys.toSet()).hasSize(4)
        assertThat(cache.key("ab", "c", false)).isEqualTo(keys[0])
    }

    /** A half-finished reading must not forget the rest; a whole one drops deleted conversations. */
    @Test fun onlyACompleteReadingForgetsUnusedEntries() {
        open().apply { put("one", otp); put("two", scam); save(complete = true) }
        open().apply { put("three", scam); save(complete = false) }
        open().apply {
            assertThat(find("one")).isNotNull()
            assertThat(find("two")).isNotNull()
        }
        open().apply { find("one"); put("four", scam); save(complete = true) }
        val last = open()
        assertThat(last.find("one")).isNotNull()
        assertThat(last.find("two")).isNull()
        assertThat(last.find("four")).isNotNull()
    }

    @Test fun nothingNewMeansNoWrite() {
        open().apply { put("one", otp); save(complete = true) }
        file.setLastModified(1_000)
        open().apply { find("one"); save(complete = true) }
        assertThat(file.lastModified()).isEqualTo(1_000)
    }

    @Test fun manyThreadsLoseNothing() {
        val cache = open()
        val go = CountDownLatch(1)
        val threads = (0 until 8).map { t -> thread { go.await(); repeat(200) { cache.put("$t-$it", scam); if (it % 50 == 0) cache.save(complete = true) } } }
        go.countDown()
        threads.forEach { it.join(20_000) }
        cache.save(complete = true)
        val again = open()
        for (t in 0 until 8) repeat(200) { assertThat(again.find("$t-$it")).isNotNull() }
    }
}
