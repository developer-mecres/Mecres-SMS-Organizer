package com.mecres.smsorganizer.parse.community

import com.mecres.smsorganizer.model.Category
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** A tiny string store, so the logic here runs in plain JVM tests. The app backs it with SharedPreferences. */
interface KeyValue {
    fun get(key: String): String?
    /** A null [value] removes the key. */
    fun put(key: String, value: String?)
    fun keys(prefix: String): Set<String>
}

class MemoryKeyValue : KeyValue {
    private val map = ConcurrentHashMap<String, String>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
    override fun keys(prefix: String): Set<String> = map.keys.filterTo(HashSet()) { it.startsWith(prefix) }
    fun dump(): List<String> = map.entries.map { "${it.key}=${it.value}" }
}

/**
 * The message a user is re-filing. [messageKey] is a hash of the sender and text, so the store never holds either and
 * the choice follows the content (Android reuses the id of a deleted message). [templateHash] is the masked format's
 * hash, or null when the format says too little to learn from (it would match unrelated texts).
 */
class CorrectionTarget private constructor(val address: String, val senderKey: String, val body: String, val messageKey: String, val templateHash: String?) {
    companion object {
        fun of(address: String, senderKey: String, body: String): CorrectionTarget =
            CorrectionTarget(address, senderKey, body, messageKeyOf(address, body), formatHashOf(body))

        fun messageKeyOf(address: String, body: String): String =
            MessageDigest.getInstance("SHA-256").digest("$address\n$body".toByteArray(Charsets.UTF_8)).take(16).joinToString("") { "%02x".format(it) }

        /** The masked format's hash, or null when the format says too little to stand for other texts. */
        fun formatHashOf(body: String): String? = TemplateMasker.mask(body).takeIf(TemplateMasker::isShareable)?.let(TemplateMasker::hash)
    }
}

/**
 * The categories a user chose for messages, kept on this phone. Choosing one for a message also teaches its format,
 * for that sender only, so the next text in the same format from the same sender is filed the same way. The message's
 * own choice wins over its format's. Thread safe: changes and undos are serialised; reads never block.
 */
class CategoryCorrections(private val kv: KeyValue) {
    /** What [set] changed, to put back with [undo]. */
    class Undo internal constructor(
        val target: CorrectionTarget, val category: Category,
        internal val previousMessage: Category?, internal val previousFormat: Category?,
    )

    private val lock = Any()
    /** Rule count per sender key, so senders without rules are answered without masking their texts. */
    private val senders: ConcurrentHashMap<String, Int> by lazy {
        ConcurrentHashMap<String, Int>().also { m -> kv.keys(FORMAT).forEach { k -> senderOf(k)?.let { s -> m.merge(s, 1, Int::plus) } } }
    }

    fun messageCategory(messageKey: String): Category? = named(kv.get(MESSAGE + messageKey))

    fun formatCategory(senderKey: String, templateHash: String): Category? = named(kv.get(formatKey(senderKey, templateHash)))

    fun hasRules(senderKey: String): Boolean = (senders[senderKey] ?: 0) > 0

    /** The user's choice for this message, or for its format from this sender; null when they made none. */
    fun categoryFor(target: CorrectionTarget): Category? =
        messageCategory(target.messageKey) ?: target.templateHash?.takeIf { hasRules(target.senderKey) }?.let { formatCategory(target.senderKey, it) }

    /**
     * Like [categoryFor], for the inbox: the text is masked only when this sender has format rules, so a list of a
     * thousand conversations costs a thousand short hashes, not a thousand maskings.
     */
    fun lookup(address: String, senderKey: String, body: String): Category? {
        messageCategory(CorrectionTarget.messageKeyOf(address, body))?.let { return it }
        if (!hasRules(senderKey)) return null
        return CorrectionTarget.formatHashOf(body)?.let { formatCategory(senderKey, it) }
    }

    fun set(target: CorrectionTarget, category: Category): Undo = synchronized(lock) {
        val undo = Undo(target, category, messageCategory(target.messageKey), target.templateHash?.let { formatCategory(target.senderKey, it) })
        kv.put(MESSAGE + target.messageKey, category.name)
        target.templateHash?.let { putFormat(target.senderKey, it, category) }
        undo
    }

    /** Puts back what [undo] changed, unless something newer has been chosen since. True when it was put back. */
    fun undo(undo: Undo): Boolean = synchronized(lock) {
        val t = undo.target
        if (messageCategory(t.messageKey) != undo.category) return false
        kv.put(MESSAGE + t.messageKey, undo.previousMessage?.name)
        t.templateHash?.let { hash -> if (formatCategory(t.senderKey, hash) == undo.category) putFormat(t.senderKey, hash, undo.previousFormat) }
        true
    }

    /** True when the user said this text is not a code, so the automatic code clean-up must leave it. */
    fun keepsFromOtpCleanup(messageKey: String): Boolean = messageCategory(messageKey)?.let { it != Category.OTP } ?: false

    fun clearAll() = synchronized(lock) {
        (kv.keys(MESSAGE) + kv.keys(FORMAT)).forEach { kv.put(it, null) }
        senders.clear()
    }

    private fun putFormat(sender: String, hash: String, category: Category?) {
        val counts = senders // loaded before the write, or the new key would be counted twice
        val key = formatKey(sender, hash)
        val had = kv.get(key) != null
        kv.put(key, category?.name)
        when {
            category != null && !had -> counts.merge(sender, 1, Int::plus)
            category == null && had -> counts.computeIfPresent(sender) { _, n -> (n - 1).takeIf { it > 0 } }
        }
    }

    private fun named(name: String?) = Category.entries.firstOrNull { it.name == name && it != Category.UNKNOWN }

    private companion object {
        const val MESSAGE = "m:"
        const val FORMAT = "f:"
        fun formatKey(sender: String, hash: String) = "$FORMAT$sender:$hash"
        fun senderOf(key: String): String? = key.removePrefix(FORMAT).substringBeforeLast(':', "").ifEmpty { null }
    }
}
