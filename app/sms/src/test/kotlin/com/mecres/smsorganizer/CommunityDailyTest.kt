package com.mecres.smsorganizer

import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.parse.community.Posted
import com.mecres.smsorganizer.parse.community.CommunityFormats
import com.mecres.smsorganizer.parse.community.DailyWindow
import com.mecres.smsorganizer.parse.community.SyncInterval
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import com.mecres.smsorganizer.parse.community.ShareStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * One run a period (Arif, 29 Dec 2026; every 4 hours from 30 Dec 2026, set by the Worker): contributions wait in the
 * queue and go, with the download of the community's updates, in one run at a time this phone picked at random.
 * Nothing is sent the moment it is chosen.
 * No test talks to the real service: [Community.http], [Community.post] and [Community.fetch] are replaced.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rIN")
class CommunityDailyTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val on = AppSettings(shareCategories = true)
    private val originalHttp = Community.http
    private val originalPost = Community.post
    private val originalFetch = Community.fetch
    private val originalKey = Community.publicKey
    private val calls = mutableListOf<String>()

    @Before fun setUp() {
        WorkManagerTestInitHelper.initializeTestWorkManager(context, Configuration.Builder().build())
        Community.http = { method, path, _ -> calls += "$method $path"; """{"items":[]}""" }
        // As the Worker answers: 202 for a batch, 200 for a delete.
        Community.post = { path, _ -> calls += "POST $path"; Posted(if (path == "/v1/forget") 200 else 202, null) }
        Community.fetch = { path -> calls += "GET $path"; null }
        SettingsStore(context).save(on)
        // The community screen has been seen.
        Community.consent(context).record(true, "IN", "test")
    }

    @After fun restore() {
        Community.http = originalHttp; Community.post = originalPost; Community.fetch = originalFetch; Community.publicKey = originalKey
        context.getSharedPreferences("community_daily", 0).edit().clear().commit()
        context.getSharedPreferences("community_requests", 0).edit().clear().commit()
        context.getSharedPreferences("community_consent", 0).edit().clear().commit()
        Community.log(context).clear()
        Community.asks(context).clear()
    }

    private fun works(name: String): List<WorkInfo> = WorkManager.getInstance(context).getWorkInfosForUniqueWork(name).get()

    @Test fun choosingACategorySendsNothingUntilTheDailyRun(): Unit = runBlocking {
        Community.schedule(context, on)
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        assertThat(calls).isEmpty()
        assertThat(works(Community.UPLOAD_WORK)).isEmpty() // no instant upload is ever queued
        assertThat(Community.log(context).entries().single().status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun oneRunEveryFourHoursAtThisPhonesTimeOnAnyNetwork() {
        Community.schedule(context, on)
        val daily = works(Community.DAILY_WORK).single()
        val period = 4 * 3_600_000L
        assertThat(daily.state).isEqualTo(WorkInfo.State.ENQUEUED)
        assertThat(daily.periodicityInfo!!.repeatIntervalMillis).isEqualTo(period)
        assertThat(daily.constraints.requiredNetworkType).isEqualTo(NetworkType.CONNECTED)
        assertThat(daily.constraints.requiresBatteryNotLow()).isTrue()
        val delay = daily.initialDelayMillis
        assertThat(delay).isGreaterThan(0L)
        assertThat(delay).isAtMost(period)
        // Opening the app again keeps the same run instead of moving it.
        val id = daily.id
        Community.schedule(context, on)
        assertThat(works(Community.DAILY_WORK).single().id).isEqualTo(id)
    }

    // Arif, 30 Dec 2026: the Worker says how often; moving to 24 hours later needs no app update.
    @Test fun aSignedListThatSays24HoursMovesTheRunTo24HoursAndTheLimitTo3(): Unit = runBlocking {
        val keys = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        Community.publicKey = { Base64.getEncoder().encodeToString(keys.public.encoded) }
        fun signed(text: String): Community.Fetched {
            val der = Signature.getInstance("SHA256withECDSA").apply { initSign(keys.private); update(text.toByteArray()) }.sign()
            return Community.Fetched(text.toByteArray(), Base64.getEncoder().encodeToString(CommunityFormats.derToRaw(der)))
        }
        Community.schedule(context, on)
        val first = works(Community.DAILY_WORK).single()
        Community.fetch = { path -> calls += "GET $path"; signed("""{"version":5,"items":[],"syncIntervalHours":24}""") }
        assertThat(Community.refresh(context, on, force = true)).isTrue()
        assertThat(Community.syncHours(context)).isEqualTo(24)
        val moved = works(Community.DAILY_WORK).single { it.state == WorkInfo.State.ENQUEUED }
        assertThat(moved.periodicityInfo!!.repeatIntervalMillis).isEqualTo(DailyWindow.DAY)
        assertThat(moved.id).isEqualTo(first.id) // the same run, updated, not a second one
        // The uploader now keeps to 3 requests a day, as the Worker counts them.
        repeat(5) { i -> Community.submit(context, on, "Cafe ${"abcde"[i]}", null, "CARD", SpendCategory.FOOD) }
        Community.post = { path, _ -> calls += "POST $path"; Posted(202, null) }
        calls.clear()
        repeat(5) { TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork() }
        assertThat(calls.count { it == "POST /v1/contributions" }).isAtMost(SyncInterval.dailyRequests(24))
        // An unsigned or altered list changes nothing.
        Community.fetch = { Community.Fetched("""{"version":6,"items":[],"syncIntervalHours":1}""".toByteArray(), null) }
        Community.refresh(context, on, force = true)
        assertThat(Community.syncHours(context)).isEqualTo(24)
    }

    @Test fun theNoteSaysHowOftenInTheReadersLanguage() {
        assertThat(hoursText(4, java.util.Locale.ENGLISH)).isEqualTo("4 hours")
        assertThat(hoursText(4, java.util.Locale("ru"))).isEqualTo("4 часа")
        assertThat(hoursText(5, java.util.Locale("ru"))).isEqualTo("5 часов")
    }

    @Test fun theDailyRunSendsTheQueueThenFetchesUpdates(): Unit = runBlocking {
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        val result = TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(calls).containsExactly("POST /v1/contributions", "GET /v1/categories", "GET /v1/formats").inOrder()
        assertThat(Community.log(context).entries().single().status).isEqualTo(ShareStatus.SENT)
    }

    @Test fun aChangeOfMindBeforeTheDailyRunSendsOnlyTheLatest(): Unit = runBlocking {
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.SHOPPING)
        val waiting = Community.log(context).entries().filter { it.status == ShareStatus.WAITING }
        assertThat(waiting).hasSize(1)
        assertThat(waiting.single().payload).contains("shopping")
    }

    // Found in the PR 10/11/12 merge review: Undo of a spending choice must take back its queued vote too.
    @Test fun undoOfASpendingChoiceTakesBackItsQueuedVoteAndMark(): Unit = runBlocking {
        val queued = Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)!!
        assertThat(Community.sharedVendors(context).first()).contains("cafe noir")
        Community.cancelVote(context, queued)
        assertThat(Community.log(context).entries()).isEmpty()
        assertThat(Community.sharedVendors(context).first()).doesNotContain("cafe noir")
        TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        assertThat(calls).doesNotContain("POST /v1/contributions")
    }

    // Emulator, 30 Dec 2026: two quick changes to one shop and an Undo showed "You shared this" with nothing queued.
    @Test fun undoOfTheSecondOfTwoQuickChangesLeavesTheFirstQueuedAndMarked(): Unit = runBlocking {
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)!!
        val second = Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.SHOPPING)!!
        Community.cancelVote(context, second)
        val waiting = Community.log(context).entries().single()
        assertThat(waiting.status).isEqualTo(ShareStatus.WAITING)
        assertThat(waiting.payload).contains("food_dining")
        assertThat(Community.sharedVendors(context).first()).contains("cafe noir")
    }

    @Test fun undoAfterTheDailyRunKeepsWhatWasSentAndAnEarlierMark(): Unit = runBlocking {
        val first = Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)!!
        assertThat(first.newlyMarked).containsExactly("cafe noir")
        TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        Community.cancelVote(context, first)
        assertThat(Community.log(context).entries().single().status).isEqualTo(ShareStatus.SENT)
        val second = Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.SHOPPING)!!
        assertThat(second.newlyMarked).isEmpty()
        Community.cancelVote(context, second)
        assertThat(Community.sharedVendors(context).first()).contains("cafe noir")
    }

    @Test fun nothingIsSentBeforeTheCommunityScreenHasBeenSeen(): Unit = runBlocking {
        context.getSharedPreferences("community_consent", 0).edit().clear().commit()
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        assertThat(calls).isEmpty()
        assertThat(Community.log(context).entries().single().status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun nothingIsQueuedForIncomeTransfersOrIgnore(): Unit = runBlocking {
        for (c in listOf(SpendCategory.INCOME, SpendCategory.TRANSFER, SpendCategory.IGNORE)) {
            assertThat(Community.submit(context, on, "Cafe Noir", null, "CARD", c)).isNull()
        }
        assertThat(Community.log(context).entries()).isEmpty()
    }

    @Test fun aFailedDailyRunTriesAgainLaterAndKeepsTheQueue(): Unit = runBlocking {
        Community.post = { path, _ -> calls += "POST $path"; null }
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        val result = TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        assertThat(result).isEqualTo(ListenableWorker.Result.retry())
        assertThat(Community.log(context).entries().single().status).isEqualTo(ShareStatus.WAITING)
    }

    @Test fun switchingOffStopsTheDailyRunAndDropsTheQueue(): Unit = runBlocking {
        Community.schedule(context, on)
        Community.submit(context, on, "Cafe Noir", null, "CARD", SpendCategory.FOOD)
        val off = AppSettings(shareCategories = false)
        SettingsStore(context).save(off)
        Community.onChoice(context, allowed = false, source = "settings")
        Community.schedule(context, off)
        assertThat(works(Community.DAILY_WORK).single().state).isEqualTo(WorkInfo.State.CANCELLED)
        assertThat(Community.log(context).entries()).isEmpty()
        val result = TestListenableWorkerBuilder<CommunityWorker>(context).build().doWork()
        assertThat(result).isEqualTo(ListenableWorker.Result.success())
        assertThat(calls).isEmpty()
    }

    @Test fun deletingSharedDataAlsoForgetsWhichQuestionsWereAsked(): Unit = runBlocking {
        assertThat(Community.asks(context).tryAsk("f:HDFCBK:x", System.currentTimeMillis())).isTrue()
        val resets = TelemetryInit.analyticsIdResets
        assertThat(Community.deleteSharedData(context)).isTrue()
        assertThat(Community.asks(context).wasAsked("f:HDFCBK:x")).isFalse()
        assertThat(TelemetryInit.analyticsIdResets).isEqualTo(resets + 1) // analytics starts over with a new random id
    }

    @Test fun deletingSharedDataStartsTheDaysRequestCountAfreshButKeepsTheInterval(): Unit = runBlocking {
        context.getSharedPreferences("community_requests", 0).edit().putString("requests_day", "1").putString("requests_n", "8").commit()
        context.getSharedPreferences("community_daily", 0).edit().putString("sync_hours", "24").commit()
        assertThat(Community.deleteSharedData(context)).isTrue()
        assertThat(context.getSharedPreferences("community_requests", 0).all).isEmpty()
        assertThat(Community.syncHours(context)).isEqualTo(24)
    }
}
