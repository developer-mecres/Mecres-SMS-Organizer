package com.mecres.core.telemetry

import com.mecres.core.common.reporting
import java.io.File

/**
 * Where crash and analytics events wait while the phone is offline (offline review O-09).
 *
 * Sentry keeps events it cannot send in its own disk cache and sends them when the network is back; `beforeSend`
 * scrubs each event before it reaches that cache, so nothing unscrubbed is ever written. We fix the folder (so we can
 * empty it) and its size (so a long time offline cannot fill the phone). The folder is under noBackupFilesDir: not
 * cleared under storage pressure like cacheDir (a crash report survives), and never copied to Google's device backup.
 */
object TelemetryStorage {
    const val SENTRY_DIR = "sentry"
    /** Oldest are dropped first when full. Crash reports count against this too. */
    const val MAX_CACHED_SENTRY_ENVELOPES = 30

    fun sentryDir(noBackupFilesDir: File) = File(noBackupFilesDir, SENTRY_DIR)

    const val POSTHOG_DIR = "posthog"
    /** PostHog's own default is 1000; analytics events are small and only from the typed catalogue. */
    const val MAX_QUEUED_POSTHOG_EVENTS = 1000

    fun postHogDir(noBackupFilesDir: File) = File(noBackupFilesDir, POSTHOG_DIR)

    /**
     * Sharing switched off (or never allowed): events captured earlier and still waiting offline are deleted, so they
     * are not sent the next time sharing is on. Safe to call on every start. Returns false if something stayed.
     */
    fun purge(dir: File): Boolean = reporting("TelemetryStorage.1") {
        if (dir.exists()) dir.walkBottomUp().forEach { it.delete() }
        !dir.exists()
    }.getOrDefault(false) // never throws: a full or read-only disk must not crash start-up or the switch

    /** What the gate means for buffered events. */
    fun keepBuffered(gate: TelemetryGate): Boolean = gate.canSend
}
