package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.model.Category
import org.junit.Test

/** Handoff 8.4: India, US, UK packs shipped inside the app; every rule carries examples that are checked here. */
class RulePackTest {
    private val packs = RulePackSet.loadBundled()

    @Test fun v1ShipsIndiaUsAndUk() {
        assertThat(packs.countries).containsExactly("IN", "US", "GB")
    }

    @Test fun everyRuleHasAUniqueIdAndAtLeastOneExample() {
        val ids = mutableSetOf<String>()
        for (pack in packs.all) for (rule in pack.rules) {
            assertWithMessage("duplicate id ${rule.id}").that(ids.add(rule.id)).isTrue()
            assertWithMessage("${rule.id} has no examples").that(rule.examples).isNotEmpty()
        }
    }

    @Test fun everyExampleMatchesItsOwnRuleAndExtractsWhatItSays() {
        for (pack in packs.all) for (rule in pack.rules) for (ex in rule.examples) {
            val m = rule.match(ex.text)
            assertWithMessage("${rule.id} does not match: ${ex.text}").that(m).isNotNull()
            for ((field, expected) in ex.expect) {
                assertWithMessage("${rule.id} field $field").that(m!!.fields[field]).isEqualTo(expected)
            }
        }
    }

    @Test fun everyExampleIsMatchedFirstByItsOwnRule() {
        for (pack in packs.all) for (rule in pack.rules) for (ex in rule.examples) {
            assertWithMessage("first match for '${ex.text}'").that(pack.firstMatch(ex.text)?.rule?.id).isEqualTo(rule.id)
        }
    }

    @Test fun coverageOfRequiredKinds() {
        val india = packs.forCountry("IN")!!.rules.map { it.kind }.toSet()
        assertThat(india).containsAtLeast(
            RuleKind.DEBIT, RuleKind.CREDIT, RuleKind.CARD_SPEND, RuleKind.UPI_DEBIT, RuleKind.BALANCE,
            RuleKind.EPF_BALANCE, RuleKind.BILL_DUE, RuleKind.BOOKING_TRAIN, RuleKind.BOOKING_FLIGHT,
            RuleKind.GOVERNMENT, RuleKind.DELIVERY, RuleKind.PROMOTION,
        )
        val us = packs.forCountry("US")!!.rules.map { it.kind }.toSet()
        assertThat(us).containsAtLeast(RuleKind.ZELLE, RuleKind.CARD_SPEND, RuleKind.ACH, RuleKind.BILL_DUE, RuleKind.GOVERNMENT, RuleKind.DELIVERY)
        val uk = packs.forCountry("GB")!!.rules.map { it.kind }.toSet()
        assertThat(uk).containsAtLeast(RuleKind.FASTER_PAYMENT, RuleKind.DIRECT_DEBIT, RuleKind.CARD_SPEND, RuleKind.GOVERNMENT, RuleKind.DELIVERY)
    }

    @Test fun categoriesAreChipCategories() {
        for (pack in packs.all) for (rule in pack.rules) assertThat(rule.category).isNotEqualTo(Category.UNKNOWN)
    }

    @Test fun anOptOutLineAloneDoesNotMakeATransactionalTextAPromotion() {
        val us = packs.forCountry("US")!!
        val bill = "This is a courtesy reminder that you have a balance due with Test Clinic. Reply STOP to end."
        val visit = "Your appointment is today between 9 AM and 11 AM.\nReply STOP to unsubscribe"
        assertThat(us.firstMatch(bill)?.rule?.category).isNotEqualTo(Category.PROMOTIONS)
        assertThat(us.firstMatch(visit)?.rule?.category).isNotEqualTo(Category.PROMOTIONS)
        assertThat(us.firstMatch("New menu this week. Reply STOP to unsubscribe")?.rule?.category).isEqualTo(Category.PROMOTIONS)
    }

    @Test fun packVersionIsPositive() {
        for (pack in packs.all) assertThat(pack.version).isAtLeast(1)
    }
}
