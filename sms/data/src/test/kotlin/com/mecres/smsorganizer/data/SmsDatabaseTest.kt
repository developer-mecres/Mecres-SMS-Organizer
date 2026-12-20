package com.mecres.smsorganizer.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SmsDatabaseTest {
    private lateinit var db: SmsDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), SmsDatabase::class.java).allowMainThreadQueries().build()
    }
    @After fun close() = db.close()

    private fun row(id: Long, cat: String = "PERSONAL", date: Long = id, otpExpires: Long? = null, starred: Boolean = false) = MessageIndexEntity(
        providerId = id, kind = "SMS", threadId = 1, addressNorm = "+15550100", subId = null, date = date,
        category = cat, categoryConf = 1f, isOtp = otpExpires != null, otpExpiresAt = otpExpires, isStarred = starred,
        scamScore = 0f, templateHash = "h", parsedAt = 0, parserVersion = 1,
    )

    @Test fun indexIsKeyedByKindAndProviderId() = runTest {
        db.messageIndexDao().upsert(row(1))
        db.messageIndexDao().upsert(row(1, cat = "TRANSACTIONS"))
        assertThat(db.messageIndexDao().count()).isEqualTo(1)
        assertThat(db.messageIndexDao().get("SMS", 1)!!.category).isEqualTo("TRANSACTIONS")
    }

    @Test fun expiredOtpsExcludeStarred() = runTest {
        db.messageIndexDao().upsert(row(1, otpExpires = 10))
        db.messageIndexDao().upsert(row(2, otpExpires = 10, starred = true))
        db.messageIndexDao().upsert(row(3, otpExpires = 100))
        assertThat(db.messageIndexDao().expiredOtps(now = 50).map { it.providerId }).containsExactly(1L)
    }

    @Test fun txnDedupeKeyIsUnique() = runTest {
        val t = TxnEntity(accountId = 1, messageRef = "sms:1", postedAt = 0, amountMinor = 100, currency = "INR", direction = "out", dedupeKey = "k")
        assertThat(db.financeDao().insertTxn(t)).isNotEqualTo(-1L)
        assertThat(db.financeDao().insertTxn(t.copy(messageRef = "sms:2"))).isEqualTo(-1L) // IGNORE on conflict
    }

    @Test fun upiTagIsUniquePerUpiId() = runTest {
        db.financeDao().upsertUpiTag(UpiTagEntity("kirana@ybl", "Ramesh", 4, 0))
        db.financeDao().upsertUpiTag(UpiTagEntity("kirana@ybl", "Ramesh Kirana", 4, 1))
        assertThat(db.financeDao().upiTag("kirana@ybl")!!.label).isEqualTo("Ramesh Kirana")
    }

    @Test fun moneyColumnsAreLongNotDouble() {
        val fields = TxnEntity::class.java.declaredFields.associate { it.name to it.type }
        assertThat(fields["amountMinor"]).isEqualTo(Long::class.javaPrimitiveType)
        assertThat(fields.values).doesNotContain(Double::class.javaPrimitiveType)
    }
}
