package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

class ShareLogTest {
    private val dir: File = Files.createTempDirectory("sharelog").toFile()
    private var now = 1_000_000L
    private fun log() = ShareLog(File(dir, "log.jsonl")) { now }
    private val payload = """{"sender":"HDFCBK","template":"<AMT> debited from a/c <ACCT>","from":"promotions","to":"transactions"}"""

    @Test fun queuedEntriesWaitForTheHoldSoUndoCanCancelThem() {
        val log = log()
        val id = log.enqueue(ShareKind.MESSAGE, "k1", payload, holdMillis = 60_000)!!
        assertThat(log.due(max = 20)).isEmpty()
        assertThat(log.cancel(id)).isTrue()
        now += 61_000
        assertThat(log.due(max = 20)).isEmpty()
        assertThat(log.entries()).isEmpty()
    }

    @Test fun dueEntriesAreSentOnceAndStayVisibleAsSent() {
        val log = log()
        val id = log.enqueue(ShareKind.MESSAGE, "k1", payload, holdMillis = 0)!!
        assertThat(log.due(max = 20).map { it.id }).containsExactly(id)
        log.markSent(listOf(id))
        assertThat(log.due(max = 20)).isEmpty()
        val shown = log.entries().single()
        assertThat(shown.status).isEqualTo(ShareStatus.SENT)
        assertThat(shown.payload).isEqualTo(payload)
        assertThat(log.cancel(id)).isFalse() // sent is sent
    }

    @Test fun aNewerCorrectionOfTheSameFormatReplacesTheWaitingOne() {
        val log = log()
        log.enqueue(ShareKind.MESSAGE, "k1", payload, holdMillis = 0)
        log.enqueue(ShareKind.MESSAGE, "k1", payload.replace("transactions", "services"), holdMillis = 0)
        assertThat(log.due(max = 20).map { it.payload }).containsExactly(payload.replace("transactions", "services"))
    }

    @Test fun survivesRestartAndIgnoresDamagedLines() {
        log().enqueue(ShareKind.SPEND, "s1", """{"vendor":"cafe noir","rail":"CARD","category":"food_dining"}""", holdMillis = 0)
        File(dir, "log.jsonl").appendText("not json\n{\"half\":\n")
        val again = log()
        assertThat(again.due(max = 20).map { it.kind }).containsExactly(ShareKind.SPEND)
    }

    @Test fun dailyCapStopsAFloodFromOnePhone() {
        val log = log()
        repeat(ShareLog.DAILY_CAP) { assertThat(log.enqueue(ShareKind.MESSAGE, "k$it", payload, 0)).isNotNull() }
        assertThat(log.enqueue(ShareKind.MESSAGE, "extra", payload, 0)).isNull()
        now += 24 * 3_600_000L + 1
        assertThat(log.enqueue(ShareKind.MESSAGE, "next-day", payload, 0)).isNotNull()
    }

    @Test fun failedSendsBackOffAndRejectedOnesAreNeverRetried() {
        val log = log()
        val a = log.enqueue(ShareKind.MESSAGE, "a", payload, 0)!!
        val b = log.enqueue(ShareKind.MESSAGE, "b", payload, 0)!!
        log.markFailed(listOf(a))
        log.markRejected(listOf(b))
        assertThat(log.due(max = 20)).isEmpty()
        now += ShareLog.RETRY_MILLIS + 1
        assertThat(log.due(max = 20).map { it.id }).containsExactly(a)
        assertThat(log.entries().first { it.id == b }.status).isEqualTo(ShareStatus.REJECTED)
    }

    @Test fun turningSharingOffDropsWhatWasNotSentButKeepsTheRecordOfWhatWas() {
        val log = log()
        val sent = log.enqueue(ShareKind.MESSAGE, "a", payload, 0)!!
        log.markSent(listOf(sent))
        log.enqueue(ShareKind.MESSAGE, "b", payload, 0)
        log.dropPending()
        assertThat(log.entries().map { it.id }).containsExactly(sent)
        log.clear()
        assertThat(log.entries()).isEmpty()
        assertThat(File(dir, "log.jsonl").exists()).isFalse()
    }

    @Test fun historyIsBoundedAndNewestFirst() {
        val log = log()
        repeat(ShareLog.MAX_ENTRIES + 30) {
            now += 24 * 3_600_000L // a new day each time, so the daily cap does not stop it
            log.enqueue(ShareKind.MESSAGE, "k$it", payload, 0)?.let { id -> log.markSent(listOf(id)) }
        }
        val all = log.entries()
        assertThat(all.size).isEqualTo(ShareLog.MAX_ENTRIES)
        assertThat(all.first().createdAt).isGreaterThan(all.last().createdAt)
    }

    @Test fun exportIsTheExactPayloadsAsJson() {
        val log = log()
        log.markSent(listOf(log.enqueue(ShareKind.MESSAGE, "a", payload, 0)!!))
        val export = log.export()
        assertThat(export).contains(payload)
        assertThat(export).startsWith("[")
    }

    @Test fun parallelWritersLoseNothing() {
        val log = log()
        val pool = Executors.newFixedThreadPool(8)
        val go = CountDownLatch(1)
        repeat(40) { i -> pool.execute { go.await(); log.enqueue(ShareKind.MESSAGE, "k$i", payload, 0) } }
        go.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
        assertThat(log.due(max = 100)).hasSize(40)
        assertThat(log().due(max = 100)).hasSize(40) // and all of it reached the file
    }

    // Found on the emulator, 30 Dec 2026: two quick changes to one shop, then Undo, left nothing queued (and the mark
    // on). Undo of the second change must bring back the first one's waiting entry, exactly as it was.
    @Test fun undoOfAChangeThatReplacedAWaitingEntryBringsTheEarlierOneBack() {
        val log = log()
        val first = log.enqueue(ShareKind.SPEND, "s|cafe", """{"vendor":"cafe","rail":"UPI","category":"food_dining"}""", 0)!!
        now += 1000
        val second = log.enqueue(ShareKind.SPEND, "s|cafe", """{"vendor":"cafe","rail":"UPI","category":"shopping"}""", 0)!!
        assertThat(log.entries().single().id).isEqualTo(second)
        assertThat(log.cancel(second)).isTrue()
        val back = log.entries().single()
        assertThat(back.id).isEqualTo(first)
        assertThat(back.payload).contains("food_dining")
        assertThat(back.status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun undoBringsNothingBackWhenTheEarlierEntryHadAlreadyGone() {
        val log = log()
        val first = log.enqueue(ShareKind.SPEND, "s|cafe", """{"vendor":"cafe","rail":"UPI","category":"food_dining"}""", 0)!!
        log.markSent(listOf(first))
        val second = log.enqueue(ShareKind.SPEND, "s|cafe", """{"vendor":"cafe","rail":"UPI","category":"shopping"}""", 0)!!
        assertThat(log.cancel(second)).isTrue()
        assertThat(log.entries().map { it.id }).containsExactly(first)
        assertThat(log.entries().single().status).isEqualTo(ShareStatus.SENT)
    }

    @Test fun threeQuickChangesUndoneOneByOneUnwindInOrder() {
        val log = log()
        val a = log.enqueue(ShareKind.SPEND, "s|cafe", """{"category":"food_dining"}""", 0)!!
        val b = log.enqueue(ShareKind.SPEND, "s|cafe", """{"category":"shopping"}""", 0)!!
        val c = log.enqueue(ShareKind.SPEND, "s|cafe", """{"category":"health"}""", 0)!!
        log.cancel(c)
        assertThat(log.entries().single().id).isEqualTo(b)
        log.cancel(b)
        assertThat(log.entries().single().id).isEqualTo(a)
        log.cancel(a)
        assertThat(log.entries()).isEmpty()
    }
}
