package com.mecres.core.ui

import com.mecres.core.common.ErrorReport
import com.mecres.core.common.reporting
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One private text blob. */
interface BlobStore {
    fun read(): String?
    fun write(text: String)
    fun clear()
}

/** AES-GCM file with its key in AndroidKeyStore, in the folder Android never backs up. */
class SupportBlobStore(context: Context) : BlobStore {
    private val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, "support.bin"))

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply { init(spec) }.generateKey()
    }

    /** Null when there is nothing, or it cannot be decrypted. */
    override fun read(): String? = reporting("SupportBlobStore.1") {
        // No file yet is the normal first run, not a failure worth reporting.
        val bytes = try { file.readFully() } catch (e: java.io.FileNotFoundException) { return@reporting null }
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
    }.getOrNull()

    /** A failed write keeps the old file; it never crashes the app. */
    override fun write(text: String) {
        reporting("SupportBlobStore.2") {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val bytes = cipher.iv + cipher.doFinal(text.toByteArray(Charsets.UTF_8))
            val out = file.startWrite()
            try {
                out.write(bytes)
                file.finishWrite(out)
            } catch (e: java.io.IOException) { ErrorReport.report("SupportBlobStore.3", e);
                file.failWrite(out)
            }
        }
    }

    override fun clear() {
        file.delete()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "mecres_support"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
