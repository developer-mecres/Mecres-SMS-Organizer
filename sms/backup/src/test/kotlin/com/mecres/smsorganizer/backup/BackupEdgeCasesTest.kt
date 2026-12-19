package com.mecres.smsorganizer.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.random.Random

/** Review 2026-12-19: a crafted backup file must not hang or exhaust the phone. */
class BackupEdgeCasesTest {
    private val kdf = Argon2idKdf(memoryKiB = 8 * 1024, iterations = 2, parallelism = 1)

    private fun header(mem: Int, it: Int, par: Int): ByteArray = ByteArrayOutputStream().also { bo ->
        DataOutputStream(bo).apply { write(BackupHeader.MAGIC); writeByte(1); writeInt(mem); writeInt(it); writeInt(par); write(ByteArray(16)); write(ByteArray(32)) }
    }.toByteArray()

    @Test fun absurdKdfSettingsInTheFileAreRejectedBeforeDeriving() {
        for ((m, i, p) in listOf(Triple(Int.MAX_VALUE, 3, 1), Triple(64 * 1024, 1_000_000, 1), Triple(64 * 1024, 3, 0), Triple(-1, 3, 1), Triple(64 * 1024, 0, 1), Triple(64 * 1024, 3, 255))) {
            val start = System.nanoTime()
            assertThrows(BackupException.Corrupt::class.java) {
                BackupArchive.read(ByteArrayInputStream(header(m, i, p)), ByteArrayOutputStream(), "x".toCharArray(), kdf)
            }
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(2_000)
        }
    }

    @Test fun emptyPassphraseIsRefused() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupArchive.write(ByteArrayInputStream(ByteArray(1)), ByteArrayOutputStream(), CharArray(0), kdf)
        }
    }

    @Test fun emptyBackupRoundTrips() {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream(ByteArray(0)), out, "pw".toCharArray(), kdf, random = Random(3))
        val back = ByteArrayOutputStream()
        BackupArchive.read(ByteArrayInputStream(out.toByteArray()), back, "pw".toCharArray(), kdf)
        assertThat(back.size()).isEqualTo(0)
    }

    @Test fun retentionNeverDeletesTheNewestBackup() {
        val files = listOf(BackupFile("a", 1), BackupFile("b", 3), BackupFile("c", 2))
        assertThat(BackupRetention.toDelete(files, keep = 0).map { it.id }).containsExactly("c", "a")
        assertThat(BackupRetention.toDelete(files, keep = -3).map { it.id }).doesNotContain("b")
    }
}
