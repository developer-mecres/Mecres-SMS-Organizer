package com.mecres.smsorganizer

import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.common.reporting
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.core.content.FileProvider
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

data class PhotoPreview(val image: ImageBitmap, val bytes: Long)

/** Where the camera app writes a new picture; it gets access to this one file only, for that one shot. */
object CameraShot {
    fun file(context: Context) = File(context.cacheDir, "camera").apply { mkdirs() }.resolve("shot.jpg")
    fun uri(context: Context): Uri = FileProvider.getUriForFile(context, "${context.packageName}.mms", file(context))
}

/** A chosen photo, kept as our own copy so it survives rotation and process death. */
class PhotoDraft(private val context: Context, private val saved: SavedStateHandle) {
    private val path = saved.getStateFlow<String?>("photo", null)

    /** The photo and how many bytes of it will be sent. */
    val preview: Flow<PhotoPreview?> = path.map { p ->
        p?.let { MmsImages.shrink(context, Uri.fromFile(File(it)), MmsImages.maxMessageBytes(context, null) - 5 * 1024) }
            ?.let { jpeg -> BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)?.let { PhotoPreview(it.asImageBitmap(), jpeg.size.toLong()) } }
    }.flowOn(Dispatchers.IO)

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
        if (source == Uri.fromFile(CameraShot.file(context))) CameraShot.file(context).delete()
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
 * One person without an attachment gets a text; a photo, a voice message or a video makes a picture message (beta).
 * Several people always get one message each, never a group message (see [sendRoute]). Returns the stored row id
 * (negative for a picture message), null when nothing was stored.
 */
class MessageSender(private val context: Context, private val sms: SmsSender, private val mms: MmsTransport) {
    suspend fun send(to: List<String>, text: String, photo: File?, subId: Int?, threadId: Long? = null, voice: File? = null): Long? {
        if (to.isEmpty()) return null
        val route = sendRoute(to.distinct().size, attachment = photo != null || voice != null)
        if (route == SendRoute.TEXT) return sms.send(to.first(), text, subId)?.also { Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms")) }
        if (route == SendRoute.TEXT_TO_EACH)
            return sms.sendToEach(to, text, subId, threadId)?.also { Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to "sms_group")) }
        val image = photo?.let {
            val limit = MmsImages.maxMessageBytes(context, subId) - text.toByteArray().size - 5 * 1024
            withContext(Dispatchers.IO) { MmsImages.shrink(context, Uri.fromFile(it), limit) } ?: return null
        }
        val audio = voice?.let { note ->
            if (note.length() > MmsImages.maxMessageBytes(context, subId) - text.toByteArray().size - 5 * 1024) return null
            withContext(Dispatchers.IO) { reporting("SendSupport.2") { note.readBytes() }.getOrNull() } ?: return null
        }
        val film = voice?.extension == "mp4"
        val stored = if (route == SendRoute.PICTURE_TO_EACH) mms.sendToEach(to, text, image, subId, threadId, audio.takeUnless { film }, audio.takeIf { film })
            else mms.send(to, text, image, subId, threadId, audio.takeUnless { film }, audio.takeIf { film })
        return stored?.let { -it }?.also {
            photo?.delete(); voice?.delete()
            Analytics.track(TelemetryEvent.MESSAGE_SENT, mapOf("kind" to if (route == SendRoute.PICTURE_TO_EACH) "mms_group" else "mms"))
        }
    }
}
