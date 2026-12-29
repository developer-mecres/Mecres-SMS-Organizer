package com.mecres.smsorganizer

import android.app.role.RoleManager
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.Telephony.Sms
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import com.mecres.smsorganizer.model.AppSettings
import com.mecres.smsorganizer.model.OtpAutoDelete
import com.mecres.smsorganizer.otp.OtpDetector
import com.mecres.smsorganizer.telephony.Stars
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

class SmsRowsProvider : ContentProvider() {
    private lateinit var db: SQLiteDatabase
    override fun onCreate(): Boolean {
        db = SQLiteDatabase.create(null)
        db.execSQL("CREATE TABLE sms(_id INTEGER PRIMARY KEY, body TEXT, type INTEGER, address TEXT)")
        return true
    }
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor = db.query("sms", projection, selection, args, null, null, sort)
    override fun insert(uri: Uri, values: ContentValues?): Uri = Uri.parse("content://sms/${db.insert("sms", null, values)}")
    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int = db.delete("sms", selection, args)
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int = 0
    override fun getType(uri: Uri): String? = null
}

/** Deleting is permanent, so every reason to keep a message is checked. */
@RunWith(RobolectricTestRunner::class)
class OtpCleanupTest {
    private val ctx = ApplicationProvider.getApplicationContext<Context>()
    private val body = "654321 is your OTP for login. Do not share it."
    private val hash = OtpDetector.detect(body)!!.code.hashCode()

    @Before fun setUp() {
        Robolectric.buildContentProvider(SmsRowsProvider::class.java).create("sms")
        shadowOf(ctx.getSystemService(RoleManager::class.java)).addHeldRole(RoleManager.ROLE_SMS)
    }

    private fun add(id: Long, text: String = body) {
        ctx.contentResolver.insert(Sms.CONTENT_URI, ContentValues().apply { put("_id", id); put("body", text); put("type", Sms.MESSAGE_TYPE_INBOX); put("address", "VM-HDFCBK") })
    }

    @Test fun deletesOnlyTheSameUnstarredCode() {
        add(1); add(2); add(3, "your parcel is here")
        Stars(ctx).toggle(2)
        assertThat(OtpCleanup.delete(ctx, 1, hash)).isTrue()
        assertThat(OtpCleanup.delete(ctx, 2, hash)).isFalse() // starred
        assertThat(OtpCleanup.delete(ctx, 3, hash)).isFalse() // the id now holds another message
    }

    @Test fun aCodeTheUserMovedOutOfOtpIsKept() {
        add(1)
        val store = com.mecres.smsorganizer.telephony.MessageCategories.store(ctx)
        store.set(com.mecres.smsorganizer.parse.community.CorrectionTarget.of("VM-HDFCBK", "HDFCBK", body), com.mecres.smsorganizer.model.Category.TRANSACTIONS)
        assertThat(OtpCleanup.delete(ctx, 1, hash)).isFalse()
        store.clearAll()
    }

    @Test fun turningItOffKeepsEverything() {
        add(1)
        SettingsStore(ctx).save(AppSettings(otpAutoDelete = OtpAutoDelete.OFF))
        assertThat(OtpCleanup.delete(ctx, 1, hash)).isFalse()
    }

    @Test fun settingsSurviveARestart() {
        SettingsStore(ctx).save(AppSettings(otpAutoDelete = OtpAutoDelete.DAYS_7))
        assertThat(SettingsStore(ctx).settings.value.otpAutoDelete).isEqualTo(OtpAutoDelete.DAYS_7)
    }
}
