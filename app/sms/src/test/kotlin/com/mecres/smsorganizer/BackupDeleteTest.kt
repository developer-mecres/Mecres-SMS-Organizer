package com.mecres.smsorganizer

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.backup.Argon2idKdf
import com.mecres.smsorganizer.backup.BackupArchive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * "Delete a backup file" (Arif, 29 Dec 2026): the backup lives where the user saved it (often their own Google Drive),
 * so the app lets them pick it and delete it, and only ever deletes a file that is one of its own backups.
 */
@RunWith(RobolectricTestRunner::class)
class BackupDeleteTest {
    @get:Rule val compose = createComposeRule()

    private fun realBackup(): ByteArray = ByteArrayOutputStream().also {
        BackupArchive.write(ByteArrayInputStream("hello".toByteArray()), it, "a long passphrase".toCharArray(), Argon2idKdf(memoryKiB = 8 * 1024, iterations = 1))
    }.toByteArray()

    @Test fun onlyTheAppsOwnBackupsCountAsBackups() {
        assertThat(BackupFiles.isBackup { ByteArrayInputStream(realBackup()) }).isTrue()
        assertThat(BackupFiles.isBackup { ByteArrayInputStream("my holiday photos".toByteArray()) }).isFalse()
        assertThat(BackupFiles.isBackup { ByteArrayInputStream(ByteArray(0)) }).isFalse()
        assertThat(BackupFiles.isBackup { null }).isFalse()
        assertThat(BackupFiles.isBackup { throw java.io.FileNotFoundException() }).isFalse()
    }

    @Test fun theDeleteButtonIsThereWithoutBeingTheMainAction() {
        var asked = 0
        compose.setContent { BackupScreen(BackupStatus(), isDefault = false, onBack = {}, onBackUp = {}, onRestore = {}, onDeleteFile = { asked++ }) }
        compose.onNodeWithTag("backup_delete_file").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        assertThat(asked).isEqualTo(1)
        compose.onNodeWithTag("backup_now").assertIsDisplayed()
    }

    @Test fun deletingAsksFirstAndNamesTheFile() {
        var deleted = 0
        var cancelled = 0
        compose.setContent { BackupDeleteDialog("sms-organizer-2026-12-29.mbk", onConfirm = { deleted++ }, onCancel = { cancelled++ }) }
        compose.onNodeWithText("sms-organizer-2026-12-29.mbk", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("backup_delete_confirm").performClick()
        assertThat(deleted).isEqualTo(1)
        assertThat(cancelled).isEqualTo(0)
    }
}
