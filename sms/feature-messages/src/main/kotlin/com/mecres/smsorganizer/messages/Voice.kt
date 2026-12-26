package com.mecres.smsorganizer.messages

import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.material3.Icon
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str

/** A recorded voice message that has not been sent yet. */
data class VoiceNote(val seconds: Int, val bytes: Long, val video: Boolean = false, val path: String? = null)

/** What the recorder and player are doing. [playing] is an attachment's part id, or [DRAFT] for the unsent note. */
data class VoiceState(
    val recordingSeconds: Int? = null,
    val draft: VoiceNote? = null,
    val playing: Long? = null,
    val progress: Float = 0f,
    val speed: String = "1.5x",
    /** Set while filming: how many seconds fit in one message. */
    val videoFits: Int? = null,
) {
    companion object { const val DRAFT = -1L }
}

/** The state plus everything the screen can ask for. [onStop] with false throws the recording away. */
class VoiceControls(
    val state: VoiceState,
    val onStart: () -> Unit = {},
    val onStop: (keep: Boolean) -> Unit = {},
    val onDiscard: () -> Unit = {},
    val onToggle: (Long) -> Unit = {},
    val onSpeed: () -> Unit = {},
    /** Null where video messages are not offered. */
    val video: VideoControls? = null,
)

/** [onPreview] hands over the on-screen square while filming; [onPlay] plays a video message into a surface. */
class VideoControls(
    val onStart: () -> Unit = {},
    val onPreview: (Surface?, side: Int) -> Unit = { _, _ -> },
    val onPlay: (id: Long, Surface) -> Unit = { _, _ -> },
)

fun clock(seconds: Int) = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/**
 * With video offered, a short tap switches between microphone and camera, as in WhatsApp.
 *
 * Hold to record and let go to keep ([onReleased] then runs). Slide left to throw it away, or up to lock recording
 * ([onLock]) and let go. A screen reader cannot hold, so its click starts and then stops instead.
 */
@Composable
internal fun MicButton(voice: VoiceControls, onLock: () -> Unit = {}, onReleased: () -> Unit = {}) {
    val current by rememberUpdatedState(voice)
    val lock by rememberUpdatedState(onLock)
    val released by rememberUpdatedState(onReleased)
    var filming by rememberSaveable { mutableStateOf(false) }
    val video = filming && voice.video != null
    val label = str(if (video) "video_record" else "voice_record")
    val switch = str(if (video) "video_to_voice" else "video_to_video")
    val recording = voice.state.recordingSeconds != null
    Box(
        Modifier.size(52.dp).background(MaterialTheme.colorScheme.primary, CircleShape)
            .testTag("record")
            .semantics {
                contentDescription = label
                role = Role.Button
                onClick {
                    val film = current.video?.takeIf { filming }
                    if (current.state.recordingSeconds != null) current.onStop(true) else if (film != null) film.onStart() else current.onStart()
                    true
                }
                if (voice.video != null && !recording) customActions = listOf(CustomAccessibilityAction(switch) { filming = !filming; true })
            }
            .pointerInput(Unit) {
                val slide = SLIDE.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    if (current.video != null) {
                        var lifted = false
                        val early = withTimeoutOrNull(TAP_MILLIS) { lifted = waitForUpOrCancellation() != null }
                        if (early != null) {
                            if (lifted) filming = !filming
                            return@awaitEachGesture
                        }
                    }
                    val film = current.video?.takeIf { filming }
                    if (film != null) film.onStart() else current.onStart()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
                        if (change == null) {
                            current.onStop(false)
                            break
                        }
                        val moved = change.position - down.position
                        val up = change.changedToUp()
                        change.consume()
                        if (moved.x < -slide) {
                            current.onStop(false)
                            break
                        }
                        if (moved.y < -slide) {
                            lock()
                            break
                        }
                        if (up) {
                            current.onStop(true)
                            released()
                            break
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { Icon(if (video) Icons.Filled.Videocam else Icons.Filled.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary) }
}

private val SLIDE = 80.dp
private const val TAP_MILLIS = 250L

/** Play or pause, how far it has got, and the speed (tap to change). */
@Composable
internal fun AudioRow(id: Long, voice: VoiceControls, modifier: Modifier = Modifier) {
    val playing = voice.state.playing == id
    val label = str(if (playing) "voice_pause" else "voice_play")
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { voice.onToggle(id) }, modifier = Modifier.testTag("play_$id").semantics { contentDescription = label }) {
            Text(if (playing) "\u23F8" else "\u25B6")
        }
        LinearProgressIndicator(progress = { if (playing) voice.state.progress else 0f }, Modifier.width(96.dp))
        TextButton(onClick = voice.onSpeed, modifier = Modifier.padding(start = 4.dp).testTag("speed_$id")) { Text(voice.state.speed) }
    }
}
