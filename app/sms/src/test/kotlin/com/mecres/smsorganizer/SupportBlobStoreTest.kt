package com.mecres.smsorganizer

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.core.common.ErrorReport
import com.mecres.core.ui.SupportBlobStore
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SupportBlobStoreTest {
    /** Seen in Sentry: every start without a support ticket was reported as an error. */
    @Test fun nothingSavedYetIsNotAnError() {
        val reported = mutableListOf<String>()
        val store = SupportBlobStore(ApplicationProvider.getApplicationContext())
        ErrorReport.setSink { reported.add(it.where) }
        try {
            assertThat(store.read()).isNull()
            assertThat(reported).isEmpty()
        } finally {
            ErrorReport.setSink {}
        }
    }
}
