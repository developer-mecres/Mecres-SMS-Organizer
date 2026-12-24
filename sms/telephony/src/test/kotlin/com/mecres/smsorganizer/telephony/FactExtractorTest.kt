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
}
