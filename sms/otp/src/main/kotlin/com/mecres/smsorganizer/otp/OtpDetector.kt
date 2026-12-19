package com.mecres.smsorganizer.otp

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
    private val currencyBefore = Regex("(?:[₹$£€]|rs\\.?|inr|usd|gbp|eur|aed)\\s?$", RegexOption.IGNORE_CASE)
    private val strongBefore = Regex("(?:is|:|code|otp|pin)\\s*$", RegexOption.IGNORE_CASE)
    private const val MAX_DISTANCE = 60

    fun detect(text: String): OtpMatch? {
        val keywordSpans = buildList {
            latinRegex.findAll(text).forEach { add(it.range) }
            for (k in otherKeywords) {
                var i = text.indexOf(k)
                while (i >= 0) { add(i until i + k.length); i = text.indexOf(k, i + k.length) }
            }
        }
        if (keywordSpans.isEmpty()) return null
        val dates = date.findAll(text).map { it.range }.toList()

        var best: OtpMatch? = null
        var bestDistance = Int.MAX_VALUE
        for (m in token.findAll(text)) {
            val code = m.groupValues[1]
            val start = m.range.first; val end = m.range.last + 1
            val digits = code.count(Char::isDigit)
            if (digits == 0) continue
            if (digits < code.length && digits < 2) continue
            if (masked.matches(code)) continue
            if (dates.any { start in it }) continue
            val before = text.substring(maxOf(0, start - 5), start)
            if (currencyBefore.containsMatchIn(before)) continue
            if (code.length == 4 && digits == 4 && code.toInt() in 1900..2099 &&
                !strongBefore.containsMatchIn(text.substring(maxOf(0, start - 12), start))) continue
            val distance = keywordSpans.minOf { kw -> if (start > kw.last) start - kw.last - 1 else maxOf(0, kw.first - end) }
            if (distance <= MAX_DISTANCE && distance < bestDistance) { best = OtpMatch(code, start, end); bestDistance = distance }
        }
        return best
    }
}
