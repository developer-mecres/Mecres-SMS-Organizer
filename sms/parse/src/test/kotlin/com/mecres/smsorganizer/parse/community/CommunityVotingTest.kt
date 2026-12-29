package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.SenderNormalizer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test

/**
 * Community voting on the phone (Arif, 29 Dec 2026): which questions the downloaded list holds, when the app may ask
 * one, and that a yes to the community's category is a vote.
 */
class CommunityVotingTest {
    private val text = "Rs.75 debited from A/c XX9999 on 01-01-27. Avl Bal Rs.10"
    private val hash = CorrectionTarget.formatHashOf(text)!!
    private val sender = SenderNormalizer.normalize("JD-HDFCBK-S", "IN")
    private val shop = "be168e41b9569a70d8de288e46a003d57196ba27931d1cc723d94605bcf41933" // swiggy instamart, UPI

    private fun list(questions: String, vendors: String = "[]", items: String = "[]") =
        CommunityFormats.parse("""{"version":5,"items":$items,"questions":$questions,"vendorQuestions":$vendors}""")!!

    // ---- The downloaded questions ----

    @Test fun anOpenQuestionCarriesNoAnswer() {
        val q = list("""[["HDFCBK","$hash","open"]]""").questionFor(sender, false, text)!!
        assertThat(q.disputed).isFalse()
        assertThat(q.counts).isEmpty()
    }

    @Test fun aDisputeCarriesItsCountsInOrder() {
        val q = list("""[["HDFCBK","$hash","disputed",[["transactions",4],["promotions",1]]]]""").questionFor(sender, false, text)!!
        assertThat(q.disputed).isTrue()
        assertThat(q.messageCounts()).containsExactly(Category.TRANSACTIONS to 4, Category.PROMOTIONS to 1).inOrder()
    }

    @Test fun contactsPhoneNumbersAndOtherFormatsAreNeverAsked() {
        val l = list("""[["HDFCBK","$hash","open"]]""")
        assertThat(l.questionFor(sender, true, text)).isNull()
        assertThat(l.questionFor(SenderNormalizer.normalize("+919876543210", "IN"), false, text)).isNull()
        assertThat(l.questionFor(sender, false, "Your parcel is out for delivery today, track it in the app")).isNull()
    }

    @Test fun junkRowsAreSkippedAndTheRestKept() {
        val l = list(
            """[["HDFCBK","$hash","open"],["bad id","$hash","open"],["HDFCBK","nothex","open"],["ICICIB","$hash","maybe"],
               ["AXISBK","$hash","disputed",[["nonsense",3],["transactions","x"]]],7,"x"]""",
        )
        assertThat(l.questionCount).isEqualTo(2)
        assertThat(l.questionFor(SenderNormalizer.normalize("VM-AXISBK", "IN"), false, text)!!.counts).isEmpty()
    }

    @Test fun aListWithoutQuestionsStillParses() {
        val l = CommunityFormats.parse("""{"version":5,"items":[]}""")!!
        assertThat(l.questionCount).isEqualTo(0)
        assertThat(l.vendorQuestion(shop)).isNull()
    }

    @Test fun shopQuestionsAreLookedUpByTheHashTheServerUses() {
        val l = list("[]", """[["$shop","disputed",[["groceries",4],["shopping",1]]]]""")
        assertThat(CommunityPayloads.vendorKey("Swiggy Instamart", "UPI")).isEqualTo(shop)
        assertThat(l.vendorQuestion(CommunityPayloads.vendorKey("Swiggy Instamart", "UPI")!!)!!.counts).containsExactly("groceries" to 4, "shopping" to 1).inOrder()
    }

    @Test fun shopNamesAreCleanedExactlyAsTheServerCleansThem() {
        // Each hash was computed by the Worker's own cleanName and vendorKey (backend/category-worker/src/core/rules.js).
        val server = mapOf(
            "  ZOMATO   Ltd " to "05b01f125aba8afa30af8d385fd609ea888c8902efdbae9518a2524ff4697dc8",
            "\uFF23\uFF41\uFF46é Noir" to "9089d150e657c19396ffda6b7a95d2ed135da72813711aa677c116e95dd7ad0c",
            "shop@okaxis" to "babe914ddda117e7a3d75b08efa38a5468c64017e1443e16f92771336ab77fdc",
            "Bharat\u00A0Petroleum" to "eaed77f1aee6f1a563c58fec2e1bb4b052d0196b9305d34e130e6b2cfbac4fde",
            "A1 Stores" to "de6610dd10d9d715e55fdeefbb5896c853e46b28a24cdcd28d725f0f376deca4",
        )
        for ((name, expected) in server) assertThat(CommunityPayloads.vendorKey(name, "UPI")).isEqualTo(expected)
    }

    @Test fun aNameThatCouldHoldANumberOrALinkHasNoKey() {
        for (bad in listOf("98765 43210", "http://shop", "www.shop.in", "x", "a".repeat(61), "shop<script>", null)) {
            assertThat(CommunityPayloads.cleanVendorName(bad)).isNull()
            assertThat(CommunityPayloads.vendorKey(bad, "UPI")).isNull()
        }
    }

    @Test fun aYesToTheSameCategoryIsSentAsAVote() {
        val r = CommunityPayloads.messageReport(sender, false, text, Category.TRANSACTIONS, Category.TRANSACTIONS, "IN", "en", "2026.12.29")!!
        assertThat(r.from).isEqualTo(Category.TRANSACTIONS)
        assertThat(r.to).isEqualTo(Category.TRANSACTIONS)
    }

    // ---- When the app may ask ----

    private val day = 86_400_000L
    private val noon = 1_800_000_000_000L / day * day + day / 2

    @Test fun atMostThreeQuestionsADay() {
        val asks = AskLimiter(MemoryKeyValue())
        val results = (1..5).map { asks.tryAsk("f:HDFCBK:$it", noon + it) }
        assertThat(results).containsExactly(true, true, true, false, false).inOrder()
        assertThat(asks.tryAsk("f:HDFCBK:9", noon + day)).isTrue() // the next day
    }

    @Test fun theSameQuestionIsNeverAskedTwiceEvenOnALaterDay() {
        val asks = AskLimiter(MemoryKeyValue())
        assertThat(asks.tryAsk("v:abc", noon)).isTrue()
        assertThat(asks.tryAsk("v:abc", noon + 1)).isFalse()
        assertThat(asks.tryAsk("v:abc", noon + 30 * day)).isFalse()
        assertThat(asks.wasAsked("v:abc")).isTrue()
    }

    @Test fun theDayFollowsThePhonesClockNotUtc() {
        val asks = AskLimiter(MemoryKeyValue(), zoneOffsetMillis = { 5 * 3_600_000L + 1_800_000L })
        val lateUtc = noon + 12 * 3_600_000L // 00:00 UTC is 05:30 the next day in India: a new day
        repeat(3) { assertThat(asks.tryAsk("k$it", noon + it)).isTrue() }
        // 18:29 UTC is 23:59 in India: same day, so no fourth question.
        assertThat(asks.tryAsk("k3", noon + 6 * 3_600_000L + 29 * 60_000L)).isFalse()
        assertThat(asks.tryAsk("k4", lateUtc)).isTrue()
    }

    @Test fun aClockSetBackDoesNotOpenUpMoreQuestions() {
        val asks = AskLimiter(MemoryKeyValue())
        repeat(3) { asks.tryAsk("k$it", noon) }
        assertThat(asks.tryAsk("k9", noon - day)).isFalse()
    }

    @Test fun theLimitSurvivesARestart() {
        val kv = MemoryKeyValue()
        repeat(3) { AskLimiter(kv).tryAsk("k$it", noon) }
        assertThat(AskLimiter(kv).tryAsk("k9", noon)).isFalse()
        assertThat(AskLimiter(kv).wasAsked("k1")).isTrue()
    }

    @Test fun clearForgetsEverything() {
        val asks = AskLimiter(MemoryKeyValue())
        repeat(3) { asks.tryAsk("k$it", noon) }
        asks.clear()
        assertThat(asks.tryAsk("k1", noon)).isTrue()
    }

    @Test fun oldAnswersAreForgottenSoTheRecordStaysSmall() {
        val kv = MemoryKeyValue()
        val asks = AskLimiter(kv)
        for (i in 0 until AskLimiter.MAX_REMEMBERED + 50) asks.tryAsk("k$i", noon + i * day)
        assertThat(asks.rememberedCount()).isEqualTo(AskLimiter.MAX_REMEMBERED)
        assertThat(asks.wasAsked("k0")).isFalse()
        assertThat(asks.wasAsked("k${AskLimiter.MAX_REMEMBERED + 49}")).isTrue()
        assertThat(kv.get("asked")!!.length).isLessThan(64 * 1024)
    }

    @Test fun aDamagedRecordIsStartedAgainNotACrash() {
        val kv = MemoryKeyValue()
        kv.put("asked", "garbage;;=x;k=notanumber")
        kv.put("ask_day", "x")
        kv.put("ask_count", "-5")
        val asks = AskLimiter(kv)
        assertThat(asks.tryAsk("k", noon)).isTrue()
        repeat(2) { asks.tryAsk("j$it", noon) }
        assertThat(asks.tryAsk("z", noon)).isFalse()
    }

    @Test fun questionsAskedAtOnceFromManyThreadsStillStopAtThree() {
        val asks = AskLimiter(MemoryKeyValue())
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val yes = AtomicInteger()
        repeat(40) { i -> pool.execute { start.await(); if (asks.tryAsk("k${i % 20}", noon)) yes.incrementAndGet() } }
        start.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
        assertThat(yes.get()).isEqualTo(3)
    }

    @Test fun whoMayBeAskedAboutAMessage() {
        val q = CommunityQuestion(disputed = false, counts = emptyList())
        fun may(question: CommunityQuestion? = q, current: Category = Category.PROMOTIONS, contact: Boolean = false, chose: Boolean = false, on: Boolean = true) =
            CommunityAsk.mayAskAboutMessage(question, current, contact, chose, on)
        assertThat(may()).isTrue()
        assertThat(may(question = null)).isFalse()
        assertThat(may(current = Category.OTP)).isFalse()
        assertThat(may(current = Category.PERSONAL)).isFalse()
        assertThat(may(contact = true)).isFalse()
        assertThat(may(chose = true)).isFalse()
        assertThat(may(on = false)).isFalse()
    }
}
