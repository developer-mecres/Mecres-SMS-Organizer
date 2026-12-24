package com.mecres.smsorganizer.finance

import com.mecres.core.common.Money
import java.security.MessageDigest

data class TxnCandidate(val accountId: Long, val money: Money, val direction: Direction, val postedAtMillis: Long, val reference: String?)

/** dedupe_key = hash(account, amount, direction, 10-minute bucket, reference if any). Handoff 9. */
object DedupeKey {
    const val BUCKET_MILLIS = 10 * 60_000L

    /** Bank references are compared trimmed and case-insensitively; blank means none. */
    fun normalizedReference(ref: String?): String? = ref?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }

    fun of(t: TxnCandidate): String {
        val ref = normalizedReference(t.reference)
        val basis = if (ref != null) "ref|${t.accountId}|${t.direction}|$ref"
        else "b|${t.accountId}|${t.money.currency}|${t.money.amountMinor}|${t.direction}|${t.postedAtMillis / BUCKET_MILLIS}"
        return MessageDigest.getInstance("SHA-256").digest(basis.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}

/** The unique key catches most pairs; this also catches the pair that straddles a bucket edge. */
object Deduper {
    fun isDuplicate(candidate: TxnCandidate, existing: List<TxnCandidate>): Boolean = existing.any { e ->
        val cr = DedupeKey.normalizedReference(candidate.reference); val er = DedupeKey.normalizedReference(e.reference)
        when {
            cr != null && er != null -> candidate.accountId == e.accountId && cr == er && candidate.direction == e.direction
            else -> e.accountId == candidate.accountId && e.money == candidate.money && e.direction == candidate.direction &&
                kotlin.math.abs(e.postedAtMillis - candidate.postedAtMillis) < DedupeKey.BUCKET_MILLIS
        }
    }
}
