package com.mecres.smsorganizer.otp

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff 7: keyword + 4 to 8 chars + not a phone number, amount or date. Must be fast (< 20 ms). */
class OtpDetectorTest {
    private fun code(t: String) = OtpDetector.detect(t)?.code

    @Test fun englishBankAndAppCodes() {
        assertThat(code("482910 is your OTP for login. Do not share it with anyone. -HDFC Bank")).isEqualTo("482910")
        assertThat(code("Your Google verification code is G-482913")).isEqualTo("482913")
        assertThat(code("Use 5521 as your Uber verification code.")).isEqualTo("5521")
        assertThat(code("Your one-time code is 55198043. Don't share it.")).isEqualTo("55198043")
        assertThat(code("Your Monzo login code is 482019.")).isEqualTo("482019")
        assertThat(code("Your security code is 7731. It expires in 10 minutes.")).isEqualTo("7731")
        assertThat(code("Your Venmo code is 772514. Never share this code.")).isEqualTo("772514")
    }

    @Test fun alphanumericCodes() {
        assertThat(code("Your verification code is AB12CD")).isEqualTo("AB12CD")
    }

    @Test fun otherLanguages() {
        assertThat(code("आपका स्विगी ओटीपी 5521 है। इसे किसी के साथ साझा न करें।")).isEqualTo("5521")
        assertThat(code("رمز التحقق الخاص بك هو 834512")).isEqualTo("834512")
        assertThat(code("Tu código de verificación es 120934")).isEqualTo("120934")
        assertThat(code("Ihr Bestätigungscode lautet 661204")).isEqualTo("661204")
        assertThat(code("Votre code de vérification est 908712")).isEqualTo("908712")
        assertThat(code("您的验证码是 381920")).isEqualTo("381920")
    }

    @Test fun notAnOtpWithoutAKeyword() {
        assertThat(code("Your order 123456 has shipped")).isNull()
        assertThat(code("Meet at gate 1234")).isNull()
    }

    @Test fun amountsDatesPhoneNumbersAndYearsAreNotCodes() {
        assertThat(code("OTP will be sent for Rs.1250 transaction")).isNull()
        assertThat(code("Your code expires on 12-01-2027")).isNull()
        assertThat(code("Call 18002586161 if you did not request the code")).isNull()
        assertThat(code("Verification code request in 2026 failed")).isNull()
    }

    @Test fun picksTheCodeNotTheAmountWhenBothAppear() {
        assertThat(code("OTP 739201 for txn of Rs.4,500.00 at FLIPKART. Valid 5 mins.")).isEqualTo("739201")
        assertThat(code("Use 4421 as OTP to pay \$1200 to ACME")).isEqualTo("4421")
    }

    @Test fun lengthFourToEight() {
        assertThat(code("Your OTP is 123")).isNull()
        assertThat(code("Your OTP is 123456789")).isNull()
        assertThat(code("Your OTP is 12345678")).isEqualTo("12345678")
    }

    @Test fun reportsPosition() {
        val text = "Your OTP is 4821 now"
        val m = OtpDetector.detect(text)!!
        assertThat(text.substring(m.start, m.end)).isEqualTo("4821")
    }

    @Test fun fastEnough() {
        val text = "OTP 739201 for txn of Rs.4,500.00 at FLIPKART. Valid 5 mins. Do not share. Call 18002586161."
        repeat(200) { OtpDetector.detect(text) } // warm up
        val start = System.nanoTime()
        repeat(1000) { OtpDetector.detect(text) }
        val avgMillis = (System.nanoTime() - start) / 1000 / 1_000_000.0
        assertThat(avgMillis).isLessThan(20.0)
    }
}
