package com.mecres.smsorganizer.schedule

import com.mecres.core.common.ErrorReport
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonArray

/**
 * The schedule as text, for the encrypted file. Reading never throws: a damaged file reads as empty and a damaged or
 * unknown entry (one written by a newer version) is skipped, both reported, so one bad entry cannot lose the rest.
 */
object ScheduleCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(items: List<ScheduledMessage>): String = JsonArray(items.map { json.encodeToJsonElement(it) }).toString()

    fun decode(text: String?): List<ScheduledMessage> {
        if (text.isNullOrBlank()) return emptyList()
        val array = try { json.parseToJsonElement(text).jsonArray } catch (e: Exception) {
            ErrorReport.report("ScheduleCodec.decode", e); return emptyList()
        }
        return array.mapNotNull { entry ->
            try { json.decodeFromJsonElement<ScheduledMessage>(entry) } catch (e: Exception) { ErrorReport.report("ScheduleCodec.entry", e); null }
        }.distinctBy { it.id }
    }
}
