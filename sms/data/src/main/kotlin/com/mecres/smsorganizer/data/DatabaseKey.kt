package com.mecres.smsorganizer.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.room.Room
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 32 random bytes, wrapped by an AES-GCM Android Keystore key, stored in noBackupFilesDir (handoff 5).
 * CHECK AT BUILD: StrongBox when available; SQLCipher build includes FTS5 + trigram (else FTS4 unicode61 + LIKE).
 */
object DatabaseKey {
    private const val ALIAS = "mecres_sms_db_wrap"
    private const val FILE = "db.key"

    fun get(context: Context): ByteArray {
        val f = File(context.noBackupFilesDir, FILE)
        val wrapKey = keystoreKey()
        if (f.exists()) {
            val bytes = f.readBytes()
            val iv = bytes.copyOfRange(0, 12)
            return Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.DECRYPT_MODE, wrapKey, GCMParameterSpec(128, iv)); doFinal(bytes, 12, bytes.size - 12) }
        }
        val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey) }
        f.writeBytes(c.iv + c.doFinal(raw))
        return raw
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }

    fun open(context: Context): SmsDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, SmsDatabase::class.java, "sms.db")
            .openHelperFactory(SupportOpenHelperFactory(get(context)))
            .build()
    }
}
