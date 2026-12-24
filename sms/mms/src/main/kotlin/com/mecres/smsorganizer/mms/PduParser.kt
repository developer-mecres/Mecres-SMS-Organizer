package com.mecres.smsorganizer.mms

data class PduLimits(
    val maxBytes: Int = 8 shl 20,
    val maxParts: Int = 50,
    val maxRecipients: Int = 100,
    val maxHeaderText: Int = 4096,
    val maxNesting: Int = 2,
)

/** Null for anything malformed or over the limits; never throws. */
object PduParser {
    fun parse(bytes: ByteArray, nowSeconds: Long, limits: PduLimits = PduLimits()): MmsPdu? {
        if (bytes.size > limits.maxBytes) return null
        return try {
            Cursor(bytes, 0, bytes.size, limits).message(nowSeconds)
        } catch (_: Malformed) {
            null
        }
    }

    private class Malformed : RuntimeException()

    private fun bad(): Nothing = throw Malformed()

    private class ContentType(val type: String, val name: String?, val charset: Int?)

    /** Every read is bounds-checked against [end]; nothing is allocated from a length before it is checked. */
    private class Cursor(private val b: ByteArray, private var pos: Int, private val end: Int, private val limits: PduLimits) {
        val done get() = pos >= end

        private fun peek(): Int = if (pos < end) b[pos].toInt() and 0xFF else bad()
        private fun octet(): Int = peek().also { pos++ }

        private fun take(length: Long): Cursor {
            if (length < 0 || length > end - pos) bad()
            val part = Cursor(b, pos, pos + length.toInt(), limits)
            pos += length.toInt()
            return part
        }

        private fun rest(): ByteArray = b.copyOfRange(pos, end).also { pos = end }

        private fun uintvar(): Long {
            var value = 0L
            repeat(5) {
                val next = octet()
                value = (value shl 7) or (next and 0x7F).toLong()
                if (next < 0x80) return value
            }
            bad()
        }

        private fun longInteger(): Long {
            val length = octet()
            if (length > 8) bad()
            var value = 0L
            repeat(length) { value = (value shl 8) or octet().toLong() }
            return value
        }

        private fun integer(): Long = if (peek() >= 0x80) (octet() and 0x7F).toLong() else longInteger()

        private fun valueLength(): Long {
            val first = octet()
            return when {
                first < 31 -> first.toLong()
                first == 31 -> uintvar()
                else -> bad()
            }
        }

        private fun rawText(): ByteArray {
            val start = pos
            while (octet() != 0) if (pos - start > limits.maxHeaderText) bad()
            val from = if (pos - start > 2 && (b[start].toInt() and 0xFF) == 0x7F) start + 1 else start
            return b.copyOfRange(from, pos - 1)
        }

        private fun text(): String = String(rawText(), Charsets.UTF_8)

        private fun encodedText(): String {
            if (peek() >= 32) return text()
            val value = take(valueLength())
            val charset = value.integer().toInt()
            return String(value.rawText(), charsetOf(charset))
        }

        private fun skipValue() {
            val first = peek()
            when {
                first < 31 -> { pos++; take(first.toLong()) }
                first == 31 -> { pos++; take(uintvar()) }
                first < 0x80 -> rawText()
                else -> pos++
            }
        }

        fun message(now: Long): MmsPdu? {
            var type: Int? = null
            var transaction: String? = null
            var location: String? = null
            var from: String? = null
            var subject: String? = null
            var messageId: String? = null
            var date: Long? = null
            var expiry: Long? = null
            var size = 0L
            var responseStatus: Int? = null
            var retrieveStatus: Int? = null
            val to = mutableListOf<String>()
            val cc = mutableListOf<String>()
            var parts: List<MmsPart>? = null
            while (!done && parts == null) {
                when (val field = octet()) {
                    Field.MESSAGE_TYPE -> type = octet()
                    Field.TRANSACTION_ID -> transaction = text()
                    Field.CONTENT_LOCATION -> location = text()
                    Field.FROM -> {
                        val value = take(valueLength())
                        if (value.octet() == 0x80) from = address(value.encodedText())
                    }
                    Field.TO, Field.CC -> {
                        val list = if (field == Field.TO) to else cc
                        address(encodedText())?.let { if (to.size + cc.size < limits.maxRecipients) list += it }
                    }
                    Field.SUBJECT -> subject = clean(encodedText())
                    Field.MESSAGE_ID -> messageId = text()
                    Field.DATE -> date = longInteger()
                    Field.EXPIRY -> {
                        val value = take(valueLength())
                        val relative = value.octet() == 0x81
                        expiry = if (relative) now + value.integer() else value.longInteger()
                    }
                    Field.MESSAGE_SIZE -> size = longInteger()
                    Field.RESPONSE_STATUS -> responseStatus = octet()
                    Field.RETRIEVE_STATUS -> retrieveStatus = octet()
                    Field.CONTENT_TYPE -> {
                        val content = contentType()
                        parts = mutableListOf<MmsPart>().also { body(content, it, 0) }
                    }
                    else -> { if (field < 0x80) bad(); skipValue() }
                }
            }
            return when (type) {
                Type.NOTIFICATION_IND -> NotificationInd(transaction ?: bad(), location ?: bad(), from, subject, size, expiry)
                Type.RETRIEVE_CONF -> RetrieveConf(transaction, messageId, from, to, cc, subject, date, retrieveStatus, parts.orEmpty())
                Type.SEND_CONF -> SendConf(transaction, messageId, responseStatus ?: bad())
                Type.SEND_REQ -> SendReq(transaction ?: bad(), to, parts.orEmpty())
                else -> null
            }
        }

        private fun address(raw: String): String? = clean(raw.substringBefore("/TYPE=")).ifEmpty { null }

        private fun contentType(): ContentType {
            val first = peek()
            if (first >= 0x80) return ContentType(known((octet() and 0x7F)), null, null)
            if (first >= 32) return ContentType(text(), null, null)
            val value = take(valueLength())
            val media = if (value.peek() >= 32 && value.peek() < 0x80) value.text() else known(value.integer().toInt())
            var name: String? = null
            var charset: Int? = null
            while (!value.done) {
                if (value.peek() < 0x80 && value.peek() >= 32) {
                    value.rawText()
                    value.skipValue()
                } else {
                    when (value.integer().toInt()) {
                        0x01 -> charset = value.integer().toInt()
                        0x05, 0x06, 0x17, 0x18 -> name = value.text().removePrefix("\"")
                        else -> value.skipValue()
                    }
                }
            }
            return ContentType(media, name, charset)
        }

        private fun known(code: Int): String = CONTENT_TYPES[code] ?: "application/octet-stream"

        private fun body(content: ContentType, out: MutableList<MmsPart>, depth: Int) {
            if (!content.type.contains("multipart", ignoreCase = true)) {
                out += MmsPart(content.type, rest(), content.name, charset = content.charset)
                return
            }
            if (depth > limits.maxNesting) bad()
            val count = uintvar()
            if (count > limits.maxParts) bad()
            repeat(count.toInt()) {
                val headerLength = uintvar()
                val dataLength = uintvar()
                val headers = take(headerLength)
                val data = take(dataLength)
                val type = headers.contentType()
                var contentId: String? = null
                var location: String? = null
                while (!headers.done) {
                    val field = headers.peek()
                    if (field >= 0x80) {
                        headers.pos++
                        when (field) {
                            0x8E -> location = headers.text()
                            0xC0 -> contentId = headers.text().removePrefix("\"")
                            else -> headers.skipValue()
                        }
                    } else if (field >= 32) {
                        headers.rawText()
                        headers.skipValue()
                    } else {
                        headers.skipValue()
                    }
                }
                if (type.type.contains("multipart", ignoreCase = true)) {
                    data.body(type, out, depth + 1)
                } else {
                    if (out.size >= limits.maxParts) bad()
                    out += MmsPart(type.type, data.rest(), type.name ?: location, contentId, type.charset)
                }
            }
        }
    }
}

/** Drops control and direction-override characters, which can disguise a name or address. */
internal fun clean(value: String): String =
    value.filterNot { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' || it == '\u200E' || it == '\u200F' }.trim()
