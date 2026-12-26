package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff section 4 + S7: Needed vs Optional rows, battery + Xiaomi rows, Allow -> Done, Finish rule. */
class OnboardingPlanTest {
    private fun plan(maker: String = "Google", brand: String = "google", sdk: Int = 35) =
        OnboardingPlan.permissionRows(manufacturer = maker, brand = brand, sdkInt = sdk)

    @Test fun neededRowsInOrder() {
        assertThat(plan().filter { it.group == PermissionGroup.NEEDED }.map { it.id })
            .containsExactly(PermissionId.DEFAULT_SMS, PermissionId.NOTIFICATIONS, PermissionId.CONTACTS).inOrder()
    }

    @Test fun optionalRowsOnAPixel() {
        assertThat(plan().filter { it.group == PermissionGroup.OPTIONAL }.map { it.id })
            .containsExactly(PermissionId.PHONE, PermissionId.OVERLAY, PermissionId.UNRESTRICTED_BATTERY).inOrder()
    }

    @Test fun xiaomiFamilyAddsAutostartAndShortcuts() {
        for ((m, b) in listOf("Xiaomi" to "Redmi", "Xiaomi" to "POCO", "Xiaomi" to "Xiaomi")) {
            assertThat(plan(m, b).filter { it.group == PermissionGroup.OPTIONAL }.map { it.id }).containsExactly(
                PermissionId.PHONE, PermissionId.OVERLAY, PermissionId.UNRESTRICTED_BATTERY,
                PermissionId.XIAOMI_AUTOSTART, PermissionId.XIAOMI_HOME_SHORTCUTS,
            ).inOrder()
        }
    }

    @Test fun samsungDoesNotGetXiaomiRows() {
        assertThat(plan("samsung", "samsung").map { it.id }).doesNotContain(PermissionId.XIAOMI_AUTOSTART)
    }

    @Test fun xiaomiRowsAreSelfConfirmed() {
        val rows = plan("Xiaomi", "Redmi").associateBy { it.id }
        assertThat(rows[PermissionId.XIAOMI_AUTOSTART]!!.verification).isEqualTo(Verification.USER_CONFIRMS)
        assertThat(rows[PermissionId.XIAOMI_HOME_SHORTCUTS]!!.verification).isEqualTo(Verification.USER_CONFIRMS)
        assertThat(rows[PermissionId.UNRESTRICTED_BATTERY]!!.verification).isEqualTo(Verification.SYSTEM_CHECK)
        assertThat(rows[PermissionId.DEFAULT_SMS]!!.verification).isEqualTo(Verification.SYSTEM_CHECK)
    }

    @Test fun notificationsRowIsAlreadyDoneBelowAndroid13() {
        val row = plan(sdk = 32).first { it.id == PermissionId.NOTIFICATIONS }
        assertThat(row.grantedWithoutPrompt).isTrue()
        assertThat(plan(sdk = 33).first { it.id == PermissionId.NOTIFICATIONS }.grantedWithoutPrompt).isFalse()
    }

    @Test fun finishNeedsEveryNeededRow() {
        val rows = plan()
        val allOptionalOnly = rows.associate { it.id to (it.group == PermissionGroup.OPTIONAL) }
        assertThat(OnboardingPlan.canFinish(rows, allOptionalOnly)).isFalse()
        val neededOnly = rows.associate { it.id to (it.group == PermissionGroup.NEEDED) }
        assertThat(OnboardingPlan.canFinish(rows, neededOnly)).isTrue()
    }

    @Test fun rowStateMovesFromAllowToDone() {
        assertThat(RowState.of(granted = false, userConfirmed = false, verification = Verification.SYSTEM_CHECK, visitedSettings = false))
            .isEqualTo(RowState.ALLOW)
        assertThat(RowState.of(true, false, Verification.SYSTEM_CHECK, false)).isEqualTo(RowState.DONE)
    }

    @Test fun selfConfirmRowsAskAfterReturningFromSettings() {
        assertThat(RowState.of(false, false, Verification.USER_CONFIRMS, visitedSettings = false)).isEqualTo(RowState.ALLOW)
        assertThat(RowState.of(false, false, Verification.USER_CONFIRMS, visitedSettings = true)).isEqualTo(RowState.CONFIRM_TURNED_ON)
        assertThat(RowState.of(false, true, Verification.USER_CONFIRMS, visitedSettings = true)).isEqualTo(RowState.DONE)
    }

    @Test fun defaultSmsDeclinedShowsCantWorkScreen() {
        assertThat(OnboardingPlan.afterRoleResult(granted = false)).isEqualTo(OnboardingStep.CANT_WORK_YET)
        assertThat(OnboardingPlan.afterRoleResult(granted = true)).isEqualTo(OnboardingStep.PERMISSIONS)
    }

    @Test fun stepsIncludeConsentOnlyWhereNeeded() {
        assertThat(OnboardingPlan.steps(needsConsentCard = true)).containsExactly(
            OnboardingStep.WELCOME, OnboardingStep.CONSENT, OnboardingStep.PERMISSIONS, OnboardingStep.FIRST_SCAN,
        ).inOrder()
        assertThat(OnboardingPlan.steps(needsConsentCard = false)).containsExactly(
            OnboardingStep.WELCOME, OnboardingStep.PERMISSIONS, OnboardingStep.FIRST_SCAN,
        ).inOrder()
    }

    @Test fun nothingIsReadBeforeTheRoleIsHeld() {
        assertThat(OnboardingPlan.mayReadMessages(holdsSmsRole = false, hasReadPermission = false)).isFalse()
        assertThat(OnboardingPlan.mayReadMessages(holdsSmsRole = false, hasReadPermission = true)).isTrue()
        assertThat(OnboardingPlan.mayReadMessages(holdsSmsRole = true, hasReadPermission = false)).isTrue()
    }
}
