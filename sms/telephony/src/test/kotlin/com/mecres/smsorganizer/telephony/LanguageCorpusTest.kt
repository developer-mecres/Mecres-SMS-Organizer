package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.WordSignal
import com.mecres.smsorganizer.parse.IncomingText
import com.mecres.smsorganizer.parse.InMemoryAskedSenderStore
import com.mecres.smsorganizer.parse.InMemoryTemplateRuleStore
import com.mecres.smsorganizer.parse.InMemoryUserRuleStore
import com.mecres.smsorganizer.parse.ParsePipeline
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.scam.ScamInput
import com.mecres.smsorganizer.scam.ScamScorer
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.time.ZoneOffset

/** One payment text and one scam text per language: language, country, amount in minor units, both texts. */
class LanguageCorpusTest {
    private class Sample(val lang: String, val country: String, val minor: Long, val payment: String, val scam: String)

    private val samples: List<Sample> = javaClass.getResourceAsStream("/lang/samples.tsv")!!
        .bufferedReader().readLines().filter { it.isNotBlank() }.map {
            val p = it.split('\t')
            Sample(p[0], p[1], p[2].toLong(), p[3], p[4])
        }

    private val packs = RulePackSet.loadBundled()

    @Test
    fun everyLanguageWithWordsHasSamples() {
        assertWithMessage("samples").that(samples.map { it.lang }).containsExactlyElementsIn(Lexicon.languages.keys)
    }

    @Test
    fun paymentsBecomeTransactions() {
        val wrong = samples.mapNotNull { s ->
            val sender = if (s.country == "IN") "VM-HDFCBK-T" else "MYBANK"
            val facts = FactExtractor(packs, s.country).extract(sender, s.payment, NOW, NOW, NOW, ZoneOffset.UTC, false)
            val txn = facts.txn
            val pipeline = ParsePipeline(packs, InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), s.country)
            val category = runBlocking { pipeline.parse(IncomingText(SenderNormalizer.normalize(sender, s.country), s.payment, null)) }.category
            val ok = txn != null && txn.money.amountMinor == s.minor && txn.direction == Direction.OUT &&
                facts.account?.last4 == "1234" && category == Category.TRANSACTIONS
            if (ok) null else "${s.lang}: amount=${txn?.money?.amountMinor} dir=${txn?.direction} last4=${facts.account?.last4} cat=$category words=${Lexicon.find(s.payment).map { it.signal.name + ":" + s.payment.substring(it.start, it.end) }}"
        }
        assertWithMessage(wrong.joinToString("\n")).that(wrong).isEmpty()
    }

    @Test
    fun scamsAreFlaggedAndPaymentsAreNot() {
        val wrong = samples.flatMap { s ->
            val scam = ScamScorer.score(ScamInput("+15550100", true, false, s.scam))
            val real = ScamScorer.score(ScamInput("MYBANK", false, false, s.payment))
            listOfNotNull(
                "${s.lang}: scam missed ${scam.score} ${scam.signals}".takeUnless { scam.isScam },
                "${s.lang}: payment flagged ${real.signals}".takeIf { real.isScam },
            )
        }
        assertWithMessage(wrong.joinToString("\n")).that(wrong).isEmpty()
    }

    @Test
    fun englishStaysWithItsOwnRules() {
        val words = listOf("debit", "debited", "credit", "credited", "deposit", "deposited", "payment", "paid", "spent",
            "withdrawn", "transfer", "received", "purchase", "click", "congrats")
        for (w in words) assertWithMessage(w).that(Lexicon.signals(w)).containsNoneOf(WordSignal.DEBIT, WordSignal.CREDIT, WordSignal.VERIFY, WordSignal.PRIZE)
        val later = "Your account XX1234 will be debited USD 500.00 tomorrow"
        assertWithMessage("future debit").that(FactExtractor(packs, "US").extract("MYBANK", later, NOW, NOW, NOW, ZoneOffset.UTC, false).txn).isNull()
    }

    @Test
    fun chatsFailuresAndAdvertsAreNotPayments() {
        val texts = listOf(
            "Nos vemos mañana a las 8, trae la cuenta del restaurante", "明天晚上一起吃饭吗？", "कल शाम को मिलते हैं, खाना घर पर", "Привет! Как дела? Увидимся вечером",
            "Pago rechazado: cargo de 50,00 EUR en su tarjeta **1234", "Списание отклонено 500 руб. Карта *1234",
            "Oferta: compra hoy con 20% de descuento, desde 10,00 EUR. Saldo **1234", "आज ही ऑफर: ₹500 की छूट, खाता XX1234 से भुगतान किया तो",
        )
        for (t in texts) {
            val facts = FactExtractor(packs, "US").extract("MYBANK", t, NOW, NOW, NOW, ZoneOffset.UTC, false)
            assertWithMessage(t).that(facts.txn).isNull()
            assertWithMessage(t).that(ScamScorer.score(ScamInput("+15550100", true, true, t)).isScam).isFalse()
        }
    }

    private companion object { const val NOW = 1_798_800_000_000L }
}
