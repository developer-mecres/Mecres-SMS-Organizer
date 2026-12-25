package com.mecres.smsorganizer.model

/** The reactions offered on a long press. */
val REACTIONS = listOf("\uD83D\uDC4D", "\u2764\uFE0F", "\uD83D\uDE02", "\uD83D\uDE2E", "\uD83D\uDE22", "\uD83D\uDE4F")

/** One text message holds 70 characters once it has an emoji in it; a longer reaction would be billed twice. */
private const val ONE_TEXT = 70

/**
 * What is texted to say someone reacted: SMS has no reactions, so it is the emoji and the start of the message in
 * quotes, always short enough to be one message. No words, so it reads the same in any language.
 */
fun reactionText(emoji: String, message: String): String {
    val quoted = message.replace(Regex("\\s+"), " ").trim()
    val room = ONE_TEXT - emoji.length - 3 // a space and two quotes
    if (quoted.length <= room) return "$emoji \u201C$quoted\u201D"
    var end = room - 1
    if (quoted[end - 1].isHighSurrogate()) end-- // never half an emoji
    return "$emoji \u201C${quoted.substring(0, end)}\u2026\u201D"
}
