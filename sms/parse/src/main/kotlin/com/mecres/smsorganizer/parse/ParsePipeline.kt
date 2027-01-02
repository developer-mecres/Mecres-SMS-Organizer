package com.mecres.smsorganizer.parse

import com.mecres.core.common.ErrorReport
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.MoneyText
import com.mecres.smsorganizer.model.WordSignal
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

data class IncomingText(val sender: NormalizedSender, val body: String, val language: String?, val isContact: Boolean = false)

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

        // A US bank texting a phone with a foreign SIM still comes from a short code.
        val american = msg.sender.kind == SenderKind.SHORT_CODE && Institutions.american(body) != null
        val country = if (american) "US" else msg.sender.country ?: homeCountry
        val pack = packs.forCountry(country) ?: packs.forCountry(homeCountry)
        pack?.firstMatch(body)?.let { m ->
            // These rules look for one word, so the whole text is weighed. Not cached: the answer also depends on the sender.
            if (m.rule.kind in WEAK_KINDS) {
                val category = weigh(msg, m.rule.kind)
                return result(category, WEAK_CONFIDENCE, ParseSource.RULE_PACK, m.extraction().takeIf { category == m.rule.category })
            }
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
        val category = weigh(msg, null)
        val confidence = if (msg.sender.dlt?.type == DltType.PROMOTIONAL || msg.sender.dlt?.type == DltType.GOVERNMENT) 0.7f else WEAK_CONFIDENCE
        return ParseResult(category, confidence, ParseSource.REGEX_FALLBACK, null, hash, askUser = false)
    }

    /** The category of a text no money or booking rule recognised. [hint] is the one-word rule that matched, if any. */
    private fun weigh(msg: IncomingText, hint: RuleKind?): Category {
        val sender = msg.sender
        // The Indian operator checked these headers.
        when (sender.dlt?.type) {
            DltType.PROMOTIONAL -> return Category.PROMOTIONS
            DltType.GOVERNMENT -> return Category.GOVERNMENT
            else -> Unit
        }
        if (!msg.isContact && MachineText.matches(msg.body)) return Category.SERVICES
        val score = IntentScorer.score(msg.body)
        val optOut = IntentScorer.hasOptOut(msg.body)
        if (sender.kind == SenderKind.PHONE) {
            // People also write "sale", "appointment" and "refund".
            if (msg.isContact && !optOut) return Category.PERSONAL
            if (!IntentScorer.looksAutomatic(msg.body)) {
                return if (score.intent == Intent.PROMOTIONAL && score.promotional >= CLEARLY_PROMOTIONAL) Category.PROMOTIONS else Category.PERSONAL
            }
        }
        // Other languages first: English word rules misfire on foreign words ("eta", "sale").
        if (!ForeignIntent.looksEnglish(msg.body)) {
            ForeignIntent.categoryOf(msg.body, sender.kind == SenderKind.PHONE, optOut, homeCountry)?.let { return it }
        }
        return when (score.intent) {
            Intent.PROMOTIONAL -> Category.PROMOTIONS
            Intent.TRANSACTIONAL -> when {
                hint == RuleKind.GOVERNMENT && sender.kind != SenderKind.DLT_HEADER -> Category.GOVERNMENT
                hint == RuleKind.DELIVERY -> Category.SERVICES
                score.aboutMoney || bankOf(msg) != null -> Category.TRANSACTIONS
                else -> Category.SERVICES
            }
            Intent.UNCLEAR -> when {
                isForeignPayment(msg.body) -> Category.TRANSACTIONS
                WordSignal.PROMO in Lexicon.signals(msg.body.take(FOREIGN_READ)) -> Category.PROMOTIONS
                hint == RuleKind.PROMOTION -> Category.PROMOTIONS
                hint == RuleKind.GOVERNMENT -> if (optOut) Category.PROMOTIONS else Category.GOVERNMENT
                hint == RuleKind.DELIVERY -> Category.SERVICES
                PROMO_HINT.containsMatchIn(msg.body) -> Category.PROMOTIONS
                sender.kind == SenderKind.PHONE && !optOut -> Category.PERSONAL
                else -> Category.SERVICES
            }
        }
    }

    /** A payment told in a language the English rules cannot read: an amount, money moving, and an account. */
    private fun isForeignPayment(body: String): Boolean {
        val text = body.take(FOREIGN_READ)
        val words = Lexicon.signals(text)
        return (WordSignal.DEBIT in words || WordSignal.CREDIT in words) &&
            (WordSignal.ACCOUNT in words || WordSignal.BALANCE in words || WordSignal.BANK in words) &&
            MoneyText.findAll(text).isNotEmpty()
    }

    private fun bankOf(msg: IncomingText): String? = Institutions.find(msg.sender, msg.body) ?: Institutions.american(msg.body)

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
        const val PARSER_VERSION = 4
        private const val FOREIGN_READ = 2_000
        const val TEMPLATE_CONFIDENCE = 0.9f
        const val PACK_CONFIDENCE = 0.95f
        const val LLM_CONFIDENCE = 0.9f
        const val ASK_BELOW = 0.6f
        /** The SMS receiver has about 10 s in total (goAsync); the models get a share each. CHECK AT BUILD on a low-end phone. */
        const val CLASSIFY_TIMEOUT_MS = 1_500L
        const val EXTRACT_TIMEOUT_MS = 4_000L
        private val EXTRACT_CATEGORIES = setOf(Category.TRANSACTIONS, Category.SERVICES)
        private val DATE_FIELDS = setOf("due_date", "travel_date")
        val WEAK_KINDS = setOf(RuleKind.PROMOTION, RuleKind.GOVERNMENT, RuleKind.DELIVERY)
        private const val WEAK_CONFIDENCE = 0.6f
        /** Two kinds of advert phrases: enough even when nothing else shows that a program wrote it. */
        private const val CLEARLY_PROMOTIONAL = 6
        private val PROMO_HINT = Regex("""(?i)\b\d+% off\b|\bshop now\b|\bsale\b|\boffer\b|\bt&c""")
    }
}
