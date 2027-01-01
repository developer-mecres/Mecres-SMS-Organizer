package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Runs the masker over a library of real-format bank texts that is kept OUT of this repo (its licence and its content
 * do not belong here). Point MECRES_SMS_SAMPLES at the library's all.jsonl to run it; skipped otherwise.
 *
 * For every text: nothing but allowed characters, no digit, no @, and none of the values the library lists for it
 * (amount, account digits, balance, merchant or payee name) left in the masked format.
 */
class MaskingCorpusTest {
    @Test fun noValueFromAnyLibraryTextSurvivesMasking() {
        val path = System.getenv("MECRES_SMS_SAMPLES")
        assumeTrue("MECRES_SMS_SAMPLES not set", path != null && File(path).exists())
        var total = 0
        var shareable = 0
        val leaks = mutableListOf<String>()
        File(path!!).forEachLine { line ->
            if (line.isBlank()) return@forEachLine
            val row = Json.parseToJsonElement(line).jsonObject
            val body = row["body"]?.jsonPrimitive?.content ?: return@forEachLine
            total++
            val out = TemplateMasker.mask(body)
            if (TemplateMasker.isShareable(out)) shareable++
            if (!TemplateMasker.ALLOWED.matches(out) || out.any(Char::isDigit) || '@' in out) leaks += "chars: ${row["id"]}"
            val expected = row["expected"] as? JsonObject ?: JsonObject(emptyMap())
            for (field in listOf("merchant", "account_last4", "amount", "balance", "reference")) {
                val v = (expected[field] as? JsonPrimitive)?.content?.lowercase()?.trim() ?: continue
                // Words of a name that are also ordinary message words ("atm", "bank") may stay; whole names may not.
                if (v.length >= 4 && v in out.lowercase() && v.split(" ").any { it !in Vocabulary.WORDS }) leaks += "$field: ${row["id"]}"
            }
        }
        println("MaskingCorpusTest: $total texts, ${shareable * 100 / maxOf(total, 1)}% shareable formats, ${leaks.size} leaks")
        assertThat(leaks).isEmpty()
    }
}
