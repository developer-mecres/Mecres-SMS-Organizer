package com.mecres.smsorganizer

import android.content.pm.ApplicationInfo
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.LocalStrings
import com.mecres.smsorganizer.data.DbState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * Keep app data on uninstall (Arif, 29 Dec 2026; REQUESTS.md K-01 to K-07). Android 10+ shows a "Keep app data" box in
 * its uninstall dialog only for apps that set hasFragileUserData. A reinstall then finds the old files; these tests cover
 * what the app does with them. The real uninstall and reinstall can only be checked on a phone (docs/keep-app-data.md).
 */
@RunWith(RobolectricTestRunner::class)
class KeepDataManifestTest {
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val info = ctx.packageManager.getApplicationInfo(ctx.packageName, 0)

    /** ApplicationInfo.hasFragileUserData() is hidden from apps; Robolectric's real framework classes still have it. */
    @Test fun uninstallOffersKeepAppData() {
        val fragile = ApplicationInfo::class.java.getMethod("hasFragileUserData").invoke(info) as Boolean
        assertThat(fragile).isTrue()
    }

    /** Keeping data on this phone is the user's choice at uninstall; Android's own cloud backup stays off (handoff S11). */
    @Test fun androidCloudBackupStaysOff() {
        assertThat(info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP).isEqualTo(0)
    }
}

class StartStageTest {
    @Test fun firstStartIsWelcome() {
        assertThat(startStage(onboardingDone = false, canReadSms = false)).isEqualTo(Stage.WELCOME)
        assertThat(startStage(onboardingDone = false, canReadSms = true)).isEqualTo(Stage.WELCOME)
    }

    @Test fun normalStartIsMain() {
        assertThat(startStage(onboardingDone = true, canReadSms = true)).isEqualTo(Stage.MAIN)
    }

    /** A reinstall with kept data keeps "onboarding done" but Android has taken back the SMS role and permissions. */
    @Test fun keptDataWithoutPermissionsAsksForThemAgain() {
        assertThat(startStage(onboardingDone = true, canReadSms = false)).isEqualTo(Stage.PERMISSIONS)
    }
}

@RunWith(RobolectricTestRunner::class)
class ReinstallWithKeptDataTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun keptOnboardingButNoPermissionsOpensThePermissionsStepNotWelcome() {
        OnboardingPrefs(ctx).done = true
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag("perm_title").assertIsDisplayed()
            compose.onNodeWithTag("get_started").assertDoesNotExist()
        }
    }

    @Test fun keptOnboardingWithPermissionsOpensTheApp() {
        OnboardingPrefs(ctx).done = true
        shadowOf(ctx).grantPermissions(android.Manifest.permission.READ_SMS)
        ActivityScenario.launch(MainActivity::class.java).use {
            compose.onNodeWithTag("perm_title").assertDoesNotExist()
            compose.onNodeWithTag("get_started").assertDoesNotExist()
        }
    }
}

@RunWith(RobolectricTestRunner::class)
class UnreadableDataRecoveryTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())

    private var rebuilt = 0
    private var restores = 0

    private fun reminders(db: DbState?) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides strings) {
            RemindersScreen(OrganizerState(db), { _, _ -> }, {}, {}, {}, { rebuilt++ }, onRestoreBackup = { restores++ })
        }
    }

    private fun finance(db: DbState) = compose.setContent {
        CompositionLocalProvider(LocalStrings provides strings) {
            FinanceScreen(OrganizerState(db), {}, {}, { rebuilt++ }, onRestoreBackup = { restores++ })
        }
    }

    @Test fun unreadableDataOffersRestoreFromABackupOnReminders() {
        reminders(DbState.KeyLost)
        compose.onNodeWithTag("db_restore").assertIsDisplayed().performClick()
        compose.onNodeWithTag("db_restore_confirm").assertIsDisplayed().performClick()
        compose.waitForIdle()
        // Restoring needs a working database, so it starts fresh first, then opens the backup screen.
        assertThat(rebuilt).isEqualTo(1)
        assertThat(restores).isEqualTo(1)
    }

    @Test fun unreadableDataOffersRestoreFromABackupOnFinance() {
        finance(DbState.KeyLost)
        compose.onNodeWithTag("db_restore").assertIsDisplayed().performClick()
        compose.onNodeWithTag("db_restore_confirm").performClick()
        compose.waitForIdle()
        assertThat(rebuilt).isEqualTo(1)
        assertThat(restores).isEqualTo(1)
    }

    @Test fun cancellingTheRestoreChangesNothing() {
        reminders(DbState.KeyLost)
        compose.onNodeWithTag("db_restore").performClick()
        compose.onNodeWithTag("db_restore_cancel").performClick()
        compose.waitForIdle()
        assertThat(rebuilt).isEqualTo(0)
        assertThat(restores).isEqualTo(0)
        compose.onNodeWithTag("db_restore_confirm").assertDoesNotExist()
    }

    @Test fun rebuildFromMessagesStillWorksAndDoesNotOpenTheBackupScreen() {
        reminders(DbState.KeyLost)
        compose.onNodeWithTag("db_rebuild").performClick()
        compose.onNodeWithTag("db_rebuild_confirm").performClick()
        compose.waitForIdle()
        assertThat(rebuilt).isEqualTo(1)
        assertThat(restores).isEqualTo(0)
    }

    /** A passing failure (busy disk) must never offer to clear data: only Try again. */
    @Test fun aPassingFailureOffersOnlyTryAgain() {
        reminders(DbState.Failed)
        compose.onNodeWithTag("db_retry").assertIsDisplayed()
        compose.onNodeWithTag("db_restore").assertDoesNotExist()
        compose.onNodeWithTag("db_rebuild").assertDoesNotExist()
    }

    @Test fun stillOpeningShowsNoRecovery() {
        reminders(null)
        compose.onNodeWithTag("db_restore").assertDoesNotExist()
        compose.onNodeWithTag("db_retry").assertDoesNotExist()
    }
}

@RunWith(RobolectricTestRunner::class)
class KeepDataNoticeTest {
    @get:Rule val compose = createComposeRule()
    private val strings = ResourceStrings(ApplicationProvider.getApplicationContext())

    @Test fun backupScreenExplainsKeepAppData() {
        compose.setContent {
            CompositionLocalProvider(LocalStrings provides strings) {
                BackupScreen(BackupStatus(), isDefault = true, onBack = {}, onBackUp = {}, onRestore = {})
            }
        }
        compose.onNodeWithTag("backup_keep_data").assertExists().assertTextContains("Keep app data", substring = true)
    }
}
