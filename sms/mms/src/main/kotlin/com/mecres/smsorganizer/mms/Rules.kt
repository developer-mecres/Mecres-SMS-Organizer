package com.mecres.smsorganizer.mms

object ContentLocation {
    private const val MAX = 2048

    /**
     * The download address a sender's push asks for, or null. Private hosts stay allowed (many carrier MMS servers
     * use them); only the system MMS service ever fetches it.
     */
    fun sanitize(raw: String): String? {
        val url = raw.trim()
        if (url.length > MAX || url.any { it <= ' ' || it.code == 0x7F }) return null
        val uri = runCatching { java.net.URI(url) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") return null
        if (uri.rawAuthority.isNullOrEmpty() || uri.rawAuthority.contains('@')) return null
        return url
    }
}

object SafeNames {
    /** A sender's part name, made safe to show or to offer as a file name. It never forms a path of ours. */
    fun forDisplay(raw: String?, mime: String, index: Int): String {
        val last = clean(raw.orEmpty()).substringAfterLast('/').substringAfterLast('\\').trimStart('.').take(80)
        if (last.isNotEmpty()) return last
        val extension = mime.substringAfter('/', "").filter(Char::isLetterOrDigit).take(8)
        return "attachment-$index" + if (extension.isEmpty()) "" else ".$extension"
    }
}

object GroupMembers {
    /**
     * Everyone in the conversation of a received message, without ourselves. When our own number is unknown, a single
     * To means it was sent to us alone.
     */
    fun of(from: String?, to: List<String>, cc: List<String>, own: String?, same: (String, String) -> Boolean): Set<String> {
        val others = to + cc
        val recipients = if (own.isNullOrBlank()) {
            if (others.size <= 1) emptyList() else others
        } else {
            others.filterNot { same(it, own) }
        }
        val members = LinkedHashSet<String>()
        for (address in listOfNotNull(from) + recipients) if (members.none { same(it, address) }) members += address
        return members
    }
}
