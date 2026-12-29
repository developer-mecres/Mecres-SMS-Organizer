package com.mecres.smsorganizer

import android.content.Context
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.DefaultSim
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** The settings that have an effect today. An unknown stored value means the default. */
@Singleton
class SettingsStore @Inject constructor(@ApplicationContext context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val settings: StateFlow<AppSettings> = state

    @Synchronized fun save(value: AppSettings) {
        prefs.edit()
            .putString("theme", value.theme.name)
            .putString("density", value.density.name)
            .putString("filter", value.defaultFilter.name)
            .putInt("sim", (value.defaultSim as? DefaultSim.Fixed)?.subscriptionId ?: -1)
            .putString("voice_speed", value.voiceSpeed.name)
            .putString("otp", value.otpAutoDelete.name)
            .putString("lock", value.lockScreenPreview.name)
            .putBoolean("app_lock", value.appLock)
            .putBoolean("finance_lock", value.financeLock)
            .putBoolean("ask_spend", value.askSpendCategory)
            .putBoolean("show_balance", value.showBalance)
            .apply { value.shareCategories?.let { putBoolean("share_categories", it) } }
            .apply()
        state.value = read()
    }

    private inline fun <reified T : Enum<T>> read(key: String, default: T): T =
        enumValues<T>().firstOrNull { it.name == prefs.getString(key, null) } ?: default

    private fun read(): AppSettings {
        val d = AppSettings()
        val sim = prefs.getInt("sim", -1)
        return d.copy(
            theme = read("theme", d.theme),
            density = read("density", d.density),
            defaultFilter = read("filter", d.defaultFilter),
            defaultSim = if (sim >= 0) DefaultSim.Fixed(sim) else DefaultSim.AskEveryTime,
            voiceSpeed = read("voice_speed", d.voiceSpeed),
            otpAutoDelete = read("otp", d.otpAutoDelete),
            lockScreenPreview = read("lock", d.lockScreenPreview),
            appLock = prefs.getBoolean("app_lock", d.appLock),
            financeLock = prefs.getBoolean("finance_lock", d.financeLock),
            shareCategories = if (prefs.contains("share_categories")) prefs.getBoolean("share_categories", false) else null,
            askSpendCategory = prefs.getBoolean("ask_spend", d.askSpendCategory),
            showBalance = prefs.getBoolean("show_balance", d.showBalance),
        )
    }
}
