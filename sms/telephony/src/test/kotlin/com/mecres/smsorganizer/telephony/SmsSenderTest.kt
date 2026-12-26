package com.mecres.smsorganizer.telephony

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Telephony.Sms
import android.telephony.SmsManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSubscriptionManager.SubscriptionInfoBuilder
import android.telephony.SubscriptionManager

@RunWith(RobolectricTestRunner::class)
class SmsSenderTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val sender = SmsSender(ctx)
    private val radio get() = shadowOf(SmsManager.getSmsManagerForSubscriptionId(1))

    @Before fun setUp() {
        // Without the telephony features SmsManager refuses to work at all.
        val packages = shadowOf(ctx.packageManager)
        packages.setSystemFeature("android.hardware.telephony", true)
        packages.setSystemFeature("android.hardware.telephony.messaging", true)
        Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms")
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
    }

    private fun holdRole() = shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)

    private fun row(id: Long): Pair<Int, Long> =
        ctx.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.TYPE, Sms.DATE), "_id = ?", arrayOf("$id"), null)!!
            .use { it.moveToFirst(); it.getInt(0) to it.getLong(1) }

    private fun send(body: String = "hello") = runBlocking { sender.send("+15550100", body, 1)!! }

    @Test fun nothingIsStoredOrSentWithoutTheRole() = runBlocking {
        assertThat(sender.send("+15550100", "hi", null)).isNull()
        assertThat(radio.lastSentMultipartTextMessageParams).isNull()
    }

    @Test fun aGroupTextGoesToEachPersonInOneConversation(): Unit = runBlocking {
        holdRole()
        sender.sendToEach(listOf("+15550101", "+15550102", "+15550101"), "dinner?", 1, 77)
        val rows = ctx.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.ADDRESS, Sms.THREAD_ID), null, null, null)!!
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0) to c.getLong(1)) } }
        assertThat(rows).containsExactly("+15550101" to 77L, "+15550102" to 77L)
    }

    @Test fun aGroupTextWithOneBadAddressSendsNothing(): Unit = runBlocking {
        holdRole()
        assertThat(sender.sendToEach(listOf("+15550101", "Bank"), "hi", 1, 77)).isNull()
        assertThat(radio.lastSentMultipartTextMessageParams).isNull()
    }

    @Test fun aLongTextIsStoredAsOutboxAndSentInAllParts() {
        holdRole()
        val body = "x".repeat(400)
        val id = send(body)
        assertThat(row(id).first).isEqualTo(Sms.MESSAGE_TYPE_OUTBOX)
        assertThat(radio.lastSentMultipartTextMessageParams.parts.joinToString("")).isEqualTo(body)
    }

    @Test fun aFailedPartWinsOverTheLastPartsSuccessInEitherOrder() {
        holdRole()
        val first = send()
        val token = row(first).second
        sender.onSent(first, token, last = false, single = false, attempt = 1, resultCode = SmsManager.RESULT_ERROR_NULL_PDU)
        sender.onSent(first, token, last = true, single = false, attempt = 1, resultCode = Activity.RESULT_OK)
        assertThat(row(first).first).isEqualTo(Sms.MESSAGE_TYPE_FAILED)
    }

    @Test fun transientFailuresQueueTwiceThenFailAndOldCallbacksAreIgnored() {
        holdRole()
        val id = send()
        val token = row(id).second
        sender.onSent(id, token - 1, true, true, 1, Activity.RESULT_OK)
        assertThat(row(id).first).isEqualTo(Sms.MESSAGE_TYPE_OUTBOX)
        sender.onSent(id, token, true, true, 1, SmsManager.RESULT_ERROR_NO_SERVICE)
        assertThat(row(id).first).isEqualTo(Sms.MESSAGE_TYPE_QUEUED)
        assertThat(sender.autoRetry(id, 3)).isTrue()
        assertThat(sender.autoRetry(id, 3)).isFalse()
        sender.onSent(id, row(id).second, true, true, 3, SmsManager.RESULT_ERROR_NO_SERVICE)
        assertThat(row(id).first).isEqualTo(Sms.MESSAGE_TYPE_FAILED)
        runBlocking {
            assertThat(sender.retry(id, null)).isTrue()
            assertThat(sender.retry(id, null)).isFalse()
        }
    }

    @Test fun onlyPhoneNumbersAndShortCodesCanBeTexted() {
        assertThat(Recipients.sendable("+91 98765 43210", "IN")).isEqualTo("+919876543210")
        assertThat(Recipients.sendable("56161", "IN")).isEqualTo("56161")
        for (bad in listOf("VM-HDFCBK", "Asha", "5550100,5550101", "")) assertThat(Recipients.sendable(bad, "IN")).isNull()
    }

    @Test fun deliveryStatusBands() {
        assertThat(DeliveryStatus.of(0, false)).isEqualTo(DeliveryStatus.DELIVERED)
        assertThat(DeliveryStatus.of(0x30, false)).isEqualTo(DeliveryStatus.PENDING)
        assertThat(DeliveryStatus.of(0x41, false)).isEqualTo(DeliveryStatus.FAILED)
    }

    private fun quickReply(text: String) {
        shadowOf(ctx as android.app.Application).grantPermissions("android.permission.READ_PHONE_STATE")
        shadowOf(ctx.getSystemService(SubscriptionManager::class.java))
            .setActiveSubscriptionInfos(SubscriptionInfoBuilder.newBuilder().setId(1).setSimSlotIndex(0).buildSubscriptionInfo())
        val intent = Intent("android.intent.action.RESPOND_VIA_MESSAGE", Uri.parse("smsto:+15550100")).putExtra(Intent.EXTRA_TEXT, text)
        Robolectric.buildService(RespondViaMessageService::class.java, intent).create().startCommand(0, 1)
    }

    @Test fun quickReplySendsItsTextAndABlankOneSendsNothing() {
        holdRole()
        quickReply("  ")
        assertThat(radio.lastSentMultipartTextMessageParams).isNull()
        quickReply("Can't talk now")
        val until = System.currentTimeMillis() + 5_000
        while (radio.lastSentMultipartTextMessageParams == null && System.currentTimeMillis() < until) Thread.sleep(20)
        assertThat(radio.lastSentMultipartTextMessageParams.parts).containsExactly("Can't talk now")
    }
}
