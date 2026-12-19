package com.mecres.core.config

import com.google.common.truth.Truth.assertThat
import com.google.crypto.tink.subtle.Ed25519Sign
import org.junit.Test
import java.util.Base64

/** Review 2026-12-19: an older, validly signed config must not replace a newer one (replay or rollback). */
class ConfigReplayTest {
    private val keys = Ed25519Sign.KeyPair.newKeyPair()
    private val signer = Ed25519Sign(keys.privateKey)
    private fun sign(json: String) = Base64.getEncoder().encodeToString(signer.sign(json.toByteArray()))
    private fun cfg(serial: Long?, killed: Boolean) =
        """{"schema":1${serial?.let { ",\"serial\":$it" } ?: ""},"kill_switches":{"otp_overlay":$killed}}"""

    @Test fun olderSerialIsRefusedAndNewerKept() {
        val store = RemoteConfigStore(keys.publicKey)
        val new = cfg(5, killed = true); val old = cfg(4, killed = false)
        assertThat(store.offer(new, sign(new))).isEqualTo(ConfigResult.Accepted)
        assertThat(store.offer(old, sign(old))).isEqualTo(ConfigResult.Stale)
        assertThat(store.isKilled("otp_overlay")).isTrue()
    }

    @Test fun sameSerialIsAcceptedAgain() {
        val store = RemoteConfigStore(keys.publicKey)
        val a = cfg(5, killed = true)
        store.offer(a, sign(a))
        assertThat(store.offer(a, sign(a))).isEqualTo(ConfigResult.Accepted)
    }

    @Test fun configWithoutSerialCannotReplaceOneWithASerial() {
        val store = RemoteConfigStore(keys.publicKey)
        val a = cfg(5, killed = true); val b = cfg(null, killed = false)
        store.offer(a, sign(a))
        assertThat(store.offer(b, sign(b))).isEqualTo(ConfigResult.Stale)
    }
}
