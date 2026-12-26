package com.mecres.smsorganizer.model

import com.mecres.core.common.DeviceMaker

enum class PermissionGroup { NEEDED, OPTIONAL }

enum class PermissionId(val key: String) {
    DEFAULT_SMS("default_sms"), NOTIFICATIONS("notifications"), CONTACTS("contacts"),
    PHONE("phone"), OVERLAY("overlay"), UNRESTRICTED_BATTERY("unrestricted_battery"),
    XIAOMI_AUTOSTART("xiaomi_autostart"), XIAOMI_HOME_SHORTCUTS("xiaomi_home_shortcuts");

    companion object { fun fromKey(key: String) = entries.firstOrNull { it.key == key } }
}

/** SYSTEM_CHECK rows turn Done on resume when Android reports them granted; USER_CONFIRMS rows can't be read. */
enum class Verification { SYSTEM_CHECK, USER_CONFIRMS }

data class PermissionRow(
    val id: PermissionId,
    val group: PermissionGroup,
    val verification: Verification,
    val grantedWithoutPrompt: Boolean = false,
)

enum class RowState {
    ALLOW, CONFIRM_TURNED_ON, DONE;

    companion object {
        fun of(granted: Boolean, userConfirmed: Boolean, verification: Verification, visitedSettings: Boolean): RowState = when {
            granted -> DONE
            verification == Verification.USER_CONFIRMS && userConfirmed -> DONE
            verification == Verification.USER_CONFIRMS && visitedSettings -> CONFIRM_TURNED_ON
            else -> ALLOW
        }
    }
}

enum class OnboardingStep { WELCOME, CONSENT, PERMISSIONS, CANT_WORK_YET, FIRST_SCAN }

/** Battery Doctor style onboarding (Arif): welcome, EU/UK consent where needed, Needed/Optional permissions, scan. */
object OnboardingPlan {
    fun permissionRows(manufacturer: String, brand: String, sdkInt: Int): List<PermissionRow> = buildList {
        add(PermissionRow(PermissionId.DEFAULT_SMS, PermissionGroup.NEEDED, Verification.SYSTEM_CHECK))
        add(PermissionRow(PermissionId.NOTIFICATIONS, PermissionGroup.NEEDED, Verification.SYSTEM_CHECK, grantedWithoutPrompt = sdkInt < 33))
        add(PermissionRow(PermissionId.CONTACTS, PermissionGroup.NEEDED, Verification.SYSTEM_CHECK))
        add(PermissionRow(PermissionId.PHONE, PermissionGroup.OPTIONAL, Verification.SYSTEM_CHECK))
        add(PermissionRow(PermissionId.OVERLAY, PermissionGroup.OPTIONAL, Verification.SYSTEM_CHECK))
        add(PermissionRow(PermissionId.UNRESTRICTED_BATTERY, PermissionGroup.OPTIONAL, Verification.SYSTEM_CHECK))
        if (DeviceMaker.isXiaomiFamily(manufacturer, brand)) {
            add(PermissionRow(PermissionId.XIAOMI_AUTOSTART, PermissionGroup.OPTIONAL, Verification.USER_CONFIRMS))
            add(PermissionRow(PermissionId.XIAOMI_HOME_SHORTCUTS, PermissionGroup.OPTIONAL, Verification.USER_CONFIRMS))
        }
    }

    fun canFinish(rows: List<PermissionRow>, done: Map<PermissionId, Boolean>): Boolean =
        rows.filter { it.group == PermissionGroup.NEEDED }.all { done[it.id] == true }

    fun afterRoleResult(granted: Boolean): OnboardingStep = if (granted) OnboardingStep.PERMISSIONS else OnboardingStep.CANT_WORK_YET

    fun steps(needsConsentCard: Boolean): List<OnboardingStep> = buildList {
        add(OnboardingStep.WELCOME)
        if (needsConsentCard) add(OnboardingStep.CONSENT)
        add(OnboardingStep.PERMISSIONS)
        add(OnboardingStep.FIRST_SCAN)
    }

    /** Reading needs only the read permission, so messages show (read only) without the SMS role; sending needs the role. */
    fun mayReadMessages(holdsSmsRole: Boolean, hasReadPermission: Boolean): Boolean = holdsSmsRole || hasReadPermission
}
