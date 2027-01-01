package com.mecres.smsorganizer

import android.app.Application
import com.mecres.smsorganizer.notifications.SmsNotifier
import com.mecres.smsorganizer.telephony.UserDataBackup
import com.mecres.smsorganizer.telephony.importUserSettings
import javax.inject.Inject
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class MecresSmsApplication : Application() {
    @Inject lateinit var notifier: SmsNotifier
    @Inject lateinit var userData: UserDataBackup
    @Inject lateinit var scheduled: com.mecres.smsorganizer.schedule.ScheduledSends
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        // After a restore from Android's backup: settings first, before Hilt builds the stores that read them.
        AutoBackup.applyRestoredSettings(this) { importUserSettings(this, it) }
        super.onCreate()
        TelemetryInit.prepare(this)
        notifier.install() // also covers a process started by the SMS receiver
        OrganizerWork.scheduleDaily(this)
        // Telemetry starts only after consent is known (TelemetryGate). See TelemetryInit.
        TelemetryInit.applyCurrentConsent(this, postHogLater = true)
        // Scheduled texts: anything due while the app was not running, and the alarm set again.
        scope.launch { com.mecres.core.common.reporting("MecresSmsApplication.scheduled") { scheduled.run() } }
        scope.launch {
            // Then the rest of a restored record, and the texts read again; stars wait for texts not back yet.
            AutoBackup.finishRestore(this@MecresSmsApplication, userData::importData) { OrganizerWork.read(this@MecresSmsApplication, newMessage = true) }
            AutoBackup.retryPendingMarks(this@MecresSmsApplication) { stars, reactions -> userData.matchMarks(stars, reactions) }
        }
    }
}
