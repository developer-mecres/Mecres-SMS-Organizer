package com.mecres.smsorganizer.household

import com.mecres.core.net.CaptivePortal
import com.mecres.core.net.ClockOffset
import com.mecres.core.net.FailureClassifier
import com.mecres.core.net.FailureKind
import com.mecres.core.net.NetResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.Base64

/**
 * [HouseholdApi] over HTTPS to the Cloudflare Worker. Every call runs on [io] (never the main thread), is bounded by
 * the client's timeouts, signs with the device key at the server-corrected time, and turns every network problem
 * into a [NetResult.Failed] instead of an exception.
 */
class HttpHouseholdApi(
    private val client: OkHttpClient,
    private val baseUrl: HttpUrl,
    private val deviceId: String,
    private val householdId: String,
    private val signer: RequestSigner,
    private val clock: ClockOffset,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : HouseholdApi {

    override suspend fun postItems(items: List<OutboxItem>): NetResult<Unit> {
        val body = buildJsonObject {
            put("items", buildJsonArray { items.forEach { add(buildJsonObject { put("id", it.clientId); put("blob", it.blobB64) }) } })
        }.toString()
        return call("POST", "/v1/household/$householdId/items", body) { }
    }

    override suspend fun getItems(after: Long): NetResult<List<RemoteItem>> =
        call("GET", "/v1/household/$householdId/items", null, query = "after=$after") { json ->
            (json["items"] as? JsonArray ?: throw IOException("no items")).map { e ->
                val o = e.jsonObject
                RemoteItem(o["seq"]!!.jsonPrimitive.longOrNull ?: throw IOException("bad seq"), o["blob"]!!.jsonPrimitive.contentOrNull ?: throw IOException("bad blob"))
            }
        }

    override suspend fun ack(seq: Long): NetResult<Unit> =
        call("POST", "/v1/household/$householdId/ack", buildJsonObject { put("seq", seq) }.toString()) { }

    private suspend fun <T> call(method: String, path: String, body: String?, query: String? = null, parse: (JsonObject) -> T): NetResult<T> =
        withContext(io) {
            val ts = clock.now()
            val raw = (body ?: "").toByteArray()
            val signedPath = if (query != null) "$path?$query" else path
            val sig = signer.sign(method, signedPath, ts, raw)
            val url = baseUrl.newBuilder().encodedPath(path).apply { if (query != null) encodedQuery(query) }.build()
            val req = Request.Builder().url(url)
                .header("x-device-id", deviceId)
                .header("x-timestamp", ts.toString())
                .header("x-signature", Base64.getEncoder().encodeToString(sig.signature))
                .method(method, if (method == "GET") null else raw.toRequestBody(JSON))
                .build()
            try {
                client.newCall(req).execute().use { res -> handle(res, parse) }
            } catch (e: IOException) {
                NetResult.Failed(FailureClassifier.of(e))
            }
        }

    private fun <T> handle(res: Response, parse: (JsonObject) -> T): NetResult<T> {
        if (!res.isSuccessful) {
            if (res.code == 401) return unauthorized(res)
            return NetResult.Failed(FailureClassifier.ofStatus(res.code), res.code, FailureClassifier.retryAfterMillis(res.header("Retry-After"), clock.now()))
        }
        if (CaptivePortal.looksLikePortal(res, expectJson = true)) return NetResult.Failed(FailureKind.CAPTIVE_PORTAL, res.code)
        val text = try { res.body?.string() ?: "" } catch (e: IOException) { return NetResult.Failed(FailureClassifier.of(e)) }
        val json = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: return NetResult.Failed(FailureKind.CAPTIVE_PORTAL, res.code) // a 200 that is not our JSON
        return try { NetResult.Ok(parse(json)) } catch (e: Exception) { NetResult.Failed(FailureKind.PROTOCOL, res.code) }
    }

    private fun unauthorized(res: Response): NetResult.Failed {
        val code = runCatching { Json.parseToJsonElement(res.body!!.string()).jsonObject["error"]?.jsonPrimitive?.contentOrNull }.getOrNull()
        return when (code) {
            // The phone's clock is off (was offline, or set by hand). Learn the server's time; the retry signs again.
            "stale" -> if (clock.learn(res.header("x-server-time")?.toLongOrNull())) NetResult.Failed(FailureKind.CLOCK_SKEW, 401)
                else NetResult.Failed(FailureKind.CLIENT_ERROR, 401)
            // Same signature seen before: our earlier attempt arrived but its answer was lost. Sign again and resend;
            // item ids make the resend harmless.
            "replay" -> NetResult.Failed(FailureKind.CONNECTION_LOST, 401)
            else -> NetResult.Failed(FailureKind.CLIENT_ERROR, 401) // unsigned / bad_signature: not fixed by retrying
        }
    }

    private companion object { val JSON = "application/json".toMediaType() }
}

