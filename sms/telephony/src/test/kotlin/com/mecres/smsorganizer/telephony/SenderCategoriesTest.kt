package com.mecres.smsorganizer.telephony

import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SenderCategoriesTest {
    private val choices = SenderCategories(ApplicationProvider.getApplicationContext())

    @Test fun aChoiceCoversEveryHeaderOfTheSenderAndCanBeRemoved() {
        choices.set("VM-HDFCBK", Category.PROMOTIONS)
        assertThat(choices.of("AD-HDFCBK")).isEqualTo(Category.PROMOTIONS)
        choices.set("AD-HDFCBK", null)
        assertThat(choices.of("VM-HDFCBK")).isNull()
    }

    @Test fun restoringNeverReplacesANewerChoiceAndIgnoresUnknownNames() {
        choices.set("VM-HDFCBK", Category.PERSONAL)
        choices.restore("HDFCBK", "PROMOTIONS")
        choices.restore("ICICIB", "NOT_A_CATEGORY")
        choices.restore("SBIBNK", "TRANSACTIONS")
        assertThat(choices.all()).containsExactly("HDFCBK", Category.PERSONAL, "SBIBNK", Category.TRANSACTIONS)
    }
}
