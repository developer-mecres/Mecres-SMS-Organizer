package com.mecres.smsorganizer.parse.community

import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.NormalizedSender
import com.mecres.smsorganizer.parse.SenderKind
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json

/** The names categories have on the wire, in the app's shared list and on the server. */
object CategoryWire {
    private val names = mapOf(
        Category.PERSONAL to "personal", Category.TRANSACTIONS to "transactions", Category.PROMOTIONS to "promotions",
        Category.OTP to "otp", Category.SERVICES to "services", Category.GOVERNMENT to "government",
    )
    private val byName = names.entries.associate { (k, v) -> v to k }

    /** Null for [Category.UNKNOWN], which is never sent. */
    fun name(c: Category): String? = names[c]
    fun parse(s: String?): Category? = byName[s]
}

/**
 * One message-category correction exactly as it is sent: the business sender's id, the masked format, the old and
 * new category, and three plain facts about the app. Never the text, never a phone number.
 */
data class MessageCategoryReport(
    val sender: String,
    val template: String,
    val from: Category,
    val to: Category,
    val country: String?,
    val locale: String?,
    val app: String?,
) {
    val templateHash: String get() = TemplateMasker.hash(template)
    /** A later correction of the same format from the same sender replaces a waiting one. */
    val dedupeKey: String get() = "m|$sender|$templateHash"

    fun toJson(): String = buildJsonObject {
        put("sender", sender)
        put("template", template)
        put("from", CategoryWire.name(from))
        put("to", CategoryWire.name(to))
        country?.let { put("country", it) }
        locale?.let { put("locale", it) }
        app?.let { put("app", it) }
    }.toString()
}

object CommunityPayloads {
    private val alnum = Regex("^[A-Z0-9]{2,11}$")
    private val country = Regex("^[A-Z]{2}$")
    private val locale = Regex("^[a-z]{2,3}$")
    private val version = Regex("^\\d{4}\\.\\d{2}\\.\\d{2}$")

    /**
     * The sender id that may be shared: a business header, brand name or short code. Null for people (phone numbers,
     * email addresses) and for anyone in the contacts, whose texts are never reported.
     */
    fun communitySender(sender: NormalizedSender, isContact: Boolean): String? {
        if (isContact) return null
        val id = when (sender.kind) {
            SenderKind.DLT_HEADER -> sender.dlt?.entity ?: sender.addressNorm
            SenderKind.ALPHANUMERIC, SenderKind.SHORT_CODE -> sender.addressNorm
            SenderKind.PHONE, SenderKind.EMAIL -> return null
        }.uppercase()
        // A brand name with five or more digits could be a number in disguise.
        return id.takeIf { alnum.matches(it) && (sender.kind == SenderKind.SHORT_CODE || it.count(Char::isDigit) < 5) }
    }

    /**
     * The report for a correction from [from] to [to], or null when nothing may or need be sent: a person or contact,
     * no change, an unknown category, or a format that says too little once masked.
     */
    fun messageReport(
        sender: NormalizedSender, isContact: Boolean, body: String, from: Category, to: Category,
        country: String?, locale: String?, app: String?,
    ): MessageCategoryReport? {
        // from may equal to: a yes to the community's category is a vote too (Arif, 29 Dec 2026).
        if (CategoryWire.name(to) == null || CategoryWire.name(from) == null) return null
        val id = communitySender(sender, isContact) ?: return null
        val template = TemplateMasker.mask(body).takeIf(TemplateMasker::isShareable) ?: return null
        return MessageCategoryReport(
            id, template, from, to,
            country?.uppercase()?.takeIf(this.country::matches),
            locale?.lowercase()?.substringBefore('-')?.takeIf(this.locale::matches),
            app?.takeIf(version::matches),
        )
    }

    private val vendorChars = Regex("^[\\p{L}\\p{M}\\p{N} &'().,_@*/+-]+$")
    private val digit = Regex("\\p{N}")
    /**
     * Exactly JavaScript's \s, as the Worker's cleanName uses. Spelled out: Android's regex engine refuses the Unicode-class
     * flag "U" (found on the emulator, 30 Dec 2026), see AndroidRegexTest.
     */
    private val spaces = Regex("[\\t\\n\\u000B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]+")

    /**
     * A shop name or seller id cleaned exactly as the Worker's cleanName does (NFKC, lower case, one space), or null
     * when it could hold a phone, account or card number (five or more digits) or a link, or has other characters.
     */
    fun cleanVendorName(value: String?): String? {
        val v = java.text.Normalizer.normalize(value ?: return null, java.text.Normalizer.Form.NFKC).lowercase().replace(spaces, " ").trim()
        if (v.length !in 2..60 || !vendorChars.matches(v)) return null
        if (digit.findAll(v).count() >= 5) return null
        if (Regex("https?:|www\\.").containsMatchIn(v)) return null
        return v
    }

    /** How the community list names a shop in its questions: the Worker's vendorKey, a hash of the name and rail. */
    fun vendorKey(name: String?, rail: String): String? = cleanVendorName(name)?.let { TemplateMasker.hash("$it\n$rail") }

    /** The payload version of a daily batch ("v"); the Worker answers with the version it speaks. */
    const val PAYLOAD_VERSION = 1

    /**
     * The body of one daily batch to /v1/contributions: [votes] and [reports] are the payloads exactly as shown in
     * "What I've shared", with the payload version, the consent version and the phone's code (never its secret).
     */
    fun contribution(votes: List<String>, reports: List<String>, consentVersion: String, device: String): String = JsonObject(
        mapOf(
            "v" to JsonPrimitive(PAYLOAD_VERSION),
            "votes" to JsonArray(votes.map { Json.parseToJsonElement(it) }),
            "reports" to JsonArray(reports.map { Json.parseToJsonElement(it) }),
            "consent" to JsonPrimitive(consentVersion),
            "device" to JsonPrimitive(device),
        ),
    ).toString()
}

/**
 * Whether a UPI id belongs to a business. Person-to-person ids are often a phone number or a name, so they are never
 * shared; only ids with the marks of a payment gateway, a shop QR code or a business handle are. Conservative on
 * purpose: a small shop with a personal-looking id is simply not shared.
 */
object MerchantVpa {
    private val businessHandles = setOf("okbizaxis", "okbizicici", "okbizhdfcbank", "okbizsbi", "apl", "yapl", "rapl", "pineuat", "hdfcbankmerchant")
    private val businessMarks = listOf(
        ".rzp", "rzp.", "razorpay", "cashfree", "cf.", "payu", "billdesk", "paytmqr", "paytm-", "bharatpe", "pinelabs",
        "ezetap", "merchant", "mpay", "gpay-", "phonepe.", "juspay", "ccavenue", "instamojo", "easebuzz",
    )

    fun isLikelyMerchant(vpa: String): Boolean {
        val v = vpa.trim().lowercase()
        val at = v.indexOf('@')
        if (at <= 0 || at != v.lastIndexOf('@') || at == v.length - 1) return false
        val local = v.substring(0, at)
        val handle = v.substring(at + 1)
        // A local part that is mostly a phone number is a person.
        if (local.count(Char::isDigit) >= 10 && local.none(Char::isLetter)) return false
        return handle in businessHandles || businessMarks.any { it in local }
    }
}
