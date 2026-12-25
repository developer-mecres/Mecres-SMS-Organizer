package com.mecres.smsorganizer

import android.app.Application
import com.mecres.smsorganizer.notifications.SmsNotifier
import javax.inject.Inject
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MecresSmsApplication : Application() {
    @Inject lateinit var notifier: SmsNotifier

    override fun onCreate() {
        super.onCreate()
        TelemetryInit.prepare(this)
        notifier.install() // also covers a process started by the SMS receiver
        OrganizerWork.scheduleDaily(this)
        // Telemetry starts only after consent is known (TelemetryGate). See TelemetryInit.
        TelemetryInit.applyCurrentConsent(this, postHogLater = true)
    }
}
