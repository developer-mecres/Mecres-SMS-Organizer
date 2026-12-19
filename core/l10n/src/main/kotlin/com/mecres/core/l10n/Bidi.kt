package com.mecres.core.l10n

/** Keeps OTPs, phone numbers, amounts, card endings and dates left to right inside RTL text (handoff S5). */
object Bidi {
    private const val LRI = '\u2066'
    private const val PDI = '\u2069'

    fun ltr(text: String): String = when {
        text.isEmpty() -> text
        text.first() == LRI && text.last() == PDI -> text
        else -> "$LRI$text$PDI"
    }
}
