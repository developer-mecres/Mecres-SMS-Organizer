package com.mecres.core.ui

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MoodTest {
    @Test fun `two moods only`() {
        assertThat(Mood.answer(0)).isEqualTo("Happy")
        assertThat(Mood.answer(1)).isEqualTo("Angry")
        assertThat(Mood.answer(2)).isNull()
        assertThat(Mood.answer(-1)).isNull()
    }

    @Test fun `send needs a mood or some text`() {
        assertThat(Mood.canSend(-1, "  ")).isFalse()
        assertThat(Mood.canSend(0, "")).isTrue()
        assertThat(Mood.canSend(-1, "hi")).isTrue()
    }
}
