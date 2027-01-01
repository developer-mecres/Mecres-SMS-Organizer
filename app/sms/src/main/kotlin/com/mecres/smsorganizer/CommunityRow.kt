package com.mecres.smsorganizer

import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.mecres.core.common.reporting
import com.mecres.core.ui.str
import java.util.Locale
import kotlinx.coroutines.launch

/** The "Refresh now" row. Also downloads once an hour while shown. [refresh] returns false when the download failed. */
@Composable
internal fun CommunityRow(lastRefresh: () -> Long, refresh: suspend (force: Boolean) -> Boolean) {
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun update(force: Boolean) {
        if (busy) return
        busy = true
        try { failed = !refresh(force) } finally { busy = false }
    }
    ListItem(
        headlineContent = { TextButton(onClick = { scope.launch { update(true) } }, enabled = !busy, modifier = Modifier.testTag("community_refresh")) { Text(str("community_refresh")) } },
        // The periodic run does the rest; this row only says so, quietly (Arif, 29 Dec 2026).
        supportingContent = { Text(if (failed) str("community_failed") else syncNote(), modifier = Modifier.testTag("community_daily_note")) },
    )
}

/** The quiet note on how often contributions go and updates come, at the interval the Worker set (Arif, 30 Dec 2026). */
@Composable
internal fun syncNote(): String {
    val context = LocalContext.current
    val hours = remember { Community.syncHours(context) }
    val locale = LocalConfiguration.current.locales[0] ?: Locale.getDefault()
    return when (hours) {
        24 -> str("community_sync_note_daily")
        1 -> str("community_sync_note_hourly")
        else -> str("community_sync_note_hours", hoursText(hours, locale))
    }
}

/** "4 hours" in the reader's language, with the grammar each language needs for the number. */
internal fun hoursText(hours: Int, locale: Locale): String =
    reporting("CommunityRow.hours") {
        android.icu.text.MeasureFormat.getInstance(android.icu.util.ULocale.forLocale(locale), android.icu.text.MeasureFormat.FormatWidth.WIDE)
            .format(android.icu.util.Measure(hours, android.icu.util.MeasureUnit.HOUR))
    }.getOrNull() ?: "$hours h"
