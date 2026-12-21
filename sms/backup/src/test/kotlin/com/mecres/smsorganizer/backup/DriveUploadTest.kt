package com.mecres.smsorganizer.backup

import com.google.common.truth.Truth.assertThat
import com.mecres.core.net.FailureKind
import com.mecres.core.net.HttpClients
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import kotlin.random.Random

/** REQUESTS.md O-07, O-12: Google Drive backup interrupted part-way, resumed, verified; old backups kept until then. */
class DriveUploadTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Google Drive's resumable upload protocol, with the failures a phone meets. */
    inner class FakeDrive : Dispatcher() {
        val sessions = mutableMapOf<String, java.io.ByteArrayOutputStream>()
        val totals = mutableMapOf<String, Long>()
        val files = mutableMapOf<String, ByteArray>()
        var nextSession = 0
        var expireAll = false
        /** Keep only this many bytes of the next chunk (rounded down to 256 KiB), as Drive may. */
        var keepPartialNext: Int? = null
        var fail503Next = 0
        var tokenValid = "t1"
        var corruptStoredFile = false
        val log = mutableListOf<String>()

        override fun dispatch(request: RecordedRequest): MockResponse {
            if (request.getHeader("Authorization") != "Bearer $tokenValid") return MockResponse().setResponseCode(401)
            if (fail503Next > 0) { fail503Next--; return MockResponse().setResponseCode(503) }
            val path = request.path!!
            if (request.method == "POST" && path.startsWith("/upload/drive/v3/files?uploadType=resumable")) {
                val id = "s${nextSession++}"
                sessions[id] = java.io.ByteArrayOutputStream(); totals[id] = request.getHeader("X-Upload-Content-Length")!!.toLong()
                log += "start"
                return MockResponse().setHeader("Location", server.url("/upload/session/$id").toString())
            }
            val id = path.substringAfter("/upload/session/")
            val buf = sessions[id]
            if (request.method != "PUT" || buf == null || expireAll) return MockResponse().setResponseCode(404)
            val total = totals[id]!!
            val range = request.getHeader("Content-Range")!!
            val body = request.body.readByteArray()
            if (range == "bytes */$total") log += "query" else {
                val start = range.removePrefix("bytes ").substringBefore('-').toLong()
                check(start == buf.size().toLong()) { "client sent from $start but Drive has ${buf.size()}" }
                val take = keepPartialNext?.let { keepPartialNext = null; (it / (256 * 1024)) * 256 * 1024 }?.coerceAtMost(body.size) ?: body.size
                buf.write(body, 0, take); log += "put $start+$take"
            }
            if (buf.size().toLong() == total) {
                val bytes = buf.toByteArray().also { if (corruptStoredFile) it[0] = (it[0] + 1).toByte() }
                files["f$id"] = bytes
                val md5 = MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
                return MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json; charset=UTF-8").setBody("""{"id":"f$id","md5Checksum":"$md5","size":"$total"}""")
            }
            val r = MockResponse().setResponseCode(308)
            if (buf.size() > 0) r.setHeader("Range", "bytes=0-${buf.size() - 1}")
            return r
        }
    }

    private val drive = FakeDrive()
    private val server = MockWebServer().apply { dispatcher = drive; start() }
    @After fun stop() = server.shutdown()

    private val chunk = 256 * 1024
    private var token = "t1"
    private val tokens = AccessTokenProvider { force -> if (force) drive.tokenValid.also { token = it } else token }

    private fun archive(size: Int): java.io.File = tmp.newFile().apply { writeBytes(Random(size).nextBytes(size)) }

    /** Breaks the connection on the [n]th PUT carrying data, after Drive got it ("answer lost") or before. */
    private fun dropOn(n: Int, afterServerGotIt: Boolean) = Interceptor { chain ->
        val r = chain.request()
        if (r.method == "PUT" && (r.header("Content-Range")?.contains("*/") == false) && ++puts == n) {
            if (afterServerGotIt) { chain.proceed(r).close() }
            throw IOException("connection reset")
        }
        chain.proceed(r)
    }
    private var puts = 0

    private fun uploader(store: UploadSessionStore, vararg interceptors: Interceptor): DriveResumableUploader {
        val b = HttpClients.create().newBuilder(); interceptors.forEach { b.addInterceptor(it) }
        return DriveResumableUploader(b.build(), tokens, store, chunkSize = chunk, uploadUrl = server.url("/upload/drive/v3/files"))
    }

    @Test fun uploadsInChunksAndVerifies() = runTest {
        val f = archive(5 * chunk + 123)
        val r = uploader(FileUploadSessionStore(tmp.root.resolve("u.json"))).upload(f, "backup-1")
        assertThat(r).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.files.values.single()).isEqualTo(f.readBytes())
        assertThat(tmp.root.resolve("u.json").exists()).isFalse()
    }

    @Test fun connectionLostMidUploadResumesWhereDriveStopped() = runTest {
        for (afterServerGotIt in listOf(false, true)) {
            drive.files.clear(); puts = 0
            val f = archive(6 * chunk + 1)
            val store = FileUploadSessionStore(tmp.root.resolve("u-$afterServerGotIt.json"))
            val first = uploader(store, dropOn(3, afterServerGotIt)).upload(f, "b")
            assertThat(first).isEqualTo(UploadOutcome.Retry(FailureKind.CONNECTION_LOST))
            assertThat(store.load()).isNotNull()
            val startsBefore = drive.log.count { it == "start" }
            // App killed; next run (new uploader, same session file) asks Drive what it has and continues.
            val second = uploader(FileUploadSessionStore(tmp.root.resolve("u-$afterServerGotIt.json"))).upload(f, "b")
            assertThat(second).isInstanceOf(UploadOutcome.Done::class.java)
            assertThat(drive.log.count { it == "start" }).isEqualTo(startsBefore) // same session, not a new upload
            assertThat(drive.files.values.single()).isEqualTo(f.readBytes())
        }
    }

    @Test fun driveKeepingOnlyPartOfAChunkIsFollowed() = runTest {
        val f = archive(4 * chunk)
        drive.keepPartialNext = chunk / 2 // rounds to 0: Drive kept nothing of that chunk
        val u = DriveResumableUploader(HttpClients.create(), tokens, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = 2 * chunk, uploadUrl = server.url("/upload/drive/v3/files"))
        drive.keepPartialNext = chunk + 10 // keeps 256 KiB of a 512 KiB chunk
        assertThat(u.upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.files.values.single()).isEqualTo(f.readBytes())
    }

    @Test fun offlineFromTheStartRetriesLater() = runTest {
        server.shutdown()
        val r = DriveResumableUploader(HttpClients.create(), tokens, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = chunk, uploadUrl = server.url("/upload/drive/v3/files")).upload(archive(chunk), "b")
        assertThat(r).isEqualTo(UploadOutcome.Retry(FailureKind.OFFLINE))
    }

    @Test fun expiredSessionStartsOverOnce() = runTest {
        val f = archive(3 * chunk)
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        uploader(store, dropOn(2, true)).upload(f, "b")
        drive.sessions.clear() // Drive forgot the session (a week offline)
        puts = 0
        assertThat(uploader(store).upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.log.count { it == "start" }).isEqualTo(2)
    }

    @Test fun sessionOlderThanSixDaysIsNotTrusted() = runTest {
        val f = archive(chunk)
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        store.save(UploadSession(server.url("/upload/session/s99").toString(), f.absolutePath, f.length(), DriveResumableUploader.digest(f, "SHA-256"), startedAtMillis = 0))
        val u = DriveResumableUploader(HttpClients.create(), tokens, store, now = { DriveResumableUploader.SESSION_MAX_AGE_MS + 1 }, chunkSize = chunk, uploadUrl = server.url("/upload/drive/v3/files"))
        assertThat(u.upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.log.first()).isEqualTo("start")
    }

    @Test fun aChangedLocalFileNeverContinuesAnOldSession() = runTest {
        val f = archive(3 * chunk)
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        uploader(store, dropOn(2, true)).upload(f, "b")
        f.writeBytes(Random(7).nextBytes(3 * chunk)) // a new export replaced it
        puts = 0
        assertThat(uploader(store).upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.files.values.single()).isEqualTo(f.readBytes())
    }

    @Test fun expiredTokenMidUploadIsRefreshedAndTheUploadContinues() = runTest {
        val f = archive(4 * chunk)
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        uploader(store, dropOn(2, true)).upload(f, "b")
        drive.tokenValid = "t2" // the hour is up
        puts = 0
        val r1 = uploader(store).upload(f, "b")
        assertThat(r1).isEqualTo(UploadOutcome.Retry(FailureKind.AUTH))
        assertThat(uploader(store).upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(drive.log.count { it == "start" }).isEqualTo(1)
    }

    @Test fun serverBusyIsRetriedLaterWithTheSessionKept() = runTest {
        val f = archive(2 * chunk)
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        drive.fail503Next = 0
        uploader(store, dropOn(1, true)).upload(f, "b")
        drive.fail503Next = 1
        assertThat(uploader(store).upload(f, "b")).isEqualTo(UploadOutcome.Retry(FailureKind.SERVER_BUSY))
        assertThat(store.load()).isNotNull()
        assertThat(uploader(store).upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
    }

    @Test fun captivePortalInsteadOfDriveIsNotADone() = runTest {
        val portal = MockWebServer().apply {
            enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html").setBody("<html>Sign in</html>"))
            enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://portal/"))
            start()
        }
        val u = DriveResumableUploader(HttpClients.create(), tokens, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = chunk, uploadUrl = portal.url("/upload/drive/v3/files"))
        assertThat(u.upload(archive(chunk), "b")).isEqualTo(UploadOutcome.Retry(FailureKind.CAPTIVE_PORTAL))
        assertThat(u.upload(archive(chunk), "b")).isEqualTo(UploadOutcome.Retry(FailureKind.CAPTIVE_PORTAL))
        portal.shutdown()
    }

    @Test fun mismatchingFileOnDriveDoesNotCountAsABackup() = runTest {
        drive.corruptStoredFile = true
        val r = uploader(FileUploadSessionStore(tmp.root.resolve("u.json"))).upload(archive(chunk + 5), "b")
        assertThat(r).isInstanceOf(UploadOutcome.Stopped::class.java)
    }

    @Test fun signedOutAndMissingFileStop() = runTest {
        val u = DriveResumableUploader(HttpClients.create(), { null }, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = chunk, uploadUrl = server.url("/x"))
        assertThat(u.upload(archive(10), "b")).isEqualTo(UploadOutcome.Stopped("signed out"))
        assertThat(u.upload(tmp.root.resolve("gone.mbk"), "b")).isEqualTo(UploadOutcome.Stopped("backup file missing"))
    }

    @Test fun droppedSocketFromTheServerSideIsRetryable() = runTest {
        val s = MockWebServer().apply { enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START)); start() }
        val r = DriveResumableUploader(HttpClients.create(), tokens, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = chunk, uploadUrl = s.url("/upload/drive/v3/files")).upload(archive(chunk), "b")
        assertThat((r as UploadOutcome.Retry).kind.transient).isTrue()
        s.shutdown()
    }

    @Test fun chunkSizeMustSuitDrive() {
        assertThrows(IllegalArgumentException::class.java) { DriveResumableUploader(HttpClients.create(), tokens, FileUploadSessionStore(tmp.root.resolve("u.json")), chunkSize = 1000) }
    }

    @Test fun rangeHeaderParsing() {
        assertThat(DriveResumableUploader.rangeEnd("bytes=0-524287")).isEqualTo(524_288)
        assertThat(DriveResumableUploader.rangeEnd(null)).isEqualTo(0)
        assertThat(DriveResumableUploader.rangeEnd("junk")).isEqualTo(0)
    }

    @Test fun oldBackupsAreDeletedOnlyAfterTheNewOneIsConfirmed() {
        val all = (1..4).map { BackupFile("f$it", it.toLong()) }
        assertThat(BackupRotation.toDelete(UploadOutcome.Retry(FailureKind.OFFLINE), all)).isEmpty()
        assertThat(BackupRotation.toDelete(UploadOutcome.Stopped("x"), all)).isEmpty()
        assertThat(BackupRotation.toDelete(UploadOutcome.Done("unknown"), all)).isEmpty()
        assertThat(BackupRotation.toDelete(UploadOutcome.Done("f4"), all).map { it.id }).containsExactly("f1")
        // Clock went backwards: the new file looks oldest. It is still never deleted.
        val skewed = all + BackupFile("new", 0)
        assertThat(BackupRotation.toDelete(UploadOutcome.Done("new"), skewed).map { it.id }).doesNotContain("new")
    }

    @Test fun killedExportLeavesNoHalfBackup() {
        val st = BackupStaging(tmp.newFolder("staging"))
        assertThrows(IllegalStateException::class.java) { st.stage("b1") { it.write(ByteArray(1000)); error("process killed") } }
        assertThat(st.readyFile("b1").exists()).isFalse()
        assertThat(st.partFile("b1").exists()).isFalse()
        st.partFile("b2").writeBytes(ByteArray(10)) // a real kill leaves the part file
        assertThat(st.cleanUpParts()).isEqualTo(1)
        val ready = st.stage("b3") { it.write(byteArrayOf(1, 2, 3)) }
        assertThat(ready.readBytes()).isEqualTo(byteArrayOf(1, 2, 3))
        st.stage("b4") { it.write(byteArrayOf(4)) }
        assertThat(st.deleteReadyExcept(ready)).isEqualTo(1)
        assertThat(ready.exists()).isTrue()
    }

    @Test fun encryptedArchiveSurvivesTheRoundTripThroughAnInterruptedUpload() = runTest {
        val st = BackupStaging(tmp.newFolder("st2"))
        val plain = Random(3).nextBytes(3 * chunk)
        val kdf = Argon2idKdf(memoryKiB = 8 * 1024, iterations = 1)
        val f = st.stage("b") { BackupArchive.write(plain.inputStream(), it, "pass".toCharArray(), kdf) }
        val store = FileUploadSessionStore(tmp.root.resolve("u.json"))
        uploader(store, dropOn(2, false)).upload(f, "b")
        puts = 0
        assertThat(uploader(store).upload(f, "b")).isInstanceOf(UploadOutcome.Done::class.java)
        val out = java.io.ByteArrayOutputStream()
        BackupArchive.read(drive.files.values.single().inputStream(), out, "pass".toCharArray(), kdf)
        assertThat(out.toByteArray()).isEqualTo(plain)
    }

    @Test fun uploadNeverRunsOnTheCallingThread() = runTest {
        val caller = Thread.currentThread()
        val threads = mutableSetOf<Thread>()
        val r = uploader(FileUploadSessionStore(tmp.root.resolve("u.json")), Interceptor { threads += Thread.currentThread(); it.proceed(it.request()) }).upload(archive(chunk), "b")
        assertThat(r).isInstanceOf(UploadOutcome.Done::class.java)
        assertThat(threads).doesNotContain(caller)
    }
}
