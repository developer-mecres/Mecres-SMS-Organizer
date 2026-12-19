package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertWithMessage
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.Test

/**
 * Release gate (handoff 8): precision >= 0.95 and recall >= 0.90 on Transactions and OTP per country,
 * amount exact-match >= 0.98. The corpus in test resources is SYNTHETIC (written for the scaffold, no real
 * messages); replace it with scrubbed real samples (section 13) before the gate means anything.
 * Runs with rules only (no models), the worst case on a phone without any model.
 */
class GoldenCorpusTest {
    @Serializable
    data class Sample(val sender: String, val body: String, val category: String, val amount: String? = null)

    private val json = Json { ignoreUnknownKeys = false }

    private fun load(country: String): List<Sample> =
        javaClass.getResourceAsStream("/corpus/$country/samples.jsonl")!!.bufferedReader().readLines()
            .filter { it.isNotBlank() }.map { json.decodeFromString(Sample.serializer(), it) }

    private fun pipeline(home: String) = ParsePipeline(
        RulePackSet.loadBundled(), InMemoryTemplateRuleStore(), InMemoryUserRuleStore(),
        classifier = null, extractor = null, askedSenders = InMemoryAskedSenderStore(), homeCountry = home,
    )

    private fun gate(country: String) = runBlocking {
        val samples = load(country)
        val p = pipeline(country)
        val results = samples.map { it to p.parse(IncomingText(SenderNormalizer.normalize(it.sender, country), it.body, null)) }
        for (cat in listOf(Category.TRANSACTIONS, Category.OTP)) {
            val tp = results.count { (s, r) -> s.category == cat.name && r.category == cat }
            val fp = results.count { (s, r) -> s.category != cat.name && r.category == cat }
            val fn = results.count { (s, r) -> s.category == cat.name && r.category != cat }
            val precision = if (tp + fp == 0) 1.0 else tp.toDouble() / (tp + fp)
            val recall = if (tp + fn == 0) 1.0 else tp.toDouble() / (tp + fn)
            val misses = results.filter { (s, r) -> (s.category == cat.name) != (r.category == cat) }.map { it.first.body }
            assertWithMessage("$country $cat precision; misses=$misses").that(precision).isAtLeast(0.95)
            assertWithMessage("$country $cat recall; misses=$misses").that(recall).isAtLeast(0.90)
        }
        val withAmount = results.filter { it.first.amount != null }
        val exact = withAmount.count { (s, r) -> r.extraction?.amount == s.amount }
        assertWithMessage("$country amount exact match").that(exact.toDouble() / withAmount.size).isAtLeast(0.98)
    }

    @Test fun india() = gate("IN")
    @Test fun unitedStates() = gate("US")
    @Test fun unitedKingdom() = gate("GB")
}
