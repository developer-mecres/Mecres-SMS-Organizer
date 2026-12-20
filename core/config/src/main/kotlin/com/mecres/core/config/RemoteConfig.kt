package com.mecres.core.config

import com.google.crypto.tink.subtle.Ed25519Verify
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.util.Base64

enum class ConfigResult { Accepted, BadSignature, Malformed, UnsupportedSchema, ForbiddenContent, Stale }

data class RemoteConfig(
    val minSupportedVersionCode: Long?,
    val flags: Map<String, Boolean>,
    val killSwitches: Map<String, Boolean>,
    val raw: JsonObject,
    /** Increases with every published config; an older one is a replay or rollback and is refused. */
    val serial: Long? = null,
)

/**
 * Signed remote config (handoff S10). Body + detached Ed25519 signature; the public key is compiled into the app.
 * Anything unsigned, invalid, of another schema or carrying parsing rules is ignored and the last good copy stays.
 */
class RemoteConfigStore(publicKey: ByteArray, initial: RemoteConfig? = null) {
    private val verifier = Ed25519Verify(publicKey)

    @Volatile var current: RemoteConfig? = initial
        private set

    @Synchronized
    fun offer(body: String, signatureB64: String?): ConfigResult {
        val sig = signatureB64?.let { runCatching { Base64.getDecoder().decode(it.trim()) }.getOrNull() } ?: return ConfigResult.BadSignature
        if (runCatching { verifier.verify(sig, body.toByteArray(Charsets.UTF_8)) }.isFailure) return ConfigResult.BadSignature
        val json = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return ConfigResult.Malformed
        if (json["schema"]?.jsonPrimitive?.intOrNull != SCHEMA) return ConfigResult.UnsupportedSchema
        if (json.keys.any { it in FORBIDDEN_KEYS }) return ConfigResult.ForbiddenContent
        val serial = json["serial"]?.let { runCatching { it.jsonPrimitive.longOrNull }.getOrNull() }
        val known = current?.serial
        if (known != null && (serial == null || serial < known)) return ConfigResult.Stale
        current = RemoteConfig(
            minSupportedVersionCode = json["min_supported_version_code"]?.jsonPrimitive?.longOrNull,
            flags = json.boolMap("flags"),
            killSwitches = json.boolMap("kill_switches"),
            raw = json,
            serial = serial,
        )
        return ConfigResult.Accepted
    }

    fun isKilled(feature: String): Boolean = current?.killSwitches?.get(feature) == true
    fun flag(name: String, default: Boolean = false): Boolean = current?.flags?.get(name) ?: default
    fun mustUpdate(currentVersionCode: Long): Boolean = current?.minSupportedVersionCode?.let { currentVersionCode < it } ?: false

    private fun JsonObject.boolMap(key: String): Map<String, Boolean> =
        (this[key] as? JsonObject)?.mapNotNull { (k, v) -> runCatching { v.jsonPrimitive.booleanOrNull }.getOrNull()?.let { k to it } }?.toMap().orEmpty()

    companion object {
        const val SCHEMA = 1
        const val REFRESH_MILLIS = 24 * 3_600_000L
        /** Parsing rules ship only inside the app (handoff 8.4, 22). */
        val FORBIDDEN_KEYS = setOf("rules", "rule_packs", "parsing_rules", "templates", "regex", "code", "script")

        fun isRefreshDue(lastFetchMillis: Long?, nowMillis: Long): Boolean =
            lastFetchMillis == null || nowMillis - lastFetchMillis >= REFRESH_MILLIS
    }
}
