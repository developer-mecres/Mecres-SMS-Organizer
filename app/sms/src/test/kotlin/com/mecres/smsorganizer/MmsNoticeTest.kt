package com.mecres.smsorganizer

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Attachment
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.ConversationMessage
import com.mecres.smsorganizer.model.SendState
import org.junit.Test

class MmsNoticeTest {
    @Test fun aPlainTextToOnePersonShowsNothing() {
        assertThat(mmsNotice(notWorking = false, group = false, attaching = false)).isNull()
        assertThat(mmsNotice(notWorking = true, group = false, attaching = false)).isNull()
    }

    @Test fun attachingAPhotoVoiceOrVideoSaysPictureMessagesAreInBeta() {
        assertThat(mmsNotice(notWorking = false, group = false, attaching = true)).isEqualTo("mms_beta_note")
        // In a group the beta note matters more than the group note: the attachment is what may fail.
        assertThat(mmsNotice(notWorking = false, group = true, attaching = true)).isEqualTo("mms_beta_note")
    }

    @Test fun whenPictureMessagesHaveBeenFailingTheStrongerNoteWins() {
        assertThat(mmsNotice(notWorking = true, group = false, attaching = true)).isEqualTo("mms_not_working")
        assertThat(mmsNotice(notWorking = true, group = true, attaching = true)).isEqualTo("mms_not_working")
    }

    @Test fun aGroupAlwaysSaysEachPersonGetsTheirOwnText() {
        assertThat(mmsNotice(notWorking = false, group = true, attaching = false)).isEqualTo("group_sent_separately")
        assertThat(mmsNotice(notWorking = true, group = true, attaching = false)).isEqualTo("group_sent_separately")
    }

    @Test fun theOldCarrierGroupNoteIsNoLongerUsed() {
        for (notWorking in listOf(true, false)) for (group in listOf(true, false)) for (attaching in listOf(true, false))
            assertThat(mmsNotice(notWorking, group, attaching)).isNotEqualTo("mms_group_texts")
    }

    @Test fun aFailedPictureMessageInAConversationShowsTheCarrierNoteOnlyWhenItKeepsFailing() {
        val failed = ConversationMessage(1, "", 0, incoming = false, unread = false, isScam = false, sendState = SendState.FAILED,
            attachments = listOf(Attachment(9, "image/jpeg", "photo.jpg")))
        val conversation = Conversation(5, "+15550101", "Asha", listOf(failed))
        assertThat(mmsNotice(notWorking = true, group = false, attaching = false, conversation = conversation)).isEqualTo("mms_not_working")
        assertThat(mmsNotice(notWorking = false, group = false, attaching = false, conversation = conversation)).isNull()
        val sentText = failed.copy(attachments = emptyList())
        assertThat(mmsNotice(notWorking = true, group = false, attaching = false, conversation = conversation.copy(messages = listOf(sentText)))).isNull()
    }
}
