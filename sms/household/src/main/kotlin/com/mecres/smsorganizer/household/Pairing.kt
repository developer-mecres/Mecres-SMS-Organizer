package com.mecres.smsorganizer.household

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Both phones show this 6-digit code; both users confirm it matches (protects against a swapped QR). */
object SafetyCode {
    fun of(a: ByteArray, b: ByteArray): String {
        val (x, y) = if (compare(a, b) <= 0) a to b else b to a
        val d = MessageDigest.getInstance("SHA-256").apply { update("mecres-safety-v1".toByteArray()); update(x); update(y) }.digest()
        val n = ((d[0].toLong() and 0xff) shl 24 or ((d[1].toLong() and 0xff) shl 16) or ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)) % 1_000_000
        return n.toString().padStart(6, '0')
    }

    private fun compare(a: ByteArray, b: ByteArray): Int {
        for (i in 0 until minOf(a.size, b.size)) { val c = (a[i].toInt() and 0xff) - (b[i].toInt() and 0xff); if (c != 0) return c }
        return a.size - b.size
    }
}

object PairingHmac {
    private fun mac(secret: ByteArray) = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(secret, "HmacSHA256")) }
    fun tag(secret: ByteArray, data: ByteArray): ByteArray = mac(secret).doFinal(data)
    fun verify(secret: ByteArray, data: ByteArray, tag: ByteArray): Boolean = MessageDigest.isEqual(tag(secret, data), tag)
}

@Serializable
private data class QrJson(val v: Int, val h: String, val s: String, val k: String, val t: Long)

/** QR content {household_id, pairing_secret (32 bytes), A_public_key}; expires after 10 minutes. */
class PairingQr(val householdId: String, val pairingSecret: ByteArray, val devicePublic: ByteArray, val createdAtMillis: Long) {
    /** Expired after 10 minutes, and also when it claims to be from the future (beyond a 5-minute clock difference). */
    fun isExpired(nowMillis: Long) = nowMillis - createdAtMillis >= TTL_MILLIS || createdAtMillis - nowMillis > MAX_CLOCK_SKEW_MILLIS

    fun encode(): String = Json.encodeToString(QrJson.serializer(), QrJson(1, householdId, b64e(pairingSecret), b64e(devicePublic), createdAtMillis))

    /** What the partner presents to the Worker to join; the Worker stores only SHA-256 of it. */
    fun joinToken(): String = Base64.getUrlEncoder().withoutPadding().encodeToString(PairingHmac.tag(pairingSecret, "join".toByteArray()))

    companion object {
        const val TTL_MILLIS = 10 * 60_000L
        const val MAX_CLOCK_SKEW_MILLIS = 5 * 60_000L
        private fun b64e(b: ByteArray) = Base64.getEncoder().encodeToString(b)

        fun create(householdId: String, devicePublic: ByteArray, nowMillis: Long) =
            PairingQr(householdId, ByteArray(32).also { SecureRandom().nextBytes(it) }, devicePublic, nowMillis)

        fun decode(text: String): PairingQr? = runCatching {
            val j = Json.decodeFromString(QrJson.serializer(), text)
            require(j.v == 1)
            val secret = Base64.getDecoder().decode(j.s); val key = Base64.getDecoder().decode(j.k)
            require(secret.size == 32 && key.size == 32 && j.h.isNotBlank())
            PairingQr(j.h, secret, key, j.t)
        }.getOrNull()
    }
}

enum class HouseholdEvent { QR_SHOWN, QR_SCANNED, PARTNER_JOINED, BOTH_CONFIRMED, CODE_MISMATCH, ACCOUNT_PICKED, UNLINKED }

/** Off until both phones accept and the joint account is picked (Arif: off by default). */
enum class HouseholdState(val syncs: Boolean = false) {
    NONE, WAITING_FOR_PARTNER, CONFIRM_SAFETY_CODE, PICK_JOINT_ACCOUNT, LINKED(syncs = true);

    fun next(e: HouseholdEvent): HouseholdState = when {
        e == HouseholdEvent.UNLINKED -> NONE
        // A mismatch only matters while the codes are being compared; a late event must not unlink a linked pair.
        e == HouseholdEvent.CODE_MISMATCH -> if (this == CONFIRM_SAFETY_CODE) NONE else this
        this == NONE && e == HouseholdEvent.QR_SHOWN -> WAITING_FOR_PARTNER
        this == NONE && e == HouseholdEvent.QR_SCANNED -> CONFIRM_SAFETY_CODE
        this == WAITING_FOR_PARTNER && e == HouseholdEvent.PARTNER_JOINED -> CONFIRM_SAFETY_CODE
        this == CONFIRM_SAFETY_CODE && e == HouseholdEvent.BOTH_CONFIRMED -> PICK_JOINT_ACCOUNT
        this == PICK_JOINT_ACCOUNT && e == HouseholdEvent.ACCOUNT_PICKED -> LINKED
        else -> this
    }
}

data class PullCursor(val lastSeq: Long) {
    fun advance(seqs: List<Long>): PullCursor = PullCursor(maxOf(lastSeq, seqs.maxOrNull() ?: lastSeq))
}
