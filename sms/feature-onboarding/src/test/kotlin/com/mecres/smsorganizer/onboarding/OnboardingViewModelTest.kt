package com.mecres.smsorganizer.onboarding

import com.google.common.truth.Truth.assertThat
import com.mecres.core.ui.PermissionRowState
import com.mecres.smsorganizer.model.PermissionId
import org.junit.Test

class OnboardingViewModelTest {
    private class FakeChecker(val granted: MutableSet<PermissionId> = mutableSetOf()) : PermissionChecker {
        override fun isGranted(id: PermissionId) = id in granted
    }

    private fun vm(checker: FakeChecker = FakeChecker(), maker: String = "Xiaomi", brand: String = "Redmi") =
        OnboardingViewModel(checker, DeviceInfo(manufacturer = maker, brand = brand, sdkInt = 35), FakeConfirmStore())

    @Test fun xiaomiPhoneShowsBatteryAutostartAndShortcutRows() {
        val ids = vm().state.value.rows.map { it.id }
        assertThat(ids).containsAtLeast("unrestricted_battery", "xiaomi_autostart", "xiaomi_home_shortcuts")
    }

    @Test fun pixelShowsBatteryRowOnly() {
        val ids = vm(maker = "Google", brand = "google").state.value.rows.map { it.id }
        assertThat(ids).contains("unrestricted_battery")
        assertThat(ids).containsNoneOf("xiaomi_autostart", "xiaomi_home_shortcuts")
    }

    @Test fun onResumeRechecksEveryRow() {
        val checker = FakeChecker()
        val vm = vm(checker)
        checker.granted += PermissionId.UNRESTRICTED_BATTERY
        vm.onResume()
        assertThat(vm.state.value.rows.first { it.id == "unrestricted_battery" }.state).isEqualTo(PermissionRowState.Done)
    }

    @Test fun selfConfirmFlow() {
        val vm = vm()
        vm.onAllow("xiaomi_autostart")
        vm.onResume()
        assertThat(vm.state.value.rows.first { it.id == "xiaomi_autostart" }.state).isEqualTo(PermissionRowState.ConfirmTurnedOn)
        vm.onConfirmTurnedOn("xiaomi_autostart")
        assertThat(vm.state.value.rows.first { it.id == "xiaomi_autostart" }.state).isEqualTo(PermissionRowState.Done)
    }

    @Test fun finishNeedsTheNeededRows() {
        val checker = FakeChecker()
        val vm = vm(checker)
        assertThat(vm.state.value.canFinish).isFalse()
        checker.granted += listOf(PermissionId.DEFAULT_SMS, PermissionId.NOTIFICATIONS, PermissionId.CONTACTS)
        vm.onResume()
        assertThat(vm.state.value.canFinish).isTrue()
    }

    @Test fun allowAsksForTheRightSystemScreen() {
        val vm = vm()
        assertThat(vm.onAllow("default_sms")).isEqualTo(SystemRequest.SmsRole)
        assertThat(vm.onAllow("unrestricted_battery")).isEqualTo(SystemRequest.BatteryAppDetails)
        assertThat(vm.onAllow("xiaomi_autostart")).isEqualTo(SystemRequest.XiaomiAutostart)
        assertThat(vm.onAllow("xiaomi_home_shortcuts")).isEqualTo(SystemRequest.XiaomiPermissionEditor)
        assertThat(vm.onAllow("overlay")).isEqualTo(SystemRequest.OverlaySettings)
    }

    private class FakeConfirmStore : ConfirmStore {
        private val s = mutableSetOf<String>()
        override fun isConfirmed(id: String) = id in s
        override fun confirm(id: String) { s += id }
    }
}
