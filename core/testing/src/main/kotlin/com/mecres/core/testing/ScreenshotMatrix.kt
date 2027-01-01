package com.mecres.core.testing

import com.mecres.core.l10n.AppLanguages

data class DeviceSize(val widthDp: Int, val heightDp: Int)

data class ScreenshotConfig(val locale: String, val size: DeviceSize, val fontScale: Float, val dark: Boolean) {
    /** Robolectric qualifiers, e.g. "ar-w360dp-h800dp-night". */
    val qualifiers: String
        get() {
            val lang = when {
                locale.contains("-X") -> locale.replace("-", "-r") // en-rXA, ar-rXB pseudo-locales
                else -> AppLanguages.byTag(locale)?.resourceQualifier?.ifEmpty { "en" } ?: locale
            }
            return "$lang-w${size.widthDp}dp-h${size.heightDp}dp-${if (dark) "night" else "notnight"}"
        }

    fun fileName(screen: String) = "${screen}__${locale}__${size.widthDp}x${size.heightDp}__font${fontScale}__${if (dark) "dark" else "light"}.png"

    override fun toString() = "$locale ${size.widthDp}x${size.heightDp} font$fontScale ${if (dark) "dark" else "light"}"
}

/** Handoff S6.1: every screen and dialog, all app languages (120) + en-XA + ar-XB, phone and tablet, font 1.0 and 2.0, dark and light. */
object ScreenshotMatrix {
    val sizes = listOf(DeviceSize(360, 800), DeviceSize(412, 915), DeviceSize(840, 1280), DeviceSize(1280, 800))
    val fontScales = listOf(1.0f, 2.0f)

    private fun build(locales: List<String>) = locales.flatMap { l -> sizes.flatMap { s -> fontScales.flatMap { f -> listOf(true, false).map { d -> ScreenshotConfig(l, s, f, d) } } } }

    fun full(): List<ScreenshotConfig> = build(AppLanguages.all.map { it.tag } + AppLanguages.pseudoLocales)
    fun pullRequest(): List<ScreenshotConfig> = build(AppLanguages.prScreenshotLocales)

    /** -Dmecres.screenshots=full for nightly; anything else runs the PR subset. */
    fun forBuild(mode: String?): List<ScreenshotConfig> = if (mode == "full") full() else pullRequest()
}
