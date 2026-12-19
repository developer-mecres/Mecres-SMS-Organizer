package com.mecres.smsorganizer.onboarding

import android.Manifest
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mecres.smsorganizer.model.PermissionId

class AndroidPermissionChecker(private val context: Context) : PermissionChecker {
    private fun has(p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

    override fun isGranted(id: PermissionId): Boolean = when (id) {
        PermissionId.DEFAULT_SMS -> context.getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_SMS) == true
        PermissionId.NOTIFICATIONS -> android.os.Build.VERSION.SDK_INT < 33 || has(Manifest.permission.POST_NOTIFICATIONS)
        PermissionId.CONTACTS -> has(Manifest.permission.READ_CONTACTS)
        PermissionId.PHONE -> has(Manifest.permission.READ_PHONE_STATE)
        PermissionId.OVERLAY -> Settings.canDrawOverlays(context)
        PermissionId.UNRESTRICTED_BATTERY -> context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)
        PermissionId.XIAOMI_AUTOSTART, PermissionId.XIAOMI_HOME_SHORTCUTS -> false // not readable; user confirms
    }
}

/** Intents for the settings pages (handoff 4). CHECK AT BUILD: MIUI/HyperOS screen names on current versions. */
object SystemIntents {
    fun forRequest(context: Context, r: SystemRequest): Intent? {
        val pkg = context.packageName
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
        return when (r) {
            SystemRequest.SmsRole -> context.getSystemService(RoleManager::class.java)?.createRequestRoleIntent(RoleManager.ROLE_SMS)
            SystemRequest.OverlaySettings -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$pkg"))
            SystemRequest.BatteryAppDetails -> details
            SystemRequest.BatteryOptimizationList -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            SystemRequest.XiaomiAutostart -> Intent().setComponent(ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"))
                .takeIf { it.resolveActivity(context.packageManager) != null } ?: details
            SystemRequest.XiaomiPermissionEditor -> Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", pkg)
                .takeIf { it.resolveActivity(context.packageManager) != null } ?: details
            SystemRequest.Notifications, SystemRequest.Contacts, SystemRequest.Phone -> null // runtime permission prompts
        }
    }

    fun runtimePermission(r: SystemRequest): String? = when (r) {
        SystemRequest.Notifications -> Manifest.permission.POST_NOTIFICATIONS
        SystemRequest.Contacts -> Manifest.permission.READ_CONTACTS
        SystemRequest.Phone -> Manifest.permission.READ_PHONE_STATE
        else -> null
    }
}
