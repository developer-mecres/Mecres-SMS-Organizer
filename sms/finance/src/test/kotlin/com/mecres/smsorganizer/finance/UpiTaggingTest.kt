package com.mecres.smsorganizer.finance

import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.Money
import org.junit.Test

/** Handoff 9: tag a UPI ID once; every past and future payment with that ID inherits it. */
class UpiTaggingTest {
    private fun txn(id: Long, upi: String?, merchant: String? = null) =
        Txn(id, 1, id * 1000, Money(10_000, "INR"), Direction.OUT, upiId = upi, merchantRaw = merchant)

    @Test fun upiIdShape() {
        assertThat(UpiId.isValid("swiggy@icici")).isTrue()
        assertThat(UpiId.isValid("ramesh.kirana-1@okaxis")).isTrue()
        assertThat(UpiId.isValid("not an id")).isFalse()
        assertThat(UpiId.isValid("a@b@c")).isFalse()
        assertThat(UpiId.normalize(" Swiggy@ICICI ")).isEqualTo("swiggy@icici")
    }

    @Test fun taggingRetagsPastPayments() {
        val tagger = UpiTagger()
        val past = listOf(txn(1, "kirana@ybl"), txn(2, "kirana@ybl"), txn(3, "other@ybl"))
        val updated = tagger.tag(UpiTag("Kirana@YBL", label = "Ramesh Kirana", categoryId = 4), past)
        assertThat(updated.map { it.id }).containsExactly(1L, 2L)
        assertThat(updated.all { it.categoryId == 4L && it.merchantDisplay == "Ramesh Kirana" }).isTrue()
    }

    @Test fun futurePaymentsInherit() {
        val tagger = UpiTagger()
        tagger.tag(UpiTag("kirana@ybl", "Ramesh Kirana", 4), emptyList())
        val r = tagger.resolve(txn(9, "kirana@ybl"))
        assertThat(r.categoryId).isEqualTo(4L)
        assertThat(r.merchantDisplay).isEqualTo("Ramesh Kirana")
    }

    @Test fun userTagBeatsMerchantMap() {
        val tagger = UpiTagger(merchantCategories = mapOf("swiggy" to 2L))
        assertThat(tagger.resolve(txn(1, "swiggy@icici", "SWIGGY")).categoryId).isEqualTo(2L)
        tagger.tag(UpiTag("swiggy@icici", "Office lunch", 9), emptyList())
        assertThat(tagger.resolve(txn(1, "swiggy@icici", "SWIGGY")).categoryId).isEqualTo(9L)
    }

    @Test fun merchantNameMapAutoTags() {
        val tagger = UpiTagger(merchantCategories = mapOf("amazon" to 3L, "zomato" to 2L))
        assertThat(tagger.resolve(txn(1, null, "AMAZON PAY INDIA")).categoryId).isEqualTo(3L)
        assertThat(tagger.resolve(txn(1, "zomato.order@hdfc", null)).categoryId).isEqualTo(2L)
        assertThat(tagger.resolve(txn(1, null, "UNKNOWN SHOP")).categoryId).isNull()
    }
}
