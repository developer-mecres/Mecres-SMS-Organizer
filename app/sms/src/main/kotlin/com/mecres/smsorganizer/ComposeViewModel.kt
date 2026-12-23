package com.mecres.smsorganizer

import android.content.Context
import android.content.Intent
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mecres.smsorganizer.messages.ComposeUiState
import com.mecres.smsorganizer.model.ContactNumber
import com.mecres.smsorganizer.telephony.ContactNames
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.InboxRepository
import com.mecres.smsorganizer.telephony.Recipients
import com.mecres.smsorganizer.telephony.SmsSender
import com.mecres.smsorganizer.telephony.homeCountry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ComposeViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contacts: ContactNames,
    private val sender: SmsSender,
    private val repo: InboxRepository,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val to = saved.getStateFlow("to", "")
    private val body = saved.getStateFlow("body", "")
    private val refresh = MutableStateFlow(0)
    val sims = SimGate(context)
    /** Set to the thread to open once the message is stored; 0 when it is unknown. */
    val sentThread: StateFlow<Long?> = saved.getStateFlow<Long?>("sent", null)

    val state: StateFlow<ComposeUiState> = combine(to, body, to.mapLatest { contacts.suggest(it) }.flowOn(Dispatchers.IO), refresh) { t, b, found, _ ->
        ComposeUiState(t, b, found.filter { it.number != t }, Recipients.sendable(t, homeCountry(context)) != null, DefaultSmsRole.isHeld(context))
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ComposeUiState())

    fun prefill(intent: Intent) {
        if (saved.get<Boolean>("filled") == true) return
        val request = ComposeRequest.parse(intent)
        saved["to"] = request.to
        saved["body"] = request.body
        saved["filled"] = true
    }

    fun onTo(value: String) { saved["to"] = value }
    fun onPick(contact: ContactNumber) { saved["to"] = contact.number }
    fun onBody(value: String) { saved["body"] = value }
    fun onResume() { refresh.value++ }

    fun send() {
        val address = to.value
        if (Recipients.sendable(address, homeCountry(context)) == null || body.value.isBlank()) return
        sims.run { subId ->
            val text = body.value
            if (text.isBlank()) return@run // a second tap: the first already took the text
            saved["body"] = ""
            viewModelScope.launch {
                val id = sender.send(address, text, subId)
                if (id == null) saved["body"] = text else saved["sent"] = repo.threadIdOf(id) ?: 0L
            }
        }
    }
}
