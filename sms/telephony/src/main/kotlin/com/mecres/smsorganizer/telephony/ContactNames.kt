package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.mecres.smsorganizer.model.ContactNumber
import android.provider.ContactsContract.PhoneLookup
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Contact name for a sender, or null (not a contact, or contacts not allowed). */
@Singleton
class ContactNames @Inject constructor(@ApplicationContext private val context: Context) {
    private val cache = ConcurrentHashMap<String, String>()

    fun nameFor(address: String): String? {
        if (address.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val name = cache.getOrPut(address) {
            reporting("ContactNames.1") {
                val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull().orEmpty()
        }
        return name.ifEmpty { null }
    }

    /** Phone numbers of contacts matching [query], for the New message screen. */
    fun suggest(query: String): List<ContactNumber> {
        if (query.isBlank() || context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return reporting("ContactNames.2") {
            val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(query))
            context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { c ->
                buildList { while (c.moveToNext() && size < 8) add(ContactNumber(c.getString(0).orEmpty(), c.getString(1).orEmpty())) }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}
