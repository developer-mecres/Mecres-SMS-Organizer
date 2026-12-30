package com.mecres.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Text lookup by the key names of the supplied translation files (docs/decisions.md D-009). Library modules
 * cannot see the app's R class, so the app provides a lookup backed by its resources (all 120 languages);
 * tests and previews get the English fallback for the shared keys, and the key itself for anything else.
 */
fun interface StringLookup {
    fun get(key: String, vararg args: Any): String
}

/** English of the shared keys used by core/ui, copied from the supplied values/strings.xml. */
object EnglishFallback : StringLookup {
    private val en = mapOf(
        "common_allow" to "Allow", "common_done" to "Done", "common_contact_support" to "Contact support",
        "common_send_feedback" to "Send feedback", "common_version" to "Version %1\$s", "common_copyright" to "© %1\$s Mecres",
        "common_get_started" to "Get started", "common_privacy_policy" to "Privacy policy", "common_change_language" to "Change language",
        "common_ad_free_badge" to "Ad-free", "common_help_support" to "Help and support",
        "perm_needed" to "Needed", "perm_optional" to "Optional", "perm_finish" to "Finish",
        "perm_selfconf_yes" to "Yes, it's on", "perm_said_on" to "You said it's on",
    )

    override fun get(key: String, vararg args: Any): String = en[key]?.let { if (args.isEmpty()) it else String.format(it, *args) } ?: key
}

val LocalStrings = staticCompositionLocalOf<StringLookup> { EnglishFallback }

@Composable
fun str(key: String, vararg args: Any): String = LocalStrings.current.get(key, *args)
