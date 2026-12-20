package com.mecres.core.common

/** App lock (handoff 16): lock on cold start and after more than [backgroundTimeoutMillis] in the background. */
class AppLockPolicy(val backgroundTimeoutMillis: Long = 60_000) {
    fun shouldLock(enabled: Boolean, coldStart: Boolean, backgroundedAtMillis: Long?, nowMillis: Long): Boolean {
        if (!enabled) return false
        if (coldStart) return true
        val since = backgroundedAtMillis ?: return false
        if (nowMillis < since) return true // clock moved back: be safe
        return nowMillis - since > backgroundTimeoutMillis
    }
}
