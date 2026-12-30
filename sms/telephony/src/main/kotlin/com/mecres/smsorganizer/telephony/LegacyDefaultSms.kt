package com.mecres.smsorganizer.telephony

import android.content.Context
import android.content.Intent
import android.provider.Telephony

/**
 * The default SMS app on Android 8 and 9 (API 26 to 28), which have no RoleManager (docs/legacy-android-8-9.md, L-01,
 * L-02). Uses only APIs from Android 4.4, so it is safe on every version; [DefaultSmsRole] calls it below Android 10
 * only. The onboarding module has its own copy of these two lines (it does not depend on this module); the legacy
 * tests check that both agree.
 */
object LegacyDefaultSms {
    /** True when Android's default SMS app is this app. */
    fun isDefault(context: Context): Boolean = Telephony.Sms.getDefaultSmsPackage(context) == context.packageName

    /** Opens the system's "Change SMS app?" dialog for this app; the caller re-checks [isDefault] when it returns. */
    fun requestIntent(context: Context): Intent =
        Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
}
