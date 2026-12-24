package com.mecres.smsorganizer

import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.common.reporting
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.SavedStateHandle
import com.mecres.smsorganizer.telephony.MmsImages
import com.mecres.smsorganizer.telephony.MmsTransport
import com.mecres.smsorganizer.telephony.SmsSender
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import com.mecres.smsorganizer.telephony.Sim
import com.mecres.smsorganizer.telephony.SimChoice
import com.mecres.smsorganizer.telephony.SimChooser
import com.mecres.smsorganizer.telephony.Sims
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Asks which SIM when there are two or more, then runs the send. */
class SimGate(private val context: Context, private val defaultSim: () -> Int? = { null }) {
    private val prompt = MutableStateFlow<List<Sim>?>(null)
    val pending: StateFlow<List<Sim>?> = prompt
    private var action: ((Int?) -> Unit)? = null

    fun run(send: (Int?) -> Unit) {
        val sims = Sims.active(context)
        when (val choice = SimChooser.choose(sims.map { it.subId }, defaultSim())) {
            SimChoice.SystemDefault -> send(null)
            is SimChoice.Use -> send(choice.subscriptionId)
            SimChoice.Ask -> { action = send; prompt.value = sims }
        }
    }

    fun pick(subId: Int) {
        val send = action
        dismiss()
        send?.invoke(subId)
    }

    fun dismiss() {
        action = null
        prompt.value = null
    }
}

/** Several people in one field, as typed or as a group conversation lists them. */
fun recipientsOf(to: String): List<String> = to.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }

/** A chosen photo, kept as our own copy so it survives rotation and process death. */
class PhotoDraft(private val context: Context, private val saved: SavedStateHandle) {
    private val path = saved.getStateFlow<String?>("photo", null)

    val preview: Flow<ImageBitmap?> = path.map { p -> p?.let { MmsImages.shrink(context, Uri.fromFile(File(it)), Int.MAX_VALUE) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() } }
        .flowOn(Dispatchers.IO)

    val file: File? get() = path.value?.let(::File)?.takeIf { it.exists() }

    suspend fun choose(source: Uri) {
        val copy = withContext(Dispatchers.IO) {
            reporting("SendSupport.1") {
                val target = File(context.cacheDir, "mms-draft").apply { mkdirs() }.resolve(UUID.randomUUID().toString())
                val input = context.contentResolver.openInputStream(source) ?: error("unreadable")
                input.use { i -> target.outputStream().use { o -> i.copyTo(o) } }
                target.path
            }.getOrNull()
        }
        saved["photo"] = copy
    }

    /** Forgets the draft; the file is deleted unless it is about to be sent. */
    fun clear(delete: Boolean = true) {
        if (delete) file?.delete()
        saved["photo"] = null
    }

    fun restore(file: File) { saved["photo"] = file.path }
}

/**
 * One person without a photo gets a text; a photo or several people make a picture message. Returns the stored row
 * id (negative for a picture message), null when nothing was stored.
 */
class MessageSender(private val context: Context, private val sms: SmsSender, private val mms: MmsTransport) {
    suspend fun send(to: List<String>, text: String, photo: File?, subId: Int?, threadId: Long? = null): Long? {
        if (photo == null && to.size == 1) return sms.send(to.single(), text, subId)?.also { Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms")) }
        val image = photo?.let {
            val limit = MmsImages.maxMessageBytes(context, subId) - text.toByteArray().size - 5 * 1024
            withContext(Dispatchers.IO) { MmsImages.shrink(context, Uri.fromFile(it), limit) } ?: return null
        }
        return mms.send(to, text, image, subId, threadId)?.let { -it }?.also { photo?.delete(); Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "mms")) }
    }
}
