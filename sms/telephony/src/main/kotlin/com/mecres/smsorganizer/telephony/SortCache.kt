package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import com.mecres.smsorganizer.model.Category
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers how texts were sorted, also after the app closes, because sorting about a thousand texts with the rules is
 * the slowest part of opening the app. Thread safe.
 *
 * An entry is a keyed hash of the text and its sender, the category and two flags: never the text, the sender or a
 * code. The random key ([State.salt]) stops a sender from crafting two texts that share an entry. Entries follow the
 * content, not the message id, which Android may use again after a deletion.
 *
 * [stamp] names the rules that made the entries. A file with another stamp, or a damaged one, is ignored.
 */
internal class SortCache(private val file: File, private val stamp: String) {
    private class State(val salt: ByteArray, val stored: Map<Long, Byte>)

    private val state by lazy { reporting("SortCache.1") { read() }.getOrNull() ?: State(ByteArray(SALT).also(SecureRandom()::nextBytes), emptyMap()) }
    /** Entries used since the app started. */
    private val live = ConcurrentHashMap<Long, Sorted>()
    @Volatile private var dirty = false

    /** True when nothing was kept from an earlier run. Reads the file the first time. */
    fun startedEmpty(): Boolean = state.stored.isEmpty()

    fun key(address: String, body: String, isContact: Boolean): Long {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(state.salt)
        digest.update((if (isContact) 1 else 0).toByte())
        // The length keeps "ab" + "c" apart from "a" + "bc".
        digest.update(ByteBuffer.allocate(4).putInt(address.length).array())
        digest.update(address.toByteArray())
        digest.update(body.toByteArray())
        return ByteBuffer.wrap(digest.digest()).long
    }

    operator fun get(key: Long): Sorted? = live[key] ?: state.stored[key]?.let(::unpack)?.also { live.putIfAbsent(key, it) }

    operator fun set(key: Long, value: Sorted) {
        live[key] = value
        dirty = true
    }

    /** Writes new entries to the file. After a [complete] reading of the inbox, entries nobody asked for are dropped. */
    @Synchronized fun save(complete: Boolean) {
        if (!dirty) return
        dirty = false // before the copy: an entry added from here on is written next time
        val entries = HashMap<Long, Byte>()
        if (!complete) entries.putAll(state.stored)
        live.forEach { (key, value) -> entries[key] = pack(value) }
        reporting("SortCache.2") { write(entries) }
    }

    private fun write(entries: Map<Long, Byte>) {
        // Written beside the file and moved over it, so a kill half way leaves the old file whole.
        val next = File(file.path + ".new")
        try {
            DataOutputStream(next.outputStream().buffered()).use { out ->
                out.writeInt(FORMAT)
                out.writeUTF(stamp)
                out.write(state.salt)
                out.writeInt(minOf(entries.size, MAX))
                entries.entries.take(MAX).forEach { (key, value) -> out.writeLong(key); out.writeByte(value.toInt()) }
            }
            Files.move(next.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            next.delete() // gone already after a successful move
        }
    }

    private fun read(): State? {
        if (!file.exists()) return null
        return DataInputStream(file.inputStream().buffered()).use { input ->
            if (input.readInt() != FORMAT || input.readUTF() != stamp) return@use null
            val salt = ByteArray(SALT).also(input::readFully)
            val count = input.readInt()
            check(count in 0..MAX) { "damaged" }
            val stored = HashMap<Long, Byte>(count * 2)
            repeat(count) { stored[input.readLong()] = input.readByte() }
            State(salt, stored)
        }
    }

    companion object {
        private const val FORMAT = 1
        private const val SALT = 16
        /** Newest text of each conversation, so far more than a phone has; about 180 KB. */
        const val MAX = 20_000
        private const val SCAM = 0x40
        private const val OTP = 0x20

        private fun pack(s: Sorted): Byte = (s.category.ordinal or (if (s.isScam) SCAM else 0) or (if (s.isOtp) OTP else 0)).toByte()

        private fun unpack(b: Byte): Sorted? = Category.entries.getOrNull(b.toInt() and 0x1F)
            ?.let { Sorted(it, otpCode = null, isScam = b.toInt() and SCAM != 0, isOtp = b.toInt() and OTP != 0) }
    }
}
