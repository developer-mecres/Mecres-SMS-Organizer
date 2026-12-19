package com.mecres.smsorganizer.household

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File
import java.security.GeneralSecurityException
import java.util.Base64

/** Handoff 15: QR pairing, safety code, pairing HMAC, signed requests, E2E-encrypted joint transactions. */
class HouseholdProtocolTest {
    private val b64 = Base64.getDecoder()

    @Test fun safetyCodeIsSixDigitsAndTheSameOnBothPhones() {
        val a = DeviceKeys.generate(); val b = DeviceKeys.generate()
        val onA = SafetyCode.of(a.agreementPublic, b.agreementPublic)
        val onB = SafetyCode.of(b.agreementPublic, a.agreementPublic)
        assertThat(onA).matches("\\d{6}")
        assertThat(onA).isEqualTo(onB)
    }

    @Test fun safetyCodeChangesIfAKeyIsSwapped() {
        val a = DeviceKeys.generate(); val b = DeviceKeys.generate(); val mallory = DeviceKeys.generate()
        assertThat(SafetyCode.of(a.agreementPublic, b.agreementPublic)).isNotEqualTo(SafetyCode.of(a.agreementPublic, mallory.agreementPublic))
    }

    @Test fun qrRoundTripAndTenMinuteExpiry() {
        val a = DeviceKeys.generate()
        val qr = PairingQr.create(householdId = "h_123", devicePublic = a.agreementPublic, nowMillis = 1_000)
        val decoded = PairingQr.decode(qr.encode())!!
        assertThat(decoded.householdId).isEqualTo("h_123")
        assertThat(decoded.pairingSecret).hasLength(32)
        assertThat(decoded.isExpired(1_000 + 10 * 60_000 - 1)).isFalse()
        assertThat(decoded.isExpired(1_000 + 10 * 60_000)).isTrue()
    }

    @Test fun garbageQrIsRejected() {
        assertThat(PairingQr.decode("hello")).isNull()
        assertThat(PairingQr.decode("{\"v\":1}")).isNull()
    }

    @Test fun pairingHmacVerifies() {
        val secret = ByteArray(32) { it.toByte() }
        val tag = PairingHmac.tag(secret, "sealed-key".toByteArray())
        assertThat(PairingHmac.verify(secret, "sealed-key".toByteArray(), tag)).isTrue()
        assertThat(PairingHmac.verify(secret, "other".toByteArray(), tag)).isFalse()
    }

    @Test fun sharedKeyIsSealedToThePartner() {
        val b = DeviceKeys.generate()
        val shared = SharedKey.generate()
        val sealed = KeySealing.seal(shared, recipientPublic = b.agreementPublic)
        assertThat(KeySealing.open(sealed, b).bytes).isEqualTo(shared.bytes)
        val mallory = DeviceKeys.generate()
        assertThrows(GeneralSecurityException::class.java) { KeySealing.open(sealed, mallory) }
    }

    @Test fun jointTransactionsAreEncryptedAndTamperProof() {
        val key = SharedKey.generate()
        val payload = JointTxnPayload(amountMinor = 125_000, currency = "INR", direction = "out", postedAtMillis = 1, merchant = "BigBasket", ownerTag = "A", dedupeKey = "k1")
        val blob = JointTxnEnvelope.seal(key, payload, householdId = "h_123")
        assertThat(String(blob)).doesNotContain("BigBasket")
        assertThat(JointTxnEnvelope.open(key, blob, "h_123")).isEqualTo(payload)
        blob[blob.size - 1] = (blob[blob.size - 1].toInt() xor 1).toByte()
        assertThrows(GeneralSecurityException::class.java) { JointTxnEnvelope.open(key, blob, "h_123") }
    }

    @Test fun envelopeIsBoundToItsHousehold() {
        val key = SharedKey.generate()
        val blob = JointTxnEnvelope.seal(key, JointTxnPayload(1, "INR", "out", 1, null, "A", "k"), "h_1")
        assertThrows(GeneralSecurityException::class.java) { JointTxnEnvelope.open(key, blob, "h_2") }
    }

    @Test fun envelopeCarriesNoMessageText() {
        assertThat(JointTxnPayload::class.java.declaredFields.map { it.name }).containsNoneOf("body", "text", "accountNumber", "sender")
    }

    @Test fun requestSigningMatchesTheWorkersFormat() {
        val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "server/worker").exists() }
        val v = kotlinx.serialization.json.Json.parseToJsonElement(File(root, "server/worker/test/vectors/signing.json").readText()).let { it as kotlinx.serialization.json.JsonObject }
        fun s(k: String) = (v[k] as kotlinx.serialization.json.JsonPrimitive).content
        val canonical = RequestSigner.canonical(s("method"), s("path"), s("timestamp_ms").toLong(), s("body").toByteArray())
        assertThat(canonical).isEqualTo(s("canonical"))
        val signer = RequestSigner(DeviceSigningKey.fromSeed(b64.decode(s("private_seed_b64"))))
        val sig = signer.sign(s("method"), s("path"), s("timestamp_ms").toLong(), s("body").toByteArray())
        // Ed25519 is deterministic: same key + message = same signature.
        assertThat(Base64.getEncoder().encodeToString(sig.signature)).isEqualTo(s("signature_b64"))
        assertThat(Base64.getEncoder().encodeToString(signer.publicKey)).isEqualTo(s("public_key_b64"))
    }

    @Test fun pullCursorOnlyMovesForward() {
        val c = PullCursor(lastSeq = 10)
        assertThat(c.advance(listOf(11, 12, 15)).lastSeq).isEqualTo(15)
        assertThat(c.advance(listOf(3)).lastSeq).isEqualTo(10)
        assertThat(c.advance(emptyList()).lastSeq).isEqualTo(10)
    }

    @Test fun householdSyncIsOffUntilBothAccept() {
        var s = HouseholdState.NONE
        s = s.next(HouseholdEvent.QR_SHOWN); assertThat(s).isEqualTo(HouseholdState.WAITING_FOR_PARTNER)
        s = s.next(HouseholdEvent.PARTNER_JOINED); assertThat(s).isEqualTo(HouseholdState.CONFIRM_SAFETY_CODE)
        assertThat(s.syncs).isFalse()
        s = s.next(HouseholdEvent.BOTH_CONFIRMED); assertThat(s).isEqualTo(HouseholdState.PICK_JOINT_ACCOUNT)
        s = s.next(HouseholdEvent.ACCOUNT_PICKED); assertThat(s).isEqualTo(HouseholdState.LINKED)
        assertThat(s.syncs).isTrue()
        assertThat(s.next(HouseholdEvent.UNLINKED)).isEqualTo(HouseholdState.NONE)
        assertThat(HouseholdState.CONFIRM_SAFETY_CODE.next(HouseholdEvent.CODE_MISMATCH)).isEqualTo(HouseholdState.NONE)
    }
}
