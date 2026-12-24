package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.AppSettings
import org.junit.Test

class LockControllerTest {
    private var settings = AppSettings(appLock = true, financeLock = true)
    private var time = 0L
    private fun controller() = LockController({ settings }, { settings = it }, { time })
    private fun LockController.pass(action: LockAction) { pending = action; succeeded() }

    @Test fun startsLockedAndLocksAgainOnlyAfterAMinuteAway() {
        val c = controller()
        c.onStart()
        assertThat(c.appLocked.value).isTrue()
        c.pass(LockAction.OpenApp)
        c.onStop(false); time += 60_000; c.onStart()
        assertThat(c.appLocked.value).isFalse()
        c.onStop(false); time += 60_001; c.onStart()
        assertThat(c.appLocked.value).isTrue()
    }

    @Test fun rotationDoesNotCountAsLeaving() {
        val c = controller()
        c.pass(LockAction.OpenApp); c.pass(LockAction.OpenFinance)
        c.onStop(changingConfigurations = true); time += 600_000; c.onStart()
        assertThat(c.appLocked.value).isFalse()
        assertThat(c.financeOpen.value).isTrue()
    }

    @Test fun financeLocksWhenLeft() {
        val c = controller()
        c.pass(LockAction.OpenFinance)
        c.leftFinance()
        assertThat(c.financeOpen.value).isFalse()
        c.pass(LockAction.OpenFinance); c.onStop(false)
        assertThat(c.financeOpen.value).isFalse()
    }

    @Test fun aLockSettingChangesOnlyAfterSuccessAndKeepsOtherSettings() {
        val c = controller()
        c.pending = LockAction.Change(settings.copy(appLock = false)); c.cancelled(); c.succeeded()
        assertThat(settings.appLock).isTrue()
        c.pass(LockAction.Change(settings.copy(appLock = false)))
        assertThat(settings.appLock).isFalse()
        assertThat(settings.financeLock).isTrue()
    }

    @Test fun nothingLocksWhenTurnedOff() {
        settings = AppSettings()
        val c = controller()
        c.onStop(false); time += 600_000; c.onStart()
        assertThat(c.appLocked.value).isFalse()
    }

    @Test fun movingBetweenOurOwnScreensIsNotLeaving() {
        settings = settings.copy(appLock = true)
        val c = controller()
        c.onStart()
        c.pass(LockAction.OpenApp)
        c.onStart() // New message opens over the inbox
        c.onStop(false)
        time += 120_000
        c.onStart()
        assertThat(c.appLocked.value).isFalse()
        c.onStop(false)
        c.onStop(false) // now really gone
        time += 120_000
        c.onStart()
        assertThat(c.appLocked.value).isTrue()
    }
}
