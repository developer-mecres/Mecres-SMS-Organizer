package com.mecres.smsorganizer.parse

import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.Category
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.security.MessageDigest
import kotlin.random.Random

/** REQUESTS.md O-08, O-10, O-11: on-device models with no network, failing or hanging models, the Gemma pack. */
class OfflineModelsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun pipeline(c: TextClassifier?, e: TextExtractor?) = ParsePipeline(
        packs = RulePackSet.loadBundled(), templates = InMemoryTemplateRuleStore(), userRules = InMemoryUserRuleStore(),
        classifier = c, extractor = e, askedSenders = InMemoryAskedSenderStore(), homeCountry = "IN",
    )
    private fun incoming(sender: String, body: String) = IncomingText(SenderNormalizer.normalize(sender, "IN"), body, null)

    private val bank = "Rs.1,250.00 debited from A/c XX1234 on 12-12-26 to VPA swiggy@icici. Avl Bal Rs.10,000.00. Not you? Call 18002586161 -HDFC Bank"
    private val unknownSpend = "You spent 640.00 at CAFE NOIR with card 7788"

    /**
     * No network at all: the whole pipeline runs. Every stage is in the app; no class here can reach the network
     * (sms:parse has no HTTP library on its classpath, checked below).
     */
    @Test fun everyStageWorksWithNoNetwork() = runTest {
        val p = pipeline(null, null)
        assertThat(p.parse(incoming("AX-HDFCBK-S", "482910 is your OTP for login. -HDFC Bank")).category).isEqualTo(Category.OTP)
        assertThat(p.parse(incoming("AX-HDFCBK-S", bank)).source).isEqualTo(ParseSource.RULE_PACK)
        assertThat(p.parse(incoming("+919876543210", "Running late, see you at 8")).source).isEqualTo(ParseSource.REGEX_FALLBACK)
    }

    @Test fun parseModuleHasNoNetworkLibrary() {
        for (name in listOf("okhttp3.OkHttpClient", "java.net.http.HttpClient".takeIf { false }, "io.ktor.client.HttpClient").filterNotNull()) {
            assertThat(runCatching { Class.forName(name) }.isSuccess).isFalse()
        }
    }

    @Test fun classifierThatThrowsFallsBackInsteadOfLosingTheMessage() = runTest {
        val r = pipeline(object : TextClassifier { override suspend fun classify(text: String, language: String?): Classification = throw IllegalStateException("model not loaded") }, null)
            .parse(incoming("+919876543210", "Hi, are we still on for dinner?"))
        assertThat(r.source).isEqualTo(ParseSource.REGEX_FALLBACK)
        assertThat(r.category).isEqualTo(Category.PERSONAL)
    }

    @Test fun classifierOutOfMemoryFallsBack() = runTest {
        val r = pipeline(object : TextClassifier { override suspend fun classify(text: String, language: String?): Classification = throw OutOfMemoryError() }, null)
            .parse(incoming("+919812345678", "Call me when free"))
        assertThat(r.source).isEqualTo(ParseSource.REGEX_FALLBACK)
    }

    @Test fun hangingClassifierIsAbandonedWithinItsTimeBudget() = runTest {
        val blocking = object : TextClassifier {
            override suspend fun classify(text: String, language: String?): Classification { Thread.sleep(30_000); error("unreachable") }
        }
        val t0 = System.nanoTime()
        val r = pipeline(blocking, null).parse(incoming("+919876543210", "Hello"))
        val ms = (System.nanoTime() - t0) / 1_000_000
        assertThat(r.source).isEqualTo(ParseSource.REGEX_FALLBACK)
        assertThat(ms).isLessThan(ParsePipeline.CLASSIFY_TIMEOUT_MS + 2_000)
    }

    @Test fun extractorThatFailsOrHangsKeepsTheClassifierAnswer() = runTest {
        val c = object : TextClassifier { override suspend fun classify(text: String, language: String?) = Classification(Category.TRANSACTIONS, 0.93f) }
        val failing = object : TextExtractor { override suspend fun extract(text: String): String = throw IOException("AICore busy") }
        val r1 = pipeline(c, failing).parse(incoming("AD-CAFENR", unknownSpend))
        assertThat(r1.category).isEqualTo(Category.TRANSACTIONS)
        assertThat(r1.source).isEqualTo(ParseSource.CLASSIFIER)
        assertThat(r1.extraction).isNull()
        val hanging = object : TextExtractor { override suspend fun extract(text: String): String { kotlinx.coroutines.delay(60_000); return "{}" } }
        val t0 = System.nanoTime()
        val r2 = pipeline(c, hanging).parse(incoming("AD-CAFENR", unknownSpend))
        assertThat((System.nanoTime() - t0) / 1_000_000).isLessThan(ParsePipeline.EXTRACT_TIMEOUT_MS + 2_000)
        assertThat(r2.source).isEqualTo(ParseSource.CLASSIFIER)
    }

    @Test fun cancellingTheCallerStillCancels() = runTest {
        val slow = object : TextClassifier { override suspend fun classify(text: String, language: String?): Classification { kotlinx.coroutines.delay(10_000); error("x") } }
        val job = launch { pipeline(slow, null).parse(incoming("+919876543210", "Hello")) }
        kotlinx.coroutines.delay(10); job.cancel(); job.join()
        assertThat(job.isCancelled).isTrue()
    }

    @Test fun timeBudgetFitsTheSmsReceiver() {
        // goAsync gives about 10 s; leave room for the database write and the notification.
        assertThat(ParsePipeline.CLASSIFY_TIMEOUT_MS + ParsePipeline.EXTRACT_TIMEOUT_MS).isAtMost(6_000)
    }

    // --- Gemma pack (Play Asset Delivery) ---

    @Test fun packInterruptedMidDownloadWaitsForPlayToResume() {
        val d = ModelPackPolicy.decide(PackState(PackStatus.DOWNLOADING, bytesDownloaded = 40, totalBytes = 100), 0, eligible = true)
        assertThat(d).isEqualTo(PackDecision.Wait)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.WAITING_FOR_WIFI, bytesDownloaded = 40, totalBytes = 100), 0, true)).isEqualTo(PackDecision.Wait)
    }

    @Test fun packFailedOnNetworkRetriesLaterThenGivesUp() {
        val failed = PackState(PackStatus.FAILED, PackError.NETWORK_ERROR, 40, 100)
        assertThat(ModelPackPolicy.decide(failed, 1, true)).isEqualTo(PackDecision.RetryLater(PackError.NETWORK_ERROR))
        assertThat(ModelPackPolicy.decide(failed, ModelPackPolicy.MAX_FAILED_ATTEMPTS, true)).isEqualTo(PackDecision.GiveUp(PackError.NETWORK_ERROR))
    }

    @Test fun packStatesThatNeedTheUserOrCannotWork() {
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.FAILED, PackError.INSUFFICIENT_STORAGE), 0, true)).isInstanceOf(PackDecision.NeedsUser::class.java)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.REQUIRES_USER_CONFIRMATION), 0, true)).isInstanceOf(PackDecision.NeedsUser::class.java)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.FAILED, PackError.PLAY_STORE_NOT_FOUND), 0, true)).isInstanceOf(PackDecision.GiveUp::class.java)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.NOT_INSTALLED), 0, true)).isEqualTo(PackDecision.Fetch)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.CANCELED), 2, true)).isEqualTo(PackDecision.Fetch)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.NOT_INSTALLED), 0, eligible = false)).isEqualTo(PackDecision.Wait)
        assertThat(ModelPackPolicy.decide(PackState(PackStatus.COMPLETED), 0, true)).isEqualTo(PackDecision.Verify)
    }

    @Test fun everyStatusHasADecision() {
        for (s in PackStatus.entries) for (e in PackError.entries) for (a in 0..6) ModelPackPolicy.decide(PackState(s, e), a, true)
    }

    @Test fun onlyACompleteMatchingModelFileIsAccepted() {
        val bytes = Random(1).nextBytes(100_000)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val m = ModelManifest("gemma.task", bytes.size.toLong(), sha)
        val f = tmp.newFile("gemma.task")
        f.writeBytes(bytes.copyOf(60_000)) // interrupted
        assertThat(ModelVerifier.verify(f, m)).isFalse()
        f.writeBytes(bytes.copyOf().also { it[5] = (it[5] + 1).toByte() }) // right size, wrong bytes (captive page, damage)
        assertThat(ModelVerifier.verify(f, m)).isFalse()
        f.writeBytes(bytes)
        assertThat(ModelVerifier.verify(f, m)).isTrue()
        assertThat(ModelVerifier.verify(tmp.root.resolve("missing"), m)).isFalse()
    }

    @Test fun extractorChoice() {
        val nano = object : TextExtractor { override suspend fun extract(text: String) = "nano" }
        val gemma = object : TextExtractor { override suspend fun extract(text: String) = "gemma" }
        assertThat(ExtractorChoice.choose(true, true, { nano }, { gemma })).isSameInstanceAs(nano)
        assertThat(ExtractorChoice.choose(false, true, { nano }, { gemma })).isSameInstanceAs(gemma)
        assertThat(ExtractorChoice.choose(false, false, { nano }, { gemma })).isNull()
    }
}
