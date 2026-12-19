package com.mecres.smsorganizer.otp

import com.mecres.smsorganizer.model.LockScreenPreview
import com.mecres.smsorganizer.model.OtpAutoDelete

object OtpExpiry {
    fun expiresAt(detectedAtMillis: Long, setting: OtpAutoDelete): Long? = setting.durationMillis?.let { detectedAtMillis + it }
}

data class OtpRecord(val id: Long, val expiresAtMillis: Long?, val starred: Boolean)

/** OtpCleanupWorker's plan: starred OTPs are never deleted (handoff 7). */
object OtpCleanupPlanner {
    fun toDelete(items: List<OtpRecord>, nowMillis: Long): List<OtpRecord> =
        items.filter { !it.starred && it.expiresAtMillis != null && it.expiresAtMillis <= nowMillis }

    fun nextRunAt(items: List<OtpRecord>, nowMillis: Long): Long? =
        items.filter { !it.starred && it.expiresAtMillis != null && it.expiresAtMillis > nowMillis }.minOfOrNull { it.expiresAtMillis!! }
}

/** Text for on-device TextToSpeech: one character at a time with short pauses; tap repeats. */
object DigitSpeech {
    fun spaced(code: String): String = code.toList().joinToString(" , ")
}

sealed interface PublicText {
    data object ShowFull : PublicText
    data class CodeFrom(val sender: String) : PublicText
    data object NewMessage : PublicText
}

/** NotificationCompat.setPublicVersion() content for the lock screen. */
object LockScreenText {
    fun publicVersion(isOtp: Boolean, senderDisplay: String, setting: LockScreenPreview): PublicText = when (setting) {
        LockScreenPreview.SHOW_ALL -> PublicText.ShowFull
        LockScreenPreview.HIDE_ALL -> PublicText.NewMessage
        LockScreenPreview.HIDE_OTPS -> if (isOtp) PublicText.CodeFrom(senderDisplay) else PublicText.ShowFull
    }
}

enum class OtpSurface { OVERLAY, HEADS_UP }

object OtpPresentation {
    const val OVERLAY_TIMEOUT_MILLIS = 30_000L

    /** Overlay only when allowed, the phone is unlocked and the foreground service may start (threat model). */
    fun choose(canDrawOverlays: Boolean, keyguardLocked: Boolean, foregroundServiceAllowed: Boolean): OtpSurface =
        if (canDrawOverlays && !keyguardLocked && foregroundServiceAllowed) OtpSurface.OVERLAY else OtpSurface.HEADS_UP
}

object ClipboardPolicy {
    const val CLEAR_AFTER_MILLIS = 60_000L
    /** ClipDescription.EXTRA_IS_SENSITIVE exists from API 33. */
    const val SENSITIVE_FLAG_MIN_SDK = 33

    fun shouldClear(copiedAtMillis: Long, nowMillis: Long, clipIsStillOurs: Boolean): Boolean =
        clipIsStillOurs && nowMillis - copiedAtMillis >= CLEAR_AFTER_MILLIS
}
