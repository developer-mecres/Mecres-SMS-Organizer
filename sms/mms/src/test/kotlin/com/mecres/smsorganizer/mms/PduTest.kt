package com.mecres.smsorganizer.mms

import com.google.common.truth.Truth.assertThat
import kotlin.random.Random
import org.junit.Test

class PduTest {
    private fun bytes(vararg items: Any): ByteArray = items.flatMap {
        when (it) {
            is Int -> listOf(it.toByte())
            is String -> it.toByteArray().toList() + 0.toByte()
            else -> (it as ByteArray).toList()
        }
    }.toByteArray()

    private val notification = bytes(
        0x8C, 0x82, 0x98, "T1", 0x8D, 0x92, 0x89, 16, 0x80, "+15550100/TYPE=PLMN".take(14),
        0x8E, 2, 0x10, 0x00, 0x88, 3, 0x81, 0x81 /* 1 s */, 0, 0x83, "http://mmsc.example/abc",
    )

    private val message = SendReq(
        "T2", listOf("+15550101", "+15550102"),
        listOf(
            MmsPart("text/plain", "héllo".toByteArray(), name = "text_0.txt", charset = 106),
            MmsPart("image/jpeg", ByteArray(300) { it.toByte() }, name = "image_1.jpg"),
        ),
    )

    @Test fun parsesANotification() {
        val pdu = bytes(0x8C, 0x82, 0x98, "T1", 0x8D, 0x92, 0x8E, 2, 0x10, 0x00, 0x88, 3, 0x81, 1, 60, 0x83, "http://mmsc.example/abc")
        val parsed = PduParser.parse(pdu, 1000) as NotificationInd
        assertThat(parsed.transactionId).isEqualTo("T1")
        assertThat(parsed.contentLocation).isEqualTo("http://mmsc.example/abc")
        assertThat(parsed.sizeBytes).isEqualTo(4096)
        assertThat(parsed.expirySeconds).isEqualTo(1060)
    }

    @Test fun whatWeComposeWeCanRead() {
        val parsed = PduParser.parse(PduComposer.compose(message), 0) as SendReq
        assertThat(parsed.to).containsExactly("+15550101", "+15550102").inOrder()
        assertThat(parsed.parts.map { it.contentType }).containsExactly("application/smil", "text/plain", "image/jpeg").inOrder()
        assertThat(parsed.parts[1].text()).isEqualTo("héllo")
        assertThat(parsed.parts[2].data).isEqualTo(message.parts[1].data)
    }

    @Test fun damagedInputNeverThrows() {
        val good = PduComposer.compose(message)
        for (length in good.indices) PduParser.parse(good.copyOf(length), 0)
        for (length in notification.indices) PduParser.parse(notification.copyOf(length), 0)
        val random = Random(7)
        repeat(5_000) {
            val damaged = good.copyOf()
            repeat(4) { damaged[random.nextInt(damaged.size)] = random.nextInt().toByte() }
            PduParser.parse(damaged, 0)
        }
    }

    @Test fun limitsAreEnforced() {
        val good = PduComposer.compose(message)
        assertThat(PduParser.parse(good, 0, PduLimits(maxParts = 2))).isNull()
        assertThat(PduParser.parse(good, 0, PduLimits(maxBytes = 100))).isNull()
    }

    @Test fun onlyPlainWebAddressesAreDownloaded() {
        assertThat(ContentLocation.sanitize("http://10.0.0.1:8002/x?id=1")).isNotNull()
        for (bad in listOf("file:///etc/passwd", "content://sms", "http://a@b/c", "http://exa mple/", "ftp://x/y", "http:///x")) {
            assertThat(ContentLocation.sanitize(bad)).isNull()
        }
    }

    @Test fun senderNamesCannotFormPaths() {
        assertThat(SafeNames.forDisplay("../../.hidden\\x\u202Egpj.exe", "image/jpeg", 1)).isEqualTo("xgpj.exe")
        assertThat(SafeNames.forDisplay("..", "image/jpeg", 2)).isEqualTo("attachment-2.jpeg")
    }

    @Test fun groupMembersLeaveOutOurselves() {
        val same = { a: String, b: String -> a == b }
        assertThat(GroupMembers.of("a", listOf("me"), emptyList(), "me", same)).containsExactly("a")
        assertThat(GroupMembers.of("a", listOf("me", "b"), emptyList(), "me", same)).containsExactly("a", "b")
        assertThat(GroupMembers.of("a", listOf("x"), emptyList(), null, same)).containsExactly("a")
    }
}
