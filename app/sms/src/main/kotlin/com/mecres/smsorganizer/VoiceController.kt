package com.mecres.smsorganizer

import android.content.ContentUris
import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import androidx.lifecycle.SavedStateHandle
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.messages.VoiceNote
import com.mecres.smsorganizer.messages.VoiceState
import com.mecres.smsorganizer.model.VoiceSpeed
import com.mecres.smsorganizer.telephony.MmsImages
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Records one voice or video message at a time and plays one at a time. The unsent note is kept in [saved], so it survives
 * rotation and process death. All entry points are synchronized: the recorder calls back on its own.
 */
class VoiceController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val saved: SavedStateHandle,
    private val settings: SettingsStore,
) {
    private val live = MutableStateFlow(VoiceState(draft = savedNote()))
    private val chosenSpeed = MutableStateFlow<VoiceSpeed?>(null)
    val state: Flow<VoiceState> = combine(live, chosenSpeed, settings.settings) { s, chosen, set -> s.copy(speed = (chosen ?: set.voiceSpeed).label) }

    private var recorder: MediaRecorder? = null
    private var target: File? = null
    private var startedAt = 0L
    private var ticking: Job? = null
    private var player: MediaPlayer? = null
    private var following: Job? = null
    private var camera: VideoNoteCamera? = null

    val file: File? get() = saved.get<String>(PATH)?.let(::File)?.takeIf { it.exists() }

    private fun savedNote(): VoiceNote? = file?.let { VoiceNote(saved.get<Int>(SECONDS) ?: 0, it.length(), it.extension == "mp4", it.path) }

    @Synchronized fun start() = record(video = false)

    /** A round video message. The caller has checked the camera and microphone permissions. */
    @Synchronized fun startVideo() = record(video = true)

    /** The square on screen that shows what is being filmed. */
    @Synchronized fun preview(surface: Surface?, side: Int) {
        camera?.preview(surface, side)
    }

    private fun record(video: Boolean) {
        if (recorder != null) return
        stopPlaying()
        val directory = File(context.cacheDir, "voice").apply { mkdirs() }
        directory.listFiles().orEmpty().filter { it != file }.forEach { it.delete() }
        val output = File(directory, "${UUID.randomUUID()}.${if (video) "mp4" else "m4a"}")
        @Suppress("DEPRECATION")
        val made = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
        // What one picture message may carry, less room for its headers.
        val room = (MmsImages.maxMessageBytes(context, null) - 8 * 1024).toLong()
        var filming: VideoNoteCamera? = null
        reporting("VoiceController.record") {
            made.setAudioSource(MediaRecorder.AudioSource.MIC)
            if (video) made.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            made.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            made.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            made.setAudioChannels(1)
            made.setAudioSamplingRate(if (video) 16_000 else 22_050)
            made.setAudioEncodingBitRate(if (video) VIDEO_AUDIO_BIT_RATE else BIT_RATE)
            if (video) {
                made.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
                made.setVideoSize(VideoNoteCamera.SIDE, VideoNoteCamera.SIDE)
                made.setVideoFrameRate(VideoNoteCamera.FRAMES_PER_SECOND)
                made.setVideoEncodingBitRate(VIDEO_BIT_RATE)
            }
            made.setMaxDuration(MAX_SECONDS * 1000)
            made.setMaxFileSize(room)
            output.createNewFile()
            made.setOutputFile(output.path)
            made.setOnInfoListener { _, _, _ -> stop(keep = true) } // the length or size limit was reached
            made.prepare()
            if (video) filming = VideoNoteCamera(context, made.surface, displayDegrees()) { scope.launch { stop(keep = false) } }
            made.start()
            filming?.start()
        }.onFailure {
            filming?.close()
            made.release()
            output.delete()
            return
        }
        recorder = made
        target = output
        camera = filming
        startedAt = SystemClock.elapsedRealtime()
        val fits = if (video) (room * 8 / (VIDEO_BIT_RATE + VIDEO_AUDIO_BIT_RATE)).toInt().coerceIn(1, MAX_SECONDS) else null
        live.update { it.copy(recordingSeconds = 0, videoFits = fits) }
        ticking = scope.launch {
            while (true) {
                delay(500)
                live.update { s -> if (s.recordingSeconds == null) s else s.copy(recordingSeconds = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()) }
            }
        }
    }

    /** Ends the recording. A tap too short to say anything is thrown away, like [keep] = false. */
    @Synchronized fun stop(keep: Boolean) {
        val running = recorder ?: return
        val output = target ?: return
        recorder = null
        ticking?.cancel()
        camera?.close() // before the recorder stops, so nothing draws into a closed encoder
        camera = null
        val millis = SystemClock.elapsedRealtime() - startedAt
        val long = millis >= MIN_MILLIS
        // stop() throws when nothing was captured, which is expected for a tap.
        val written = if (keep && long) reporting("VoiceController.stop") { running.stop() }.isSuccess else false
        running.release()
        if (written) {
            saved[PATH] = output.path
            saved[SECONDS] = (millis / 1000).toInt().coerceAtLeast(1)
        } else {
            output.delete()
        }
        live.update { it.copy(recordingSeconds = null, videoFits = null, draft = savedNote()) }
    }

    /** Forgets the unsent note; the file is deleted unless it is about to be sent. */
    @Synchronized fun clear(delete: Boolean = true) {
        if (live.value.playing == VoiceState.DRAFT) stopPlaying()
        if (delete) file?.delete()
        saved[PATH] = null
        live.update { it.copy(draft = null) }
    }

    /** Sending failed: the note comes back. */
    @Synchronized fun restore(note: File, seconds: Int) {
        saved[PATH] = note.path
        saved[SECONDS] = seconds
        live.update { it.copy(draft = savedNote()) }
    }

    val seconds: Int get() = saved.get<Int>(SECONDS) ?: 0

    /** [surface] is where a video message is shown; null for sound only. */
    @Synchronized fun toggle(id: Long, surface: Surface? = null) {
        val current = player
        if (current != null && live.value.playing == id) {
            stopPlaying()
            return
        }
        stopPlaying()
        val source = if (id == VoiceState.DRAFT) file?.let(Uri::fromFile) else ContentUris.withAppendedId(Uri.parse("content://mms/part"), id)
        if (source == null || recorder != null) return
        val made = MediaPlayer()
        reporting("VoiceController.play") {
            made.setDataSource(context, source)
            if (surface != null) made.setSurface(surface)
            made.setOnPreparedListener { ready -> synchronized(this) { if (player === ready) play(ready) } }
            made.setOnCompletionListener { done -> synchronized(this) { if (player === done) stopPlaying() } }
            // A damaged or unsupported recording must not leave the button stuck on "playing".
            made.setOnErrorListener { failed, _, _ -> synchronized(this) { if (player === failed) stopPlaying() }; true }
            player = made
            live.update { it.copy(playing = id, progress = 0f) }
            made.prepareAsync()
        }.onFailure { stopPlaying() }
    }

    private fun displayDegrees(): Int = reporting("VoiceController.rotation") {
        @Suppress("DEPRECATION")
        context.getSystemService(WindowManager::class.java).defaultDisplay.rotation * 90
    }.getOrDefault(0)

    private fun speed() = (chosenSpeed.value ?: settings.settings.value.voiceSpeed)

    private fun play(ready: MediaPlayer) {
        reporting("VoiceController.speed") { ready.playbackParams = ready.playbackParams.setSpeed(speed().factor) }
        ready.start()
        following = scope.launch {
            while (true) {
                delay(200)
                synchronized(this@VoiceController) {
                    if (player === ready && ready.duration > 0) live.update { it.copy(progress = ready.currentPosition.toFloat() / ready.duration) }
                }
            }
        }
    }

    /** 1x, 1.5x, 2x and round again, until the app is closed; Settings holds the lasting choice. */
    @Synchronized fun cycleSpeed() {
        chosenSpeed.value = VoiceSpeed.entries[(speed().ordinal + 1) % VoiceSpeed.entries.size]
        // Setting the speed of a player that is not playing would start it.
        player?.takeIf { following != null && it.isPlaying }?.let { p ->
            reporting("VoiceController.speed") { p.playbackParams = p.playbackParams.setSpeed(speed().factor) }
        }
    }

    private fun stopPlaying() {
        following?.cancel()
        following = null
        player?.release()
        player = null
        live.update { it.copy(playing = null, progress = 0f) }
    }

    /** Leaving the conversation or the app: stop listening and stop playing. */
    @Synchronized fun release() {
        stop(keep = true)
        stopPlaying()
    }

    private companion object {
        const val PATH = "voice"
        const val SECONDS = "voice_seconds"
        const val BIT_RATE = 24_000
        // As low as stays recognisable: a 300 KB message then holds about half a minute.
        const val VIDEO_BIT_RATE = 64_000
        const val VIDEO_AUDIO_BIT_RATE = 16_000
        const val MAX_SECONDS = 60
        const val MIN_MILLIS = 700L
    }
}
