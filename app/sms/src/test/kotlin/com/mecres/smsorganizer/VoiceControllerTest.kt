package com.mecres.smsorganizer

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.VoiceSpeed
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
class VoiceControllerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val job = Job()
    private val saved = SavedStateHandle()
    private val settings = SettingsStore(context)
    private val voice = VoiceController(context, CoroutineScope(job + Dispatchers.Unconfined), saved, settings)

    @After fun tearDown() {
        voice.release()
        job.cancel()
    }

    private fun record(seconds: Long, keep: Boolean = true) {
        voice.start()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(seconds))
        voice.stop(keep)
    }

    @Test fun aRecordingBecomesAnUnsentNoteThatCanBeSentOrThrownAway() = runBlocking {
        record(3)
        assertThat(voice.state.first().draft?.seconds).isEqualTo(3)
        assertThat(voice.file).isNotNull()
        val file = voice.file!!
        voice.clear()
        assertThat(voice.state.first().draft).isNull()
        assertThat(file.exists()).isFalse()
    }

    @Test fun aTapOrASlideAwayKeepsNothing() = runBlocking {
        voice.start()
        voice.stop(keep = true)
        record(5, keep = false)
        assertThat(voice.file).isNull()
        assertThat(voice.state.first().recordingSeconds).isNull()
        assertThat(context.cacheDir.resolve("voice").listFiles().orEmpty()).isEmpty()
    }

    @Test fun speedStartsAtOneAndAHalfAndTheButtonGoesRound() = runBlocking {
        assertThat(voice.state.first().speed).isEqualTo("1.5x")
        voice.cycleSpeed()
        assertThat(voice.state.first().speed).isEqualTo("2x")
        voice.cycleSpeed()
        assertThat(voice.state.first().speed).isEqualTo("1x")
    }

    @Test fun theSpeedChosenInSettingsIsKept() = runBlocking {
        settings.save(settings.settings.value.copy(voiceSpeed = VoiceSpeed.DOUBLE))
        assertThat(SettingsStore(context).settings.value.voiceSpeed).isEqualTo(VoiceSpeed.DOUBLE)
        assertThat(voice.state.first().speed).isEqualTo("2x")
    }
}
