package com.mecres.smsorganizer.backup

import com.google.crypto.tink.subtle.AesGcmHkdfStreaming
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.random.Random
import kotlin.random.asKotlinRandom

sealed class BackupException(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    class WrongPassphrase : BackupException("wrong backup passphrase")
    class Corrupt(cause: Throwable? = null) : BackupException("backup file is damaged", cause)
    class NotABackup : BackupException("not a Mecres backup file")
}

fun interface PassphraseKdf {
    fun derive(passphrase: CharArray, salt: ByteArray, outLen: Int): ByteArray
}

/**
 * Argon2id via BouncyCastle (pure Java, works on Android too; docs/decisions.md D-007).
 * Production parameters: CHECK AT BUILD on a low-end phone (target ~1 s). Defaults: 64 MiB, 3 passes.
 */
class Argon2idKdf(val memoryKiB: Int = 64 * 1024, val iterations: Int = 3, val parallelism: Int = 1) : PassphraseKdf {
    override fun derive(passphrase: CharArray, salt: ByteArray, outLen: Int): ByteArray {
        val p = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(salt)
            .withMemoryAsKB(memoryKiB).withIterations(iterations).withParallelism(parallelism).build()
        return ByteArray(outLen).also { Argon2BytesGenerator().apply { init(p) }.generateBytes(passphrase, it) }
    }
}

data class BackupHeader(val version: Int, val kdfMemoryKiB: Int, val kdfIterations: Int, val kdfParallelism: Int, val salt: ByteArray, val keyCheck: ByteArray) {
    fun encode(): ByteArray = ByteArrayOutputStream().also { bo ->
        DataOutputStream(bo).apply {
            write(MAGIC); writeByte(version); writeInt(kdfMemoryKiB); writeInt(kdfIterations); writeInt(kdfParallelism)
            write(salt); write(keyCheck)
        }
    }.toByteArray()

    companion object {
        val MAGIC = "MECRESBK".toByteArray()
        const val SALT_LEN = 16
        const val CHECK_LEN = 32
    }
}

/**
 * Backup archive (handoff 14): header + AES-256-GCM streaming ciphertext in 4 MB segments (Tink).
 * Key = Argon2id(passphrase, salt). Header is the associated data, so it cannot be altered.
 */
object BackupArchive {
    const val SEGMENT_SIZE = 4 * 1024 * 1024

    /** Limits for KDF settings read from a file: a crafted header must not exhaust memory or hang the phone. */
    const val MIN_MEMORY_KIB = 8 * 1024
    const val MAX_MEMORY_KIB = 1024 * 1024
    const val MAX_ITERATIONS = 20
    const val MAX_PARALLELISM = 16

    fun write(input: InputStream, output: OutputStream, passphrase: CharArray, kdf: Argon2idKdf, random: Random = SecureRandom().asKotlinRandom()) =
        write(output, passphrase, kdf, random) { input.copyTo(it) }

    /** As above, for content too large to hold: [body] writes it into the encrypting stream. */
    fun write(output: OutputStream, passphrase: CharArray, kdf: Argon2idKdf, random: Random = SecureRandom().asKotlinRandom(), body: (OutputStream) -> Unit) {
        require(passphrase.isNotEmpty()) { "backup passphrase is empty" }
        val salt = random.nextBytes(BackupHeader.SALT_LEN)
        val km = kdf.derive(passphrase, salt, 64)
        val header = BackupHeader(1, kdf.memoryKiB, kdf.iterations, kdf.parallelism, salt, keyCheck(km))
        val h = header.encode()
        output.write(h)
        try {
            streaming(km).newEncryptingStream(NonClosing(output), h).use { body(it) }
        } finally { km.fill(0) }
        output.flush()
    }

    fun readHeader(input: InputStream): BackupHeader {
        val d = DataInputStream(input)
        val magic = ByteArray(BackupHeader.MAGIC.size)
        if (runCatching { d.readFully(magic) }.isFailure || !magic.contentEquals(BackupHeader.MAGIC)) throw BackupException.NotABackup()
        return try {
            val v = d.readUnsignedByte(); val mem = d.readInt(); val it = d.readInt(); val par = d.readInt()
            val salt = ByteArray(BackupHeader.SALT_LEN).also(d::readFully)
            val check = ByteArray(BackupHeader.CHECK_LEN).also(d::readFully)
            if (v != 1) throw BackupException.NotABackup()
            if (mem !in MIN_MEMORY_KIB..MAX_MEMORY_KIB || it !in 1..MAX_ITERATIONS || par !in 1..MAX_PARALLELISM) throw BackupException.Corrupt()
            BackupHeader(v, mem, it, par, salt, check)
        } catch (e: IOException) { throw BackupException.Corrupt(e) }
    }

    /**
     * Decrypts into [output]. On any exception the caller must discard what was written (each 4 MB segment is
     * authenticated, but a cut-off file is only detected at the end).
     */
    @Suppress("UNUSED_PARAMETER")
    fun read(input: InputStream, output: OutputStream, passphrase: CharArray, kdf: Argon2idKdf) {
        val header = readHeader(input)
        val params = Argon2idKdf(header.kdfMemoryKiB, header.kdfIterations, header.kdfParallelism)
        val km = params.derive(passphrase, header.salt, 64)
        try {
            if (!MessageDigest.isEqual(keyCheck(km), header.keyCheck)) throw BackupException.WrongPassphrase()
            streaming(km).newDecryptingStream(input, header.encode()).use { it.copyTo(output) }
        } catch (e: IOException) { throw BackupException.Corrupt(e) } catch (e: java.security.GeneralSecurityException) { throw BackupException.Corrupt(e) }
        finally { km.fill(0) }
    }

    /**
     * Checks the passphrase and every segment to the end, keeping nothing, then returns a way to open the content
     * again. Nothing of a wrong or damaged file is ever handed out, and nothing decrypted is written to disk.
     */
    fun verified(open: () -> InputStream, passphrase: CharArray): () -> InputStream {
        var key: ByteArray? = null
        var aad: ByteArray? = null
        open().use { input ->
            val header = readHeader(input)
            val km = Argon2idKdf(header.kdfMemoryKiB, header.kdfIterations, header.kdfParallelism).derive(passphrase, header.salt, 64)
            if (!MessageDigest.isEqual(keyCheck(km), header.keyCheck)) throw BackupException.WrongPassphrase()
            try {
                streaming(km).newDecryptingStream(input, header.encode()).use { it.copyTo(Discard) }
            } catch (e: IOException) { throw BackupException.Corrupt(e) } catch (e: java.security.GeneralSecurityException) { throw BackupException.Corrupt(e) }
            key = km
            aad = header.encode()
        }
        return {
            val input = open()
            readHeader(input)
            streaming(key!!).newDecryptingStream(input, aad!!)
        }
    }

    private object Discard : OutputStream() {
        override fun write(b: Int) = Unit
        override fun write(b: ByteArray, off: Int, len: Int) = Unit
    }

    private fun streaming(km: ByteArray) = AesGcmHkdfStreaming(km.copyOfRange(0, 32), "HmacSha256", 32, SEGMENT_SIZE, 0)

    private fun keyCheck(km: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(km.copyOfRange(32, 64), "HmacSHA256")) }.doFinal("mecres-backup-check".toByteArray())

    private class NonClosing(out: OutputStream) : java.io.FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len) }
        override fun close() { flush() }
    }
}

data class BackupFile(val id: String, val createdAtMillis: Long)

object BackupRetention {
    /** Keeps the newest [keep] (at least one, always the newest). */
    fun toDelete(all: List<BackupFile>, keep: Int = 3): List<BackupFile> = all.sortedByDescending { it.createdAtMillis }.drop(keep.coerceAtLeast(1))
}

/** Restore skips duplicates by (address, date, body hash). */
data class RestoreKey(val address: String, val dateMillis: Long, val bodyHash: String) {
    companion object {
        fun of(address: String, dateMillis: Long, body: String) = RestoreKey(address, dateMillis,
            MessageDigest.getInstance("SHA-256").digest(body.toByteArray()).joinToString("") { "%02x".format(it) })
    }
}

data class BackupConstraints(val unmetered: Boolean, val chargingPreferred: Boolean) {
    companion object { fun of(wifiOnly: Boolean) = BackupConstraints(unmetered = wifiOnly, chargingPreferred = true) }
}

object DriveBackup {
    /** Hidden app folder only; we cannot see the user's other files. */
    val SCOPES = listOf("https://www.googleapis.com/auth/drive.appdata")
}
