package com.mecres.smsorganizer.parse

import java.io.File
import java.security.MessageDigest

/**
 * Gemma 3 270M arrives as a Play Asset Delivery on-demand pack (handoff 8.6, S13a), downloaded by Google Play, Wi-Fi
 * only. Play resumes an interrupted download by itself; the app decides only when to ask, when to wait, when to try
 * again, and that a model is used only after its file is complete and verified. Offline review O-08.
 *
 * These states mirror AssetPackStatus / AssetPackErrorCode; the Android adapter maps them (CHECK AT BUILD: names and
 * values in the current com.google.android.play:asset-delivery).
 */
enum class PackStatus { UNKNOWN, NOT_INSTALLED, PENDING, DOWNLOADING, TRANSFERRING, COMPLETED, FAILED, CANCELED, WAITING_FOR_WIFI, REQUIRES_USER_CONFIRMATION }
enum class PackError { NONE, NETWORK_ERROR, INSUFFICIENT_STORAGE, ACCESS_DENIED, APP_UNAVAILABLE, PLAY_STORE_NOT_FOUND, INTERNAL_ERROR, OTHER }

data class PackState(val status: PackStatus, val error: PackError = PackError.NONE, val bytesDownloaded: Long = 0, val totalBytes: Long = 0)

/** Expected model file. CHECK AT BUILD: real file name, size and SHA-256 of the released model (placeholder until then). */
data class ModelManifest(val fileName: String, val sizeBytes: Long, val sha256: String)

sealed interface PackDecision {
    /** Ask Play to fetch (or fetch again). */
    data object Fetch : PackDecision
    /** Play is working on it, or waiting for Wi-Fi: do nothing, it resumes by itself. */
    data object Wait : PackDecision
    /** Check the file before first use. */
    data object Verify : PackDecision
    /** Try again later (ModelDownloadWorker, unmetered constraint, WorkManager backoff). */
    data class RetryLater(val reason: PackError) : PackDecision
    /** Show the one-line notice in Settings > Smart sorting; do not ask again on our own. */
    data class NeedsUser(val reason: String) : PackDecision
    /** Stop trying for this app version: the phone works on rules + classifier. */
    data class GiveUp(val reason: PackError) : PackDecision
}

object ModelPackPolicy {
    const val MAX_FAILED_ATTEMPTS = 5

    fun decide(state: PackState, failedAttempts: Int, eligible: Boolean): PackDecision {
        if (!eligible) return PackDecision.Wait // Gemini Nano available, too little RAM, or before onboarding ends
        return when (state.status) {
            PackStatus.UNKNOWN, PackStatus.NOT_INSTALLED, PackStatus.CANCELED -> if (failedAttempts >= MAX_FAILED_ATTEMPTS) PackDecision.GiveUp(PackError.OTHER) else PackDecision.Fetch
            PackStatus.PENDING, PackStatus.DOWNLOADING, PackStatus.TRANSFERRING, PackStatus.WAITING_FOR_WIFI -> PackDecision.Wait
            PackStatus.REQUIRES_USER_CONFIRMATION -> PackDecision.NeedsUser("confirm download")
            PackStatus.COMPLETED -> PackDecision.Verify
            PackStatus.FAILED -> when {
                state.error == PackError.INSUFFICIENT_STORAGE -> PackDecision.NeedsUser("free up storage")
                state.error == PackError.PLAY_STORE_NOT_FOUND || state.error == PackError.ACCESS_DENIED || state.error == PackError.APP_UNAVAILABLE -> PackDecision.GiveUp(state.error)
                failedAttempts >= MAX_FAILED_ATTEMPTS -> PackDecision.GiveUp(state.error)
                else -> PackDecision.RetryLater(state.error) // network lost, Play busy: Play keeps what it has
            }
        }
    }
}

object ModelVerifier {
    /** True only for a complete file with the expected size and SHA-256. A half file or a swapped file is never loaded. */
    fun verify(file: File, m: ModelManifest): Boolean {
        if (!file.isFile || file.length() != m.sizeBytes) return false
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input -> val b = ByteArray(1 shl 16); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }.equals(m.sha256, ignoreCase = true)
    }
}

/**
 * Which extractor the pipeline gets. Gemma only after verification; Gemini Nano only when the system says it is ready;
 * otherwise none, and the pipeline uses rules + classifier + regex fallback. Nothing here needs the network.
 */
object ExtractorChoice {
    fun choose(geminiNanoReady: Boolean, gemmaVerified: Boolean, nano: () -> TextExtractor, gemma: () -> TextExtractor): TextExtractor? = when {
        geminiNanoReady -> nano()
        gemmaVerified -> gemma()
        else -> null
    }
}
