package com.mecres.smsorganizer.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.SubHeader
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.SearchHit
import java.text.DateFormat
import java.util.Date

@Composable
fun SearchScreen(query: String, results: List<SearchHit>, onQuery: (String) -> Unit, onBack: () -> Unit, onOpen: (SearchHit) -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("search_back")) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = str("common_back")) }
            OutlinedTextField(query, onQuery, Modifier.weight(1f).focusRequester(focus).testTag("search_field"), placeholder = { Text(str("search_hint")) }, singleLine = true)
        }
        if (results.isEmpty()) {
            Text(str(if (query.trim().length < 2) "search_note" else "search_no_match"), Modifier.padding(24.dp).testTag("search_empty"))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(results, key = { it.id }) { hit ->
                ListItem(
                    overlineContent = { Text(DateFormat.getDateInstance(DateFormat.SHORT).format(Date(hit.dateMillis))) },
                    headlineContent = { Text(hit.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(hit.snippet, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.clickable(role = Role.Button) { onOpen(hit) }.testTag("hit_${hit.id}"),
                )
            }
        }
    }
}

/** The system's blocked list. */
@Composable
fun BlockedScreen(blocked: List<String>, onBack: () -> Unit, onUnblock: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        SubHeader(str("set_blocked"), onBack, Modifier.testTag("blocked_back"))
        if (blocked.isEmpty()) Text(str("blocked_empty"), Modifier.padding(24.dp))
        LazyColumn(Modifier.weight(1f)) {
            items(blocked) { address ->
                ListItem(
                    headlineContent = { Text(address) },
                    trailingContent = { TextButton(onClick = { onUnblock(address) }, modifier = Modifier.testTag("unblock_$address")) { Text(str("unblock")) } },
                )
            }
        }
    }
}
