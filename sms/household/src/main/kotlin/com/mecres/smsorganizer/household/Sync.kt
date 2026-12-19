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
)

/** AES-256-GCM(shared_key, payload), bound to the household id as associated data. */
object JointTxnEnvelope {
    fun seal(key: SharedKey, payload: JointTxnPayload, householdId: String): ByteArray =
        AesGcmJce(key.bytes).encrypt(Json.encodeToString(JointTxnPayload.serializer(), payload).toByteArray(), householdId.toByteArray())

    fun open(key: SharedKey, blob: ByteArray, householdId: String): JointTxnPayload =
        Json.decodeFromString(JointTxnPayload.serializer(), String(AesGcmJce(key.bytes).decrypt(blob, householdId.toByteArray())))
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
