package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.WordSignal
import com.mecres.smsorganizer.otp.OtpDetector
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

    @Test
    fun codesBillsOrdersAndGovernmentAreSortedInEveryLanguage() {
        val rows = javaClass.getResourceAsStream("/lang/categories.tsv")!!.bufferedReader().readLines().filter { it.isNotBlank() }.map { it.split('\t') }
        assertWithMessage("rows").that(rows.map { it[0] }).containsExactlyElementsIn(Lexicon.languages.keys)
        val wanted = listOf(Category.OTP, Category.SERVICES, Category.SERVICES, Category.GOVERNMENT)
        val wrong = rows.flatMap { row ->
            val pipeline = ParsePipeline(packs, InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), "US")
            row.drop(1).mapIndexedNotNull { i, text ->
                val result = runBlocking { pipeline.parse(IncomingText(SenderNormalizer.normalize("NOTICE", "US"), text, null)) }
                val facts = FactExtractor(packs, "US").extract("NOTICE", text, NOW, NOW, NOW, ZoneOffset.UTC, false)
                val ok = result.category == wanted[i] && (i != 0 || result.otpCode == "482913") && facts.txn == null
                if (ok) null else "${row[0]}: want ${wanted[i]} got ${result.category} code=${result.otpCode} paid=${facts.txn != null} words=${Lexicon.find(text).map { it.signal.name + ":" + text.substring(it.start, it.end) }} | $text"
            }
        }
        assertWithMessage(wrong.joinToString("\n")).that(wrong).isEmpty()
    }

    @Test
    fun chatWithTheNewWordsStaysPersonalAndHasNoCode() {
        val texts = listOf(
            "Ya llegó tu paquete a mi casa, pásate cuando puedas", "你的快递我帮你拿了", "Votre colis est chez moi, passe ce soir",
            "Gaur eta bihar etxean nago, etorri nahi duzunean", "Domani vado in comune di mattina, ci vediamo dopo",
        )
        val pipeline = ParsePipeline(packs, InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), "US")
        for (t in texts) {
            val result = runBlocking { pipeline.parse(IncomingText(SenderNormalizer.normalize("+15550100", "US"), t, null)) }
            assertWithMessage(t).that(result.category).isEqualTo(Category.PERSONAL)
        }
        for (t in listOf("Список: код 4829 руб", "رمز الخصم 1234 SAR", "Карта *4829, пароль не нужен", "我的验证码问题解决了，2026年见")) {
            assertWithMessage(t).that(OtpDetector.detect(t)).isNull()
        }
    }

    @Test
    fun aBalanceTextWithoutAPaymentUpdatesTheBalanceOnly() {
        val facts = FactExtractor(packs, "ES").extract("MYBANK", "Saldo de su cuenta **1234: 8.000,00 EUR", NOW, NOW, NOW, ZoneOffset.UTC, false)
        assertWithMessage("balance").that(facts.balance?.available?.amountMinor).isEqualTo(800000L)
        assertWithMessage("no payment").that(facts.txn).isNull()
    }

    private companion object { const val NOW = 1_798_800_000_000L }
}
