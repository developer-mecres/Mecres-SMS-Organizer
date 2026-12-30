package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.SenderNormalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test

class CommunityPayloadsTest {
    private fun sender(raw: String) = SenderNormalizer.normalize(raw, "IN")
    private val bankText = "Rs.1,250.00 debited from A/c XX1234 on 12-12-26 to VPA rahul.sharma@okaxis. Avl Bal Rs.5,000.50 - HDFC Bank"

    private fun report(raw: String = "VM-HDFCBK-T", body: String = bankText, from: Category = Category.PROMOTIONS, to: Category = Category.TRANSACTIONS, contact: Boolean = false) =
        CommunityPayloads.messageReport(sender(raw), contact, body, from, to, country = "IN", locale = "en", app = "2026.12.29")

    @Test fun businessSenderGetsAReportWithOnlyTheMaskedFormat() {
        val r = report()!!
        assertThat(r.sender).isEqualTo("HDFCBK")
        assertThat(r.template).isEqualTo(TemplateMasker.mask(bankText))
        val json = Json.parseToJsonElement(r.toJson()).jsonObject
        assertThat(json.keys).containsExactly("sender", "template", "from", "to", "country", "locale", "app")
        assertThat(json["from"]!!.jsonPrimitive.content).isEqualTo("promotions")
        assertThat(json["to"]!!.jsonPrimitive.content).isEqualTo("transactions")
        // Nothing personal from the text is in what is sent.
        for (secret in listOf("1,250", "1234", "rahul", "sharma", "okaxis", "5,000")) assertThat(r.toJson().lowercase()).doesNotContain(secret)
    }

    @Test fun peopleAndContactsAreNeverReported() {
        assertThat(report(raw = "+919876543210")).isNull()
        assertThat(report(raw = "9876543210")).isNull()
        assertThat(report(raw = "someone@example.com")).isNull()
        assertThat(report(raw = "AX-HDFCBK", contact = true)).isNull()
    }

    @Test fun shortCodesAndBrandSendersAreReported() {
        assertThat(report(raw = "57575")!!.sender).isEqualTo("57575")
        assertThat(report(raw = "Amazon")!!.sender).isEqualTo("AMAZON")
    }

    @Test fun nothingIsReportedWhenTheFormatSaysTooLittle() {
        assertThat(report(body = "प्रिय अरिफ, आपके खाते में 500 रुपये जमा हुए")).isNull()
        // A yes to the same category is a vote now (Arif, 29 Dec 2026), so it is reported.
        assertThat(report(from = Category.TRANSACTIONS, to = Category.TRANSACTIONS)).isNotNull()
        assertThat(report(to = Category.UNKNOWN)).isNull()
    }

    @Test fun wireNamesRoundTripAndUnknownIsNeverOnTheWire() {
        for (c in Category.entries.filter { it != Category.UNKNOWN }) assertThat(CategoryWire.parse(CategoryWire.name(c)!!)).isEqualTo(c)
        assertThat(CategoryWire.name(Category.UNKNOWN)).isNull()
        assertThat(CategoryWire.parse("nonsense")).isNull()
    }

    @Test fun theDailyBatchCarriesItsVersionConsentVersionAndDeviceHashButNoSecret() {
        val body = CommunityPayloads.contribution(votes = emptyList(), reports = listOf(report()!!.toJson()), consentVersion = "2026-12-29", device = "a".repeat(64))
        val json = Json.parseToJsonElement(body).jsonObject
        assertThat(json.keys).containsExactly("v", "votes", "reports", "consent", "device")
        assertThat(json["v"]!!.jsonPrimitive.content).isEqualTo("1")
        assertThat(json["consent"]!!.jsonPrimitive.content).isEqualTo("2026-12-29")
    }

    @Test fun merchantUpiIdsAreSharedButPersonToPersonIdsAreNot() {
        assertThat(MerchantVpa.isLikelyMerchant("swiggy.rzp@axisbank")).isTrue()
        assertThat(MerchantVpa.isLikelyMerchant("paytmqr2810050501011abcd@paytm")).isTrue()
        assertThat(MerchantVpa.isLikelyMerchant("shop@okbizaxis")).isTrue()
        assertThat(MerchantVpa.isLikelyMerchant("bharatpe.90012345@icici")).isTrue()
        assertThat(MerchantVpa.isLikelyMerchant("rahul.sharma@okaxis")).isFalse()
        assertThat(MerchantVpa.isLikelyMerchant("9876543210@ybl")).isFalse()
        assertThat(MerchantVpa.isLikelyMerchant("priya@oksbi")).isFalse()
        assertThat(MerchantVpa.isLikelyMerchant("")).isFalse()
        assertThat(MerchantVpa.isLikelyMerchant("no-at-sign")).isFalse()
    }
}
