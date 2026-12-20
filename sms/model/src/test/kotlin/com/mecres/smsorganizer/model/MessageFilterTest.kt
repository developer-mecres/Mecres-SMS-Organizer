package com.mecres.smsorganizer.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MessageFilterTest {
    private fun msg(
        category: Category = Category.PERSONAL, starred: Boolean = false, participants: Int = 1,
        scam: Boolean = false, blocked: Boolean = false, otp: Boolean = false,
    ) = MessageSummary(
        id = MessageId(MessageKind.SMS, 1), threadId = 1, address = "+15550100", category = category,
        isStarred = starred, participantCount = participants, isScam = scam, senderBlocked = blocked,
        isOtp = otp, dateMillis = 0, snippet = "", unread = false,
    )

    @Test fun chipsAreInTheApprovedOrder() {
        assertThat(MessageFilter.entries.map { it.analyticsName }).containsExactly(
            "all", "personal", "transactions", "promotions", "otp", "starred", "services", "government", "groups", "scam",
        ).inOrder()
    }

    @Test fun allIsTheDefault() {
        assertThat(MessageFilter.DEFAULT).isEqualTo(MessageFilter.ALL)
    }

    @Test fun allShowsEverythingExceptBlockedSenders() {
        assertThat(MessageFilter.ALL.matches(msg())).isTrue()
        assertThat(MessageFilter.ALL.matches(msg(category = Category.PROMOTIONS))).isTrue()
        assertThat(MessageFilter.ALL.matches(msg(scam = true))).isTrue()
        assertThat(MessageFilter.ALL.matches(msg(blocked = true))).isFalse()
    }

    @Test fun categoryChipsMatchTheirCategory() {
        assertThat(MessageFilter.TRANSACTIONS.matches(msg(category = Category.TRANSACTIONS))).isTrue()
        assertThat(MessageFilter.TRANSACTIONS.matches(msg(category = Category.PROMOTIONS))).isFalse()
        assertThat(MessageFilter.GOVERNMENT.matches(msg(category = Category.GOVERNMENT))).isTrue()
        assertThat(MessageFilter.SERVICES.matches(msg(category = Category.SERVICES))).isTrue()
        assertThat(MessageFilter.PERSONAL.matches(msg(category = Category.PERSONAL))).isTrue()
    }

    @Test fun otpChipUsesTheOtpFlag() {
        assertThat(MessageFilter.OTP.matches(msg(otp = true, category = Category.OTP))).isTrue()
        assertThat(MessageFilter.OTP.matches(msg(otp = false, category = Category.TRANSACTIONS))).isFalse()
    }

    @Test fun starredGroupsAndScam() {
        assertThat(MessageFilter.STARRED.matches(msg(starred = true))).isTrue()
        assertThat(MessageFilter.STARRED.matches(msg())).isFalse()
        assertThat(MessageFilter.GROUPS.matches(msg(participants = 3))).isTrue()
        assertThat(MessageFilter.GROUPS.matches(msg(participants = 1))).isFalse()
        assertThat(MessageFilter.SCAM.matches(msg(scam = true))).isTrue()
        assertThat(MessageFilter.SCAM.matches(msg())).isFalse()
    }

    @Test fun personalChipHidesScam() {
        assertThat(MessageFilter.PERSONAL.matches(msg(scam = true))).isFalse()
    }

    @Test fun blockedSendersNeverShowInAnyChip() {
        for (f in MessageFilter.entries) assertThat(f.matches(msg(blocked = true, starred = true, scam = true))).isFalse()
    }

    @Test fun unreadDotsPerChip() {
        val list = listOf(
            msg(category = Category.TRANSACTIONS).copy(unread = true),
            msg(category = Category.PROMOTIONS).copy(unread = true),
            msg(category = Category.PROMOTIONS).copy(unread = false),
        )
        val dots = MessageFilter.unreadCounts(list)
        assertThat(dots[MessageFilter.TRANSACTIONS]).isEqualTo(1)
        assertThat(dots[MessageFilter.PROMOTIONS]).isEqualTo(1)
        assertThat(dots[MessageFilter.ALL]).isEqualTo(2)
        assertThat(dots[MessageFilter.GOVERNMENT] ?: 0).isEqualTo(0)
    }
}
