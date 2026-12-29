package com.mecres.smsorganizer.telephony

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.AccountType
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.reminders.ReminderKind
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Test

/** Each case here would otherwise show wrong money or a bill that does not exist. */
class FactExtractorTest {
    private val now = LocalDate.of(2026, 12, 24).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun read(sender: String, body: String, home: String = "IN", received: Long = now) =
        FactExtractor(RulePackSet.loadBundled(), home).extract(sender, body, received, received, now, ZoneOffset.UTC, false)

    private val debit = "Rs.45.00 debited from A/c XX1234 on 01/12/26. Avl Bal Rs. 900.00"

    @Test fun aBankTextGivesTransactionAndBalance() {
        val f = read("VM-HDFCBK-T", debit)
        assertThat(f.account!!.institution).isEqualTo("HDFC Bank")
        assertThat(f.account!!.last4).isEqualTo("1234")
        assertThat(f.txn!!.direction).isEqualTo(Direction.OUT)
        assertThat(f.txn!!.money.amountMinor).isEqualTo(4500)
        assertThat(f.balance!!.available!!.amountMinor).isEqualTo(90000)
    }

    @Test fun twoHeadersOfOneBankAreOneBank() = assertThat(read("VM-HDFCCC", debit).account!!.institution).isEqualTo("HDFC Bank")

    @Test fun peoplePromotionalHeadersAndUnknownSendersMoveNoMoney() {
        for (sender in listOf("+919812345678", "VM-HDFCBK-P", "VM-PAYWLT-T", "friend@example.com")) {
            assertThat(read(sender, debit).txn).isNull()
            assertThat(read(sender, debit).balance).isNull()
        }
    }

    @Test fun declinedAndReversedPaymentsAreNotSpending() {
        assertThat(read("VM-HDFCBK-T", "$debit Transaction reversed.").txn).isNull()
        assertThat(read("24273", "Chase: a \$20.00 transaction was made on your card ending in 1234 at SHOP. It was declined.", "US").txn).isNull()
    }

    @Test fun aSpendOnACreditCardByNameIsACreditCard() =
        assertThat(read("24273", "Chase: a \$20.00 transaction was made on your credit card ending in 1234 at SHOP.", "US").account!!.type).isEqualTo(AccountType.CREDIT)

    @Test fun aCardSpendWithoutLimitIsNotCalledCredit() =
        assertThat(read("24273", "Chase: a \$20.00 transaction was made on your card ending in 1234 at SHOP.", "US").account!!.type).isEqualTo(AccountType.OTHER)

    @Test fun billsBecomeRemindersAndPaidOnesDoNot() {
        val bill = read("VM-AIRTEL-S", "Your bill of Rs.599 is due on 05-01-2027.")
        assertThat(bill.reminder!!.kind).isEqualTo(ReminderKind.BILL)
        assertThat(bill.reminder!!.dueDay).isEqualTo(LocalDate.of(2027, 1, 5).toEpochDay())
        assertThat(read("VM-AIRTEL-S", "Your bill of Rs.599 is paid. Next bill due on 05-01-2027.").reminder).isNull()
    }

    @Test fun theMinimumIsNotShownAsTheBill() {
        val f = read("24273", "Chase: your minimum payment of \$35.00 is due on 01/15/2027.", "US").reminder
        assertThat(f?.amount).isNull()
    }

    @Test fun directDebitNoticeIsABillNotASpend() {
        val f = read("HSBC", "HSBC: A Direct Debit of £42.50 to OCTOPUS ENERGY will be taken from account ending 7781 on 02/01/2027.", "GB")
        assertThat(f.txn).isNull()
        assertThat(f.reminder!!.dueDay).isEqualTo(LocalDate.of(2027, 1, 2).toEpochDay())
    }

    @Test fun oldBillsFromTheFirstScanAreLeftOut() =
        assertThat(read("VM-AIRTEL-S", "Your bill of Rs.599 is due on 05-06-2026.", received = now - 200L * 86_400_000).reminder).isNull()

    @Test fun aUsBankOnAnIndianSimIsStillRead() {
        val f = read("692632", "BofA: Available balance is \$1,250.00 on 11/05/2026 for account - 4321. HELP for help.", "IN")
        assertThat(f.account!!.institution).isEqualTo("Bank of America")
        assertThat(f.balance!!.available!!.currency).isEqualTo("USD")
    }

    @Test fun aDebitCardBalanceDoesNotBecomeASecondBankAccount() =
        assertThat(read("VM-HDFCBK-T", "Spent Rs.150 From HDFC Bank Card x4321 At SAMPLE CAFE On 2026-11-05:10:15:00 Bal Rs.5000.00").balance).isNull()

    @Test fun oneTimeCodesGiveNothing() = assertThat(read("VM-HDFCBK-T", "123456 is your OTP for Rs.45.00. Do not share it.").isOtp).isTrue()

    @Test fun aBankNoticeWithoutMoneyStillNamesTheAccount() {
        val sbi = read("VM-CBSSBI-S", "Your a/c no. XXXXX654321 is made operative as per your request.")
        assertThat(sbi.account!!.institution).isEqualTo("SBI")
        assertThat(sbi.account!!.last4).isEqualTo("4321")
        assertThat(sbi.txn).isNull()
        assertThat(sbi.balance).isNull()
        val us = read("55001", "Fidelity Investments Security Debit card activated Card # ...1111 Account # ...4321 Didn't do this? Call 800-555-0100", "US")
        assertThat(us.account!!.last4).isEqualTo("4321")
        assertThat(us.account!!.currency).isEqualTo("USD")
        assertThat(read("VM-IDFCFB-S", "PIN for your IDFC FIRST Bank Credit Card XX4321 has not been set.").account!!.type).isEqualTo(AccountType.CREDIT)
        assertThat(read("55001", "FreeMsg: TD Bank Fraud Dept. Did you attempt \$20.00 at SHOP with card x4321? Reply YES or NO.", "US").account!!.type).isEqualTo(AccountType.OTHER)
    }

    @Test fun phoneNumbersAndUnknownSendersAreNotAccounts() {
        assertThat(read("55001", "Chase: Questions about your account? Call 800-555-0100", "US").account).isNull()
        assertThat(read("55001", "Chase: For your account 800-555-0100", "US").account).isNull()
        assertThat(read("55001", "Sample School: payment from account ending in 4321", "US").account).isNull()
        assertThat(read("+919812345678", "Your a/c XX4321 is dormant").account).isNull()
    }

    @Test fun aLongAccountNumberKeepsItsLastDigitsAndNewBalance() {
        val f = read("AX-IDFCFB-S", "Your A/C XXXXX654321 is credited with INR 2,500.00 on 05/11/26 10:15. Your new balance is INR 7,500.00. Team IDFC FIRST Bank")
        assertThat(f.account!!.last4).isEqualTo("4321")
        assertThat(f.txn!!.direction).isEqualTo(Direction.IN)
        assertThat(f.balance!!.available!!.amountMinor).isEqualTo(750_000)
    }

    // A card bill paid (REQUESTS.md T-07): money into the card account, so it can be paired with the bank payment.
    @Test fun aCardBillPaymentReceivedIsMoneyIntoTheCard() {
        val texts = listOf(
            "VM-HDFCCC-S" to "Payment of Rs 12,340.00 received on your HDFC Bank Credit Card ending 4321 on 28-12-2026.",
            "AD-ICICIT-S" to "Payment of INR 5,000.00 has been received on your ICICI Bank Credit Card XX9006 through BBPS on 28-DEC-26.",
            "VM-SBICRD-S" to "We have received your payment of Rs.2,500 towards your SBI Credit Card ending 7788. Thank you.",
        )
        for ((sender, body) in texts) {
            val f = read(sender, body)
            assertThat(f.txn!!.direction).isEqualTo(Direction.IN)
            assertThat(f.account!!.type).isEqualTo(AccountType.CREDIT)
            assertThat(f.txn!!.merchant).isNull()
        }
        assertThat(read("VM-HDFCCC-S", texts[0].second).txn!!.money.amountMinor).isEqualTo(12_340_00)
        assertThat(read("VM-HDFCCC-S", texts[0].second).account!!.last4).isEqualTo("4321")
    }

    @Test fun aCardBillTextFromSomeoneWhoIsNoBankMovesNoMoney() {
        assertThat(read("+919812345678", "Payment of Rs 12,340.00 received on your HDFC Bank Credit Card ending 4321").txn).isNull()
        assertThat(read("VM-HDFCCC-S", "Payment of Rs 12,340.00 towards your Credit Card ending 4321 has failed.").txn).isNull()
    }
}
