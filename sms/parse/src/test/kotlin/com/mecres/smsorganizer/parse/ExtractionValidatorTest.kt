package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Handoff 8.6: strict JSON; the amount string must appear in the message. Models invent numbers. */
class ExtractionValidatorTest {
    private val text = "Rs.1,250.00 debited from A/c XX1234 to swiggy@icici. Avl bal Rs.10,000.00"

    @Test fun acceptsAGroundedExtraction() {
        val json = """{"type":"UPI_DEBIT","amount":"1250.00","currency":"INR","account_last4":"1234","upi_id":"swiggy@icici","balance":"10000.00"}"""
        val e = ExtractionValidator.validate(json, text)
        assertThat(e).isNotNull()
        assertThat(e!!.amount).isEqualTo("1250.00")
        assertThat(e.upiId).isEqualTo("swiggy@icici")
    }

    @Test fun rejectsInventedAmount() {
        val json = """{"type":"DEBIT","amount":"1500.00","currency":"INR"}"""
        assertThat(ExtractionValidator.validate(json, text)).isNull()
    }

    @Test fun rejectsInventedAccountOrUpi() {
        assertThat(ExtractionValidator.validate("""{"type":"DEBIT","amount":"1250.00","account_last4":"9999"}""", text)).isNull()
        assertThat(ExtractionValidator.validate("""{"type":"DEBIT","amount":"1250.00","upi_id":"thief@ybl"}""", text)).isNull()
    }

    @Test fun rejectsUnknownKeysAndTypes() {
        assertThat(ExtractionValidator.validate("""{"type":"DEBIT","amount":"1250.00","note":"x"}""", text)).isNull()
        assertThat(ExtractionValidator.validate("""{"type":"STEAL","amount":"1250.00"}""", text)).isNull()
    }

    @Test fun rejectsMalformedJson() {
        assertThat(ExtractionValidator.validate("Sure! Here is the JSON: {", text)).isNull()
        assertThat(ExtractionValidator.validate("", text)).isNull()
    }

    @Test fun rejectsBadCurrencyOrDate() {
        assertThat(ExtractionValidator.validate("""{"type":"DEBIT","amount":"1250.00","currency":"RUPEE"}""", text)).isNull()
        assertThat(ExtractionValidator.validate("""{"type":"BILL_DUE","amount":"1250.00","due_date":"next tuesday"}""", text)).isNull()
    }

    @Test fun acceptsIsoDates() {
        val t = "Your bill of Rs.499 is due on 05-01-2027"
        assertThat(ExtractionValidator.validate("""{"type":"BILL_DUE","amount":"499","due_date":"2027-01-05"}""", t)).isNotNull()
    }

    @Test fun pnrMustAppear() {
        val t = "PNR 4521367890 confirmed for 12-Jan"
        assertThat(ExtractionValidator.validate("""{"type":"BOOKING_TRAIN","pnr":"4521367890"}""", t)).isNotNull()
        assertThat(ExtractionValidator.validate("""{"type":"BOOKING_TRAIN","pnr":"1111111111"}""", t)).isNull()
    }
}
