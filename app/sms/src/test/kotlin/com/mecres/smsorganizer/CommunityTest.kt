package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.model.AppSettings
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

    @After fun restore() { Community.http = original }

    @Test @Config(qualifiers = "en-rGB") fun offByDefaultInTheUk() {
        assertThat(Community.isOn(context, AppSettings())).isFalse()
        assertThat(Community.isOn(context, AppSettings(shareCategories = true))).isTrue()
    }

    @Test @Config(qualifiers = "en-rIN") fun onByDefaultElsewhereAndCanBeSwitchedOff() {
        assertThat(Community.isOn(context, AppSettings())).isTrue()
        assertThat(Community.isOn(context, AppSettings(shareCategories = false))).isFalse()
    }

    @Test fun onlyNameTypeAndCategoryAreSent() {
        val sent = Community.vote("Cafe  Noir", "9876543210@upi", "UPI", SpendCategory.FOOD)!!
        assertThat(sent).contains("cafe noir")
        assertThat(sent).doesNotContain("98765")
        assertThat(Community.vote("A/C 123456", null, "IMPS", SpendCategory.FOOD)).isNull()
        assertThat(Community.vote("Cafe", null, "UPI", SpendCategory.TRANSFER)).isNull()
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

    @Test fun theCountdown() {
        assertThat(countdown(last = 1_000, now = 3_000)).isEqualTo("59:58")
        assertThat(countdown(last = 0, now = 10_000_000)).isEqualTo("00:00")
    }
}
