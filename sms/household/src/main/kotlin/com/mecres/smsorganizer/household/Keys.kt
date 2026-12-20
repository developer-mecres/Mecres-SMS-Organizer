package com.mecres.smsorganizer.household

import com.google.crypto.tink.InsecureSecretKeyAccess
import com.google.crypto.tink.hybrid.HpkeParameters
import com.google.crypto.tink.hybrid.HpkePrivateKey
import com.google.crypto.tink.hybrid.HpkePublicKey
import com.google.crypto.tink.hybrid.internal.HpkeDecrypt
import com.google.crypto.tink.hybrid.internal.HpkeEncrypt
import com.google.crypto.tink.subtle.Ed25519Sign
import com.google.crypto.tink.subtle.X25519
import com.google.crypto.tink.util.Bytes
import com.google.crypto.tink.util.SecretBytes
import java.security.SecureRandom

/** Per-device keys: X25519 for sealing the shared key (HPKE), Ed25519 for signing Worker requests. */
class DeviceKeys(val agreementPrivate: ByteArray, val agreementPublic: ByteArray, val signing: DeviceSigningKey) {
    companion object {
        fun generate(): DeviceKeys {
            val priv = X25519.generatePrivateKey()
            return DeviceKeys(priv, X25519.publicFromPrivate(priv), DeviceSigningKey.generate())
        }
    }
}

class DeviceSigningKey private constructor(val seed: ByteArray) {
    val publicKey: ByteArray = Ed25519Sign.KeyPair.newKeyPairFromSeed(seed).publicKey
    internal val signer = Ed25519Sign(seed)

    companion object {
        fun generate() = DeviceSigningKey(ByteArray(32).also { SecureRandom().nextBytes(it) })
        fun fromSeed(seed: ByteArray): DeviceSigningKey { require(seed.size == 32); return DeviceSigningKey(seed.copyOf()) }
    }
}

/** 32-byte symmetric key shared by the two phones; stored wrapped by the Android Keystore. */
class SharedKey(val bytes: ByteArray) {
    init { require(bytes.size == 32) }
    companion object { fun generate() = SharedKey(ByteArray(32).also { SecureRandom().nextBytes(it) }) }
}

/** Phone A sends the shared key to phone B sealed with HPKE (X25519, HKDF-SHA256, AES-256-GCM). Handoff 15 step 5. */
object KeySealing {
    private val INFO = "mecres-household-v1/shared-key".toByteArray()
    private val params: HpkeParameters = HpkeParameters.builder()
        .setVariant(HpkeParameters.Variant.NO_PREFIX)
        .setKemId(HpkeParameters.KemId.DHKEM_X25519_HKDF_SHA256)
        .setKdfId(HpkeParameters.KdfId.HKDF_SHA256)
        .setAeadId(HpkeParameters.AeadId.AES_256_GCM)
        .build()

    private fun pub(raw: ByteArray) = HpkePublicKey.create(params, Bytes.copyFrom(raw), null)

    fun seal(key: SharedKey, recipientPublic: ByteArray): ByteArray = HpkeEncrypt.create(pub(recipientPublic)).encrypt(key.bytes, INFO)

    fun open(sealed: ByteArray, me: DeviceKeys): SharedKey {
        val priv = HpkePrivateKey.create(pub(me.agreementPublic), SecretBytes.copyFrom(me.agreementPrivate, InsecureSecretKeyAccess.get()))
        return SharedKey(HpkeDecrypt.create(priv).decrypt(sealed, INFO))
    }
}
