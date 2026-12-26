package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class MmsNoticeTest {
    @Test fun shownOnlyWhenItMatters() {
        assertThat(mmsNotice(notWorking = false, group = true, attaching = true)).isNull()
        assertThat(mmsNotice(notWorking = true, group = false, attaching = false)).isNull()
        assertThat(mmsNotice(notWorking = true, group = true, attaching = false)).isEqualTo("mms_group_texts")
        assertThat(mmsNotice(notWorking = true, group = true, attaching = true)).isEqualTo("mms_not_working")
    }
}
