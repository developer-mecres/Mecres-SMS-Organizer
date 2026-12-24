package com.mecres.smsorganizer

import com.mecres.core.common.reporting
import com.mecres.core.telemetry.InternalDevice
import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.telemetry.TelemetryEvents

/**
 * The only way the app sends a usage event. Names and values come from the fixed catalogue; nothing is sent before
 * consent, and internal devices are marked. Thread safe.
 */
object Analytics {
    /** Tests replace this, so no test event leaves the machine. */
    @Volatile var sink: (String, Map<String, Any>) -> Unit = TelemetryInit::capture

    fun track(event: TelemetryEvent, properties: Map<String, Any> = emptyMap()) {
        reporting("Analytics.${event.wireName}") {
            val built = TelemetryEvents.build(event, properties)
            sink(built.name, built.properties + InternalDevice.properties())
        }
    }
}
