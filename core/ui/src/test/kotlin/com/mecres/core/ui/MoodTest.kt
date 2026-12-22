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

    @Test fun `send needs some text`() {
        assertThat(Mood.canSend("  ")).isFalse()
        assertThat(Mood.canSend("hi")).isTrue()
    }
}
