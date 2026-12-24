package com.mecres.smsorganizer.scam

data class FoundLink(val url: String, val start: Int, val end: Int)

object LinkExtractor {
    // One character class for the host: a repeated group of labels overflows the stack on a long "a.a.a." text.
    /** Bare links keep every subdomain ("login.hdfc-bank.com/x"), so what is shown is exactly what opens. */
    private val link = Regex("""(?<![\w.@-])(?:https?://\S+|www\.\S+|[a-z0-9.-]*[a-z0-9-]\.(?:ly|co|in|io|me|gl|to|it|top|xyz|link|com)/\S*)""", RegexOption.IGNORE_CASE)

    fun find(text: String): List<FoundLink> = link.findAll(text).map { m ->
        val trimmed = m.value.trimEnd('.', ',', ')', '!', '?', ';', ':')
        FoundLink(trimmed, m.range.first, m.range.first + trimmed.length)
    }.toList()
}

sealed interface TextSegment {
    val text: String
    data class Plain(override val text: String) : TextSegment
    data class Link(override val text: String) : TextSegment
    /** Shown as plain text with no tap action; "Open anyway" asks first. */
    data class BlockedLink(override val text: String) : TextSegment
}

enum class LinkAction { ASK_CONFIRMATION, OPEN_IN_BROWSER }

/** Scam messages: links are not clickable; "Open anyway" confirms, then opens the browser, never a WebView. */
object LinkPolicy {
    fun segments(text: String, isScam: Boolean): List<TextSegment> {
        val out = mutableListOf<TextSegment>()
        var i = 0
        for (l in LinkExtractor.find(text)) {
            if (l.start > i) out += TextSegment.Plain(text.substring(i, l.start))
            out += if (isScam) TextSegment.BlockedLink(l.url) else TextSegment.Link(l.url)
            i = l.end
        }
        if (i < text.length) out += TextSegment.Plain(text.substring(i))
        return out
    }

    fun openAction(isScam: Boolean, confirmed: Boolean): LinkAction =
        if (isScam && !confirmed) LinkAction.ASK_CONFIRMATION else LinkAction.OPEN_IN_BROWSER

    /**
     * Only http(s); bare domains get https. Anything else (javascript:, intent:, file:) is refused, and so is a
     * link with a user name before the host ("https://bank.com@evil.top"): the host shown is not the host opened.
     */
    fun browserUrl(link: String): String? {
        val url = when {
            link.startsWith("https://", true) || link.startsWith("http://", true) -> link
            link.contains(":") -> return null
            else -> "https://$link"
        }
        val authority = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        if ('@' in authority || authority.isEmpty()) return null
        return url
    }
}
