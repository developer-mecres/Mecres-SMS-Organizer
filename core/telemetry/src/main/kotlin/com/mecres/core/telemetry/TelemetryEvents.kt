package com.mecres.core.telemetry

/** Allowed value set for a property; null means "any value from the enumerated list only". */
private val FILTERS = setOf("all", "personal", "transactions", "promotions", "otp", "starred", "services", "government", "groups", "scam")
private val BUCKETS = setOf("0", "1-99", "100-999", "1k-10k", "10k-50k", "50k+")

/**
 * Typed analytics catalogue (handoff 18). Every property value comes from a fixed list, so no event can carry
 * sender, number, amount, text, account, link or the category of a specific message.
 */
enum class TelemetryEvent(val wireName: String, val allowedProperties: Map<String, Set<String>> = emptyMap()) {
    APP_OPENED("app_opened"),
    DEFAULT_SMS_SET("default_sms_set"),
    DEFAULT_SMS_DECLINED("default_sms_declined"),
    FIRST_SCAN_DONE("first_scan_done", mapOf("message_count_bucket" to BUCKETS)),
    ONBOARDING_DONE("onboarding_done"),
    MESSAGE_SENT("message_sent", mapOf("kind" to setOf("sms", "mms", "sms_group", "mms_group"))),
    OTP_COPIED("otp_copied", mapOf("via" to setOf("overlay", "notification", "in_app"))),
    OTP_READ_ALOUD("otp_read_aloud"),
    FILTER_TAPPED("filter_tapped", mapOf("filter" to FILTERS)),
    SEARCH_USED("search_used"),
    SCAM_WARNING_SHOWN("scam_warning_shown"),
    SCAM_LINK_OPENED_ANYWAY("scam_link_opened_anyway"),
    REMINDER_MARKED_DONE("reminder_marked_done"),
    BUDGET_SET("budget_set"),
    BACKUP_ENABLED("backup_enabled"),
    HOUSEHOLD_LINKED("household_linked"),
    CLASSIFIER_UNSURE_ASKED("classifier_unsure_asked"),
    /** A text was scheduled. Never the time, text or people: only how the time was picked and for how many. */
    SCHEDULED_MESSAGE_CREATED("scheduled_message_created", mapOf("pick" to setOf("quick", "custom"), "people" to setOf("one", "several"), "exact" to setOf("yes", "no"))),
    SCHEDULED_MESSAGE_SENT("scheduled_message_sent", mapOf("timing" to setOf("on_time", "late", "early"))),
    SCHEDULED_MESSAGE_NOT_SENT("scheduled_message_not_sent", mapOf("reason" to setOf("no_service", "not_stored", "late_ask", "sim_missing"))),
}

data class BuiltEvent(val name: String, val properties: Map<String, String>)

object TelemetryEvents {
    /** Validates against the catalogue; throws on any unknown property or value. */
    fun build(event: TelemetryEvent, properties: Map<String, Any> = emptyMap()): BuiltEvent {
        val out = LinkedHashMap<String, String>()
        for ((k, v) in properties) {
            val allowed = event.allowedProperties[k] ?: throw IllegalArgumentException("${event.wireName} does not allow property '$k'")
            require(v is String && v in allowed) { "${event.wireName}.$k: value not in the allowed list" }
            out[k] = v
        }
        return BuiltEvent(event.wireName, out)
    }
}

object MessageCountBucket {
    fun of(count: Int): String = when {
        count <= 0 -> "0"
        count < 100 -> "1-99"
        count < 1_000 -> "100-999"
        count < 10_000 -> "1k-10k"
        count < 50_000 -> "10k-50k"
        else -> "50k+"
    }
}
