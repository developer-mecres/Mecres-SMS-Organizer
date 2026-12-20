package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.otp.OtpDetector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** Review 2026-12-19: edge cases found in the functionality and thread-safety review. */
class ParseEdgeCasesTest {
    @Test fun wordsEndingInRsAreNotRupees() {
        assertThat(AmountParser.findAll("Delivered in 2 hours 30 minutes")).isEmpty()
        assertThat(AmountParser.findAll("Thanks, yours 500 times")).isEmpty()
        assertThat(AmountParser.findAll("Paid Rs.500 to Ravi").single().money.amountMinor).isEqualTo(50000)
        assertThat(AmountParser.findAll("INR 1,23,456.78 debited").single().money.amountMinor).isEqualTo(12345678)
    }

    @Test fun threeDecimalAmountsAreNotCutShort() {
        assertThat(AmountParser.findAll("USD 10.999 charged")).isEmpty()
    }

    @Test fun otpWithAHyphenOrSpaceInTheMiddle() {
        assertThat(OtpDetector.detect("Your WhatsApp code: 123-456")?.code).isEqualTo("123456")
        assertThat(OtpDetector.detect("Your Instagram code is 123 456.")?.code).isEqualTo("123456")
    }

    @Test fun phoneNumberPartsAreNotCodes() {
        assertThat(OtpDetector.detect("Call 1800-123-4567 if you did not request the code")).isNull()
        assertThat(OtpDetector.detect("OTP sent to +91 98765 43210")).isNull()
        assertThat(OtpDetector.detect("Your OTP is 482910. Call 1800-123-4567 for help")?.code).isEqualTo("482910")
    }

    @Test fun emptyAndVeryLongTexts() {
        assertThat(OtpDetector.detect("")).isNull()
        val long = "Your OTP is 7731. " + "lorem ipsum ".repeat(1000)
        assertThat(OtpDetector.detect(long)?.code).isEqualTo("7731")
        assertThat(TemplateFingerprint.hash("")).hasLength(64)
    }

    @Test fun ukNumberWrittenWithTheTrunkZeroAfterTheCountryCode() {
        val n = SenderNormalizer.normalize("+44 (0)7700 900123", "IN")
        assertThat(n.addressNorm).isEqualTo("+447700900123")
        assertThat(n.country).isEqualTo("GB")
    }

    @Test fun blankSenderDoesNotCrash() {
        assertThat(SenderNormalizer.normalize("", "IN").addressNorm).isEmpty()
        assertThat(SenderNormalizer.normalize("   ", "IN").addressNorm).isEmpty()
    }

    @Test fun blankMerchantFromTheModelIsRejected() {
        val msg = "Rs.250.00 spent on card XX1234 at CAFE NOIR"
        assertThat(ExtractionValidator.validate("""{"type":"CARD_SPEND","amount":"250.00","currency":"INR","merchant":""}""", msg)).isNull()
        assertThat(ExtractionValidator.validate("""{"type":"CARD_SPEND","amount":"250.00","currency":"INR","merchant":"  "}""", msg)).isNull()
    }

    private val sender = SenderNormalizer.normalize("VM-SHOPIN", "IN")

    private fun pipeline(templates: TemplateRuleStore, classifier: TextClassifier?, extractor: TextExtractor?) =
        ParsePipeline(RulePackSet(emptyList()), templates, InMemoryUserRuleStore(), classifier, extractor, InMemoryAskedSenderStore(), "IN")

    @Test fun damagedStoredTemplateDoesNotCrash() = runBlocking {
        val body = "Your parcel of Rs.499 is out for delivery"
        val store = InMemoryTemplateRuleStore()
        store.put(TemplateRule(TemplateFingerprint.hash(body), Category.SERVICES, 0.95f, TemplateSource.LLM, ExtractionType.DELIVERY, "INR",
            mapOf("amount" to "AMT:x", "merchant" to "BOGUS:0", "pnr" to "NUM")))
        val r = pipeline(store, null, null).parse(IncomingText(sender, body, "en"))
        assertThat(r.source).isEqualTo(ParseSource.TEMPLATE_CACHE)
        assertThat(r.extraction?.amount).isNull()
    }

    @Test fun scamScoreSurvivesTheTemplateCache() = runBlocking {
        val classifier = object : TextClassifier {
            override suspend fun classify(text: String, language: String?) = Classification(Category.TRANSACTIONS, 0.8f, scamScore = 0.92f)
        }
        val extractor = object : TextExtractor {
            override suspend fun extract(text: String) = """{"type":"DEBIT","amount":"5000","currency":"INR"}"""
        }
        val store = InMemoryTemplateRuleStore()
        val p = pipeline(store, classifier, extractor)
        val first = p.parse(IncomingText(sender, "Your account is blocked. Pay Rs.5000 now at bit.ly/x1", "en"))
        assertThat(first.scamScore).isWithin(0.001f).of(0.92f)
        val second = p.parse(IncomingText(sender, "Your account is blocked. Pay Rs.7000 now at bit.ly/y2", "en"))
        assertThat(second.source).isEqualTo(ParseSource.TEMPLATE_CACHE)
        assertThat(second.scamScore).isWithin(0.001f).of(0.92f)
    }

    @Test fun concurrentCacheHitsAreAllCounted() = runBlocking {
        val body = "Parcel AWB 77812 delivered today"
        val store = InMemoryTemplateRuleStore()
        val hash = TemplateFingerprint.hash(body)
        store.put(TemplateRule(hash, Category.SERVICES, 0.95f, TemplateSource.PACK, ExtractionType.DELIVERY, null, emptyMap()))
        val p = pipeline(store, null, null)
        (1..500).map { async(Dispatchers.Default) { p.parse(IncomingText(sender, body, "en")) } }.awaitAll()
        assertThat(store.get(hash)!!.hits).isEqualTo(500)
    }
}
