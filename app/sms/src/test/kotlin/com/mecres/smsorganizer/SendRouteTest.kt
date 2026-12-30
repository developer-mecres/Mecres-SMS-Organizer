package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SendRouteTest {
    @Test fun onePersonWithoutAnAttachmentGetsAText() {
        assertThat(sendRoute(recipients = 1, attachment = false)).isEqualTo(SendRoute.TEXT)
    }

    @Test fun onePersonWithAnAttachmentGetsAPictureMessage() {
        assertThat(sendRoute(recipients = 1, attachment = true)).isEqualTo(SendRoute.PICTURE)
    }

    @Test fun aGroupAlwaysGoesToEachPersonNeverAsOneGroupMessage() {
        assertThat(sendRoute(recipients = 2, attachment = false)).isEqualTo(SendRoute.TEXT_TO_EACH)
        assertThat(sendRoute(recipients = 30, attachment = false)).isEqualTo(SendRoute.TEXT_TO_EACH)
        assertThat(sendRoute(recipients = 2, attachment = true)).isEqualTo(SendRoute.PICTURE_TO_EACH)
    }

    @Test fun noRecipientsIsTreatedAsOneAndLeftToTheSenderToRefuse() {
        assertThat(sendRoute(recipients = 0, attachment = false)).isEqualTo(SendRoute.TEXT)
    }
}
