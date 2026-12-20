package com.mecres.core.telemetry

enum class ConsentChoice { NOT_ASKED, ALLOWED, DENIED }

object ConsentRegion {
    /** EU 27 + EEA (Iceland, Liechtenstein, Norway) + UK. */
    private val optIn = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU",
        "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO", "GB",
    )

    /** SIM country first, else the locale's region (handoff S7). */
    fun resolve(simCountry: String?, localeRegion: String?): String? =
        simCountry?.takeIf { it.isNotBlank() }?.uppercase() ?: localeRegion?.takeIf { it.isNotBlank() }?.uppercase()

    /** Unknown region asks, to be safe. */
    fun requiresOptIn(region: String?): Boolean = region == null || region.uppercase() in optIn
}

/** Single decision point for Sentry + PostHog (handoff S9). */
data class TelemetryGate(val region: String?, val choice: ConsentChoice) {
    private val optInRegion = ConsentRegion.requiresOptIn(region)
    val canSend: Boolean = when (choice) {
        ConsentChoice.ALLOWED -> true
        ConsentChoice.DENIED -> false
        ConsentChoice.NOT_ASKED -> !optInRegion
    }
    val showOptInCard: Boolean = optInRegion && choice == ConsentChoice.NOT_ASKED
    val switchOn: Boolean get() = canSend
}
