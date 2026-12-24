package com.mecres.smsorganizer

import android.app.KeyguardManager
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat

/** Asks for the fingerprint or phone PIN on behalf of one activity. Create it in onCreate, so a prompt survives rotation. */
class Unlocker(private val activity: AppCompatActivity, private val lock: LockController) {
    private val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = lock.succeeded()
        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) = lock.cancelled()
    })

    /** A phone with no screen lock has nothing to ask with. */
    fun authenticate(action: LockAction) {
        lock.pending = action
        if (activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) {
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(ResourceStrings(activity).get(if (action == LockAction.OpenFinance) "set_fin_lock_short" else "set_app_lock"))
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                    .build(),
            )
        } else if (action is LockAction.Change && (action.settings.appLock || action.settings.financeLock)) {
            lock.cancelled()
            Toast.makeText(activity, ResourceStrings(activity).get("lock_need_screen_lock"), Toast.LENGTH_LONG).show()
        } else {
            lock.succeeded()
        }
    }
}
