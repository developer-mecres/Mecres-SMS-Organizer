package com.mecres.smsorganizer

/**
 * The first screen on start. A reinstall with "Keep app data" keeps "onboarding done", but Android has taken back the
 * SMS role and every permission, so the permissions step comes again instead of an app that cannot read texts
 * (docs/keep-app-data.md). The welcome screen is not shown twice.
 */
fun startStage(onboardingDone: Boolean, canReadSms: Boolean): Stage = when {
    !onboardingDone -> Stage.WELCOME
    !canReadSms -> Stage.PERMISSIONS
    else -> Stage.MAIN
}
