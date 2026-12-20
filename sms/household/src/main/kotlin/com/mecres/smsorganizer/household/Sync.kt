package com.mecres.smsorganizer.household

import com.google.crypto.tink.subtle.AesGcmJce
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest

/** Only joint-account transaction fields; never message text or full account numbers (handoff 15). */
@Serializable
data class JointTxnPayload(
    val amountMinor: Long,
    val currency: String,
    val direction: String,
    val postedAtMillis: Long,
    val merchant: String?,
    val ownerTag: String,
    val dedupeKey: String,
) {
    fun isValid(): Boolean = amountMinor >= 0 && currency.matches(Regex("^[A-Z]{3}$")) && direction.uppercase() in setOf("IN", "OUT") &&
        dedupeKey.isNotBlank() && ownerTag.isNotBlank() && (merchant?.length ?: 0) <= 200
}

/** Decrypted fine but the content is not a valid joint transaction. */
class InvalidJointPayloadException(msg: String) : java.security.GeneralSecurityException(msg)

/** AES-256-GCM(shared_key, payload), bound to the household id as associated data. */
object JointTxnEnvelope {
    fun seal(key: SharedKey, payload: JointTxnPayload, householdId: String): ByteArray =
        AesGcmJce(key.bytes).encrypt(Json.encodeToString(JointTxnPayload.serializer(), payload).toByteArray(), householdId.toByteArray())

    /** Throws GeneralSecurityException for a wrong key, tampering, or content that is not a valid joint transaction. */
    fun open(key: SharedKey, blob: ByteArray, householdId: String): JointTxnPayload {
        val plain = AesGcmJce(key.bytes).decrypt(blob, householdId.toByteArray())
        val p = runCatching { Json.decodeFromString(JointTxnPayload.serializer(), String(plain, Charsets.UTF_8)) }
            .getOrElse { throw InvalidJointPayloadException("not a joint transaction") }
        if (!p.isValid()) throw InvalidJointPayloadException("invalid joint transaction")
        return p
    }
}

class SignedRequest(val timestampMillis: Long, val signature: ByteArray)

/** Signature over method + path + timestamp + SHA-256(body); same format as server/worker/src/signing.ts. */
class RequestSigner(private val key: DeviceSigningKey) {
    val publicKey: ByteArray get() = key.publicKey

    fun sign(method: String, path: String, timestampMillis: Long, body: ByteArray): SignedRequest =
        SignedRequest(timestampMillis, key.signer.sign(canonical(method, path, timestampMillis, body).toByteArray()))

    companion object {
        fun canonical(method: String, path: String, timestampMillis: Long, body: ByteArray): String {
            val h = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
            return listOf(method.uppercase(), path, timestampMillis.toString(), h).joinToString("\n")
        }
    }
}
