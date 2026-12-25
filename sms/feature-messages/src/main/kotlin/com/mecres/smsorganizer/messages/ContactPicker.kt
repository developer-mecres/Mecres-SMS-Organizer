package com.mecres.smsorganizer.messages

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.ContactNumber

/** Contacts whose name contains [query], or whose number contains its digits. */
fun filterContacts(contacts: List<ContactNumber>, query: String): List<ContactNumber> {
    val text = query.trim()
    if (text.isEmpty()) return contacts
    val digits = if (text.none(Char::isLetter)) text.filter(Char::isDigit) else ""
    return contacts.filter {
        it.name.contains(text, ignoreCase = true) || (digits.isNotEmpty() && it.number.filter(Char::isDigit).contains(digits))
    }
}

/** Searchable, multi-select list of contacts. Done stays pinned under the list. [current] starts ticked. */
@Composable
fun ContactPicker(contacts: List<ContactNumber>, current: List<String>, onDone: (List<String>) -> Unit, onCancel: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var picked by rememberSaveable {
        val keys = current.map(ToField::key).toSet()
        mutableStateOf(ArrayList(contacts.map { it.number }.filter { ToField.key(it) in keys }))
    }
    val shown = remember(contacts, query) { filterContacts(contacts, query) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onCancel, modifier = Modifier.testTag("picker_cancel")) { Text(str("common_cancel")) }
            OutlinedTextField(
                query, { query = it }, Modifier.weight(1f).padding(end = 4.dp).testTag("picker_search"),
                placeholder = { Text(str("common_search")) }, singleLine = true,
            )
        }
        if (contacts.isEmpty()) Text(str("compose_no_contacts"), Modifier.padding(16.dp).testTag("picker_empty"))
        LazyColumn(Modifier.weight(1f)) {
            items(shown) { c ->
                val checked = c.number in picked
                ListItem(
                    headlineContent = { Text(c.name) }, supportingContent = { Text(c.number) },
                    leadingContent = { Checkbox(checked, onCheckedChange = null) },
                    modifier = Modifier.toggleable(checked, role = Role.Checkbox) { on ->
                        picked = ArrayList(if (on) picked + c.number else picked - c.number)
                    }.testTag("pick_${c.number}"),
                )
            }
        }
        Button(onClick = { onDone(picked) }, modifier = Modifier.fillMaxWidth().padding(8.dp).testTag("picker_done")) {
            Text(str("common_done"))
        }
    }
}
