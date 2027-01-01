package com.mecres.smsorganizer.scam

import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.WordSignal

enum class ScamSignal(val weight: Float) {
    URGENCY(0.15f), ACCOUNT_THREAT(0.25f), KYC_OR_ID(0.2f), LINK_SHORTENER(0.2f), SUSPICIOUS_DOMAIN(0.2f),
    LOOKALIKE_SENDER(0.35f), PERSONAL_NUMBER_CLAIMS_BANK(0.3f), PRIZE(0.35f), PAY_TO_RELEASE(0.25f), CALL_THIS_NUMBER(0.15f),
}

data class ScamInput(val senderAddress: String, val senderIsPersonalNumber: Boolean, val senderIsContact: Boolean, val body: String)

data class ScamResult(val score: Float, val signals: Set<ScamSignal>) {
    val isScam: Boolean get() = score >= ScamScorer.THRESHOLD
}

/**
 * Handoff 11: rule signals + classifier scam head. Threshold tuned on the scam corpus (M10 gate:
 * recall >= 0.85, false positives <= 2%). CHECK AT BUILD: measured numbers; report to Arif.
 */
object ScamScorer {
    const val THRESHOLD = 0.5f
    private const val MAX_READ = 2_000
    private val ic = RegexOption.IGNORE_CASE

    private val urgency = Regex("""\b(?:urgent(?:ly)?|immediately|today|tonight|within \d+ ?(?:hours?|hrs?|mins?)|last chance|now)\b""", ic)
    private val threat = Regex("""\b(?:blocked|suspended|deactivated|disconnected|frozen|on hold|will be closed|unauthori[sz]ed)\b""", ic)
    private val kyc = Regex("""\b(?:kyc|pan|aadhaar|verify (?:your )?(?:account|pan|details)|update (?:your )?(?:kyc|details)|bank details)\b""", ic)
    private val shortener = Regex("""\b(?:bit\.ly|tinyurl\.com|t\.co|goo\.gl|is\.gd|cutt\.ly|rb\.gy|tiny\.cc|shorturl\.at)/""", ic)
    private val oddTld = Regex("""\bhttps?://[^\s/]+\.(?:top|xyz|click|live|icu|buzz|cfd|rest|work|co)(?:/|\b)""", ic)
    private val prize = Regex("""\b(?:won(?!['’]t)|winner|lottery|lucky draw|prize|congratulations)\b""", ic)
    private val payRelease = Regex("""\b(?:unpaid fee|pay now|redelivery fee|customs fee|tax refund|refund of|you are owed)\b""", ic)
    private val callNumber = Regex("""\bcall (?:officer|executive|us|this number)?\s*\+?\d{10,}""", ic)
    private val bankWords = Regex("""\b(?:bank|sbi|hdfc|icici|axis|kotak|paytm|account|a/c|kyc|hmrc|usps|irs)\b""", ic)

    /** Known DLT entities of big banks; a close spelling from another sender is a look-alike. */
    private val knownEntities = listOf("HDFCBK", "HDFCBN", "SBIUPI", "SBIINB", "ICICIB", "AXISBK", "KOTAKB", "PAYTMB", "IDFCFB", "YESBNK", "PNBSMS")

    fun score(input: ScamInput, classifierScamScore: Float? = null): ScamResult {
        val b = input.body
        val signals = mutableSetOf<ScamSignal>()
        // Other languages than English: the same signals, from the word lists.
        val words = Lexicon.signals(b.take(MAX_READ))
        if (WordSignal.URGENT in words) signals += ScamSignal.URGENCY
        if (WordSignal.THREAT in words) signals += ScamSignal.ACCOUNT_THREAT
        if (WordSignal.VERIFY in words) signals += ScamSignal.KYC_OR_ID
        if (WordSignal.PRIZE in words) signals += ScamSignal.PRIZE
        if (WordSignal.FEE in words) signals += ScamSignal.PAY_TO_RELEASE
        if (input.senderIsPersonalNumber && WordSignal.BANK in words) signals += ScamSignal.PERSONAL_NUMBER_CLAIMS_BANK
        if (urgency.containsMatchIn(b)) signals += ScamSignal.URGENCY
        if (threat.containsMatchIn(b)) signals += ScamSignal.ACCOUNT_THREAT
        if (kyc.containsMatchIn(b)) signals += ScamSignal.KYC_OR_ID
        if (shortener.containsMatchIn(b)) signals += ScamSignal.LINK_SHORTENER
        if (oddTld.containsMatchIn(b)) signals += ScamSignal.SUSPICIOUS_DOMAIN
        if (prize.containsMatchIn(b)) signals += ScamSignal.PRIZE
        if (payRelease.containsMatchIn(b)) signals += ScamSignal.PAY_TO_RELEASE
        if (callNumber.containsMatchIn(b)) signals += ScamSignal.CALL_THIS_NUMBER
        if (input.senderIsPersonalNumber && bankWords.containsMatchIn(b)) signals += ScamSignal.PERSONAL_NUMBER_CLAIMS_BANK
        if (isLookalike(input.senderAddress)) signals += ScamSignal.LOOKALIKE_SENDER

        var s = signals.sumOf { it.weight.toDouble() }.toFloat()
        if (input.senderIsContact) s *= 0.5f
        if (classifierScamScore != null) s = maxOf(s, classifierScamScore) * 0.6f + minOf(s, classifierScamScore) * 0.4f + if (classifierScamScore >= 0.9f) 0.2f else 0f
        return ScamResult(s.coerceIn(0f, 1f), signals)
    }

    private fun isLookalike(address: String): Boolean {
        val entity = address.uppercase().substringAfter('-').substringBefore('-')
        if (entity.length < 5 || entity in knownEntities) return false
        return knownEntities.any { k -> editDistance(entity, k) in 1..2 }
    }

    private fun editDistance(a: String, b: String): Int {
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        }
        return d[a.length][b.length]
    }
}
