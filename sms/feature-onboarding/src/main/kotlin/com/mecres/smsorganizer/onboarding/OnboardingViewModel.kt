package com.mecres.smsorganizer.onboarding

import androidx.lifecycle.ViewModel
import com.mecres.core.common.BatteryScreen
import com.mecres.core.common.DeviceMaker
import com.mecres.core.ui.PermissionRowState
import com.mecres.core.ui.PermissionRowUi
import com.mecres.smsorganizer.model.OnboardingPlan
import com.mecres.smsorganizer.model.PermissionGroup
import com.mecres.smsorganizer.model.PermissionId
import com.mecres.smsorganizer.model.RowState
import com.mecres.smsorganizer.model.Verification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

fun interface PermissionChecker { fun isGranted(id: PermissionId): Boolean }

/** Remembers "I've turned it on" for rows Android cannot read (Xiaomi Autostart, home screen shortcuts). */
interface ConfirmStore { fun isConfirmed(id: String): Boolean; fun confirm(id: String) }

data class DeviceInfo(val manufacturer: String, val brand: String, val sdkInt: Int)

sealed interface SystemRequest {
    data object SmsRole : SystemRequest
    data object Notifications : SystemRequest
    data object Contacts : SystemRequest
    data object Phone : SystemRequest
    data object OverlaySettings : SystemRequest
    /** Android 12+: App info page with the hint "Tap Battery, then Unrestricted". */
    data object BatteryAppDetails : SystemRequest
    /** Android 10 and 11: ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS. Never the direct exemption prompt. */
    data object BatteryOptimizationList : SystemRequest
    data object XiaomiAutostart : SystemRequest
    data object XiaomiPermissionEditor : SystemRequest
}

data class OnboardingUiState(val rows: List<PermissionRowUi> = emptyList(), val canFinish: Boolean = false)

/**
 * Permissions step (handoff 4 + S7). Row titles and descriptions are string keys from the supplied translation files;
 * the composable resolves them. Re-checks every row on ON_RESUME.
 */
class OnboardingViewModel(
    private val checker: PermissionChecker,
    private val device: DeviceInfo,
    private val confirmStore: ConfirmStore,
) : ViewModel() {
    private val plan = OnboardingPlan.permissionRows(device.manufacturer, device.brand, device.sdkInt)
    private val visited = mutableSetOf<PermissionId>()
    private val _state = MutableStateFlow(OnboardingUiState())
    val state: StateFlow<OnboardingUiState> = _state.asStateFlow()

    init { refresh() }

    fun onResume() = refresh()

    fun onAllow(id: String): SystemRequest {
        val pid = PermissionId.fromKey(id) ?: error("unknown row $id")
        visited += pid
        return when (pid) {
            PermissionId.DEFAULT_SMS -> SystemRequest.SmsRole
            PermissionId.NOTIFICATIONS -> SystemRequest.Notifications
            PermissionId.CONTACTS -> SystemRequest.Contacts
            PermissionId.PHONE -> SystemRequest.Phone
            PermissionId.OVERLAY -> SystemRequest.OverlaySettings
            PermissionId.UNRESTRICTED_BATTERY -> when (DeviceMaker.batterySettingsScreen(device.sdkInt)) {
                BatteryScreen.APP_DETAILS_WITH_HINT -> SystemRequest.BatteryAppDetails
                BatteryScreen.IGNORE_OPTIMIZATION_LIST -> SystemRequest.BatteryOptimizationList
            }
            PermissionId.XIAOMI_AUTOSTART -> SystemRequest.XiaomiAutostart
            PermissionId.XIAOMI_HOME_SHORTCUTS -> SystemRequest.XiaomiPermissionEditor
        }
    }

    fun onConfirmTurnedOn(id: String) { confirmStore.confirm(id); refresh() }

    private fun refresh() {
        val states = plan.associate { row ->
            val granted = row.grantedWithoutPrompt || (row.verification == Verification.SYSTEM_CHECK && checker.isGranted(row.id))
            row.id to RowState.of(granted, confirmStore.isConfirmed(row.id.key), row.verification, row.id in visited)
        }
        val rows = plan.map { row ->
            PermissionRowUi(
                id = row.id.key,
                title = TITLES.getValue(row.id),
                description = TITLES.getValue(row.id) + "_why",
                needed = row.group == PermissionGroup.NEEDED,
                state = when (states.getValue(row.id)) {
                    RowState.ALLOW -> PermissionRowState.Allow
                    RowState.CONFIRM_TURNED_ON -> PermissionRowState.ConfirmTurnedOn
                    RowState.DONE -> PermissionRowState.Done
                },
                selfConfirmed = row.verification == Verification.USER_CONFIRMS,
            )
        }
        _state.value = OnboardingUiState(rows, OnboardingPlan.canFinish(plan, states.mapValues { it.value == RowState.DONE }))
    }

    private companion object {
        val TITLES = mapOf(
            PermissionId.DEFAULT_SMS to "perm_default_sms", PermissionId.NOTIFICATIONS to "perm_notif", PermissionId.CONTACTS to "perm_contacts",
            PermissionId.PHONE to "perm_phone", PermissionId.OVERLAY to "perm_overlay", PermissionId.UNRESTRICTED_BATTERY to "perm_battery",
            PermissionId.XIAOMI_AUTOSTART to "perm_autostart", PermissionId.XIAOMI_HOME_SHORTCUTS to "perm_shortcuts",
        )
    }
}
