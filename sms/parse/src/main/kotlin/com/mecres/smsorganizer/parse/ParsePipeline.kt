package com.mecres.smsorganizer.parse

import com.mecres.core.common.ErrorReport
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.otp.OtpDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

data class IncomingText(val sender: NormalizedSender, val body: String, val language: String?)

data class Classification(val category: Category, val confidence: Float, val scamScore: Float = 0f)

/** On-device classifier (distilled multilingual MiniLM, LiteRT). Fake in unit tests. */
interface TextClassifier { suspend fun classify(text: String, language: String?): Classification }

/** On-device extractor (Gemini Nano or Gemma 3 270M). Returns raw JSON that is validated before use. */
interface TextExtractor { suspend fun extract(text: String): String }

enum class ParseSource { OTP_RULE, TEMPLATE_CACHE, USER_RULE, RULE_PACK, CLASSIFIER, LLM, REGEX_FALLBACK }

enum class TemplateSource { PACK, LLM, USER }

/** A learned template: category + where each field sits ("AMT:0", "ACCT:0") or a fixed value ("=CAFE NOIR"). */
data class TemplateRule(
    val templateHash: String,
    val category: Category,
    val confidence: Float,
    val source: TemplateSource,
    val type: ExtractionType? = null,
    val currency: String? = null,
    val fieldMap: Map<String, String> = emptyMap(),
    val hits: Int = 0,
    /** Scam score of the message the template was learned from, so a cache hit keeps the warning. */
    val scamScore: Float = 0f,
)

data class UserRule(val senderPattern: String, val category: Category, val createdAtMillis: Long = 0)

interface TemplateRuleStore {
    fun get(hash: String): TemplateRule?
    fun put(rule: TemplateRule)
    /** Counts one cache hit. Implementations must do this atomically (concurrent parses of the same template). */
    fun recordHit(hash: String)
}
interface UserRuleStore { fun find(sender: NormalizedSender): UserRule?; fun save(rule: UserRule) }
/** Remembers which senders were already asked the learn-once question. */
interface AskedSenderStore { fun markAsked(senderPattern: String): Boolean }

class InMemoryTemplateRuleStore : TemplateRuleStore {
    private val m = ConcurrentHashMap<String, TemplateRule>()
    override fun get(hash: String) = m[hash]
    override fun put(rule: TemplateRule) { m[rule.templateHash] = rule }
    override fun recordHit(hash: String) { m.computeIfPresent(hash) { _, r -> r.copy(hits = r.hits + 1) } }
}
class InMemoryUserRuleStore : UserRuleStore {
    private val m = ConcurrentHashMap<String, UserRule>()
    override fun find(sender: NormalizedSender) = m[sender.addressNorm]
    override fun save(rule: UserRule) { m[rule.senderPattern] = rule }
}
class InMemoryAskedSenderStore : AskedSenderStore {
    private val s = ConcurrentHashMap.newKeySet<String>()
    override fun markAsked(senderPattern: String) = s.add(senderPattern)
}

data class ParseResult(
    val category: Category,
    val confidence: Float,
    val source: ParseSource,
    val extraction: Extraction?,
    val templateHash: String,
    val askUser: Boolean,
    val otpCode: String? = null,
    val scamScore: Float = 0f,
    val parserVersion: Int = ParsePipeline.PARSER_VERSION,
)

/**
 * Handoff 8: OTP rule, template cache, user rules, country packs, classifier, LLM extractor (validated), learn-once,
 * regex fallback. Each stage stops the pipeline when confident. Nothing here touches the network.
 */
class ParsePipeline(
    private val packs: RulePackSet,
    private val templates: TemplateRuleStore,
    private val userRules: UserRuleStore,
    private val classifier: TextClassifier?,
    private val extractor: TextExtractor?,
    private val askedSenders: AskedSenderStore,
    private val homeCountry: String,
    private val modelDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val modelScope = CoroutineScope(SupervisorJob() + modelDispatcher)

    suspend fun parse(msg: IncomingText): ParseResult {
        val body = msg.body
        val hash = TemplateFingerprint.hash(body)
        fun result(cat: Category, conf: Float, src: ParseSource, ex: Extraction? = null, scam: Float = 0f) =
            ParseResult(cat, conf, src, ex, hash, askUser = false, scamScore = scam)

        OtpDetector.detect(body)?.let { return result(Category.OTP, 0.99f, ParseSource.OTP_RULE).copy(otpCode = it.code) }

        templates.get(hash)?.takeIf { it.confidence >= TEMPLATE_CONFIDENCE }?.let { t ->
            templates.recordHit(hash)
            return result(t.category, t.confidence, ParseSource.TEMPLATE_CACHE, applyTemplate(t, body), scam = t.scamScore)
        }

        val userRule = userRules.find(msg.sender)
        if (userRule != null) return result(userRule.category, 1f, ParseSource.USER_RULE)

        val pack = packs.forCountry(msg.sender.country ?: homeCountry) ?: packs.forCountry(homeCountry)
        pack?.firstMatch(body)?.let { m ->
            val ex = m.extraction()
            templates.put(generalize(hash, m.rule.category, PACK_CONFIDENCE, TemplateSource.PACK, ex, body))
            return result(m.rule.category, PACK_CONFIDENCE, ParseSource.RULE_PACK, ex)
        }

        // A model that is missing, still downloading, out of memory, failing or hanging must never lose the message
        // or stall the receiver (offline review O-10, O-11): fall back to the stage below.
        val c = classifier?.let { m -> guarded(CLASSIFY_TIMEOUT_MS) { m.classify(body, msg.language) } } ?: return fallback(msg, hash)
        var out = result(c.category, c.confidence, ParseSource.CLASSIFIER, scam = c.scamScore)
        if (extractor != null && c.category in EXTRACT_CATEGORIES) {
            val raw = guarded(EXTRACT_TIMEOUT_MS) { extractor.extract(body) }
            val ex = raw?.let { ExtractionValidator.validate(it, body) }
            if (ex != null) {
                templates.put(generalize(hash, c.category, LLM_CONFIDENCE, TemplateSource.LLM, ex, body).copy(scamScore = c.scamScore))
                out = out.copy(source = ParseSource.LLM, extraction = ex)
            }
        }
        val ask = c.confidence < ASK_BELOW && askedSenders.markAsked(msg.sender.addressNorm)
        return out.copy(askUser = ask)
    }

    /** Learn-once answer: applied to past and future messages from this sender. Ask at most once per sender. */
    fun learn(sender: NormalizedSender, category: Category, nowMillis: Long = 0) {
        userRules.save(UserRule(sender.addressNorm, category, nowMillis))
        askedSenders.markAsked(sender.addressNorm)
    }

    /**
     * Null on timeout or any failure of the model. The model runs detached on [modelDispatcher], so even a blocking
     * native call that ignores cancellation is abandoned at the timeout instead of holding the receiver.
     * Real time, not the caller's clock. Cancellation of the caller still propagates.
     */
    private suspend fun <T> guarded(timeoutMs: Long, block: suspend () -> T): T? = try {
        withContext(modelDispatcher) {
            val job = modelScope.async { block() }
            withTimeoutOrNull(timeoutMs) { job.await() } ?: run { job.cancel(); null }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) { ErrorReport.report("ParsePipeline.1", e);
        null
    } catch (e: OutOfMemoryError) { ErrorReport.report("ParsePipeline.2", e);
        null // a large model on a low-RAM phone: rules and fallback still sort the message
    }

    private fun fallback(msg: IncomingText, hash: String): ParseResult {
        val s = msg.sender
        val (cat, conf) = when {
            s.dlt?.type == DltType.PROMOTIONAL -> Category.PROMOTIONS to 0.7f
            s.dlt?.type == DltType.GOVERNMENT -> Category.GOVERNMENT to 0.7f
            PROMO_HINT.containsMatchIn(msg.body) -> Category.PROMOTIONS to 0.6f
            // Businesses also text from phone numbers; an opt-out line means it is not from a person.
            s.kind == SenderKind.PHONE && !OPT_OUT_HINT.containsMatchIn(msg.body) -> Category.PERSONAL to 0.6f
            else -> Category.SERVICES to 0.5f
        }
        return ParseResult(cat, conf, ParseSource.REGEX_FALLBACK, null, hash, askUser = false)
    }

    private fun generalize(hash: String, cat: Category, conf: Float, src: TemplateSource, ex: Extraction, body: String): TemplateRule {
        val ph = TemplateFingerprint.placeholders(body)
        val byType = ph.groupBy { it.type }
        val map = LinkedHashMap<String, String>()
        for (field in Extraction.FIELDS) {
            val v = ex.field(field) ?: continue
            val slot = when (field) {
                "amount", "balance", "limit_remaining" -> byType[PlaceholderType.AMT]?.indexOfFirst { AmountParser.appearsIn(v, it.value) }?.takeIf { it >= 0 }?.let { "AMT:$it" }
                "account_last4" -> byType[PlaceholderType.ACCT]?.indexOfFirst { it.value == v }?.takeIf { it >= 0 }?.let { "ACCT:$it" }
                    ?: byType[PlaceholderType.NUM]?.indexOfFirst { it.value == v }?.takeIf { it >= 0 }?.let { "NUM:$it" }
                "upi_id" -> byType[PlaceholderType.UPI]?.indexOfFirst { it.value.equals(v, true) }?.takeIf { it >= 0 }?.let { "UPI:$it" }
                "pnr" -> byType[PlaceholderType.NUM]?.indexOfFirst { it.value == v }?.takeIf { it >= 0 }?.let { "NUM:$it" }
                else -> null
            } ?: if (body.contains(v, ignoreCase = true) && field !in DATE_FIELDS) "=$v" else null
            if (slot != null) map[field] = slot
        }
        return TemplateRule(hash, cat, conf, src, ex.type, ex.currency, map)
    }

    private fun applyTemplate(t: TemplateRule, body: String): Extraction? {
        val type = t.type ?: return null
        val byType = TemplateFingerprint.placeholders(body).groupBy { it.type }
        val fields = LinkedHashMap<String, String>()
        for ((field, slot) in t.fieldMap) {
            if (slot.startsWith("=")) { fields[field] = slot.drop(1); continue }
            // Stored rows come from the database: a damaged slot is skipped, never a crash.
            val parts = slot.split(":")
            val type = parts.getOrNull(0)?.let { n -> PlaceholderType.entries.firstOrNull { it.name == n } } ?: continue
            val idx = parts.getOrNull(1)?.toIntOrNull() ?: continue
            val p = byType[type]?.getOrNull(idx) ?: continue
            fields[field] = when (p.type) {
                PlaceholderType.AMT -> AmountParser.findAll(p.value).firstOrNull()?.money?.toDecimalString() ?: continue
                PlaceholderType.UPI -> p.value.lowercase()
                else -> p.value
            }
        }
        return Extraction.of(type, t.currency, fields)
    }

    companion object {
        const val PARSER_VERSION = 1
        const val TEMPLATE_CONFIDENCE = 0.9f
        const val PACK_CONFIDENCE = 0.95f
        const val LLM_CONFIDENCE = 0.9f
        const val ASK_BELOW = 0.6f
        /** The SMS receiver has about 10 s in total (goAsync); the models get a share each. CHECK AT BUILD on a low-end phone. */
        const val CLASSIFY_TIMEOUT_MS = 1_500L
        const val EXTRACT_TIMEOUT_MS = 4_000L
        private val EXTRACT_CATEGORIES = setOf(Category.TRANSACTIONS, Category.SERVICES)
        private val DATE_FIELDS = setOf("due_date", "travel_date")
        private val OPT_OUT_HINT = Regex("""(?i)\b(?:reply|text|txt) stop\b|\bopt out\b|\bunsubscribe\b|\bstop to (?:end|unsubscribe|opt)""")
        private val PROMO_HINT = Regex("""(?i)\b\d+% off\b|\bshop now\b|\bsale\b|\boffer\b|\bt&c""")
    }
}
