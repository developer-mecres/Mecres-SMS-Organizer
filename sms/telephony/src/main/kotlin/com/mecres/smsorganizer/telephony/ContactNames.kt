package com.mecres.smsorganizer.telephony

import com.mecres.core.common.reporting
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import com.mecres.smsorganizer.model.ContactNumber
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Contact name for a sender, or null (not a contact, or contacts not allowed). The whole address book is read once
 * and kept until it changes: asking once per conversation took seven seconds for 850 conversations. Thread safe.
 */
@Singleton
class ContactNames @Inject constructor(@ApplicationContext private val context: Context) {
    @Volatile private var book: Map<String, String>? = null
    private var watching = false

    fun nameFor(address: String): String? {
        // Sender ids such as "VM-HDFCBK" are never in the address book.
        if (address.isBlank() || address.any(Char::isLetter) || !allowed()) return null
        return (book ?: load())?.get(key(address))
    }

    /** Reads the address book ahead of the first [nameFor]. Blocking. */
    fun preload() { if (book == null && allowed()) load() }

    private fun allowed() = context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    @Synchronized private fun load(): Map<String, String>? = book ?: reporting("ContactNames.1") {
        if (!watching) {
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) { book = null }
            }
            context.contentResolver.registerContentObserver(ContactsContract.AUTHORITY_URI, true, observer)
            watching = true
        }
        val names = HashMap<String, String>()
        context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(0).orEmpty()
                val name = c.getString(1).orEmpty()
                if (number.isNotEmpty() && name.isNotEmpty()) names.putIfAbsent(key(number), name)
            }
        }
        names.also { book = it }
    }.getOrNull()

    /** The last nine digits, so "+91 98..." and "098..." are the same person; short numbers must match in full. */
    private fun key(number: String): String {
        val digits = number.filter(Char::isDigit)
        return if (digits.length >= 9) digits.takeLast(9) else digits.ifEmpty { number }
    }

    /** Every contact phone number by name, each number once, for the contact picker. Call off the main thread. */
    fun all(): List<ContactNumber> {
        if (!allowed()) return emptyList()
        return reporting("ContactNames.3") {
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.NUMBER, Phone.DISPLAY_NAME), null, null, "${Phone.DISPLAY_NAME} COLLATE LOCALIZED ASC")?.use { c ->
                buildList {
                    while (c.moveToNext()) {
                        val number = c.getString(0).orEmpty()
                        if (number.isNotBlank()) add(ContactNumber(c.getString(1).orEmpty().ifBlank { number }, number))
                    }
                }.distinctBy { key(it.number) }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }

    /** Phone numbers of contacts matching [query], for the New message screen. */
    fun suggest(query: String): List<ContactNumber> {
        if (query.isBlank() || !allowed()) return emptyList()
        return reporting("ContactNames.2") {
            val uri = Uri.withAppendedPath(Phone.CONTENT_FILTER_URI, Uri.encode(query))
            context.contentResolver.query(uri, arrayOf(Phone.DISPLAY_NAME, Phone.NUMBER), null, null, null)?.use { c ->
                buildList { while (c.moveToNext() && size < 8) add(ContactNumber(c.getString(0).orEmpty(), c.getString(1).orEmpty())) }
            }.orEmpty()
        }.getOrDefault(emptyList())
    }
}
