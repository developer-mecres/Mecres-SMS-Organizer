package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.reporting
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.NormalizedSender
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * The formats the community agreed on, as downloaded: (sender id, format hash) to category. Applied on the phone; the
 * server never learns which messages a phone has, because everyone downloads the same whole list.
 *
 * A list is trusted only with a valid signature from the Worker's key (ECDSA P-256, SHA-256), so a hacked network,
 * cache or look-alike server cannot re-file people's messages. With no public key configured nothing is trusted.
 */
class CommunityFormats internal constructor(
    val version: Long,
    private val items: Map<String, Map<String, Category>>,
    private val questions: Map<String, Map<String, CommunityQuestion>> = emptyMap(),
    private val vendorQuestions: Map<String, CommunityQuestion> = emptyMap(),
    /** How often to sync, in hours, as the Worker set it (within 1 to 24); null when the list has none. */
    val syncIntervalHours: Int? = null,
) {
    val size: Int get() = items.values.sumOf { it.size }
    val questionCount: Int get() = questions.values.sumOf { it.size }

    /** The community's question about this text, or null (contacts, people and unknown formats have none). */
    fun questionFor(sender: NormalizedSender, isContact: Boolean, body: String): CommunityQuestion? {
        if (questions.isEmpty()) return null
        val id = CommunityPayloads.communitySender(sender, isContact)?.takeIf(questions::containsKey) ?: return null
        return CorrectionTarget.formatHashOf(body)?.let { questions[id]?.get(it) }
    }

    /** The community's question about a shop, by [CommunityPayloads.vendorKey]. */
    fun vendorQuestion(key: String): CommunityQuestion? = vendorQuestions[key]
    fun hasSender(sender: String): Boolean = sender in items
    fun categoryFor(sender: String, templateHash: String): Category? = items[sender]?.get(templateHash)

    /** The community's category for this text, or null. Masks only for senders the list knows. */
    fun lookup(sender: NormalizedSender, isContact: Boolean, body: String): Category? {
        if (items.isEmpty()) return null
        val id = CommunityPayloads.communitySender(sender, isContact)?.takeIf(::hasSender) ?: return null
        return CorrectionTarget.formatHashOf(body)?.let { categoryFor(id, it) }
    }

    companion object {
        const val MAX_BYTES = 2_000_000
        const val MAX_ITEMS = 50_000
        private val senderId = Regex("^[A-Z0-9]{2,11}$")
        private val hex = Regex("^[0-9a-f]{64}$")

        val EMPTY = CommunityFormats(0, emptyMap())

        /** The parsed list, or null when it is too big, unsigned, signed by another key or not a list. */
        fun verifyAndParse(body: ByteArray, signatureBase64: String?, publicKeyBase64: String): CommunityFormats? {
            if (body.size > MAX_BYTES || signatureBase64 == null || publicKeyBase64.isBlank()) return null
            if (!verify(body, signatureBase64, publicKeyBase64)) return null
            return parse(String(body, Charsets.UTF_8))
        }

        /** Keeps the newer of two lists, so a replayed old list cannot undo newer community agreement. */
        fun newest(current: CommunityFormats?, incoming: CommunityFormats): CommunityFormats =
            if (current != null && current.version >= incoming.version) current else incoming

        internal fun parse(text: String): CommunityFormats? = reporting("CommunityFormats.parse") {
            val root = Json.parseToJsonElement(text).jsonObject
            val version = root["version"]?.jsonPrimitive?.longOrNull ?: return null
            val out = HashMap<String, HashMap<String, Category>>()
            var count = 0
            for (row in root["items"]?.jsonArray ?: return null) {
                if (count >= MAX_ITEMS) break
                val cells = (row as? JsonArray)?.takeIf { it.size == 3 }?.map { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content } ?: continue
                val (sender, hash, name) = cells
                val category = CategoryWire.parse(name) ?: continue
                if (sender == null || !senderId.matches(sender) || hash == null || !hex.matches(hash)) continue
                out.getOrPut(sender) { HashMap() }[hash] = category
                count++
            }
            val interval = (root["syncIntervalHours"] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.content?.toLongOrNull()?.let(SyncInterval::bounded)
            CommunityFormats(version, out, parseQuestions(root["questions"]), parseVendorQuestions(root["vendorQuestions"]), interval)
        }.getOrNull()

        private val countName = Regex("^[a-z_]{2,20}$")

        /** "open", or "disputed" with [[category, n]]; anything else is not a question. */
        private fun question(state: kotlinx.serialization.json.JsonElement?, counts: kotlinx.serialization.json.JsonElement?): CommunityQuestion? {
            val name = (state as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content
            if (name == "open") return CommunityQuestion(false, emptyList())
            if (name != "disputed") return null
            val list = (counts as? JsonArray).orEmpty().mapNotNull { c ->
                val cell = (c as? JsonArray)?.takeIf { it.size == 2 } ?: return@mapNotNull null
                val category = (cell[0] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(countName::matches) ?: return@mapNotNull null
                val n = (cell[1] as? JsonPrimitive)?.takeUnless(JsonPrimitive::isString)?.longOrNull?.takeIf { it in 1..1_000_000 } ?: return@mapNotNull null
                category to n.toInt()
            }.take(4)
            return CommunityQuestion(true, list)
        }

        private fun parseQuestions(e: kotlinx.serialization.json.JsonElement?): Map<String, Map<String, CommunityQuestion>> {
            val out = HashMap<String, HashMap<String, CommunityQuestion>>()
            var count = 0
            for (row in (e as? JsonArray).orEmpty()) {
                if (count >= MAX_ITEMS) break
                val cells = row as? JsonArray ?: continue
                if (cells.size !in 3..4) continue
                val sender = (cells[0] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(senderId::matches) ?: continue
                val hash = (cells[1] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(hex::matches) ?: continue
                val q = question(cells[2], cells.getOrNull(3)) ?: continue
                // Message counts with names the app does not know are dropped here, so a dispute shows real choices.
                val kept = if (q.disputed) q.copy(counts = q.counts.filter { CategoryWire.parse(it.first) != null }) else q
                out.getOrPut(sender) { HashMap() }[hash] = kept
                count++
            }
            return out
        }

        private fun parseVendorQuestions(e: kotlinx.serialization.json.JsonElement?): Map<String, CommunityQuestion> {
            val out = HashMap<String, CommunityQuestion>()
            for (row in (e as? JsonArray).orEmpty()) {
                if (out.size >= MAX_ITEMS) break
                val cells = row as? JsonArray ?: continue
                if (cells.size !in 2..3) continue
                val key = (cells[0] as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(hex::matches) ?: continue
                out[key] = question(cells[1], cells.getOrNull(2)) ?: continue
            }
            return out
        }

        private fun verify(body: ByteArray, signatureBase64: String, publicKeyBase64: String): Boolean = reporting("CommunityFormats.verify") {
            val raw = Base64.getDecoder().decode(signatureBase64.trim())
            if (raw.size != 64) return false
            val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(publicKeyBase64.trim())))
            Signature.getInstance("SHA256withECDSA").run { initVerify(key); update(body); verify(rawToDer(raw)) }
        }.getOrDefault(false)

        /** WebCrypto signs as r||s (32 bytes each); Java wants ASN.1 DER. */
        fun rawToDer(raw: ByteArray): ByteArray {
            require(raw.size == 64)
            fun integer(bytes: ByteArray): ByteArray {
                val v = BigInteger(1, bytes).toByteArray() // adds the sign byte when needed
                return byteArrayOf(0x02, v.size.toByte()) + v
            }
            val body = integer(raw.copyOfRange(0, 32)) + integer(raw.copyOfRange(32, 64))
            return byteArrayOf(0x30, body.size.toByte()) + body
        }

        fun derToRaw(der: ByteArray): ByteArray {
            var i = 2
            val out = ByteArrayOutputStream()
            repeat(2) {
                require(der[i] == 0x02.toByte())
                val len = der[i + 1].toInt()
                val v = BigInteger(1, der.copyOfRange(i + 2, i + 2 + len)).toByteArray().let { if (it.size > 32) it.copyOfRange(it.size - 32, it.size) else it }
                out.write(ByteArray(32 - v.size)); out.write(v)
                i += 2 + len
            }
            return out.toByteArray()
        }
    }
}

/**
 * The list in use, shared by the inbox and the sorter. Set by the app from the last verified download, and back to
 * [CommunityFormats.EMPTY] when the user stops contributing (only contributors get the community's updates).
 */
object CommunityState {
    @Volatile var formats: CommunityFormats = CommunityFormats.EMPTY
}
