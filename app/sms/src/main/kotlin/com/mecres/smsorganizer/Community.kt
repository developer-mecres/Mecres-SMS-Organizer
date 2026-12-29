package com.mecres.smsorganizer

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.mecres.core.common.reporting
import com.mecres.core.telemetry.ConsentRegion
import com.mecres.smsorganizer.finance.SpendCategory
import com.mecres.smsorganizer.model.AppSettings
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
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
 * Spending categories shared between users. Only a shop or payee name, a seller id, the payment type and a category are
 * ever sent; the whole shared list is downloaded, so the server does not learn which shops this phone deals with.
 */
object Community {
    const val EVERY_MILLIS = 3_600_000L
    private const val BASE = "https://sms-categories.mecres.com"
    private const val MAX_DOWNLOAD = 3_000_000
    private const val WORK = "community_categories"

    /** Method, path and body to the response text, or null when it failed. Replaced in tests: nothing leaves a test. */
    @Volatile var http: (String, String, String?) -> String? = { method, path, body -> if (TelemetryInit.underTest) null else request(method, path, body) }

    private val shared = MutableStateFlow<Map<String, Long>?>(null)
    private val lock = Mutex()

    fun isOn(context: Context, settings: AppSettings): Boolean =
        settings.shareCategories ?: !ConsentRegion.requiresOptIn(TelemetryInit.gate(context).region)

    private fun file(context: Context) = File(context.noBackupFilesDir, "community.json")

    /** The shared list as last downloaded: payee name to category id. */
    fun categories(context: Context): StateFlow<Map<String, Long>?> {
        if (shared.value == null) shared.compareAndSet(null, reporting("Community.1") { parse(file(context).takeIf { it.exists() }?.readText()) }.getOrNull() ?: emptyMap())
        return shared
    }

    fun lastRefresh(context: Context): Long = file(context).lastModified()

    /** Downloads the list when an hour has passed, or now with [force]. False when it could not. */
    suspend fun refresh(context: Context, settings: AppSettings, force: Boolean = false): Boolean = lock.withLock {
        if (!isOn(context, settings)) return@withLock false
        if (!force && System.currentTimeMillis() - lastRefresh(context) < EVERY_MILLIS) return@withLock true
        withContext(Dispatchers.IO) {
            reporting("Community.2") {
                val text = withTimeoutOrNull(20_000) { http("GET", "/v1/categories", null) } ?: return@reporting false
                val map = parse(text) ?: return@reporting false
                val next = File(file(context).path + ".new")
                next.writeText(text)
                file(context).delete()
                check(next.renameTo(file(context))) { "not saved" }
                shared.value = map
                true
            }.getOrDefault(false)
        }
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

    /** The same rule as the server: nothing with five or more digits, which could be a phone or account number. */
    fun cleanName(value: String?): String? {
        val v = value?.lowercase()?.replace(Regex("\\s+"), " ")?.trim() ?: return null
        if (v.length !in 2..60 || v.count(Char::isDigit) >= 5 || "http" in v || "www." in v) return null
        return v
    }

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

    /** The request body, or null when there is nothing that may be shared. Transfers are between people, never sent. */
    fun vote(merchant: String?, sellerId: String?, rail: String, category: SpendCategory): String? {
        if (category !in SpendCategory.spendingCategories) return null // never income, transfers or ignored items
        val name = cleanName(merchant)
        val id = cleanName(sellerId)
        if (name == null && id == null) return null
        val vote = JSONObject().put("rail", rail).put("category", category.key)
        name?.let { vote.put("vendor", it) }
        id?.let { vote.put("sellerId", it) }
        return JSONObject().put("votes", JSONArray().put(vote)).toString()
    }

    suspend fun submit(context: Context, settings: AppSettings, merchant: String?, sellerId: String?, rail: String, category: SpendCategory) {
        if (!isOn(context, settings)) return
        val body = vote(merchant, sellerId, rail, category) ?: return
        withContext(Dispatchers.IO) { reporting("Community.3") { http("POST", "/v1/votes", body) } }
    }

    /** Keeps the hourly download running while sharing is on. */
    fun schedule(context: Context, settings: AppSettings) {
        reporting("Community.4") {
            val work = WorkManager.getInstance(context)
            if (!isOn(context, settings)) {
                work.cancelUniqueWork(WORK)
            } else {
                val request = PeriodicWorkRequestBuilder<CommunityWorker>(1, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
                work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }
    }

    private fun request(method: String, path: String, body: String?): String? {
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
            return connection.inputStream.use { input ->
                val bytes = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    bytes.write(buffer, 0, n)
                    if (bytes.size() > MAX_DOWNLOAD) return null
                }
                bytes.toString("UTF-8")
            }
        } finally {
            connection.disconnect()
        }
    }
}

class CommunityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        Community.refresh(applicationContext, SettingsStore(applicationContext).settings.value)
        return Result.success() // the next hour tries again
    }
}
