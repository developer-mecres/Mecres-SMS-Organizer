package com.mecres.smsorganizer.data

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.KeyGenerator

/** Review 2026-12-19: a damaged or foreign key file is a typed error the app can recover from, not a crash loop. */
class DatabaseKeyTest {
    private val wrap = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun wrapped(raw: ByteArray): ByteArray = Cipher.getInstance("AES/GCM/NoPadding").run { init(Cipher.ENCRYPT_MODE, wrap); iv + doFinal(raw) }

    @Test fun unwrapsAGoodFile() {
        val raw = ByteArray(32) { it.toByte() }
        assertThat(DatabaseKey.unwrap(wrapped(raw), wrap)).isEqualTo(raw)
    }

    @Test fun truncatedOrEmptyFileIsTyped() {
        assertThrows(DatabaseKeyUnavailableException::class.java) { DatabaseKey.unwrap(ByteArray(0), wrap) }
        assertThrows(DatabaseKeyUnavailableException::class.java) { DatabaseKey.unwrap(wrapped(ByteArray(32)).copyOf(30), wrap) }
    }

    @Test fun tamperedOrForeignFileIsTyped() {
        val f = wrapped(ByteArray(32)); f[20] = (f[20].toInt() xor 1).toByte()
        assertThrows(DatabaseKeyUnavailableException::class.java) { DatabaseKey.unwrap(f, wrap) }
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        assertThrows(DatabaseKeyUnavailableException::class.java) { DatabaseKey.unwrap(wrapped(ByteArray(32)), other) }
    }
}
