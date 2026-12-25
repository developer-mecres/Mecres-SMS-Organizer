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
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import com.mecres.core.common.SelfHealingLock

/**
 * How much of a text the rules read. Bank and code messages are a few hundred characters; without a limit a very
 * long crafted text takes seconds (several patterns grow with the square of the length).
 */
internal const val RULES_READ_CHARS = 2_000

data class Sorted(val category: Category, val otpCode: String?, val isScam: Boolean)

/** Category and scam flag of a stored message. Kept in memory only; no models yet (rule packs and fallbacks). */
@Singleton
class MessageSorter @Inject constructor(@ApplicationContext private val context: Context) {
    private val home: String by lazy { homeCountry(context) }
    private val pipeline by lazy {
        ParsePipeline(RulePackSet.loadBundled(), InMemoryTemplateRuleStore(), InMemoryUserRuleStore(), null, null, InMemoryAskedSenderStore(), home)
    }
    private val cache = ConcurrentHashMap<Pair<Long, Boolean>, Sorted>()
    private val lock = SelfHealingLock("sorter") // the in-memory stores are not thread safe

    suspend fun sort(id: Long, address: String, body: String, isContact: Boolean): Sorted =
        cache[id to isContact] ?: lock.withLock {
            val result = pipeline.parse(IncomingText(SenderNormalizer.normalize(address, home), body.take(RULES_READ_CHARS), null, isContact))
            Sorted(result.category, result.otpCode, isScam(address, body, isContact)).also { cache[id to isContact] = it }
        }

    fun isScam(address: String, body: String, isContact: Boolean): Boolean {
        val personal = SenderNormalizer.normalize(address, home).kind == SenderKind.PHONE
        return ScamScorer.score(ScamInput(address, personal, isContact, body)).isScam
    }
}
