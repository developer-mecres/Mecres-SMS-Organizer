package com.mecres.smsorganizer

import com.mecres.core.common.AtomicFiles
import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.community.AskLimiter
import com.mecres.smsorganizer.parse.community.CommunityConsent
import com.mecres.smsorganizer.parse.community.DailyWindow
import com.mecres.smsorganizer.parse.community.SyncInterval
import com.mecres.smsorganizer.parse.community.CommunityFormats
import com.mecres.smsorganizer.parse.community.CommunityJurisdiction
import com.mecres.smsorganizer.parse.community.CommunityPayloads
import com.mecres.smsorganizer.parse.community.CommunityState
import com.mecres.smsorganizer.parse.community.CommunityUploader
import com.mecres.smsorganizer.parse.community.ConsentLog
import com.mecres.smsorganizer.parse.community.ContributorId
import com.mecres.smsorganizer.parse.community.Jurisdiction
import com.mecres.smsorganizer.parse.community.MerchantVpa
import com.mecres.smsorganizer.parse.community.ShareKind
import com.mecres.smsorganizer.parse.community.ShareLog
import com.mecres.smsorganizer.parse.community.ShareStatus
import com.mecres.smsorganizer.telephony.CategoryTarget
import com.mecres.smsorganizer.telephony.MessageCategories
import com.mecres.smsorganizer.telephony.PrefsKeyValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * "Contribute to community": one switch for two kinds of correction (a payment's spending category, a message's
 * category) and for the daily download of what the community agreed on. Only contributors get the download
 * (Arif, 29 Dec 2026). Nothing from a message leaves the phone except its masked format ([CommunityPayloads]); every
 * payload is kept in the [ShareLog] and shown, exactly as sent, in "What I've shared".
 */
object Community {
    /** Where the phone's random time and the Worker's sync interval are kept. */
    private const val SYNC_PREFS = "community_daily"
    private const val SCHEDULED_HOURS = "scheduled_hours"
    /** Time to press Undo before a correction may go. Longer than the snackbar; the daily run is usually much later. */
    const val HOLD_MILLIS = 60_000L
    private const val BASE = "https://sms-categories.mecres.com"
    private const val MAX_DOWNLOAD = 3_000_000
    /**
     * The one periodic run: send what is queued, then download the community's updates (Arif, 29 Dec 2026), every
     * [SyncInterval] hours as the Worker sets it (Arif, 30 Dec 2026: 4 for now).
     */
    const val DAILY_WORK = "community_categories"
    /** The instant upload of earlier builds; only ever cancelled now. */
    const val UPLOAD_WORK = "community_upload"

    /** A GET's body and signature header. */
    class Fetched(val body: ByteArray, val signature: String?)

    /** Method, path and body to the response text, or null when it failed. Replaced in tests: nothing leaves a test. */
    @Volatile var http: (String, String, String?) -> String? = { method, path, body -> if (TelemetryInit.underTest) null else request(method, path, body)?.let { String(it.body) } }
    /** A signed list. Replaced in tests. */
    @Volatile var fetch: (String) -> Fetched? = { path -> if (TelemetryInit.underTest) null else request("GET", path, null) }
    /** A POST's status and answer, or null with no answer. Replaced in tests. */
    @Volatile var post: (String, String) -> com.mecres.smsorganizer.parse.community.Posted? = { path, body -> if (TelemetryInit.underTest) null else status(path, body) }
    /** The Worker's public key, built in. Replaced only by tests, which sign their own lists. */
    @Volatile internal var publicKey: () -> String = { BuildConfig.COMMUNITY_PUBLIC_KEY }

    private val shared = MutableStateFlow<Map<String, Long>?>(null)
    private val lock = Mutex()
    private val logs = ConcurrentHashMap<String, ShareLog>()

    fun jurisdiction(context: Context): Jurisdiction = CommunityJurisdiction.of(TelemetryInit.gate(context).region)

    fun isOn(context: Context, settings: AppSettings): Boolean = CommunityConsent.isOn(settings.shareCategories, jurisdiction(context))

    /** True when the user still has to be asked or told about community sharing (once per policy version). */
    fun needsNotice(context: Context): Boolean = consent(context).latest()?.policyVersion != CommunityConsent.POLICY_VERSION

    fun consent(context: Context) = ConsentLog(PrefsKeyValue(context, "community_consent"))
    fun contributor(context: Context) = ContributorId(PrefsKeyValue(context, "community_id"))
    /** How many community questions were asked today, and which: at most 3 a day, never one twice. */
    fun asks(context: Context) = AskLimiter(PrefsKeyValue(context, "community_asks")) { java.util.TimeZone.getDefault().getOffset(it).toLong() }
    /** One log per process, so its lock serialises every writer. */
    fun log(context: Context): ShareLog =
        logs.getOrPut("log") { ShareLog(File(context.applicationContext.noBackupFilesDir, "community/shared.jsonl")) }

    private fun file(context: Context) = File(context.noBackupFilesDir, "community.json")
    private fun formatsFile(context: Context) = File(context.noBackupFilesDir, "community_formats.json")
    private fun formatsSignature(context: Context) = File(context.noBackupFilesDir, "community_formats.sig")

    /** The shared list as last downloaded: payee name to category id. */
    fun categories(context: Context): StateFlow<Map<String, Long>?> {
        if (shared.value == null) shared.compareAndSet(null, reporting("Community.1") { parse(file(context).takeIf { it.exists() }?.readText()) }.getOrNull() ?: emptyMap())
        return shared
    }

    fun lastRefresh(context: Context): Long = file(context).lastModified()

    /** Puts the last verified formats list in use, when the user contributes. Blocking; call off the main thread. */
    fun loadFormats(context: Context, settings: AppSettings) {
        if (!isOn(context, settings)) { CommunityState.formats = CommunityFormats.EMPTY; return }
        reporting("Community.5") {
            val body = formatsFile(context).takeIf { it.exists() }?.readBytes() ?: return@reporting
            val list = CommunityFormats.verifyAndParse(body, formatsSignature(context).takeIf { it.exists() }?.readText(), publicKey())
            if (list != null) CommunityState.formats = CommunityFormats.newest(CommunityState.formats.takeIf { it.size > 0 }, list)
        }
    }

    /** How often this phone syncs, in hours: the Worker's last word, or [SyncInterval.DEFAULT_HOURS]. */
    fun syncHours(context: Context): Int = SyncInterval.hoursOf(PrefsKeyValue(context, SYNC_PREFS))

    /**
     * The time a download stays fresh: a little less than the interval, so a run that WorkManager starts a few minutes
     * early still downloads.
     */
    fun everyMillis(context: Context): Long = SyncInterval.periodMillis(syncHours(context)) * 9 / 10

    /** Downloads both lists when the interval has passed, or now with [force]. False when it could not. */
    suspend fun refresh(context: Context, settings: AppSettings, force: Boolean = false): Boolean = lock.withLock {
        if (!isOn(context, settings)) return@withLock false
        if (!force && System.currentTimeMillis() - lastRefresh(context) < everyMillis(context)) return@withLock true
        withContext(Dispatchers.IO) {
            val spends = reporting("Community.2") {
                val text = withTimeoutOrNull(20_000) { http("GET", "/v1/categories", null) } ?: return@reporting false
                val map = parse(text) ?: return@reporting false
                writeAtomically(file(context), text.toByteArray())
                shared.value = map
                true
            }.getOrDefault(false)
            reporting("Community.6") {
                val got = withTimeoutOrNull(20_000) { fetch("/v1/formats") } ?: return@reporting
                // Kept only when it verifies, and only when it is newer than what is in use (no replay of old lists).
                val list = CommunityFormats.verifyAndParse(got.body, got.signature, publicKey()) ?: return@reporting
                // The interval is followed even when the list itself is not newer: the owner may change only that.
                list.syncIntervalHours?.let { hours -> if (SyncInterval.remember(PrefsKeyValue(context, SYNC_PREFS), hours)) schedule(context, settings) }
                if (CommunityState.formats.size > 0 && list.version <= CommunityState.formats.version) return@reporting
                writeAtomically(formatsSignature(context), got.signature!!.toByteArray())
                writeAtomically(formatsFile(context), got.body)
                CommunityState.formats = list
                MessageCategories.changed()
            }
            spends
        }
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val next = File(target.path + ".new")
        next.writeBytes(bytes)
        // One step: the last verified list stays in place until the new one is complete.
        AtomicFiles.replace(next, target)
    }

    private fun parse(text: String?): Map<String, Long>? {
        val items = JSONObject(text ?: return null).getJSONArray("items")
        val byKey = SpendCategory.spendingCategories.associateBy { it.key }
        return buildMap {
            for (i in 0 until items.length()) {
                val row = items.getJSONArray(i)
                byKey[row.getString(2)]?.let { put(row.getString(0), it.id) }
            }
        }
    }

    /**
     * Exactly the server's rule (nothing with five or more digits, which could be a phone or account number, and no
     * links), so the name sent and the name the community list hashes are the same.
     */
    fun cleanName(value: String?): String? = CommunityPayloads.cleanVendorName(value)

    fun rail(body: String?, upiId: String?): String {
        fun says(word: String) = body != null && Regex("\\b$word\\b", RegexOption.IGNORE_CASE).containsMatchIn(body)
        return when {
            upiId != null || says("UPI") -> "UPI"
            says("IMPS") -> "IMPS"
            says("NEFT") -> "NEFT"
            says("card") -> "CARD"
            else -> "OTHER"
        }
    }

    /**
     * One spending vote exactly as it is sent, or null when nothing may be shared. Transfers are between people and
     * are never sent. A payment to a UPI id that is not clearly a business is person-to-person: nothing is sent, not
     * even the payee's name (Arif, 29 Dec 2026).
     */
    fun vote(merchant: String?, sellerId: String?, rail: String, category: SpendCategory): String? {
        if (category !in SpendCategory.spendingCategories) return null // never income, transfers or ignored items
        if (sellerId != null && !MerchantVpa.isLikelyMerchant(sellerId)) return null
        val name = cleanName(merchant)
        val id = cleanName(sellerId)
        if (name == null && id == null) return null
        return JSONObject().put("rail", rail).put("category", category.key).apply {
            name?.let { put("vendor", it) }
            id?.let { put("sellerId", it) }
        }.toString()
    }

    /** A spending vote waiting in the queue, so an Undo can take it back: its queue id and the names it newly marked. */
    data class QueuedVote(val id: String, val newlyMarked: List<String>)

    /** Queues the spending vote for the daily run; null when nothing is shared (see [vote]). */
    suspend fun submit(context: Context, settings: AppSettings, merchant: String?, sellerId: String?, rail: String, category: SpendCategory): QueuedVote? {
        if (!isOn(context, settings)) return null
        val payload = vote(merchant, sellerId, rail, category) ?: return null
        val key = JSONObject(payload).let { "s|${it.optString("vendor")}|${it.optString("sellerId")}|$rail" }
        val id = withContext(Dispatchers.IO) { reporting("Community.3") { log(context).enqueue(ShareKind.SPEND, key, payload, holdMillis = 0) }.getOrNull() } ?: return null
        val marked = JSONObject(payload).let { o -> markVendorShared(context, listOfNotNull(o.optString("vendor").ifEmpty { null }, o.optString("sellerId").ifEmpty { null })) }
        return QueuedVote(id, marked)
    }

    /**
     * Undo of a spending choice: its vote is taken back while it still waits, and the teal mark goes from names that
     * this vote alone marked. A vote already sent stays sent (the daily run took it); it can be deleted with
     * "Delete my shared data".
     */
    suspend fun cancelVote(context: Context, queued: QueuedVote) {
        withContext(Dispatchers.IO) {
            reporting("Community.11") {
                if (log(context).cancel(queued.id) && queued.newlyMarked.isNotEmpty()) {
                    vendors(context).edit().apply { queued.newlyMarked.forEach { remove(it) } }.apply()
                    vendorsChanged.value++
                }
            }
        }
    }

    private fun vendors(context: Context) = context.getSharedPreferences("community_shared_vendors", Context.MODE_PRIVATE)
    private val vendorsChanged = MutableStateFlow(0)

    /** The merchant names and ids this phone shared, for the teal handshake on payments. Updates when one is added. */
    fun sharedVendors(context: Context): kotlinx.coroutines.flow.Flow<Set<String>> =
        kotlinx.coroutines.flow.flow { vendorsChanged.collect { emit(vendors(context).all.keys.toSet()) } }

    /** Marks [keys] as shared by this phone and returns the ones that were not marked before. */
    private fun markVendorShared(context: Context, keys: List<String>): List<String> {
        if (keys.isEmpty()) return emptyList()
        val prefs = vendors(context)
        val fresh = keys.filterNot(prefs::contains)
        prefs.edit().apply { keys.forEach { putBoolean(it, true) } }.apply()
        vendorsChanged.value++
        return fresh
    }

    /**
     * Queues the report of a message moved from [from] to [to]; sent after [HOLD_MILLIS] unless undone. Returns the
     * entry's id (to cancel it on undo), or null when nothing is shared: sharing off, a person or contact, no change,
     * or a format that says too little.
     */
    suspend fun reportMessage(context: Context, settings: AppSettings, target: CategoryTarget, from: Category, to: Category): String? {
        if (!isOn(context, settings)) return null
        val report = CommunityPayloads.messageReport(
            target.sender, target.isContact, target.correction.body, from, to,
            country = TelemetryInit.gate(context).region, locale = Locale.getDefault().language, app = BuildConfig.VERSION_NAME,
        ) ?: return null
        val id = withContext(Dispatchers.IO) { reporting("Community.7") { log(context).enqueue(ShareKind.MESSAGE, report.dedupeKey, report.toJson(), HOLD_MILLIS) }.getOrNull() }
        // Not sent now: it goes with the daily run (Arif, 29 Dec 2026), and Undo can take it back until then.
        return id
    }

    /** The community list in use, read from the last verified download first when this process has not read it yet. */
    private fun formats(context: Context, settings: AppSettings): CommunityFormats {
        if (CommunityState.formats.version == 0L) loadFormats(context, settings)
        return CommunityState.formats
    }

    /** The community's question about [target]'s message, or null. Blocking; call off the main thread. */
    fun messageQuestion(context: Context, settings: AppSettings, target: CategoryTarget): com.mecres.smsorganizer.parse.community.CommunityQuestion? {
        if (!isOn(context, settings)) return null
        return formats(context, settings).questionFor(target.sender, target.isContact, target.correction.body)
    }

    /** The key of a message question in [asks]: one question per sender and format. */
    fun messageQuestionKey(target: CategoryTarget): String? =
        target.correction.templateHash?.let { hash -> CommunityPayloads.communitySender(target.sender, target.isContact)?.let { "f:$it:$hash" } }

    /**
     * The community's question about a shop, by its name or else its UPI id, with its key in [asks]; null when there is
     * none. Blocking; call off the main thread.
     */
    fun vendorQuestion(context: Context, settings: AppSettings, merchant: String?, upiId: String?, rail: String): Pair<String, com.mecres.smsorganizer.parse.community.CommunityQuestion>? {
        if (!isOn(context, settings)) return null
        val list = formats(context, settings)
        for (name in listOf(merchant, upiId)) {
            val key = CommunityPayloads.vendorKey(name, rail) ?: continue
            list.vendorQuestion(key)?.let { return "v:$key" to it }
        }
        return null
    }

    /** Takes back a report that has not gone yet (Undo). */
    suspend fun cancel(context: Context, id: String) {
        withContext(Dispatchers.IO) { reporting("Community.8") { log(context).cancel(id) } }
    }

    /**
     * The switch changed, or the community question was answered: the choice is recorded with its time, policy
     * version, region and law. Off stops everything at once: what waits is dropped and the community list is no
     * longer used. The caller saves the setting and calls [schedule].
     */
    fun onChoice(context: Context, allowed: Boolean, source: String) {
        reporting("Community.9") {
            consent(context).record(allowed, TelemetryInit.gate(context).region, source)
            if (!allowed) {
                log(context).dropPending()
                asks(context).clear()
                formatsFile(context).delete()
                formatsSignature(context).delete()
                CommunityState.formats = CommunityFormats.EMPTY
                MessageCategories.changed()
            }
        }
    }

    /**
     * "Delete my shared data": asks the server to delete everything this phone shared, then forgets the record here
     * and starts a new random code. False when the server could not be reached; nothing here is deleted then, so the
     * user can try again.
     */
    suspend fun deleteSharedData(context: Context): Boolean = withContext(Dispatchers.IO) {
        reporting("Community.10") {
            val id = contributor(context)
            val status = withTimeoutOrNull(20_000) { post("/v1/forget", CommunityUploader.secretBody(id.secret())) }?.status
            if (status != 200) return@reporting false
            log(context).clear()
            asks(context).clear()
            id.replace()
            // The new code starts the day afresh on the server too.
            PrefsKeyValue(context, "community_requests").let { kv -> kv.keys("").forEach { kv.put(it, null) } }
            TelemetryInit.newAnalyticsId()
            // Nothing is marked as shared any more; the user's own choices stay.
            vendors(context).edit().clear().apply()
            vendorsChanged.value++
            MessageCategories.store(context).clearShared()
            MessageCategories.changed()
            true
        }.getOrDefault(false)
    }

    /** "Export what I shared": the record on this phone, the consent history and, when reachable, the server's copy. */
    suspend fun export(context: Context): String = withContext(Dispatchers.IO) {
        val consent = JSONArray(consent(context).all().map { r ->
            JSONObject().put("allowed", r.allowed).put("at", r.at).put("version", r.policyVersion).put("region", r.region ?: JSONObject.NULL).put("law", r.law).put("source", r.source)
        })
        val server = if (TelemetryInit.underTest) null else reporting("Community.11") {
            withTimeoutOrNull(20_000) { request("POST", "/v1/mine", CommunityUploader.secretBody(contributor(context).secret()))?.let { JSONObject(String(it.body)) } }
        }.getOrNull()
        JSONObject()
            .put("shared", JSONArray(log(context).export()))
            .put("consent", consent)
            .put("server", server ?: JSONObject.NULL)
            .toString(2)
    }

    /**
     * Keeps the one daily run going while sharing is on, and stops all community work when it is off. The run is at a
     * time of day this phone picked at random (so phones spread over the day), needs a network and a battery that is
     * not low, and is kept as it is when the app opens again (KEEP), so opening the app never moves or adds a run.
     */
    fun schedule(context: Context, settings: AppSettings) {
        reporting("Community.4") {
            val work = WorkManager.getInstance(context)
            work.cancelUniqueWork(UPLOAD_WORK)
            if (!isOn(context, settings)) {
                work.cancelUniqueWork(DAILY_WORK)
            } else {
                val now = System.currentTimeMillis()
                val prefs = PrefsKeyValue(context, SYNC_PREFS)
                val offset = DailyWindow.offsetOf(prefs)
                val hours = SyncInterval.hoursOf(prefs)
                val period = SyncInterval.periodMillis(hours)
                // A new interval replaces the scheduled run; otherwise the one already scheduled is kept as it is.
                val changed = prefs.get(SCHEDULED_HOURS) != hours.toString()
                val request = PeriodicWorkRequestBuilder<CommunityWorker>(period, TimeUnit.MILLISECONDS)
                    .setInitialDelay(DailyWindow.nextRun(now, offset, period) - now, TimeUnit.MILLISECONDS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                    .build()
                work.enqueueUniquePeriodicWork(DAILY_WORK, if (changed) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request)
                prefs.put(SCHEDULED_HOURS, hours.toString())
            }
        }
    }

    internal fun upload(context: Context): CommunityUploader.Outcome {
        if (!isOn(context, SettingsStore(context).settings.value)) return CommunityUploader.Outcome.DONE
        return CommunityUploader(
            log(context), contributor(context), counter = PrefsKeyValue(context, "community_requests"),
            dailyRequests = { SyncInterval.dailyRequests(syncHours(context)) },
        ) { path, body -> post(path, body) }.run()
    }

    private fun status(path: String, body: String): com.mecres.smsorganizer.parse.community.Posted? {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            connection.doOutput = true
            connection.setRequestProperty("content-type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            // The answer says which items were refused; a few kilobytes at most, never more.
            val text = (if (code < 400) connection.inputStream else connection.errorStream)?.use { input ->
                val buf = ByteArray(ANSWER_MAX)
                var n = 0
                while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                String(buf, 0, n)
            }
            com.mecres.smsorganizer.parse.community.Posted(code, text)
        } catch (e: java.io.IOException) {
            null // offline or cut off: kept and tried again later, so not a crash to report
        } finally {
            connection.disconnect()
        }
    }

    private const val ANSWER_MAX = 8_192

    private fun request(method: String, path: String, body: String?): Fetched? {
        val connection = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.instanceFollowRedirects = false
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("content-type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            if (connection.responseCode !in 200..299) return null
            val bytes = connection.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    if (out.size() > MAX_DOWNLOAD) return null
                }
                out.toByteArray()
            }
            return Fetched(bytes, connection.getHeaderField("x-mecres-signature"))
        } finally {
            connection.disconnect()
        }
    }
}

/**
 * The one community run a day: sends what is queued, then downloads the community's updates. When the upload
 * cannot get through, the queue is kept and WorkManager tries again later the same day (backing off); the download
 * waits for that retry, so the run stays one visit to the server.
 */
class CommunityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = SettingsStore(applicationContext).settings.value
        // Nothing is sent before the community screen has been seen, even where sharing starts on.
        if (!Community.isOn(applicationContext, settings) || Community.needsNotice(applicationContext)) return@withContext Result.success()
        val outcome = reporting("Community.13") { Community.upload(applicationContext) }.getOrDefault(CommunityUploader.Outcome.RETRY)
        if (outcome == CommunityUploader.Outcome.RETRY) return@withContext Result.retry()
        Community.refresh(applicationContext, settings, force = true)
        Result.success()
    }
}
