package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager

data class Sim(val subId: Int, val slot: Int, val name: String)

object Sims {
    /** Empty without the phone permission; the system's default SIM is used then. */
    @android.annotation.SuppressLint("MissingPermission") // checked in the first line
    fun active(context: Context): List<Sim> {
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return reporting("Sims.1") {
            context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList.orEmpty()
                .map { Sim(it.subscriptionId, it.simSlotIndex, it.displayName?.toString().orEmpty()) }
        }.getOrDefault(emptyList())
    }
}
