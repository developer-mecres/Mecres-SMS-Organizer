package com.mecres.smsorganizer.parse.community

import com.mecres.core.common.reporting
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/**
 * Where a phone is, as far as community sharing goes: which law the notice follows and whether the user must say yes
 * before anything is shared ([askFirst]). See COMPLIANCE.md; a lawyer must confirm each row before release.
 */
data class Jurisdiction(val region: String?, val law: String, val askFirst: Boolean)

object CommunityJurisdiction {
    private val eea = setOf(
        "AT", "BE", "BG", "HR", "CY", "CZ", "DK", "EE", "FI", "FR", "DE", "GR", "HU", "IE", "IT", "LV", "LT", "LU",
        "MT", "NL", "PL", "PT", "RO", "SK", "SI", "ES", "SE", "IS", "LI", "NO",
    )

    /** Region to (law, ask first). Ask first where consent is the main legal basis or where it is the safe choice. */
    private val table: Map<String, Pair<String, Boolean>> = buildMap {
        eea.forEach { put(it, "GDPR" to true) }
        put("GB", "UK GDPR" to true)
        put("CH", "FADP" to true)
        put("KR", "PIPA" to true)          // separate explicit consent for collection and for transfer abroad
        put("TR", "KVKK" to true)          // explicit consent for transfer abroad
        put("CA", "PIPEDA / Quebec Law 25" to true) // Quebec wants the most private setting by default; provinces cannot be told apart offline
        put("AE", "UAE PDPL" to true)
        put("VN", "Decree 13/2023" to true)
        put("ID", "PDP Law" to true)
        put("CN", "PIPL" to true)
        put("IN", "DPDP Act 2023" to false) // Arif's decision (on by default); see COMPLIANCE.md, open for the lawyer
        put("BR", "LGPD" to false)
        put("US", "CCPA/CPRA and US state laws" to false)
        put("JP", "APPI" to false)
        put("SA", "Saudi PDPL" to false)
        put("ZA", "POPIA" to false)
    }

    fun of(region: String?): Jurisdiction {
        val r = region?.trim()?.uppercase()?.takeIf { it.length == 2 } ?: return Jurisdiction(null, "unknown", askFirst = true)
        val (law, ask) = table[r] ?: ("local law" to false)
        return Jurisdiction(r, law, ask)
    }
}

object CommunityConsent {
    /** Bump when what is shared, or the policy text about it, changes: everyone is then shown the notice again. */
    const val POLICY_VERSION = "2026-12-29"

    /** [choice] is the user's switch, null when they have not chosen. */
    fun isOn(choice: Boolean?, jurisdiction: Jurisdiction): Boolean = choice ?: !jurisdiction.askFirst
}

data class ConsentRecord(val allowed: Boolean, val at: Long, val policyVersion: String, val region: String?, val law: String, val source: String)

/** Every yes and no to community sharing, newest first, kept on the phone as proof of consent. Thread safe. */
class ConsentLog(private val kv: KeyValue) {
    private val lock = Any()

    fun record(allowed: Boolean, region: String?, source: String, at: Long = System.currentTimeMillis()): ConsentRecord = synchronized(lock) {
        val j = CommunityJurisdiction.of(region)
        val r = ConsentRecord(allowed, at, CommunityConsent.POLICY_VERSION, j.region, j.law, source)
        val list = (listOf(r) + all()).take(MAX)
        kv.put(KEY, JsonArray(list.map(::toJson)).toString())
        r
    }

    fun latest(): ConsentRecord? = all().firstOrNull()

    fun all(): List<ConsentRecord> = reporting("CommunityConsent.all") {
        Json.parseToJsonElement(kv.get(KEY) ?: return emptyList()).jsonArray.map { e ->
            val o = e.jsonObject
            ConsentRecord(
                o["allowed"]!!.jsonPrimitive.boolean, o["at"]!!.jsonPrimitive.long, o["version"]!!.jsonPrimitive.content,
                o["region"]?.jsonPrimitive?.content, o["law"]!!.jsonPrimitive.content, o["source"]!!.jsonPrimitive.content,
            )
        }
    }.getOrDefault(emptyList())

    private fun toJson(r: ConsentRecord) = JsonObject(
        buildMap {
            put("allowed", JsonPrimitive(r.allowed)); put("at", JsonPrimitive(r.at)); put("version", JsonPrimitive(r.policyVersion))
            r.region?.let { put("region", JsonPrimitive(it)) }; put("law", JsonPrimitive(r.law)); put("source", JsonPrimitive(r.source))
        },
    )

    companion object {
        const val MAX = 50
        private const val KEY = "consent"
    }
}

/**
 * A random secret made on this phone, so the user can later see and delete what it shared. Only [hash] goes with
 * uploads; the secret itself is sent only to ask the server for this phone's data or to delete it, so nobody who sees
 * an upload can do either. Nothing about the person or the device goes into it. [replace] after a delete starts afresh.
 */
class ContributorId(private val kv: KeyValue, private val random: SecureRandom = SecureRandom()) {
    private val lock = Any()

    fun secret(): String = synchronized(lock) {
        kv.get(KEY)?.takeIf { it.length == 43 } ?: ByteArray(32).also(random::nextBytes)
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }.also { kv.put(KEY, it) }
    }

    fun hash(): String = MessageDigest.getInstance("SHA-256").digest(secret().toByteArray()).joinToString("") { "%02x".format(it) }

    fun replace() = synchronized(lock) { kv.put(KEY, null) }

    private companion object { const val KEY = "contributor_secret" }
}
