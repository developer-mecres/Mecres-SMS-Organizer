package com.mecres.smsorganizer.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.designsystem.LocalMecresDensity
import com.mecres.core.designsystem.MecresDensity
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.MessageFilter
import com.mecres.smsorganizer.model.MessageSummary
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class MessagesUiState(
    val filter: MessageFilter = MessageFilter.DEFAULT,
    val unread: Map<MessageFilter, Int> = emptyMap(),
    val items: List<MessageSummary> = emptyList(),
    val senderNames: Map<String, String> = emptyMap(),
    val isDefaultSmsApp: Boolean = true,
    /** Messages can be shown, with or without being the SMS app. */
    val canRead: Boolean = true,
    val loading: Boolean = false,
)

/** Key in the supplied strings for each chip; `_short` variants exist for some (self-healing). */
val MessageFilter.labelKey: String get() = "chip_" + analyticsName

/**
 * Messages tab (mockup + Arif's screenshot): big "Messages" title, search and three-dot icons, pill chips with red
 * unread dots, list. New message is a floating button bottom-right (Arif approved it, 2026-12-24).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessagesScreen(
    state: MessagesUiState,
    onFilter: (MessageFilter) -> Unit,
    onSearch: () -> Unit,
    onMenu: () -> Unit,
    onOpen: (MessageSummary) -> Unit,
    onAllowReading: () -> Unit = {},
    onMakeDefault: () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    onNew: () -> Unit = {},
    onLongPress: (MessageSummary) -> Unit = {},
    /** "2 scheduled messages", shown above the list while texts are scheduled. */
    scheduledCard: (@Composable () -> Unit)? = null,
) {
    val density = LocalMecresDensity.current
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(18.dp, 14.dp, 6.dp, 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(str("nav_messages"), fontSize = density.titleSize, style = MaterialTheme.typography.headlineLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("title"))
            IconButton(onClick = onSearch, modifier = Modifier.testTag("search")) { Icon(Icons.Filled.Search, contentDescription = str("common_search")) }
            IconButton(onClick = onMenu, modifier = Modifier.testTag("overflow")) { Icon(Icons.Filled.MoreVert, contentDescription = str("common_more_options")) }
        }
        if (!state.isDefaultSmsApp) {
            Row(Modifier.fillMaxWidth().background(LocalMecresColors.current.dangerBg).padding(12.dp).testTag("banner_make_default"), verticalAlignment = Alignment.CenterVertically) {
                Text(str(if (state.canRead) "readonly_banner" else "readonly_no_access"), modifier = Modifier.weight(1f), color = LocalMecresColors.current.dangerInk)
                if (!state.canRead) TextButton(onClick = onAllowReading, modifier = Modifier.testTag("allow_reading")) { Text(str("readonly_allow")) }
                TextButton(onClick = onMakeDefault) { Text(str("role_set")) }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (f in MessageFilter.entries) {
                Box {
                    FilterChip(
                        shape = CircleShape,
                        selected = state.filter == f,
                        onClick = { onFilter(f) },
                        label = { Text(str(f.labelKey), fontSize = density.chipTextSize) },
                        modifier = Modifier.heightIn(min = density.chipHeight).testTag("chip_${f.analyticsName}"),
                    )
                    if ((state.unread[f] ?: 0) > 0) {
                        Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 6.dp).size(8.dp).background(LocalMecresColors.current.unreadDot, CircleShape).testTag("dot_${f.analyticsName}"))
                    }
                }
            }
        }
        scheduledCard?.invoke()
        val visible = remember(state.items, state.filter) { state.items.filter { state.filter.matches(it) } }
        if (visible.isEmpty()) {
            if (state.loading) {
                CircularProgressIndicator(Modifier.padding(24.dp).align(Alignment.CenterHorizontally).testTag("loading"))
            } else {
                Text(str("msg_empty_filter", str(state.filter.labelKey)), modifier = Modifier.padding(24.dp).testTag("empty"))
            }
        } else {
            // The keyed list keeps its place, which would leave an arriving message just above the screen.
            val newest = visible.first().id
            remember(newest) {
                if (!listState.isScrollInProgress && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
                    listState.requestScrollToItem(0)
                }
                newest
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 88.dp)) {
                itemsIndexed(visible, key = { _, it -> "${it.id.kind}:${it.id.providerId}" }) { index, m ->
                    val name = state.senderNames[m.address] ?: m.address
                    ListItem(
                        leadingContent = { Avatar(name, m.isScam) },
                        headlineContent = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = density.bodySize,
                                    fontWeight = if (m.unread) FontWeight.Bold else FontWeight.SemiBold, color = if (m.isScam) LocalMecresColors.current.danger else LocalMecresColors.current.ink)
                                Text(rowTime(m.dateMillis), maxLines = 1, fontSize = density.captionSize, fontWeight = if (m.unread) FontWeight.Bold else null,
                                    color = if (m.unread) LocalMecresColors.current.primary else LocalMecresColors.current.ink2)
                            }
                        },
                        supportingContent = {
                            Column {
                                Text(m.snippet, maxLines = if (density == MecresDensity.Compact) 1 else 2, overflow = TextOverflow.Ellipsis, fontSize = density.secondarySize,
                                    fontWeight = if (m.unread) FontWeight.Bold else null, color = if (m.unread) LocalMecresColors.current.ink else LocalMecresColors.current.ink2)
                                if (m.isScam) Text(str("scam_warning"), color = LocalMecresColors.current.danger, fontWeight = FontWeight.Bold, fontSize = density.secondarySize)
                            }
                        },
                        trailingContent = if (m.unread) ({ Box(Modifier.size(8.dp).background(LocalMecresColors.current.unreadDot, CircleShape).testTag("row_dot_${m.id.providerId}")) }) else null,
                        colors = ListItemDefaults.colors(containerColor = when {
                            m.isScam -> LocalMecresColors.current.dangerBg
                            index % 2 == 1 -> LocalMecresColors.current.rowAlt
                            else -> MaterialTheme.colorScheme.background
                        }),
                                                modifier = Modifier.combinedClickable(role = Role.Button, onLongClick = { onLongPress(m) }) { onOpen(m) }.testTag("message_${m.id.providerId}"),
                    )
                }
            }
        }
    }
    if (state.canRead) {
        FloatingActionButton(onClick = onNew, shape = CircleShape, containerColor = LocalMecresColors.current.fab, contentColor = LocalMecresColors.current.fabInk, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).testTag("new_message")) {
            Icon(Icons.Filled.Edit, contentDescription = str("new_message"))
        }
    }
    }
}

/** The sender's initial in a circle; a person for bare numbers, a warning for scams. Decorative, so not read aloud. */
@Composable
private fun Avatar(name: String, scam: Boolean) {
    val c = LocalMecresColors.current
    val size = LocalMecresDensity.current.avatar
    Box(Modifier.size(size).background(if (scam) c.dangerBg else c.tint, CircleShape).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        val initial = name.firstOrNull()?.takeIf { it.isLetter() }
        when {
            scam -> Icon(Icons.Filled.Warning, null, tint = c.danger)
            initial != null -> Text(initial.uppercase(), color = c.primary, fontWeight = FontWeight.Bold)
            else -> Icon(Icons.Filled.Person, null, tint = c.primary)
        }
    }
}

/** The time for today's messages, otherwise the day. */
private fun rowTime(millis: Long): String {
    val then = Date(millis)
    val day = SimpleDateFormat("yyyyMMdd", Locale.US)
    return if (day.format(then) == day.format(Date())) DateFormat.getTimeInstance(DateFormat.SHORT).format(then)
    else SimpleDateFormat("d MMM", Locale.getDefault()).format(then)
}
