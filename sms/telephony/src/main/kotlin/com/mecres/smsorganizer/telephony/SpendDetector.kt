package com.mecres.smsorganizer.telephony

import android.content.Context
import android.provider.Telephony.Sms
import com.mecres.core.common.reporting
import com.mecres.smsorganizer.finance.Categorizer
import com.mecres.smsorganizer.finance.Direction
import com.mecres.smsorganizer.finance.Txn
import com.mecres.smsorganizer.parse.RulePackSet
import java.time.ZoneId

/** Tells whether a text reports money spent, reading it the same way Finance does, so a choice made for it fits. */
class SpendDetector(private val context: Context) {
    private val home by lazy { homeCountry(context) }
    private val extractor by lazy { FactExtractor(RulePackSet.loadBundled(), home) }

    /** The payment in [body], or null. [receivedAt] is when the phone stored the text, [sentAt] when it was sent. */
    fun detect(address: String, body: String, sentAt: Long, receivedAt: Long): Txn? = reporting("SpendDetector.1") {
        val known = ContactNames(context).nameFor(address) != null
        val spent = extractor.extract(address, body, receivedAt, sentAt, receivedAt, ZoneId.systemDefault(), known).txn
        spent?.takeIf { it.direction == Direction.OUT }?.let {
            Txn(0, 0, it.postedAt, it.money, it.direction, it.merchant, upiId = it.upiId)
        }
    }.getOrNull()

    /** When the phone stored the text sent at [sentAt], if it is there yet. A payment naming nobody is remembered by time. */
    fun storedAt(address: String, sentAt: Long): Long? = reporting("SpendDetector.2") {
        context.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.DATE), "${Sms.ADDRESS} = ? AND ${Sms.DATE_SENT} = ?", arrayOf(address, "$sentAt"), null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }.getOrNull()

    /** What the user's choice for [txn] is remembered under. */
    fun choiceKey(txn: Txn): String = Categorizer.merchantKey(txn) ?: Categorizer.paymentKey(txn)
}
