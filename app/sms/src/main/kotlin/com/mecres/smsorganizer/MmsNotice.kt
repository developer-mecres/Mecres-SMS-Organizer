package com.mecres.smsorganizer

import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.SendState

/**
 * Which note about picture messaging or group messages to show, or null. Only where it matters:
 * - a photo, voice or video being written: picture messages (MMS) are in beta and may not work with some carriers, or,
 *   when they have not been getting through on this phone, that they aren't working with this carrier;
 * - a group: each person gets the message on their own (group messages always go one by one);
 * - a picture message that failed, when picture messages aren't working with this carrier.
 * It says messages are not working with the carrier, not that the carrier lacks them.
 */
internal fun mmsNotice(notWorking: Boolean, group: Boolean, attaching: Boolean, conversation: Conversation? = null): String? = when {
    attaching && notWorking -> "mms_not_working"
    attaching -> "mms_beta_note"
    group -> "group_sent_separately"
    notWorking && conversation?.messages?.any { !it.incoming && it.attachments.isNotEmpty() && it.sendState == SendState.FAILED } == true -> "mms_not_working"
    else -> null
}
