package com.mecres.smsorganizer

import com.mecres.smsorganizer.model.Conversation

/**
 * Which note about picture messaging to show, or null. Only where it matters: a group, an attachment being written,
 * or one that failed. It says messages are not working with the carrier, not that the carrier lacks them.
 */
internal fun mmsNotice(notWorking: Boolean, group: Boolean, attaching: Boolean, conversation: Conversation? = null): String? = when {
    !notWorking -> null
    attaching -> "mms_not_working"
    group -> "mms_group_texts"
    conversation?.messages?.any { !it.incoming && it.attachments.isNotEmpty() && it.sendState == com.mecres.smsorganizer.model.SendState.FAILED } == true -> "mms_not_working"
    else -> null
}
