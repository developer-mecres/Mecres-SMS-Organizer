package com.mecres.smsorganizer

/**
 * How a message goes out. A message to several people always goes to each person on their own (owner decision,
 * 30 Dec 2026), never as one group MMS, because group MMS fails on many carriers. Anything with a photo, voice or
 * video is a picture message (MMS), which is in beta.
 */
internal enum class SendRoute { TEXT, TEXT_TO_EACH, PICTURE, PICTURE_TO_EACH }

/** [recipients] counts distinct people; [attachment] is a photo, voice or video draft. */
internal fun sendRoute(recipients: Int, attachment: Boolean): SendRoute = when {
    recipients > 1 && attachment -> SendRoute.PICTURE_TO_EACH
    recipients > 1 -> SendRoute.TEXT_TO_EACH
    attachment -> SendRoute.PICTURE
    else -> SendRoute.TEXT
}
