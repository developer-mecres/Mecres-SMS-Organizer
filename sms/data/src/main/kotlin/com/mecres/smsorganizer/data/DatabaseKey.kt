package com.mecres.smsorganizer.data

import com.mecres.core.common.ErrorReport
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The wrapped key file exists but cannot be opened (Keystore key gone or file damaged). The app shows a recovery screen. */
class DatabaseKeyUnavailableException(cause: Throwable?) : Exception("database key cannot be unwrapped", cause)

/**
 * 32 random bytes, wrapped by an AES-GCM Android Keystore key, stored in noBackupFilesDir (handoff 5).
 * CHECK AT BUILD: StrongBox when available; SQLCipher build includes FTS5 + trigram (else FTS4 unicode61 + LIKE).
 *
 * Review 2026-12-19: creation is serialised (two threads on first start used to make two different keys, so the
 * database became unreadable), the file is written atomically, and a damaged file is a typed error, not a crash loop.
 */
object DatabaseKey {
    private const val ALIAS = "mecres_sms_db_wrap"
    private const val FILE = "db.key"
    private const val DB = "sms.db"
    private const val IV_LEN = 12
    private const val TAG_BYTES = 16
    private val lock = Any()

    /** What [get] does with what it finds on disk and in the Keystore. */
    internal enum class Plan { CREATE, UNWRAP, LOST }

    /**
     * Pure part of [get]. After an uninstall with "Keep app data", Android keeps the app's user id, its files and its
     * Keystore entries, so all three are found again and the old key is opened (docs/keep-app-data.md). Never make a
     * new key for an existing database or key file: that would lock the old data away for good.
     */
    internal fun plan(keyFileExists: Boolean, wrapKeyExists: Boolean, databaseExists: Boolean): Plan = when {
        keyFileExists && wrapKeyExists -> Plan.UNWRAP
        keyFileExists || databaseExists -> Plan.LOST
        else -> Plan.CREATE // a wrapping key left alone with no files (for example after Clear storage) is safe to reuse
    }

    fun get(context: Context): ByteArray = synchronized(lock) {
        val f = File(context.noBackupFilesDir, FILE)
        val aliasExists = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.containsAlias(ALIAS)
        val plan = plan(f.exists(), aliasExists, context.getDatabasePath(DB).exists())
        if (plan == Plan.LOST) throw DatabaseKeyUnavailableException(null)
        val wrapKey = keystoreKey()
        if (plan == Plan.UNWRAP) return unwrap(f.readBytes(), wrapKey)
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey) }
        val tmp = File(f.parentFile, "$FILE.tmp")
        tmp.writeBytes(c.iv + c.doFinal(raw))
        check(tmp.renameTo(f)) { "could not store the database key" }
        raw
    }

    /** Pure part of [get], testable without the Keystore. */
    internal fun unwrap(bytes: ByteArray, wrapKey: SecretKey): ByteArray {
        if (bytes.size != IV_LEN + 32 + TAG_BYTES) throw DatabaseKeyUnavailableException(null)
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(128, bytes, 0, IV_LEN))
                doFinal(bytes, IV_LEN, bytes.size - IV_LEN)
            }
        } catch (e: GeneralSecurityException) { ErrorReport.report("DatabaseKey.1", e); throw DatabaseKeyUnavailableException(e) }
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    @Volatile private var instance: SmsDatabase? = null

    /** One database per process: two Room instances on the same file race on writes and invalidation. */
    fun open(context: Context): SmsDatabase = instance ?: synchronized(lock) {
        instance ?: run {
            System.loadLibrary("sqlcipher")
            val db = Room.databaseBuilder(context.applicationContext, SmsDatabase::class.java, DB)
                .openHelperFactory(SupportOpenHelperFactory(get(context)))
                .build()
            // Room opens lazily: open now, so a bad key or file fails here and nothing broken is cached.
            try { db.openHelper.writableDatabase } catch (e: Throwable) { ErrorReport.report("DatabaseKey.2", e); db.close(); throw e }
            db.also { instance = it }
        }
    }

    /** Deletes the database and its key. Only on the user's confirmed request. */
    fun delete(context: Context) = synchronized(lock) {
        instance?.close(); instance = null
        context.deleteDatabase(DB)
        File(context.noBackupFilesDir, FILE).delete()
        Unit
    }
}
