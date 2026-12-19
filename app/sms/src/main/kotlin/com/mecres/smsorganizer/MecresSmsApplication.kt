package com.mecres.smsorganizer

import android.app.Application
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MecresSmsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // Telemetry starts only after consent is known (TelemetryGate). See TelemetryInit.
        TelemetryInit.applyCurrentConsent(this)
    }
}
