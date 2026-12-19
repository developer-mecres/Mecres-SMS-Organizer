package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.security.MessageDigest

data class TxnCandidate(val accountId: Long, val money: Money, val direction: Direction, val postedAtMillis: Long, val reference: String?)

/** dedupe_key = hash(account, amount, direction, 10-minute bucket, reference if any). Handoff 9. */
object DedupeKey {
    const val BUCKET_MILLIS = 10 * 60_000L

    fun of(t: TxnCandidate): String {
        val basis = if (!t.reference.isNullOrBlank()) "ref|${t.accountId}|${t.reference.trim()}"
        else "b|${t.accountId}|${t.money.currency}|${t.money.amountMinor}|${t.direction}|${t.postedAtMillis / BUCKET_MILLIS}"
        return MessageDigest.getInstance("SHA-256").digest(basis.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** The unique key catches most pairs; this also catches the pair that straddles a bucket edge. */
object Deduper {
    fun isDuplicate(candidate: TxnCandidate, existing: List<TxnCandidate>): Boolean = existing.any { e ->
        when {
            candidate.reference != null && e.reference != null -> candidate.accountId == e.accountId && candidate.reference == e.reference
            else -> e.accountId == candidate.accountId && e.money == candidate.money && e.direction == candidate.direction &&
                kotlin.math.abs(e.postedAtMillis - candidate.postedAtMillis) < DedupeKey.BUCKET_MILLIS
        }
    }
}
