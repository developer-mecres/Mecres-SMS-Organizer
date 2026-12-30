package com.mecres.smsorganizer

import com.mecres.core.common.ErrorReport
import android.annotation.SuppressLint
import android.content.Context
import com.mecres.core.ui.StringLookup
import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves the supplied translation keys from this app's resources (all 120 languages). Keys are looked up by name,
 * so res/raw/keep.xml keeps every string from resource shrinking (docs/decisions.md D-009).
 */
class ResourceStrings(private val context: Context) : StringLookup {
    private val ids = ConcurrentHashMap<String, Int>()

    @SuppressLint("DiscouragedApi")
    override fun get(key: String, vararg args: Any): String {
        val id = ids.getOrPut(key) { context.resources.getIdentifier(key, "string", context.packageName) }
        if (id == 0) return key
        if (args.isEmpty()) return context.getString(id)
        // A translation with a broken placeholder must not crash the screen: show the text unformatted
        // (PlaceholderConsistencyTest stops such files at build time).
        return try { context.getString(id, *args) } catch (e: java.util.IllegalFormatException) { ErrorReport.report("ResourceStrings.1", e); context.getString(id) }
    }
}
