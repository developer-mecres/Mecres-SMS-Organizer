package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.junit.Test

class CategoryCorrectionsTest {
    private val kv = MemoryKeyValue()
    private val store = CategoryCorrections(kv)
    private val body = "Rs.500 debited from A/c XX1234 on 12-12-26 to VPA shop@okbizaxis. Avl Bal Rs.900"
    private val target = CorrectionTarget.of("VM-HDFCBK", "HDFCBK", body)

    @Test fun messageKeyHoldsNoTextAndFollowsTheContent() {
        assertThat(target.messageKey).matches("[0-9a-f]{32}")
        assertThat(target.messageKey).isNotEqualTo(CorrectionTarget.of("VM-HDFCBK", "HDFCBK", "$body.").messageKey)
        assertThat(kv.dump().joinToString()).doesNotContain("debited")
    }

    @Test fun changingAMessageAlsoTeachesItsFormatForThatSenderOnly() {
        store.set(target, Category.PROMOTIONS)
        assertThat(store.messageCategory(target.messageKey)).isEqualTo(Category.PROMOTIONS)
        val next = CorrectionTarget.of("AX-HDFCBK", "HDFCBK", "Rs.75 debited from A/c XX9999 on 01-01-27 to VPA other@okbizaxis. Avl Bal Rs.10")
        assertThat(store.categoryFor(next)).isEqualTo(Category.PROMOTIONS)
        val otherSender = CorrectionTarget.of("VM-ICICIB", "ICICIB", next.body)
        assertThat(store.categoryFor(otherSender)).isNull()
    }

    @Test fun aFormatThatSaysTooLittleIsNotLearnedOnlyTheMessage() {
        val hindi = CorrectionTarget.of("VM-HDFCBK", "HDFCBK", "प्रिय ग्राहक, 500 रुपये जमा हुए")
        assertThat(hindi.templateHash).isNull()
        store.set(hindi, Category.TRANSACTIONS)
        assertThat(store.categoryFor(hindi)).isEqualTo(Category.TRANSACTIONS)
        assertThat(store.categoryFor(CorrectionTarget.of("VM-HDFCBK", "HDFCBK", "कोई और संदेश"))).isNull()
    }

    @Test fun messageChoiceWinsOverTheFormatRule() {
        store.set(target, Category.PROMOTIONS)
        val second = CorrectionTarget.of("VM-HDFCBK", "HDFCBK", body.replace("500", "600"))
        store.set(second, Category.SERVICES)
        // The format now says Services, but the first message keeps the choice made for it.
        assertThat(store.categoryFor(target)).isEqualTo(Category.PROMOTIONS)
        assertThat(store.categoryFor(second)).isEqualTo(Category.SERVICES)
    }

    @Test fun undoPutsEverythingBackExactly() {
        val first = store.set(target, Category.PROMOTIONS)
        val second = store.set(target, Category.SERVICES)
        assertThat(store.undo(second)).isTrue()
        assertThat(store.categoryFor(target)).isEqualTo(Category.PROMOTIONS)
        assertThat(store.undo(first)).isTrue()
        assertThat(store.categoryFor(target)).isNull()
        assertThat(store.hasRules("HDFCBK")).isFalse()
    }

    @Test fun anOldUndoDoesNotOverwriteANewerChoice() {
        val first = store.set(target, Category.PROMOTIONS)
        store.set(target, Category.SERVICES)
        assertThat(store.undo(first)).isFalse()
        assertThat(store.categoryFor(target)).isEqualTo(Category.SERVICES)
    }

    @Test fun movedAwayFromOtpIsKnownSoTheCodeIsNotAutoDeleted() {
        val otp = CorrectionTarget.of("VM-HDFCBK", "HDFCBK", "123456 is your OTP for login. Do not share it with anyone.")
        store.set(otp, Category.TRANSACTIONS)
        assertThat(store.keepsFromOtpCleanup(otp.messageKey)).isTrue()
        store.set(otp, Category.OTP)
        assertThat(store.keepsFromOtpCleanup(otp.messageKey)).isFalse()
    }

    @Test fun damagedStoredValuesAreIgnored() {
        kv.put("m:${target.messageKey}", "NOT_A_CATEGORY")
        assertThat(store.messageCategory(target.messageKey)).isNull()
    }

    @Test fun sendersWithoutRulesAreAnsweredWithoutMasking() {
        assertThat(store.hasRules("ICICIB")).isFalse()
        store.set(target, Category.PROMOTIONS)
        assertThat(store.hasRules("HDFCBK")).isTrue()
    }

    @Test fun clearAllForgetsEveryChoice() {
        store.set(target, Category.PROMOTIONS)
        store.clearAll()
        assertThat(store.categoryFor(target)).isNull()
        assertThat(kv.dump()).isEmpty()
    }

    @Test fun parallelChangesNeverLoseOrMixUpAChoice() {
        val pool = Executors.newFixedThreadPool(8)
        val start = CountDownLatch(1)
        val targets = (0 until 200).map { CorrectionTarget.of("VM-BANK${it % 5}", "BANK${it % 5}", "Rs.$it debited from A/c XX1234 note $it") }
        targets.forEachIndexed { i, t -> pool.execute { start.await(); store.set(t, if (i % 2 == 0) Category.PROMOTIONS else Category.SERVICES) } }
        start.countDown()
        pool.shutdown()
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue()
        targets.forEachIndexed { i, t -> assertThat(store.messageCategory(t.messageKey)).isEqualTo(if (i % 2 == 0) Category.PROMOTIONS else Category.SERVICES) }
    }
}

class CategoryCorrectionsLookupTest {
    @Test fun lookupFindsMessageAndFormatChoices() {
        val store = CategoryCorrections(MemoryKeyValue())
        val body = "Rs.500 debited from A/c XX1234 on 12-12-26. Avl Bal Rs.900"
        assertThat(store.lookup("VM-HDFCBK", "HDFCBK", body)).isNull()
        store.set(CorrectionTarget.of("VM-HDFCBK", "HDFCBK", body), Category.SERVICES)
        assertThat(store.lookup("VM-HDFCBK", "HDFCBK", body)).isEqualTo(Category.SERVICES)
        assertThat(store.lookup("AX-HDFCBK", "HDFCBK", "Rs.7 debited from A/c XX0000 on 01-01-27. Avl Bal Rs.1")).isEqualTo(Category.SERVICES)
        assertThat(store.lookup("VM-SBIINB", "SBIINB", body)).isNull()
    }
}

class CategoryCorrectionsSharedTest {
    private val store = CategoryCorrections(MemoryKeyValue())
    private val body = "Rs.500 debited from A/c XX1234 on 12-12-26. Avl Bal Rs.900"
    private val target = CorrectionTarget.of("VM-HDFCBK", "HDFCBK", body)

    @Test fun aChoiceIsMarkedSharedOnlyAfterItWasShared() {
        store.set(target, Category.SERVICES)
        assertThat(store.lookupChoice("VM-HDFCBK", "HDFCBK", body)!!.shared).isFalse()
        store.markShared(target)
        assertThat(store.lookupChoice("VM-HDFCBK", "HDFCBK", body)!!.shared).isTrue()
        // The same format from the same sender was shared too.
        assertThat(store.lookupChoice("AX-HDFCBK", "HDFCBK", "Rs.7 debited from A/c XX0000 on 01-01-27. Avl Bal Rs.1")!!.shared).isTrue()
    }

    @Test fun undoTakesBackTheSharedMark() {
        val undo = store.set(target, Category.SERVICES)
        store.markShared(target)
        store.undo(undo)
        assertThat(store.lookupChoice("VM-HDFCBK", "HDFCBK", body)).isNull()
        store.set(target, Category.PROMOTIONS)
        assertThat(store.lookupChoice("VM-HDFCBK", "HDFCBK", body)!!.shared).isFalse()
    }

    @Test fun deletingSharedDataClearsEveryMarkButKeepsTheChoices() {
        store.set(target, Category.SERVICES)
        store.markShared(target)
        store.clearShared()
        val c = store.lookupChoice("VM-HDFCBK", "HDFCBK", body)!!
        assertThat(c.category).isEqualTo(Category.SERVICES)
        assertThat(c.shared).isFalse()
    }
}
