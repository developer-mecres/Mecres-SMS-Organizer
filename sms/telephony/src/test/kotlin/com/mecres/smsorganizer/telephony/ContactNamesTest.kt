package com.mecres.smsorganizer.telephony

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

class FakeContactsProvider : ContentProvider() {
    var queries = 0
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?): Cursor {
        queries++
        return MatrixCursor(projection).apply {
            addRow(arrayOf<Any>("098765 43210", "Asha"))
            addRow(arrayOf<Any>("121", "Operator"))
        }
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun getType(uri: Uri): String? = null
}

@RunWith(RobolectricTestRunner::class)
class ContactNamesTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()

    @Test fun manySendersCostOneReadAndNumbersMatchHoweverTheyAreWritten() {
        val provider = Robolectric.buildContentProvider(FakeContactsProvider::class.java).create("com.android.contacts").get()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        val names = ContactNames(app)
        repeat(500) { assertThat(names.nameFor("+1555010${1000 + it}")).isNull() }
        assertThat(names.nameFor("+919876543210")).isEqualTo("Asha")
        assertThat(names.nameFor("121")).isEqualTo("Operator")
        assertThat(names.nameFor("VM-HDFCBK")).isNull()
        assertThat(provider.queries).isEqualTo(1)
    }

    @Test fun thePickerListsEveryNumberOnceAndNeedsPermission() {
        Robolectric.buildContentProvider(FakeContactsProvider::class.java).create("com.android.contacts")
        assertThat(ContactNames(app).all()).isEmpty()
        shadowOf(app).grantPermissions(Manifest.permission.READ_CONTACTS)
        assertThat(ContactNames(app).all().map { it.name }).containsExactly("Asha", "Operator").inOrder()
    }

    @Test fun withoutPermissionNothingIsRead() {
        val provider = Robolectric.buildContentProvider(FakeContactsProvider::class.java).create("com.android.contacts").get()
        assertThat(ContactNames(app).nameFor("+919876543210")).isNull()
        assertThat(provider.queries).isEqualTo(0)
    }
}
