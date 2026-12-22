package com.mecres.smsorganizer.backup

import com.mecres.core.net.CaptivePortal
import com.mecres.core.net.FailureClassifier
import com.mecres.core.net.FailureKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * The encrypted archive is written to a local file in full before any upload starts, so an interrupted upload resumes
 * from the very same bytes (re-exporting would give a different file). Writing goes to `.part` and is renamed only
 * when complete; a `.part` left by a killed export is deleted on the next run. Offline review O-07, O-12.
 */
class BackupStaging(private val dir: File) {
    fun partFile(name: String) = File(dir, "$name.part")
    fun readyFile(name: String) = File(dir, "$name.mbk")

    /** Writes with [write], then fsyncs and renames. If [write] throws, nothing ready is left behind. */
    fun stage(name: String, write: (OutputStream) -> Unit): File {
        dir.mkdirs()
        val part = partFile(name)
        try {
            FileOutputStream(part).use { out -> write(out); out.flush(); out.fd.sync() }
        } catch (e: Throwable) { part.delete(); throw e }
        val ready = readyFile(name)
        ready.delete()
        check(part.renameTo(ready)) { "could not finish the backup file" }
        return ready
    }

    /** Leftovers of a killed export. Ready files are kept: their upload may be resumable. */
    fun cleanUpParts(): Int = dir.listFiles { f -> f.name.endsWith(".part") }?.count { it.delete() } ?: 0

    /** Ready files other than [keep] (an older, already uploaded or abandoned backup). */
    fun deleteReadyExcept(keep: File?): Int = dir.listFiles { f -> f.name.endsWith(".mbk") && f != keep }?.count { it.delete() } ?: 0
}

/** Persisted so an upload resumes after the app is killed or the phone restarts. Never holds the access token. */
@Serializable
data class UploadSession(val sessionUri: String, val localPath: String, val totalBytes: Long, val sha256: String, val startedAtMillis: Long)

interface UploadSessionStore { fun load(): UploadSession?; fun save(s: UploadSession); fun clear() }

class FileUploadSessionStore(private val file: File) : UploadSessionStore {
    @Synchronized override fun load(): UploadSession? =
        runCatching { if (file.exists()) Json.decodeFromString(UploadSession.serializer(), file.readText()) else null }.getOrNull()

    @Synchronized override fun save(s: UploadSession) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(tmp).use { it.write(Json.encodeToString(UploadSession.serializer(), s).toByteArray()); it.fd.sync() }
        if (!tmp.renameTo(file)) { file.delete(); check(tmp.renameTo(file)) }
    }

    @Synchronized override fun clear() { file.delete() }
}

/** Google Identity Services access token for drive.appdata. [forceRefresh] after a 401. Null = user must sign in. */
fun interface AccessTokenProvider { suspend fun token(forceRefresh: Boolean): String? }

sealed interface UploadOutcome {
    data class Done(val fileId: String) : UploadOutcome
    /** Try later (WorkManager backoff). The session is kept, so the next run continues where this one stopped. */
    data class Retry(val kind: FailureKind) : UploadOutcome
    /** Needs the user (signed out, Drive full, permission removed). */
    data class Stopped(val reason: String, val httpStatus: Int? = null) : UploadOutcome
}

/**
 * Google Drive resumable upload (https://developers.google.com/drive/api/guides/manage-uploads#resumable), into the
 * hidden app folder. Survives: no network, a connection lost in the middle of a chunk, the app killed, the phone
 * restarted, an expired access token and an expired upload session. The finished file is checked against our MD5
 * before the backup counts as done. Offline review O-07.
 */
class DriveResumableUploader(
    private val client: OkHttpClient,
    private val tokens: AccessTokenProvider,
    private val sessions: UploadSessionStore,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val chunkSize: Int = DEFAULT_CHUNK,
    private val uploadUrl: HttpUrl = "https://www.googleapis.com/upload/drive/v3/files".toHttpUrl(),
) {
    init { require(chunkSize > 0 && chunkSize % CHUNK_UNIT == 0) { "Drive needs chunks in multiples of 256 KiB" } }

    suspend fun upload(file: File, name: String): UploadOutcome = withContext(io) {
        if (!file.isFile) return@withContext UploadOutcome.Stopped("backup file missing")
        val total = file.length()
        if (total == 0L) return@withContext UploadOutcome.Stopped("backup file empty")
        val sha = digest(file, "SHA-256")
        val token = tokens.token(false) ?: return@withContext UploadOutcome.Stopped("signed out")
        try {
            Attempt(file, name, total, sha, token).run()
        } catch (e: IOException) {
            UploadOutcome.Retry(FailureClassifier.of(e))
        }
    }

    private inner class Attempt(val file: File, val name: String, val total: Long, val sha: String, var token: String) {
        fun auth(b: Request.Builder) = b.header("Authorization", "Bearer $token")

        suspend fun run(restarted: Boolean = false): UploadOutcome {
            var session = sessions.load()?.takeIf { it.localPath == file.absolutePath && it.totalBytes == total && it.sha256 == sha && now() - it.startedAtMillis < SESSION_MAX_AGE_MS }
            if (session == null) {
                sessions.clear()
                session = when (val s = start()) { is Started -> s.session; is Ended2 -> return s.outcome }
            }
            var offset = when (val q = query(session)) {
                is Offset -> q.value
                is Ended -> return q.outcome
                is Expired -> { sessions.clear(); return if (restarted) UploadOutcome.Retry(FailureKind.SERVER_BUSY) else run(restarted = true) }
            }
            RandomAccessFile(file, "r").use { raf ->
                val buf = ByteArray(chunkSize)
                while (true) {
                    // Drive never claims more than we sent; if it does, start this file over rather than guess.
                    if (offset !in 0 until total) { sessions.clear(); return UploadOutcome.Retry(FailureKind.PROTOCOL) }
                    val len = minOf(chunkSize.toLong(), total - offset).toInt()
                    raf.seek(offset); raf.readFully(buf, 0, len)
                    val last = offset + len - 1
                    val range = "bytes $offset-$last/$total"
                    val req = auth(Request.Builder().url(session.sessionUri).header("Content-Range", range)).put(buf.toRequestBody(OCTET, 0, len)).build()
                    val next = client.newCall(req).execute().use { res -> afterPut(res) }
                    when (next) {
                        is Offset -> offset = next.value
                        is Ended -> return next.outcome
                        is Expired -> { sessions.clear(); return if (restarted) UploadOutcome.Retry(FailureKind.SERVER_BUSY) else run(restarted = true) }
                    }
                }
            }
        }

        /** Answer to a PUT or a status query. */
        private suspend fun afterPut(res: Response): Step = when {
            res.code == 308 -> Offset(rangeEnd(res.header("Range")))
            res.code == 200 || res.code == 201 -> finished(res)
            res.code == 404 || res.code == 410 -> Expired
            // Token expired mid-upload (a long upload on a slow link). Refresh; the next run continues the same session.
            res.code == 401 -> tokens.token(true)?.let { token = it; Ended(UploadOutcome.Retry(FailureKind.AUTH)) } ?: Ended(UploadOutcome.Stopped("signed out", 401))
            else -> Ended(failure(res))
        }

        private fun finished(res: Response): Step {
            if (CaptivePortal.looksLikePortal(res, expectJson = true)) return Ended(UploadOutcome.Retry(FailureKind.CAPTIVE_PORTAL))
            val o = runCatching { Json.parseToJsonElement(res.body!!.string()).jsonObject }.getOrNull() ?: return Ended(UploadOutcome.Retry(FailureKind.CAPTIVE_PORTAL))
            val id = o["id"]?.jsonPrimitive?.contentOrNull ?: return Ended(UploadOutcome.Retry(FailureKind.PROTOCOL))
            val md5 = o["md5Checksum"]?.jsonPrimitive?.contentOrNull
            sessions.clear()
            // Drive has the whole file; if its bytes are not ours, this backup does not count (and is not kept).
            if (md5 == null || !md5.equals(digest(file, "MD5"), ignoreCase = true)) return Ended(UploadOutcome.Stopped("uploaded file does not match"))
            return Ended(UploadOutcome.Done(id))
        }

        private fun start(): Step2 {
            val meta = """{"name":${Json.encodeToString(kotlinx.serialization.serializer<String>(), name)},"parents":["appDataFolder"]}"""
            val url = uploadUrl.newBuilder().addQueryParameter("uploadType", "resumable").addQueryParameter("fields", "id,md5Checksum,size").build()
            val req = auth(Request.Builder().url(url))
                .header("X-Upload-Content-Type", "application/octet-stream")
                .header("X-Upload-Content-Length", total.toString())
                .post(meta.toRequestBody(JSON)).build()
            return client.newCall(req).execute().use { res ->
                val loc = res.header("Location")
                when {
                    res.isSuccessful && loc != null && loc.startsWith(uploadUrl.scheme + "://" + uploadUrl.host) -> {
                        val s = UploadSession(loc, file.absolutePath, total, sha, now())
                        sessions.save(s); Started(s)
                    }
                    res.isSuccessful -> Ended2(UploadOutcome.Retry(FailureKind.CAPTIVE_PORTAL)) // no session from Google
                    else -> Ended2(failure(res))
                }
            }
        }

        /** Asks Drive how much of the file it already has (after a kill, a lost connection or a restart). */
        private suspend fun query(s: UploadSession): Step {
            val req = auth(Request.Builder().url(s.sessionUri).header("Content-Range", "bytes */$total")).put(ByteArray(0).toRequestBody(null)).build()
            return client.newCall(req).execute().use { afterPut(it) }
        }

        private fun failure(res: Response): UploadOutcome {
            val kind = FailureClassifier.ofStatus(res.code)
            if (kind.transient) return UploadOutcome.Retry(kind)
            val reason = runCatching { res.body!!.string() }.getOrDefault("")
            return when {
                res.code == 403 && "storageQuotaExceeded" in reason -> UploadOutcome.Stopped("Drive is full", 403)
                res.code == 403 && ("rateLimitExceeded" in reason || "userRateLimitExceeded" in reason) -> UploadOutcome.Retry(FailureKind.SERVER_BUSY)
                else -> UploadOutcome.Stopped("refused", res.code)
            }
        }
    }

    private sealed interface Step
    private data class Offset(val value: Long) : Step
    private data class Ended(val outcome: UploadOutcome) : Step
    private data object Expired : Step
    private sealed interface Step2
    private data class Started(val session: UploadSession) : Step2
    private data class Ended2(val outcome: UploadOutcome) : Step2

    companion object {
        const val CHUNK_UNIT = 256 * 1024
        const val DEFAULT_CHUNK = 8 * CHUNK_UNIT // 2 MiB: small enough to redo on a flaky mobile link
        /** Drive keeps a resumable session for about a week; start over a little before that. */
        const val SESSION_MAX_AGE_MS = 6L * 86_400_000L
        private val OCTET = "application/octet-stream".toMediaType()
        private val JSON = "application/json; charset=UTF-8".toMediaType()

        /** "bytes=0-524287" -> 524288. No header -> Drive has nothing yet. */
        fun rangeEnd(header: String?): Long =
            header?.substringAfter("bytes=", "")?.substringAfter('-', "")?.toLongOrNull()?.plus(1) ?: 0

        fun digest(file: File, algo: String): String {
            val md = MessageDigest.getInstance(algo)
            file.inputStream().use { input -> val b = ByteArray(64 * 1024); while (true) { val n = input.read(b); if (n < 0) break; md.update(b, 0, n) } }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** Old backups are deleted only after the new one is confirmed complete on Drive (never on a failed or partial run). */
object BackupRotation {
    fun toDelete(outcome: UploadOutcome, all: List<BackupFile>, keep: Int = 3): List<BackupFile> {
        if (outcome !is UploadOutcome.Done || all.none { it.id == outcome.fileId }) return emptyList()
        return BackupRetention.toDelete(all, keep).filterNot { it.id == outcome.fileId }
    }
}
