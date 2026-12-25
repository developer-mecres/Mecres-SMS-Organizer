package com.mecres.smsorganizer.telephony

import android.content.Context
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.parse.InMemoryAskedSenderStore
import com.mecres.smsorganizer.parse.InMemoryTemplateRuleStore
import com.mecres.smsorganizer.parse.InMemoryUserRuleStore
import com.mecres.smsorganizer.parse.IncomingText
import com.mecres.smsorganizer.parse.ParsePipeline
import com.mecres.smsorganizer.parse.RulePackSet
import com.mecres.smsorganizer.parse.SenderKind
import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.scam.ScamInput
import com.mecres.smsorganizer.scam.ScamScorer
import dagger.hilt.android.qualifiers.ApplicationContext
import com.mecres.core.common.reporting
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import com.mecres.core.common.SelfHealingLock

/**
 * How much of a text the rules read. Bank and code messages are a few hundred characters; without a limit a very
 * long crafted text takes seconds (several patterns grow with the square of the length).
 */
internal const val RULES_READ_CHARS = 2_000

/** [otpCode] is known only in the run that read the text: codes are never written to the [SortCache]. */
data class Sorted(val category: Category, val otpCode: String?, val isScam: Boolean, val isOtp: Boolean = otpCode != null)

/** Category and scam flag of a stored message. Results are kept in a [SortCache]; no models yet (rule packs and fallbacks). */
@Singleton
class MessageSorter @Inject constructor(@ApplicationContext private val context: Context) {
    private val home: String by lazy { homeCountry(context) }
    private val pipeline by lazy {
        ParsePipeline(RulePackSet.loadBundled(), InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), home)
    }
    /** The rules ship with the app, so results last until the app is updated (or the home country changes). */
    private val cache by lazy {
        val updated = reporting("MessageSorter.1") { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)
        SortCache(File(context.noBackupFilesDir, "sorted.bin"), "$updated|$home")
    }
    private val lock = SelfHealingLock("sorter") // the in-memory stores are not thread safe

    @Suppress("UNUSED_PARAMETER") // results follow the text: Android uses the id of a deleted message again
    suspend fun sort(id: Long, address: String, body: String, isContact: Boolean): Sorted {
        val key = cache.key(address, body, isContact)
        return cache[key] ?: lock.withLock {
            cache[key]?.let { return@withLock it } // sorted while this caller waited
            val result = pipeline.parse(IncomingText(SenderNormalizer.normalize(address, home), body.take(RULES_READ_CHARS), null, isContact))
            Sorted(result.category, result.otpCode, isScam(address, body, isContact)).also { cache[key] = it }
        }
    }

    /** Reads the kept results, or, when there are none, the rules every text will need. Blocking. */
    fun prepare() { reporting("MessageSorter.2") { if (cache.startedEmpty()) pipeline.let { } } }

    /** Keeps new results for the next start. [complete] after the whole inbox was sorted. Blocking. */
    fun save(complete: Boolean) = cache.save(complete)

    fun isScam(address: String, body: String, isContact: Boolean): Boolean {
        val personal = SenderNormalizer.normalize(address, home).kind == SenderKind.PHONE
        return ScamScorer.score(ScamInput(address, personal, isContact, body)).isScam
    }
}
