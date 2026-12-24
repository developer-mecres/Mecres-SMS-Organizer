package com.mecres.smsorganizer.mms

import java.nio.charset.Charset

/** The few MMS messages (OMA-MMS-ENC) a phone needs. Everything received is untrusted. */
sealed interface MmsPdu

data class NotificationInd(
    val transactionId: String,
    val contentLocation: String,
    val from: String?,
    val subject: String?,
    val sizeBytes: Long,
    /** Absolute time, epoch seconds. */
    val expirySeconds: Long?,
) : MmsPdu

data class RetrieveConf(
    val transactionId: String?,
    val messageId: String?,
    val from: String?,
    val to: List<String>,
    val cc: List<String>,
    val subject: String?,
    val dateSeconds: Long?,
    val retrieveStatus: Int?,
    val parts: List<MmsPart>,
) : MmsPdu

data class SendConf(val transactionId: String?, val messageId: String?, val responseStatus: Int) : MmsPdu {
    val accepted: Boolean get() = responseStatus == 0x80
}

data class SendReq(val transactionId: String, val to: List<String>, val parts: List<MmsPart>) : MmsPdu

class MmsPart(
    val contentType: String,
    val data: ByteArray,
    val name: String? = null,
    val contentId: String? = null,
    /** IANA MIBenum, for text parts. */
    val charset: Int? = null,
) {
    fun text(): String = String(data, charsetOf(charset))
}

internal fun charsetOf(mib: Int?): Charset = when (mib) {
    3 -> Charsets.US_ASCII
    4 -> Charsets.ISO_8859_1
    1000, 1015 -> Charsets.UTF_16
    else -> {
        val name = when (mib) { 17 -> "Shift_JIS"; 113 -> "GBK"; 2025 -> "GB2312"; 2026 -> "Big5"; else -> "UTF-8" }
        runCatching { Charset.forName(name) }.getOrDefault(Charsets.UTF_8)
    }
}

/** Well-known content types of the WSP assigned-numbers table that occur in MMS. */
internal val CONTENT_TYPES: Map<Int, String> = mapOf(
    0x00 to "*/*", 0x01 to "text/*", 0x02 to "text/html", 0x03 to "text/plain", 0x06 to "text/x-vCalendar", 0x07 to "text/x-vCard",
    0x0B to "multipart/*", 0x0C to "multipart/mixed", 0x0F to "multipart/alternative", 0x1C to "image/*", 0x1D to "image/gif",
    0x1E to "image/jpeg", 0x1F to "image/tiff", 0x20 to "image/png", 0x21 to "image/vnd.wap.wbmp",
    0x23 to "application/vnd.wap.multipart.mixed", 0x26 to "application/vnd.wap.multipart.alternative",
    0x33 to "application/vnd.wap.multipart.related",
)

internal object Field {
    const val CC = 0x82
    const val CONTENT_LOCATION = 0x83
    const val CONTENT_TYPE = 0x84
    const val DATE = 0x85
    const val EXPIRY = 0x88
    const val FROM = 0x89
    const val MESSAGE_ID = 0x8B
    const val MESSAGE_TYPE = 0x8C
    const val VERSION = 0x8D
    const val MESSAGE_SIZE = 0x8E
    const val RESPONSE_STATUS = 0x92
    const val SUBJECT = 0x96
    const val TO = 0x97
    const val TRANSACTION_ID = 0x98
    const val RETRIEVE_STATUS = 0x99
}

internal object Type {
    const val SEND_REQ = 0x80
    const val SEND_CONF = 0x81
    const val NOTIFICATION_IND = 0x82
    const val RETRIEVE_CONF = 0x84
    const val ACKNOWLEDGE_IND = 0x85
}
