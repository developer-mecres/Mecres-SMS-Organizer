package com.mecres.smsorganizer.telephony

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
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
            runCatching {
                val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull().orEmpty()
        }
        return name.ifEmpty { null }
    }
}
