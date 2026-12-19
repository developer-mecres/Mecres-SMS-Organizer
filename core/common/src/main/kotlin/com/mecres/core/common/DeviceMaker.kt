package com.mecres.core.common

enum class BatteryScreen { APP_DETAILS_WITH_HINT, IGNORE_OPTIMIZATION_LIST }

/** Phone-maker rules for the optional background rows (handoff 4). */
object DeviceMaker {
    private val xiaomiBrands = setOf("xiaomi", "redmi", "poco")

    fun isXiaomiFamily(manufacturer: String, brand: String): Boolean =
        manufacturer.trim().lowercase() == "xiaomi" || brand.trim().lowercase() in xiaomiBrands

    /** Android 12+ opens App info with a hint; 10 and 11 open the battery optimisation list. Never the direct prompt. */
    fun batterySettingsScreen(sdkInt: Int): BatteryScreen =
        if (sdkInt >= 31) BatteryScreen.APP_DETAILS_WITH_HINT else BatteryScreen.IGNORE_OPTIMIZATION_LIST
}
