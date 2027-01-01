package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.parse.community.Posted
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** No test talks to the real service: [Community.http] is replaced. */
@RunWith(RobolectricTestRunner::class)
class CommunityTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val original = Community.http
    private val originalPost = Community.post
    private val originalFetch = Community.fetch

    @After fun restore() { Community.http = original; Community.post = originalPost; Community.fetch = originalFetch; Community.log(context).clear() }

    @Test @Config(qualifiers = "en-rGB") fun offByDefaultInTheUk() {
        assertThat(Community.isOn(context, AppSettings())).isFalse()
        assertThat(Community.isOn(context, AppSettings(shareCategories = true))).isTrue()
    }

    @Test @Config(qualifiers = "en-rIN") fun onByDefaultElsewhereAndCanBeSwitchedOff() {
        assertThat(Community.isOn(context, AppSettings())).isTrue()
        assertThat(Community.isOn(context, AppSettings(shareCategories = false))).isFalse()
    }

    @Test fun onlyNameTypeAndCategoryAreSent() {
        val sent = Community.vote("Cafe  Noir", null, "CARD", SpendCategory.FOOD)!!
        assertThat(sent).contains("cafe noir")
        assertThat(Community.vote("Cafe Noir", "cafenoir.rzp@axisbank", "UPI", SpendCategory.FOOD)!!).contains("cafenoir.rzp@axisbank")
        assertThat(Community.vote("A/C 123456", null, "IMPS", SpendCategory.FOOD)).isNull()
        assertThat(Community.vote("Cafe", null, "UPI", SpendCategory.TRANSFER)).isNull()
    }

    @Test fun paymentsToPeopleAreNeverShared() {
        // A person's UPI id (a phone number or a name): neither the id nor the payee's name goes.
        assertThat(Community.vote("Rahul Sharma", "9876543210@ybl", "UPI", SpendCategory.FOOD)).isNull()
        assertThat(Community.vote("Rahul Sharma", "rahul.sharma@okaxis", "UPI", SpendCategory.FOOD)).isNull()
    }

    @Test fun aTaggedSpendWaitsInWhatIveSharedExactlyAsItGoes(): Unit = runBlocking {
        Community.submit(context, AppSettings(shareCategories = true), "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        val entry = Community.log(context).entries().single()
        assertThat(entry.payload).isEqualTo(Community.vote("Cafe Noir", null, "CARD", SpendCategory.FOOD))
    }

    @Test fun turningOffDropsWhatWaitsAndRecordsTheChoice(): Unit = runBlocking {
        Community.submit(context, AppSettings(shareCategories = true), "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        Community.onChoice(context, allowed = false, source = "settings")
        assertThat(Community.log(context).entries()).isEmpty()
        assertThat(Community.consent(context).latest()!!.allowed).isFalse()
    }

    @Test fun deleteKeepsEverythingWhenTheServerCannotBeReached(): Unit = runBlocking {
        Community.submit(context, AppSettings(shareCategories = true), "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        Community.post = { _, _ -> null }
        assertThat(Community.deleteSharedData(context)).isFalse()
        assertThat(Community.log(context).entries()).hasSize(1)
        var body = ""
        Community.post = { path, b -> body = "$path $b"; Posted(200, null) }
        val secret = Community.contributor(context).secret()
        assertThat(Community.deleteSharedData(context)).isTrue()
        assertThat(body).isEqualTo("/v1/forget {\"secret\":\"$secret\"}")
        assertThat(Community.log(context).entries()).isEmpty()
        assertThat(Community.contributor(context).secret()).isNotEqualTo(secret)
    }

    @Test fun anUnsignedFormatsListIsNeverUsed(): Unit = runBlocking {
        Community.http = { _, _, _ -> """{"items":[]}""" }
        Community.fetch = { Community.Fetched("""{"version":9,"items":[["HDFCBK","${"a".repeat(64)}","otp"]]}""".toByteArray(), null) }
        Community.refresh(context, AppSettings(shareCategories = true), force = true)
        assertThat(com.mecres.smsorganizer.parse.community.CommunityState.formats.size).isEqualTo(0)
    }

    @Test fun nothingIsSentWhenSwitchedOff(): Unit = runBlocking {
        var calls = 0
        Community.http = { _, _, _ -> calls++; null }
        Community.submit(context, AppSettings(shareCategories = false), "Cafe", null, "UPI", SpendCategory.FOOD)
        assertThat(Community.refresh(context, AppSettings(shareCategories = false), force = true)).isFalse()
        assertThat(calls).isEqualTo(0)
    }

    @Test fun theSharedListIsKept(): Unit = runBlocking {
        Community.http = { _, _, _ -> """{"items":[["cafe noir","UPI","food_dining"],["x","UPI","unknown"]]}""" }
        assertThat(Community.refresh(context, AppSettings(shareCategories = true), force = true)).isTrue()
        assertThat(Community.categories(context).value).containsExactly("cafe noir", SpendCategory.FOOD.id)
    }
}
