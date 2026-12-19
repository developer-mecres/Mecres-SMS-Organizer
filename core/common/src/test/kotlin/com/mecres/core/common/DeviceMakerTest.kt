package com.mecres.core.common

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DeviceMakerTest {
    @Test fun xiaomiFamilyIsDetectedByManufacturerOrBrand() {
        assertThat(DeviceMaker.isXiaomiFamily(manufacturer = "Xiaomi", brand = "Redmi")).isTrue()
        assertThat(DeviceMaker.isXiaomiFamily("XIAOMI", "POCO")).isTrue()
        assertThat(DeviceMaker.isXiaomiFamily("xiaomi", "xiaomi")).isTrue()
        assertThat(DeviceMaker.isXiaomiFamily("unknown", "Redmi")).isTrue()
        assertThat(DeviceMaker.isXiaomiFamily("unknown", "poco")).isTrue()
    }

    @Test fun othersAreNot() {
        assertThat(DeviceMaker.isXiaomiFamily("samsung", "samsung")).isFalse()
        assertThat(DeviceMaker.isXiaomiFamily("Google", "google")).isFalse()
        assertThat(DeviceMaker.isXiaomiFamily("OnePlus", "OnePlus")).isFalse()
    }

    @Test fun batterySettingsScreenDependsOnApiLevel() {
        // Android 12+ : App info page with the hint "Tap Battery, then Unrestricted".
        assertThat(DeviceMaker.batterySettingsScreen(31)).isEqualTo(BatteryScreen.APP_DETAILS_WITH_HINT)
        assertThat(DeviceMaker.batterySettingsScreen(36)).isEqualTo(BatteryScreen.APP_DETAILS_WITH_HINT)
        // Android 10 and 11 : the battery optimisation list.
        assertThat(DeviceMaker.batterySettingsScreen(29)).isEqualTo(BatteryScreen.IGNORE_OPTIMIZATION_LIST)
        assertThat(DeviceMaker.batterySettingsScreen(30)).isEqualTo(BatteryScreen.IGNORE_OPTIMIZATION_LIST)
    }
}
