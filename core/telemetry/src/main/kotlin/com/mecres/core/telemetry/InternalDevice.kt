package com.mecres.core.telemetry

/**
 * True on the owner's and testers' devices (debug build, emulator or USB debugging on). Everything sent from such a
 * device is marked, so it can be kept out of the real-user dashboards. Set once when the app starts.
 */
object InternalDevice {
    @Volatile var marked: Boolean = false

    fun isInternal(debugBuild: Boolean, usbDebugging: Boolean, hardware: String): Boolean =
        debugBuild || usbDebugging || hardware == "ranchu" || hardware == "goldfish"

    /** Added to every analytics event. */
    fun properties(): Map<String, Any> = if (marked) mapOf("is_internal" to true, "environment" to "internal") else mapOf("environment" to "production")
}
