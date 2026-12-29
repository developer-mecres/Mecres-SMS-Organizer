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
import androidx.compose.ui.platform.testTag
import com.mecres.core.ui.str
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
        // The daily run does the rest; this row only says so, quietly (Arif, 29 Dec 2026).
        supportingContent = { Text(str(if (failed) "community_failed" else "community_daily_note"), modifier = Modifier.testTag("community_daily_note")) },
    )
}
