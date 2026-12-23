package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ParsePipelineTest {
    private class FakeClassifier(var result: Classification) : TextClassifier {
        var calls = 0
        override suspend fun classify(text: String, language: String?): Classification { calls++; return result }
    }
    private class FakeExtractor(var json: String) : TextExtractor {
        var calls = 0
        override suspend fun extract(text: String): String { calls++; return json }
    }

    private val templates = InMemoryTemplateRuleStore()
    private val userRules = InMemoryUserRuleStore()
    private val asked = InMemoryAskedSenderStore()
    private val classifier = FakeClassifier(Classification(Category.PERSONAL, 0.95f))
    private val extractor = FakeExtractor("{}")

    private fun pipeline(c: TextClassifier? = classifier, e: TextExtractor? = extractor) = ParsePipeline(
        packs = RulePackSet.loadBundled(), templates = templates, userRules = userRules,
        classifier = c, extractor = e, askedSenders = asked, homeCountry = "IN",
    )

    private fun incoming(sender: String, body: String, home: String = "IN") =
        IncomingText(SenderNormalizer.normalize(sender, home), body, language = null)

    private val bankText = "Rs.1,250.00 debited from A/c XX1234 on 12-12-26 to VPA swiggy@icici. Avl Bal Rs.10,000.00. Not you? Call 18002586161 -HDFC Bank"

    @Test fun otpIsDetectedFirstAndSkipsModels() = runTest {
        val r = pipeline().parse(incoming("AX-HDFCBK-S", "482910 is your OTP for login. Do not share it with anyone. -HDFC Bank"))
        assertThat(r.category).isEqualTo(Category.OTP)
        assertThat(r.otpCode).isEqualTo("482910")
        assertThat(classifier.calls).isEqualTo(0)
    }

    @Test fun rulePackMatchExtractsAndSkipsModels() = runTest {
        val r = pipeline().parse(incoming("VM-HDFCBK", bankText))
        assertThat(r.category).isEqualTo(Category.TRANSACTIONS)
        assertThat(r.source).isEqualTo(ParseSource.RULE_PACK)
        assertThat(r.extraction!!.amount).isEqualTo("1250.00")
        assertThat(r.extraction!!.accountLast4).isEqualTo("1234")
        assertThat(r.extraction!!.upiId).isEqualTo("swiggy@icici")
        assertThat(classifier.calls).isEqualTo(0)
        assertThat(extractor.calls).isEqualTo(0)
    }

    @Test fun secondMessageWithSameTemplateUsesTheCache() = runTest {
        val p = pipeline()
        p.parse(incoming("VM-HDFCBK", bankText))
        val again = bankText.replace("1,250.00", "75.00").replace("XX1234", "XX5555").replace("swiggy@icici", "zomato@hdfc")
        val r = p.parse(incoming("VM-HDFCBK", again))
        assertThat(r.source).isEqualTo(ParseSource.TEMPLATE_CACHE)
        assertThat(r.extraction!!.amount).isEqualTo("75.00")
        assertThat(r.extraction!!.accountLast4).isEqualTo("5555")
        assertThat(r.extraction!!.upiId).isEqualTo("zomato@hdfc")
    }

    @Test fun userRuleWinsOverClassifier() = runTest {
        userRules.save(UserRule(senderPattern = "+919876500000", category = Category.SERVICES))
        val r = pipeline().parse(incoming("+919876500000", "Your society maintenance for December is pending"))
        assertThat(r.category).isEqualTo(Category.SERVICES)
        assertThat(r.source).isEqualTo(ParseSource.USER_RULE)
        assertThat(classifier.calls).isEqualTo(0)
    }

    @Test fun classifierDecidesWhenNoRuleMatches() = runTest {
        classifier.result = Classification(Category.PERSONAL, 0.91f)
        val r = pipeline().parse(incoming("+919812345678", "Reached home, call you later"))
        assertThat(r.category).isEqualTo(Category.PERSONAL)
        assertThat(r.source).isEqualTo(ParseSource.CLASSIFIER)
        assertThat(r.askUser).isFalse()
    }

    @Test fun llmExtractionIsValidatedAndGeneralized() = runTest {
        classifier.result = Classification(Category.TRANSACTIONS, 0.93f)
        val body = "Txn of INR 640.00 done on card ending 7788 at CAFE NOIR. Limit left INR 52,300.00"
        extractor.json = """{"type":"CARD_SPEND","amount":"640.00","currency":"INR","account_last4":"7788","merchant":"CAFE NOIR"}"""
        val p = pipeline()
        val r = p.parse(incoming("JM-NEWBNK", body))
        assertThat(r.source).isEqualTo(ParseSource.LLM)
        assertThat(r.extraction!!.merchant).isEqualTo("CAFE NOIR")
        // Same template next time: no model call.
        extractor.calls = 0
        val r2 = p.parse(incoming("JM-NEWBNK", body.replace("640.00", "99.00").replace("7788", "1212")))
        assertThat(r2.source).isEqualTo(ParseSource.TEMPLATE_CACHE)
        assertThat(r2.extraction!!.amount).isEqualTo("99.00")
        assertThat(r2.extraction!!.accountLast4).isEqualTo("1212")
        assertThat(extractor.calls).isEqualTo(0)
    }

    @Test fun inventedLlmNumbersAreDiscarded() = runTest {
        classifier.result = Classification(Category.TRANSACTIONS, 0.93f)
        extractor.json = """{"type":"CARD_SPEND","amount":"6400.00","currency":"INR"}"""
        val r = pipeline().parse(incoming("JM-NEWBNK", "Txn of INR 640.00 done on card ending 7788 at CAFE NOIR"))
        assertThat(r.extraction).isNull()
        assertThat(r.category).isEqualTo(Category.TRANSACTIONS)
    }

    @Test fun lowConfidenceAsksOncePerSender() = runTest {
        classifier.result = Classification(Category.PERSONAL, 0.41f)
        val p = pipeline()
        assertThat(p.parse(incoming("+919811111111", "Your appointment is confirmed")).askUser).isTrue()
        assertThat(p.parse(incoming("+919811111111", "Reminder about tomorrow")).askUser).isFalse()
        assertThat(p.parse(incoming("+919822222222", "Hello there")).askUser).isTrue()
    }

    @Test fun answeringTheQuestionCreatesAUserRule() = runTest {
        val p = pipeline()
        val sender = SenderNormalizer.normalize("+919811111111", "IN")
        p.learn(sender, Category.SERVICES)
        assertThat(userRules.find(sender)!!.category).isEqualTo(Category.SERVICES)
        assertThat(p.parse(IncomingText(sender, "anything", null)).category).isEqualTo(Category.SERVICES)
    }

    @Test fun regexFallbackWhenNoModelIsAvailable() = runTest {
        val p = pipeline(c = null, e = null)
        val promo = p.parse(incoming("JD-MYNTRA-P", "FLAT 60% OFF on winter wear! Shop now at https://myntr.it/abc T&C"))
        assertThat(promo.category).isEqualTo(Category.PROMOTIONS)
        val personal = p.parse(incoming("+919812345678", "ok see you at 7"))
        assertThat(personal.category).isEqualTo(Category.PERSONAL)
        assertThat(personal.source).isEqualTo(ParseSource.REGEX_FALLBACK)
    }

    @Test fun aBusinessTextFromAPhoneNumberWithAnOptOutLineIsNotPersonal() = runTest {
        val p = pipeline(c = null, e = null)
        assertThat(p.parse(incoming("+14155550100", "Your account statement is ready. Reply STOP to unsubscribe", "US")).category).isEqualTo(Category.SERVICES)
        assertThat(p.parse(incoming("+14155550100", "Stop by the shop when you can", "US")).category).isEqualTo(Category.PERSONAL)
    }

    @Test fun dltPromotionalSuffixHintsPromotions() = runTest {
        val p = pipeline(c = null, e = null)
        assertThat(p.parse(incoming("JD-SHOPPY-P", "New arrivals this weekend")).category).isEqualTo(Category.PROMOTIONS)
        assertThat(p.parse(incoming("VK-UIDAI-G", "Your Aadhaar update request is received")).category).isEqualTo(Category.GOVERNMENT)
    }

    @Test fun resultCarriesTemplateHashAndParserVersion() = runTest {
        val r = pipeline().parse(incoming("VM-HDFCBK", bankText))
        assertThat(r.templateHash).isEqualTo(TemplateFingerprint.hash(bankText))
        assertThat(r.parserVersion).isEqualTo(ParsePipeline.PARSER_VERSION)
    }
}
