package com.mecres.smsorganizer.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlin.random.Random

/** Handoff 14: AES-256-GCM in 4 MB segments, key from Argon2id(passphrase), wrong passphrase fails cleanly. */
class BackupTest {
    private val kdf = Argon2idKdf(memoryKiB = 8 * 1024, iterations = 2, parallelism = 1) // small for tests

    private fun roundTrip(data: ByteArray, pass: String = "correct horse"): ByteArray {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream(data), out, pass.toCharArray(), kdf, random = Random(7))
        val back = ByteArrayOutputStream()
        BackupArchive.read(ByteArrayInputStream(out.toByteArray()), back, pass.toCharArray(), kdf)
        return back.toByteArray()
    }

    @Test fun roundTripSmall() {
        assertThat(roundTrip("hello".toByteArray())).isEqualTo("hello".toByteArray())
    }

    @Test fun roundTripAcrossSeveralSegments() {
        val big = Random(1).nextBytes(BackupArchive.SEGMENT_SIZE * 2 + 1234)
        assertThat(roundTrip(big)).isEqualTo(big)
    }

    @Test fun emptyPayload() {
        assertThat(roundTrip(ByteArray(0))).isEmpty()
    }

    @Test fun wrongPassphraseFailsCleanly() {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream("secret".toByteArray()), out, "right".toCharArray(), kdf)
        val e = assertThrows(BackupException.WrongPassphrase::class.java) {
            BackupArchive.read(ByteArrayInputStream(out.toByteArray()), ByteArrayOutputStream(), "wrong".toCharArray(), kdf)
        }
        assertThat(e).isNotNull()
    }

    @Test fun tamperingIsDetected() {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream(Random(3).nextBytes(10_000)), out, "p".toCharArray(), kdf)
        val bytes = out.toByteArray(); bytes[bytes.size - 20] = (bytes[bytes.size - 20].toInt() xor 0x55).toByte()
        assertThrows(BackupException.Corrupt::class.java) {
            BackupArchive.read(ByteArrayInputStream(bytes), ByteArrayOutputStream(), "p".toCharArray(), kdf)
        }
    }

    @Test fun notABackupFile() {
        assertThrows(BackupException.NotABackup::class.java) {
            BackupArchive.read(ByteArrayInputStream("PK\u0003\u0004 zip file".toByteArray()), ByteArrayOutputStream(), "p".toCharArray(), kdf)
        }
    }

    @Test fun ciphertextDoesNotContainPlaintext() {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream("Rs.1,250.00 debited from A/c XX1234".toByteArray()), out, "p".toCharArray(), kdf)
        assertThat(String(out.toByteArray(), Charsets.ISO_8859_1)).doesNotContain("debited")
    }

    @Test fun segmentSizeIsFourMegabytes() {
        assertThat(BackupArchive.SEGMENT_SIZE).isEqualTo(4 * 1024 * 1024)
    }

    @Test fun headerRecordsKdfParametersForRestoreOnAnotherPhone() {
        val out = ByteArrayOutputStream()
        BackupArchive.write(ByteArrayInputStream(ByteArray(1)), out, "p".toCharArray(), kdf)
        val header = BackupArchive.readHeader(ByteArrayInputStream(out.toByteArray()))
        assertThat(header.kdfMemoryKiB).isEqualTo(8 * 1024)
        assertThat(header.kdfIterations).isEqualTo(2)
        assertThat(header.salt).hasLength(16)
    }

    @Test fun keepTheLastThree() {
        val all = listOf(BackupFile("a", 1), BackupFile("b", 4), BackupFile("c", 2), BackupFile("d", 3))
        assertThat(BackupRetention.toDelete(all, keep = 3).map { it.id }).containsExactly("a")
        assertThat(BackupRetention.toDelete(all.take(2), keep = 3)).isEmpty()
    }

    @Test fun restoreSkipsDuplicates() {
        val existing = setOf(RestoreKey.of("+15550100", 1000, "hi"))
        assertThat(RestoreKey.of("+15550100", 1000, "hi") in existing).isTrue()
        assertThat(RestoreKey.of("+15550100", 1001, "hi") in existing).isFalse()
    }

    @Test fun scheduleConstraints() {
        assertThat(BackupConstraints.of(wifiOnly = true).unmetered).isTrue()
        assertThat(BackupConstraints.of(wifiOnly = false).unmetered).isFalse()
        assertThat(BackupConstraints.of(true).chargingPreferred).isTrue()
    }

    @Test fun driveScopeIsAppDataOnly() {
        assertThat(DriveBackup.SCOPES).containsExactly("https://www.googleapis.com/auth/drive.appdata")
    }
}
