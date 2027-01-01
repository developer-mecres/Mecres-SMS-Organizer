package com.mecres.smsorganizer.parse.community

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CommunityConsentTest {
    @Test fun regionsWhoseLawsNeedAYesFirstAreAskedAndNothingIsPreChosen() {
        for (r in listOf("DE", "FR", "IE", "GB", "NO", "CH", "KR", "TR", "CA", "AE", "VN", "ID", "CN")) {
            val j = CommunityJurisdiction.of(r)
            assertThat(j.askFirst).isTrue()
            assertThat(CommunityConsent.isOn(null, j)).isFalse()
        }
    }

    @Test fun unknownRegionIsAskedToBeSafe() {
        assertThat(CommunityJurisdiction.of(null).askFirst).isTrue()
        assertThat(CommunityJurisdiction.of("").askFirst).isTrue()
    }

    @Test fun elsewhereItIsOnByDefaultWithANoticeAndCanBeTurnedOff() {
        for (r in listOf("IN", "US", "BR", "JP", "ZA", "SA", "PK", "BD")) {
            val j = CommunityJurisdiction.of(r)
            assertThat(j.askFirst).isFalse()
            assertThat(CommunityConsent.isOn(null, j)).isTrue()
            assertThat(CommunityConsent.isOn(false, j)).isFalse()
        }
    }

    @Test fun eachRegionNamesTheLawItsNoticeFollows() {
        assertThat(CommunityJurisdiction.of("IN").law).isEqualTo("DPDP Act 2023")
        assertThat(CommunityJurisdiction.of("BR").law).isEqualTo("LGPD")
        assertThat(CommunityJurisdiction.of("KR").law).isEqualTo("PIPA")
        assertThat(CommunityJurisdiction.of("GB").law).isEqualTo("UK GDPR")
        assertThat(CommunityJurisdiction.of("DE").law).isEqualTo("GDPR")
    }

    @Test fun everyChoiceIsRecordedWithTimeVersionRegionAndWhere() {
        val log = ConsentLog(MemoryKeyValue())
        log.record(true, region = "DE", source = "onboarding", at = 10)
        log.record(false, region = "DE", source = "settings", at = 20)
        val all = log.all()
        assertThat(all.map { it.allowed }).containsExactly(false, true).inOrder()
        assertThat(all.first().policyVersion).isEqualTo(CommunityConsent.POLICY_VERSION)
        assertThat(all.first().law).isEqualTo("GDPR")
        assertThat(log.latest()!!.source).isEqualTo("settings")
    }

    @Test fun consentHistoryIsBoundedAndDamageIsIgnored() {
        val kv = MemoryKeyValue()
        val log = ConsentLog(kv)
        repeat(ConsentLog.MAX + 10) { log.record(it % 2 == 0, "IN", "settings", it.toLong()) }
        assertThat(log.all()).hasSize(ConsentLog.MAX)
        kv.put("consent", "garbage")
        assertThat(ConsentLog(kv).all()).isEmpty()
    }

    @Test fun contributorIdIsRandomOnlyItsHashIsSentAndItCanBeReplaced() {
        val kv = MemoryKeyValue()
        val id = ContributorId(kv)
        val secret = id.secret()
        assertThat(secret).matches("[A-Za-z0-9_-]{43}")
        assertThat(id.hash()).matches("[0-9a-f]{64}")
        assertThat(id.hash()).isNotEqualTo(secret)
        assertThat(ContributorId(kv).secret()).isEqualTo(secret) // kept
        id.replace()
        assertThat(id.secret()).isNotEqualTo(secret)
        assertThat(ContributorId(MemoryKeyValue()).secret()).isNotEqualTo(id.secret())
    }
}
