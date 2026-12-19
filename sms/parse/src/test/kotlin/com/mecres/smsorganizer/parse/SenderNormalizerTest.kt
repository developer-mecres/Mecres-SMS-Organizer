package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff 8.1. CHECK AT BUILD: current TRAI header suffix rules. */
class SenderNormalizerTest {
    private fun n(raw: String, home: String = "IN") = SenderNormalizer.normalize(raw, home)

    @Test fun indianMobileInAllCommonForms() {
        for (raw in listOf("+919876543210", "919876543210", "09876543210", "9876543210", "+91 98765 43210", "+91-98765-43210")) {
            val s = n(raw)
            assertThat(s.addressNorm).isEqualTo("+919876543210")
            assertThat(s.kind).isEqualTo(SenderKind.PHONE)
            assertThat(s.country).isEqualTo("IN")
        }
    }

    @Test fun usNumbers() {
        assertThat(n("(415) 555-0134", "US").addressNorm).isEqualTo("+14155550134")
        assertThat(n("1-415-555-0134", "US").addressNorm).isEqualTo("+14155550134")
        assertThat(n("+1 415 555 0134", "IN").addressNorm).isEqualTo("+14155550134")
        assertThat(n("+1 415 555 0134", "IN").country).isEqualTo("US")
    }

    @Test fun ukNumbers() {
        assertThat(n("07700 900123", "GB").addressNorm).isEqualTo("+447700900123")
        assertThat(n("+44 7700 900123", "US").addressNorm).isEqualTo("+447700900123")
        assertThat(n("+44 7700 900123", "US").country).isEqualTo("GB")
    }

    @Test fun usShortCodes() {
        val s = n("262966", "US")
        assertThat(s.kind).isEqualTo(SenderKind.SHORT_CODE)
        assertThat(s.addressNorm).isEqualTo("262966")
        assertThat(s.country).isEqualTo("US")
    }

    @Test fun ukShortCodes() {
        assertThat(n("60060", "GB").kind).isEqualTo(SenderKind.SHORT_CODE)
    }

    @Test fun indianDltHeaders() {
        val s = n("VM-HDFCBK")
        assertThat(s.kind).isEqualTo(SenderKind.DLT_HEADER)
        assertThat(s.addressNorm).isEqualTo("HDFCBK")
        assertThat(s.dlt!!.operatorPrefix).isEqualTo("VM")
        assertThat(s.dlt!!.entity).isEqualTo("HDFCBK")
        assertThat(s.dlt!!.type).isNull()
        assertThat(s.country).isEqualTo("IN")
    }

    @Test fun dltTypeSuffix() {
        assertThat(n("AX-HDFCBK-S").dlt!!.type).isEqualTo(DltType.SERVICE)
        assertThat(n("JD-AIRTEL-P").dlt!!.type).isEqualTo(DltType.PROMOTIONAL)
        assertThat(n("BZ-SBIUPI-T").dlt!!.type).isEqualTo(DltType.TRANSACTIONAL)
        assertThat(n("VK-UIDAI-G").dlt!!.type).isEqualTo(DltType.GOVERNMENT)
    }

    @Test fun sameEntityFromDifferentOperatorsIsOneSender() {
        assertThat(n("VM-HDFCBK").addressNorm).isEqualTo(n("AD-HDFCBK-S").addressNorm)
        assertThat(n("vm-hdfcbk").addressNorm).isEqualTo("HDFCBK")
    }

    @Test fun alphanumericSenders() {
        val s = n("Amazon", "GB")
        assertThat(s.kind).isEqualTo(SenderKind.ALPHANUMERIC)
        assertThat(s.addressNorm).isEqualTo("AMAZON")
        assertThat(n("HMRC", "GB").kind).isEqualTo(SenderKind.ALPHANUMERIC)
    }

    @Test fun emailGateways() {
        val s = n("Alice@Example.com", "US")
        assertThat(s.kind).isEqualTo(SenderKind.EMAIL)
        assertThat(s.addressNorm).isEqualTo("alice@example.com")
    }

    @Test fun whitespaceIsTrimmed() {
        assertThat(n("  VM-HDFCBK  ").addressNorm).isEqualTo("HDFCBK")
    }
}
