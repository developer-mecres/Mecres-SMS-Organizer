package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Made-up tokens in the shape of the device-check texts. */
class MachineTextTest {
    @Test fun deviceCheckTextsAreMachineText() {
        assertThat(MachineText.matches("HDFCUPI XtXIxBiQngQT8td3AAAABBBBCCCC0%2FnEOv4aTr9")).isTrue()
        assertThat(MachineText.matches("SBIUPI WC%2FfAAAA%2BXVx1WOvGc8rg5!fe08320723ab8f0787")).isTrue()
        assertThat(MachineText.matches("JP7 835S2R!GX%!#5*4%*gJV**Hh*#J**PV*54$!&!*&$!!*")).isTrue()
    }

    @Test fun whatPeopleWriteIsNot() {
        assertThat(MachineText.matches("OK see you at 5 tomorrow, do not be late")).isFalse()
        assertThat(MachineText.matches("LINK https://example.com/abcdefgh12345678")).isFalse()
        assertThat(MachineText.matches("MAIL someone1234567890abcdef@example.com")).isFalse()
        assertThat(MachineText.matches("HAHAHAHAHAHAHAHAHAHAHAHAHAHAHA")).isFalse()
        assertThat(MachineText.matches("OMG hahahahahahahahahahahahahahaha")).isFalse()
        assertThat(MachineText.matches("")).isFalse()
    }
}
