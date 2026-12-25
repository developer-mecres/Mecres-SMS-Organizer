package com.mecres.smsorganizer.messages

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mecres.core.common.reporting
import com.mecres.core.ui.str
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val CIRCLE = 200.dp

/** Above the composer while the mic button is held: what the camera sees, and how long fits. */
@Composable
internal fun VideoRecording(voice: VoiceControls, fitSeconds: Int) {
    val video by rememberUpdatedState(voice.video ?: return)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        AndroidView(
            factory = { context ->
                TextureView(context).apply {
                    surfaceTextureListener = object : Surfaces() {
                        private var surface: Surface? = null
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            surface = Surface(texture).also { video.onPreview(it, minOf(width, height)) }
                        }
                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            video.onPreview(null, 0)
                            surface?.release()
                            surface = null
                            return true
                        }
                    }
                }
            },
            modifier = Modifier.size(CIRCLE).clip(CircleShape).testTag("video_preview"),
        )
        Text(str("video_fits", fitSeconds), Modifier.testTag("video_fits"), style = MaterialTheme.typography.labelMedium)
    }
}

/** The unsent video message, above its size, speed and delete controls. */
@Composable
internal fun VideoDraftPreview(note: VoiceNote, voice: VoiceControls) {
    val path = note.path ?: return
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        VideoCircle(VoiceState.DRAFT, Uri.fromFile(File(path)), voice)
    }
}

/** A video message in a bubble. From a stranger it is not even decoded until tapped. */
@Composable
internal fun VideoMessage(partId: Long, hidden: Boolean, voice: VoiceControls, onLongPress: () -> Unit = {}) {
    var shown by rememberSaveable(partId) { mutableStateOf(!hidden) }
    if (!shown) {
        TextButton(onClick = { shown = true }, modifier = Modifier.testTag("show_video_$partId")) { Text(str("video_show")) }
        return
    }
    VideoCircle(partId, ContentUris.withAppendedId(Uri.parse("content://mms/part"), partId), voice, onLongPress)
}

/** Round player: tap to play or pause, with the speed below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoCircle(id: Long, source: Uri, voice: VoiceControls, onLongPress: () -> Unit = {}) {
    val video = voice.video ?: return
    val context = LocalContext.current
    val current by rememberUpdatedState(voice)
    var surface by remember(id) { mutableStateOf<Surface?>(null) }
    val frame by produceState<Bitmap?>(null, source) { value = firstFrame(context, source) }
    val playing = voice.state.playing == id
    val label = str(if (playing) "voice_pause" else "video_play")
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(CIRCLE).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant)
                .combinedClickable(role = Role.Button, onLongClick = onLongPress) {
                    if (playing) voice.onToggle(id) else surface?.let { video.onPlay(id, it) }
                }
                .testTag("video_$id").semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                factory = { made ->
                    TextureView(made).apply {
                        surfaceTextureListener = object : Surfaces() {
                            override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                                surface = Surface(texture)
                            }
                            override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                                // Scrolled away while playing: stop, or the sound would carry on unseen.
                                if (current.state.playing == id) current.onToggle(id)
                                surface?.release()
                                surface = null
                                return true
                            }
                        }
                    }
                },
                update = { view -> frame?.let { view.fill(it.width, it.height) } },
                modifier = Modifier.fillMaxSize(),
            )
            if (!playing) {
                frame?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                Text("\u25B6", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        TextButton(onClick = voice.onSpeed, modifier = Modifier.padding(top = 2.dp).testTag("speed_$id")) { Text(voice.state.speed) }
    }
}

/** Crops a video that is not square instead of squashing it. */
private fun TextureView.fill(videoWidth: Int, videoHeight: Int) {
    if (videoWidth <= 0 || videoHeight <= 0) return
    post {
        val x = maxOf(1f, videoWidth.toFloat() / videoHeight)
        val y = maxOf(1f, videoHeight.toFloat() / videoWidth)
        setTransform(Matrix().apply { setScale(x, y, width / 2f, height / 2f) })
    }
}

private suspend fun firstFrame(context: Context, source: Uri): Bitmap? = withContext(Dispatchers.IO) {
    val reader = MediaMetadataRetriever()
    try {
        // A damaged video just has no picture.
        reporting("Video.frame") {
            reader.setDataSource(context, source)
            reader.getFrameAtTime(0)
        }.getOrNull()
    } finally {
        reporting("Video.release") { reader.release() }
    }
}

private abstract class Surfaces : TextureView.SurfaceTextureListener {
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
}
