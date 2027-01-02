package com.mecres.smsorganizer.otp

import com.mecres.smsorganizer.model.Lexicon
import com.mecres.smsorganizer.model.MoneyText
import com.mecres.smsorganizer.model.WordSignal

data class OtpMatch(val code: String, val start: Int, val end: Int)

/**
 * Fast OTP detection (handoff 7), run in the receiver before anything else; the pop-up never waits for a model.
 * Rule: an OTP keyword in the message + a 4 to 8 character code with at least one digit, near the keyword,
 * that is not part of an amount, a date, a phone number or a masked account number.
 */
object OtpDetector {
    /** Latin-script keywords, matched as whole words. */
    private val latinKeywords = listOf(
        "otp", "one-time", "one time", "code", "passcode", "verification", "verify", "pin", "password", "token",
        "login code", "security code", "auth", "código", "codigo", "bestätigungscode", "sicherheitscode", "verificatiecode",
        "codice", "kode", "mã", "otp-code", "kodu", "cod", "kod",
    )
    /** Other scripts, matched as substrings. */
    private val otherKeywords = listOf(
        "ओटीपी", "कोड", "पासवर्ड", "सत्यापन", "ওটিপি", "কোড", "ஓடிபி", "குறியீடு", "ఓటీపీ", "కోడ్", "ಒಟಿಪಿ", "ಕೋಡ್",
        "ઓટીપી", "કોડ", "ਓਟੀਪੀ", "ਕੋਡ", "او ٹی پی", "کوڈ", "رمز", "كود", "التحقق", "کد", "קוד", "код", "пароль",
        "验证码", "驗證碼", "校验码", "認証コード", "確認コード", "인증번호", "인증 코드", "รหัส", "κωδικός",
    )
    private val latinRegex = Regex(latinKeywords.joinToString("|", prefix = "(?<![\\p{L}])(?:", postfix = ")(?![\\p{L}])") { Regex.escape(it) }, RegexOption.IGNORE_CASE)

    private val token = Regex("(?<![A-Za-z0-9.,])([A-Z0-9]{4,8})(?![A-Za-z0-9]|[.,]\\d)")
    private val date = Regex("\\d{1,4}[-/.]\\d{1,2}[-/.]\\d{1,4}")
    private val masked = Regex("^[X*]+\\d+$")
    private val currencyBefore = Regex("(?:[₹$£€]|(?<![\\p{L}])(?:rs\\.?|inr|usd|gbp|eur|aed))\\s?$", RegexOption.IGNORE_CASE)
    /** "123-456" / "123 456" style codes (WhatsApp, Instagram). Not part of a longer digit chain. */
    private val grouped = Regex("(?<![\\d\\-+])(\\d{3})[- ](\\d{3})(?![\\d]|[- ]\\d)")
    /** A run of digit groups joined by spaces or hyphens: a phone number when it has 8+ digits in 2+ groups. */
    private val digitChain = Regex("\\+?\\d+(?:[- ]\\d+)+")
    private val strongBefore = Regex("(?:is|:|code|otp|pin)\\s*$", RegexOption.IGNORE_CASE)
    private const val MAX_DISTANCE = 60

    private val foreignToken = Regex("(?<![\\p{L}\\p{N}.,*•#])(?:\\d{3}-\\d{3}|\\d{4,8})(?![\\p{N}]|[.,]\\d|-\\d)")
    private const val FOREIGN_DISTANCE = 40
    private const val FOREIGN_READ = 1_000

    fun detect(text: String): OtpMatch? = detectKnown(text) ?: detectForeign(text)

    /**
     * A code announced in another language (`lang/words.txt`). Stricter than the English path, because a detected code
     * may be deleted automatically: digits only, close to the words, and never part of money or a card number.
     */
    private fun detectForeign(full: String): OtpMatch? {
        val text = MoneyText.asciiDigits(full.take(FOREIGN_READ))
        val tokens = foreignToken.findAll(text).toList()
        if (tokens.isEmpty()) return null // no table is built for most texts
        val hits = Lexicon.find(text)
        val keywords = hits.filter { it.signal == WordSignal.OTP }
        if (keywords.isEmpty()) return null
        val money = MoneyText.findAll(text)
        val payment = hits.any { it.signal == WordSignal.DEBIT || it.signal == WordSignal.CREDIT } &&
            money.isNotEmpty() && MoneyText.maskedAccount(text) != null
        if (payment && keywords.none { ' ' in text.substring(it.start, it.end) }) return null
        val dates = date.findAll(text).map { it.range }.toList()
        val phones = digitChain.findAll(text).filter { c -> c.value.count(Char::isDigit) >= 8 }.map { it.range }.toList()
        return tokens.mapNotNull { m ->
            val start = m.range.first; val end = m.range.last + 1
            if (money.any { start < it.end && end > it.start } || dates.any { start in it } || phones.any { start in it }) return@mapNotNull null
            if (m.value.length == 4 && m.value.toInt() in 1900..2099 && text.substring(maxOf(0, start - 3), start).none { it == ':' || it == '：' }) return@mapNotNull null
            val distance = keywords.minOf { if (start >= it.end) start - it.end else maxOf(0, it.start - end) }
            if (distance > FOREIGN_DISTANCE) null else distance to OtpMatch(m.value.replace("-", ""), start, end)
        }.minByOrNull { it.first }?.second
    }

    private fun detectKnown(text: String): OtpMatch? {
        val keywordSpans = buildList {
            latinRegex.findAll(text).forEach { add(it.range) }
            for (k in otherKeywords) {
                var i = text.indexOf(k)
                while (i >= 0) { add(i until i + k.length); i = text.indexOf(k, i + k.length) }
            }
        }
        if (keywordSpans.isEmpty()) return null
        val dates = date.findAll(text).map { it.range }.toList()
        val phones = digitChain.findAll(text).filter { c -> c.value.count(Char::isDigit) >= 8 }.map { it.range }.toList()
        fun distanceTo(start: Int, end: Int) = keywordSpans.minOf { kw -> if (start > kw.last) start - kw.last - 1 else maxOf(0, kw.first - end) }

        var best: OtpMatch? = null
        var bestDistance = Int.MAX_VALUE
        for (g in grouped.findAll(text)) {
            val start = g.range.first; val end = g.range.last + 1
            if (phones.any { start in it }) continue
            if (currencyBefore.containsMatchIn(text.substring(maxOf(0, start - 5), start))) continue
            val distance = distanceTo(start, end)
            if (distance <= MAX_DISTANCE && distance < bestDistance) { best = OtpMatch(g.groupValues[1] + g.groupValues[2], start, end); bestDistance = distance }
        }
        for (m in token.findAll(text)) {
            val code = m.groupValues[1]
            val start = m.range.first; val end = m.range.last + 1
            val digits = code.count(Char::isDigit)
            if (digits == 0) continue
            if (digits < code.length && digits < 2) continue
            if (masked.matches(code)) continue
            if (dates.any { start in it }) continue
            if (phones.any { start in it }) continue
            val before = text.substring(maxOf(0, start - 5), start)
            if (currencyBefore.containsMatchIn(before)) continue
            if (code.length == 4 && digits == 4 && code.toInt() in 1900..2099 &&
                !strongBefore.containsMatchIn(text.substring(maxOf(0, start - 12), start))) continue
            val distance = distanceTo(start, end)
            if (distance <= MAX_DISTANCE && distance < bestDistance) { best = OtpMatch(code, start, end); bestDistance = distance }
        }
        // Found by a word of another script alone: an amount or a card number beside it is not a code.
        val found = best ?: return null
        if (latinRegex.containsMatchIn(text)) return found
        val masked = found.start > 0 && text[found.start - 1] in "*•#"
        return found.takeUnless { masked || MoneyText.findAll(text).any { found.start < it.end && found.end > it.start } }
    }
}
