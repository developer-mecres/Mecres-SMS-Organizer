package com.mecres.smsorganizer

import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.mecres.core.ui.str
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Minutes and seconds until the next hourly download; never below zero. */
internal fun countdown(last: Long, now: Long): String {
    val left = ((last + Community.EVERY_MILLIS - now) / 1000).coerceIn(0, Community.EVERY_MILLIS / 1000)
    return String.format(Locale.getDefault(), "%02d:%02d", left / 60, left % 60)
}

/** "Next update in 59:58" with a "Refresh now" button. [refresh] returns false when the download failed. */
@Composable
internal fun CommunityRow(lastRefresh: () -> Long, refresh: suspend (force: Boolean) -> Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var last by remember { mutableLongStateOf(lastRefresh()) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    suspend fun update(force: Boolean) {
        if (busy) return
        busy = true
        try { failed = !refresh(force) } finally { busy = false; last = lastRefresh(); now = System.currentTimeMillis() }
    }
    LaunchedEffect(Unit) {
        var tried = 0L
        while (true) {
            now = System.currentTimeMillis()
            // When the hour is up, once a minute at most if it keeps failing.
            if (now - last >= Community.EVERY_MILLIS && now - tried >= 60_000) { tried = now; update(false) }
            delay(1000)
        }
    }
    ListItem(
        headlineContent = { Text(str("community_next", countdown(last, now)), Modifier.testTag("community_timer")) },
        supportingContent = if (failed) ({ Text(str("community_failed")) }) else null,
        trailingContent = { TextButton(onClick = { scope.launch { update(true) } }, enabled = !busy, modifier = Modifier.testTag("community_refresh")) { Text(str("community_refresh")) } },
    )
}
