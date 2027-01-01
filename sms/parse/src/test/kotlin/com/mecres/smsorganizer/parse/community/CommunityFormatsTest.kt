package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import org.junit.Test

class CommunityFormatsTest {
    private val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val publicKey = Base64.getEncoder().encodeToString(keys.public.encoded)
    private val hash = TemplateMasker.hash("<AMT> debited from a/c <ACCT> on <DATE>")

    /** Signs as the Worker does: ECDSA P-256 over the exact bytes, raw r||s (WebCrypto's format), base64. */
    private fun sign(body: String): String {
        val der = Signature.getInstance("SHA256withECDSA").apply { initSign(keys.private); update(body.toByteArray()) }.sign()
        return Base64.getEncoder().encodeToString(CommunityFormats.derToRaw(der))
    }

    private val body = """{"version":1767000000000,"items":[["HDFCBK","$hash","transactions"],["AMAZON","$hash","promotions"]]}"""

    @Test fun aSignedListIsAcceptedAndLookedUpBySenderAndFormat() {
        val f = CommunityFormats.verifyAndParse(body.toByteArray(), sign(body), publicKey)!!
        assertThat(f.version).isEqualTo(1767000000000)
        assertThat(f.categoryFor("HDFCBK", hash)).isEqualTo(Category.TRANSACTIONS)
        assertThat(f.categoryFor("HDFCBK", "0".repeat(64))).isNull()
        assertThat(f.hasSender("AMAZON")).isTrue()
        assertThat(f.hasSender("ICICIB")).isFalse()
    }

    @Test fun aChangedListOrAWrongMissingOrMalformedSignatureIsRefused() {
        val sig = sign(body)
        assertThat(CommunityFormats.verifyAndParse(body.replace("transactions", "promotions").toByteArray(), sig, publicKey)).isNull()
        assertThat(CommunityFormats.verifyAndParse(body.toByteArray(), null, publicKey)).isNull()
        assertThat(CommunityFormats.verifyAndParse(body.toByteArray(), "not base64 !!", publicKey)).isNull()
        assertThat(CommunityFormats.verifyAndParse(body.toByteArray(), Base64.getEncoder().encodeToString(ByteArray(64)), publicKey)).isNull()
        val other = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        assertThat(CommunityFormats.verifyAndParse(body.toByteArray(), sig, Base64.getEncoder().encodeToString(other.public.encoded))).isNull()
    }

    @Test fun withNoPublicKeyConfiguredNothingIsTrusted() {
        assertThat(CommunityFormats.verifyAndParse(body.toByteArray(), sign(body), "")).isNull()
    }

    @Test fun badRowsAreSkippedAndTheSizeIsCapped() {
        val messy = """{"version":2,"items":[["HDFCBK","$hash","nonsense"],["bad sender!","$hash","otp"],["HDFCBK","short","otp"],["X1","$hash","otp",5],"junk"]}"""
        val f = CommunityFormats.verifyAndParse(messy.toByteArray(), sign(messy), publicKey)!!
        assertThat(f.size).isEqualTo(0)
        val big = ByteArray(CommunityFormats.MAX_BYTES + 1) { ' '.code.toByte() }
        assertThat(CommunityFormats.verifyAndParse(big, sign(String(big)), publicKey)).isNull()
    }

    @Test fun anOlderListNeverReplacesANewerOne() {
        val newer = CommunityFormats.verifyAndParse(body.toByteArray(), sign(body), publicKey)!!
        val oldBody = body.replace("1767000000000", "5")
        val older = CommunityFormats.verifyAndParse(oldBody.toByteArray(), sign(oldBody), publicKey)!!
        assertThat(CommunityFormats.newest(newer, older)).isSameInstanceAs(newer)
        assertThat(CommunityFormats.newest(null, older)).isSameInstanceAs(older)
    }

    @Test fun derAndRawSignaturesConvertBothWays() {
        repeat(20) {
            val der = Signature.getInstance("SHA256withECDSA").apply { initSign(keys.private); update(byteArrayOf(it.toByte())) }.sign()
            assertThat(CommunityFormats.rawToDer(CommunityFormats.derToRaw(der))).isEqualTo(der)
        }
    }

    // Arif, 30 Dec 2026: the Worker sets how often phones sync, inside the signed list.
    @Test fun theSyncIntervalComesFromTheSignedListWithinOneToTwentyFourHours() {
        fun interval(field: String): Int? {
            val b = """{"version":1,"items":[]$field}"""
            return CommunityFormats.verifyAndParse(b.toByteArray(), sign(b), publicKey)!!.syncIntervalHours
        }
        assertThat(interval(""","syncIntervalHours":4""")).isEqualTo(4)
        assertThat(interval(""","syncIntervalHours":24""")).isEqualTo(24)
        assertThat(interval(""","syncIntervalHours":0""")).isEqualTo(1)
        assertThat(interval(""","syncIntervalHours":500""")).isEqualTo(24)
        assertThat(interval("")).isNull() // an older Worker: the app keeps what it has
        assertThat(interval(""","syncIntervalHours":"4"""")).isNull()
        assertThat(interval(""","syncIntervalHours":4.5""")).isNull()
        assertThat(interval(""","syncIntervalHours":null""")).isNull()
        // Changed on the way, it no longer verifies, so nobody between can slow or speed up phones.
        val b = """{"version":1,"items":[],"syncIntervalHours":24}"""
        assertThat(CommunityFormats.verifyAndParse(b.replace("24", "1").toByteArray(), sign(b), publicKey)).isNull()
    }
}

class CommunityLookupTest {
    @Test fun lookupMatchesTheSameFormatFromTheSameBusinessSenderOnly() {
        val text = "Rs.500 debited from A/c XX1234 on 12-12-26. Avl Bal Rs.900"
        val hash = CorrectionTarget.formatHashOf(text)!!
        val list = CommunityFormats(1, mapOf("HDFCBK" to mapOf(hash to Category.TRANSACTIONS)))
        val sender = com.mecres.smsorganizer.parse.SenderNormalizer.normalize("JD-HDFCBK-S", "IN")
        assertThat(list.lookup(sender, false, "Rs.75 debited from A/c XX9999 on 01-01-27. Avl Bal Rs.10")).isEqualTo(Category.TRANSACTIONS)
        assertThat(list.lookup(sender, true, text)).isNull() // a contact is never matched against the community
        assertThat(list.lookup(com.mecres.smsorganizer.parse.SenderNormalizer.normalize("VM-ICICIB", "IN"), false, text)).isNull()
        assertThat(list.lookup(sender, false, "Your parcel is out for delivery today")).isNull()
        assertThat(CommunityFormats.EMPTY.lookup(sender, false, text)).isNull()
    }

}
