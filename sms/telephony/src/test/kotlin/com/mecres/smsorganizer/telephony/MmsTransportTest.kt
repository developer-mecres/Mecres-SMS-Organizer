package com.mecres.smsorganizer.telephony

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.net.Uri
import android.telephony.SmsManager
import androidx.test.core.app.ApplicationProvider
import androidx.work.testing.WorkManagerTestInitHelper
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.mms.MmsPart
import com.mecres.smsorganizer.mms.PduComposer
import com.mecres.smsorganizer.mms.PduParser
import com.mecres.smsorganizer.mms.SendReq
import com.mecres.smsorganizer.model.DownloadState
import com.mecres.smsorganizer.model.SendState
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class MmsTransportTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val transport = MmsTransport(ctx)
    private val repo = InboxRepository(ctx, MessageSorter(ctx), ContactNames(ctx))
    private val radio get() = shadowOf(SmsManager.getSmsManagerForSubscriptionId(1))
    private val directory get() = File(ctx.filesDir, "mms")

    @Before fun setUp() {
        val packages = shadowOf(ctx.packageManager)
        packages.setSystemFeature("android.hardware.telephony", true)
        packages.setSystemFeature("android.hardware.telephony.messaging", true)
        shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
        Robolectric.buildContentProvider(FakeSmsProvider::class.java).create("sms")
        val mms = Robolectric.buildContentProvider(FakeMmsProvider::class.java).create("mms").get()
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("mms-sms", mms)
        WorkManagerTestInitHelper.initializeTestWorkManager(ctx)
        MmsTransport.share = { _, file -> Uri.parse("content://${ctx.packageName}.mms/mms/${file.name}") }
    }

    private fun push(from: String = "+15550100"): ByteArray {
        fun text(value: String) = value.toByteArray() + 0.toByte()
        val address = text("$from/TYPE=PLMN")
        return byteArrayOf(0x8C.toByte(), 0x82.toByte(), 0x98.toByte()) + text("T1") + byteArrayOf(0x89.toByte(), (address.size + 1).toByte(), 0x80.toByte()) + address +
            byteArrayOf(0x83.toByte()) + text("http://mmsc.example/1")
    }

    /** M-Retrieve.conf to two people: a group message for us. */
    private fun retrieved(): ByteArray {
        val sendReq = PduComposer.compose(SendReq("T1", listOf("+15550101", "+15550102"), listOf(MmsPart("text/plain", "dinner?".toByteArray(), name = "t.txt", charset = 106))))
        val bytes = sendReq.copyOf()
        bytes[1] = 0x84.toByte() // message type
        // From: replace the "insert address" token with a real sender.
        val marker = bytes.indexOf(0x89.toByte())
        val sender = "+15550100".toByteArray() + 0.toByte()
        return bytes.copyOfRange(0, marker) + byteArrayOf(0x89.toByte(), (sender.size + 1).toByte(), 0x80.toByte()) + sender + bytes.copyOfRange(marker + 3, bytes.size)
    }

    private fun attempt(): Pair<Long, String> {
        val file = directory.listFiles()!!.single { it.extension == "pdu" && !it.name.startsWith("0-") }
        return file.nameWithoutExtension.substringBefore('-').toLong() to file.nameWithoutExtension.substringAfter('-')
    }

    @Test fun aGroupTextThatCannotConnectGoesToEachPersonAndShowsOnce(): Unit = runBlocking {
        val id = transport.send(listOf("+15550101", "+15550102"), "dinner?", null, 1)!!
        val (_, token) = attempt()
        val fallback = transport.onSent(id, token, SendRetry.MAX_ATTEMPTS, SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS, null)!!
        assertThat(fallback.to).containsExactly("+15550101", "+15550102")
        assertThat(fallback.text).isEqualTo("dinner?")
        assertThat(MmsHealth(ctx).notWorking(fallback.subId)).isTrue()
        transport.sendSeparately(fallback, SmsSender(ctx))
        assertThat(MmsStore(ctx).row(id)).isNull()
    }

    @Test fun aCarrierThatNeverAnswersAlsoFallsBackButARefusalDoesNot(): Unit = runBlocking {
        val id = transport.send(listOf("+15550101", "+15550102"), "dinner?", null, 1)!!
        assertThat(transport.onSent(id, attempt().second, 1, SmsManager.MMS_ERROR_HTTP_FAILURE, null, httpStatus = 0)).isNotNull()
        val refused = transport.send(listOf("+15550103", "+15550104"), "lunch?", null, 1)!!
        val token = directory.listFiles()!!.single { it.name.startsWith("$refused-") }.nameWithoutExtension.substringAfter('-')
        assertThat(transport.onSent(refused, token, 1, SmsManager.MMS_ERROR_HTTP_FAILURE, null, httpStatus = 403)).isNull()
    }

    @Test fun aPictureIsNeverTurnedIntoTexts(): Unit = runBlocking {
        val id = transport.send(listOf("+15550101", "+15550102"), "look", byteArrayOf(1, 2, 3), 1)!!
        val (_, token) = attempt()
        assertThat(transport.onSent(id, token, SendRetry.MAX_ATTEMPTS, SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS, null)).isNull()
    }

    @Test fun aPushIsStoredOnceDownloadedAndFiledUnderTheGroup() = runBlocking {
        var announced = 0L
        IngestPipelineEntry.onStored = { _, id, _, _, _ -> announced = id }
        transport.onPush(push(), 1)
        transport.onPush(push(), 1)
        assertThat(radio.lastDownloadedMultimediaMessageParams).isNotNull()
        val (id, token) = attempt()
        assertThat(repo.inbox().first().items).isEmpty() // hidden while downloading by itself

        File(directory, "$id-$token.pdu").writeBytes(retrieved())
        transport.onDownloaded(id, "0000", 1, Activity.RESULT_OK, 200) // a stale callback
        assertThat(announced).isEqualTo(0)
        transport.onDownloaded(id, token, 1, Activity.RESULT_OK, 200)

        assertThat(announced).isLessThan(0)
        val item = repo.inbox().first().items.single()
        assertThat(item.snippet).isEqualTo("dinner?")
        assertThat(item.participantCount).isEqualTo(3) // own number unknown, two To: everyone stays
        assertThat(repo.conversation(item.threadId).first()!!.messages.single().sender).isEqualTo("+15550100")
        assertThat(repo.markRead(item.threadId, announced)).isEqualTo(1)
    }

    @Test fun aFailedDownloadOffersATryAgain() = runBlocking {
        transport.onPush(push(), 1)
        val (id, token) = attempt()
        transport.onDownloaded(id, token, 1, SmsManager.MMS_ERROR_HTTP_FAILURE, 500)
        val item = repo.inbox().first().items.single()
        assertThat(repo.conversation(item.threadId).first()!!.messages.single().download).isEqualTo(DownloadState.FAILED)
        assertThat(transport.download(id, 1)).isTrue()
        assertThat(transport.download(id, 1)).isFalse()
    }

    private fun send() = runBlocking { transport.send(listOf("+15550101", "+15550102"), "hi", null, 1)!! }

    private fun state() = runBlocking {
        val item = repo.inbox().first().items.single()
        repo.conversation(item.threadId).first()!!.messages.single().sendState
    }

    @Test fun aGroupMessageIsOnePduThatAndroidCanRead() {
        send()
        val (_, token) = attempt()
        val bytes = File(directory, "1-$token.pdu").readBytes()
        assertThat((PduParser.parse(bytes, 0) as SendReq).to).containsExactly("+15550101", "+15550102")
        // The platform's own parser (hidden API) is what phones and carriers are tested against.
        val platform = Class.forName("com.google.android.mms.pdu.PduParser")
        val parsed = platform.getConstructor(ByteArray::class.java, Boolean::class.javaPrimitiveType).newInstance(bytes, true)
        val pdu = platform.getMethod("parse").invoke(parsed)
        assertThat(pdu).isNotNull()
        val body = pdu.javaClass.getMethod("getBody").invoke(pdu)
        assertThat(body.javaClass.getMethod("getPartsNum").invoke(body)).isEqualTo(2)
        assertThat(state()).isEqualTo(SendState.SENDING)
    }

    @Test fun successMarksItSentAndARefusalMarksItFailedWithOneRetry() = runBlocking {
        val id = send()
        val (_, token) = attempt()
        // M-Send.conf with response status "error"
        val refused = byteArrayOf(0x8C.toByte(), 0x81.toByte(), 0x92.toByte(), 0x81.toByte())
        transport.onSent(id, token, 1, Activity.RESULT_OK, refused)
        assertThat(state()).isEqualTo(SendState.FAILED)
        assertThat(transport.retry(id, 1)).isTrue()
        assertThat(transport.retry(id, 1)).isFalse()
        transport.onSent(id, attempt().second, 1, Activity.RESULT_OK, null)
        assertThat(state()).isEqualTo(SendState.SENT)
    }

    @Test fun theFileProviderCoversOnlyTheMmsFolder() {
        org.junit.Assume.assumeFalse(System.getProperty("os.name").startsWith("Windows"))
        val inside = File(directory.apply { mkdirs() }, "a.pdu").apply { createNewFile() }
        assertThat(androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.mms", inside)).isInstanceOf(Uri::class.java)
        val outside = File(ctx.filesDir, "secret").apply { createNewFile() }
        assertThat(runCatching { androidx.core.content.FileProvider.getUriForFile(ctx, "${ctx.packageName}.mms", outside) }.isFailure).isTrue()
    }

    @Test fun aPictureToAGroupGoesToEachPersonAsTheirOwnMessageInTheGroupConversation(): Unit = runBlocking {
        val last = transport.sendToEach(listOf("+15550101", "+15550102", "+15550101"), "look", byteArrayOf(1, 2, 3), 1, threadId = 77)!!
        val store = MmsStore(ctx)
        val sent = store.rows("msg_box = ${android.provider.Telephony.BaseMmsColumns.MESSAGE_BOX_OUTBOX}", emptyArray())
        // One message per person, a repeated number counted once, each to one person only.
        assertThat(sent).hasSize(2)
        assertThat(sent.map { store.loadOutgoing(it.id)!!.to }).containsExactly(listOf("+15550101"), listOf("+15550102"))
        assertThat(sent.map { it.threadId }.toSet()).containsExactly(77L)
        assertThat(sent.map { it.id }).contains(last)
        assertThat(sent.all { r -> store.loadOutgoing(r.id)!!.parts.any { it.contentType.startsWith("image/") } }).isTrue()
        // Each one was handed to the radio.
        assertThat(directory.listFiles()!!.count { it.extension == "pdu" && !it.name.startsWith("0-") }).isEqualTo(2)
    }

    @Test fun aGroupPictureWithOneAddressThatCannotBeMessagedSendsNothing(): Unit = runBlocking {
        assertThat(transport.sendToEach(listOf("+15550101", "Bank"), "look", byteArrayOf(1, 2, 3), 1, threadId = 77)).isNull()
        assertThat(MmsStore(ctx).rows("msg_box = ${android.provider.Telephony.BaseMmsColumns.MESSAGE_BOX_OUTBOX}", emptyArray())).isEmpty()
    }

    @Test fun aGroupMessageWithNothingInItSendsNothing(): Unit = runBlocking {
        assertThat(transport.sendToEach(listOf("+15550101", "+15550102"), " ", null, 1)).isNull()
        assertThat(transport.sendToEach(emptyList(), "hi", byteArrayOf(1), 1)).isNull()
    }

    @Test fun aVideoMessageIsStoredAndSentAsVideo() = runBlocking {
        val id = transport.send(listOf("+15550101"), "", null, 1, video = byteArrayOf(1, 2, 3))!!
        val request = MmsStore(ctx).loadOutgoing(id)!!
        assertThat(request.parts.single().contentType).isEqualTo("video/mp4")
        assertThat(request.parts.single().name).endsWith(".mp4")
        val pdu = String(PduComposer.compose(request), Charsets.ISO_8859_1)
        assertThat(pdu).contains("<video src=")
        assertThat(pdu).doesNotContain("<text src=")
    }

    @Test fun aVoiceMessageIsStoredAndSentAsAudio() = runBlocking {
        val id = transport.send(listOf("+15550101"), "", null, 1, voice = byteArrayOf(1, 2, 3))!!
        val request = MmsStore(ctx).loadOutgoing(id)!!
        assertThat(request.parts.single().contentType).isEqualTo("audio/mp4")
        assertThat(request.parts.single().name).endsWith(".m4a")
        val pdu = String(PduComposer.compose(request), Charsets.ISO_8859_1)
        assertThat(pdu).contains("<audio src=")
        assertThat(pdu).doesNotContain("<text src=")
    }

}
