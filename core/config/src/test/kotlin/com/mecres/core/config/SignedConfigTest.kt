package com.mecres.core.config

import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.Test
import java.util.Base64

/** Handoff S10: signed JSON (Ed25519), invalid or unsigned ignored, last good copy kept, no parsing rules. */
class SignedConfigTest {
    private val keys = Ed25519Sign.KeyPair.newKeyPair()
    private val signer = Ed25519Sign(keys.privateKey)
    private fun sign(json: String) = Base64.getEncoder().encodeToString(signer.sign(json.toByteArray()))

    private val good = """{"schema":1,"min_supported_version_code":2026121901,"flags":{"scam_banner_v2":true},"kill_switches":{"otp_overlay":false}}"""

    @Test fun acceptsValidSignature() {
        val store = RemoteConfigStore(keys.publicKey)
        val result = store.offer(good, sign(good))
        assertThat(result).isEqualTo(ConfigResult.Accepted)
        assertThat(store.current!!.flags["scam_banner_v2"]).isTrue()
        assertThat(store.current!!.minSupportedVersionCode).isEqualTo(2026121901L)
    }

    @Test fun rejectsTamperedBodyAndKeepsLastGood() {
        val store = RemoteConfigStore(keys.publicKey)
        store.offer(good, sign(good))
        val tampered = good.replace("true", "false")
        assertThat(store.offer(tampered, sign(good))).isEqualTo(ConfigResult.BadSignature)
        assertThat(store.current!!.flags["scam_banner_v2"]).isTrue()
    }

    @Test fun rejectsMissingSignature() {
        val store = RemoteConfigStore(keys.publicKey)
        assertThat(store.offer(good, null)).isEqualTo(ConfigResult.BadSignature)
        assertThat(store.current).isNull()
    }

    @Test fun rejectsSignatureFromAnotherKey() {
        val other = Ed25519Sign(Ed25519Sign.KeyPair.newKeyPair().privateKey)
        val store = RemoteConfigStore(keys.publicKey)
        val sig = Base64.getEncoder().encodeToString(other.sign(good.toByteArray()))
        assertThat(store.offer(good, sig)).isEqualTo(ConfigResult.BadSignature)
    }

    @Test fun rejectsParsingRulesEvenWhenSigned() {
        val withRules = """{"schema":1,"rules":[{"regex":".*"}]}"""
        val store = RemoteConfigStore(keys.publicKey)
        assertThat(store.offer(withRules, sign(withRules))).isEqualTo(ConfigResult.ForbiddenContent)
        assertThat(store.current).isNull()
    }

    @Test fun rejectsUnknownSchema() {
        val v2 = """{"schema":2}"""
        val store = RemoteConfigStore(keys.publicKey)
        assertThat(store.offer(v2, sign(v2))).isEqualTo(ConfigResult.UnsupportedSchema)
    }

    @Test fun malformedJsonIsRejectedSafely() {
        val bad = "{not json"
        val store = RemoteConfigStore(keys.publicKey)
        assertThat(store.offer(bad, sign(bad))).isEqualTo(ConfigResult.Malformed)
    }

    @Test fun killSwitchDefaultsToOffWhenMissing() {
        val store = RemoteConfigStore(keys.publicKey)
        store.offer(good, sign(good))
        assertThat(store.isKilled("otp_overlay")).isFalse()
        assertThat(store.isKilled("never_mentioned")).isFalse()
    }

    @Test fun refreshIsDueAfter24Hours() {
        assertThat(RemoteConfigStore.isRefreshDue(lastFetchMillis = 0, nowMillis = 24 * 3_600_000L - 1)).isFalse()
        assertThat(RemoteConfigStore.isRefreshDue(lastFetchMillis = 0, nowMillis = 24 * 3_600_000L)).isTrue()
        assertThat(RemoteConfigStore.isRefreshDue(lastFetchMillis = null, nowMillis = 5)).isTrue()
    }

    @Test fun appBelowMinimumVersionMustUpdate() {
        val store = RemoteConfigStore(keys.publicKey)
        store.offer(good, sign(good))
        assertThat(store.mustUpdate(currentVersionCode = 2026121801)).isTrue()
        assertThat(store.mustUpdate(currentVersionCode = 2026121901)).isFalse()
    }
}
