package com.mecres.smsorganizer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.content.Intent
import android.net.Uri
import com.mecres.smsorganizer.telephony.MmsTransport
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mecres.smsorganizer.messages.ComposeUiState
import com.mecres.smsorganizer.messages.ToField
import com.mecres.smsorganizer.model.ContactNumber
import com.mecres.smsorganizer.model.DefaultSim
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
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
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
    sms: SmsSender,
    mms: MmsTransport,
    private val repo: InboxRepository,
    private val saved: SavedStateHandle,
    val settings: SettingsStore,
) : ViewModel() {
    /** Read directly by the text fields: a value that arrives late loses typed characters. */
    val to = saved.getStateFlow("to", "")
    val body = saved.getStateFlow("body", "")
    private val refresh = MutableStateFlow(0)
    val sims = SimGate(context) { (settings.settings.value.defaultSim as? DefaultSim.Fixed)?.subscriptionId }
    private val sender = MessageSender(context, sms, mms)
    val photo = PhotoDraft(context, saved)
    val voice = VoiceController(context, viewModelScope, saved, settings)
    override fun onCleared() = voice.release()
    private val failed = MutableStateFlow(false)
    /** The photo could not be sent (too large or not a picture). */
    val photoFailed: StateFlow<Boolean> = failed
    fun onPhoto(uri: Uri?) { failed.value = false; if (uri != null) viewModelScope.launch { photo.choose(uri) } }
    fun removePhoto() { failed.value = false; photo.clear() }
    /** Set to the thread to open once the message is stored; 0 when it is unknown. */
    val sentThread: StateFlow<Long?> = saved.getStateFlow<Long?>("sent", null)

    private val denied = MutableStateFlow(false)
    private val book = MutableStateFlow<List<ContactNumber>?>(null)
    /** Every contact while the picker is open, else null. */
    val picker: StateFlow<List<ContactNumber>?> = book
    private var loading: Job? = null

    /** Suggestions for what is being typed, and names for the people already chosen. */
    private val lookup = combine(to, refresh) { t, _ -> t }.mapLatest { t ->
        val chosen = ToField.chosen(t)
        val taken = chosen.map(ToField::key).toSet()
        val found = contacts.suggest(ToField.draft(t).trim()).distinctBy { ToField.key(it.number) }.filter { ToField.key(it.number) !in taken }
        val names = chosen.mapNotNull { number -> contacts.nameFor(number)?.let { number to it } }.toMap()
        found to names
    }.flowOn(Dispatchers.IO)

    val state: StateFlow<ComposeUiState> = combine(to, body, lookup, refresh, denied) { t, b, (found, names), _, refused ->
        val people = recipientsOf(t)
        ComposeUiState(
            t, b, found.filter { it.number != ToField.draft(t) }, allSendable(people), DefaultSmsRole.isHeld(context), people.size,
            names = names, contactsDenied = refused,
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ComposeUiState())

    /** Contacts access was granted: read the list and show the picker. */
    fun openPicker() {
        denied.value = false
        refresh.value++
        loading?.cancel()
        loading = viewModelScope.launch { book.value = withContext(Dispatchers.IO) { contacts.all() } }
    }

    fun closePicker() {
        loading?.cancel()
        book.value = null
    }

    fun onContactsDenied() { denied.value = true }

    fun onPicked(numbers: List<String>) {
        saved["to"] = ToField.select(to.value, book.value.orEmpty().map { it.number }, numbers)
        closePicker()
    }

    fun prefill(intent: Intent) {
        if (saved.get<Boolean>("filled") == true) return
        val request = ComposeRequest.parse(intent)
        saved["to"] = request.to
        saved["body"] = request.body
        saved["filled"] = true
    }

    fun onTo(value: String) { saved["to"] = value }
    fun onPick(contact: ContactNumber) { saved["to"] = ToField.add(to.value, contact.number) }
    fun onBody(value: String) { saved["body"] = value }
    fun onResume() {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) denied.value = false
        refresh.value++
    }

    private fun allSendable(people: List<String>): Boolean {
        val home = homeCountry(context)
        return people.isNotEmpty() && people.all { Recipients.sendable(it, home) != null }
    }

    fun send() {
        val people = recipientsOf(to.value)
        if (!allSendable(people) || (body.value.isBlank() && photo.file == null && voice.file == null)) return
        sims.run { subId ->
            val text = body.value
            val file = photo.file
            val note = voice.file
            val seconds = voice.seconds
            if (text.isBlank() && file == null && note == null) return@run // a second tap: the first already took them
            saved["body"] = ""
            photo.clear(delete = false)
            voice.clear(delete = false)
            viewModelScope.launch {
                val id = sender.send(people, text, file, subId, voice = note)
                if (id == null) {
                    saved["body"] = text
                    if (note != null) voice.restore(note, seconds)
                    if (file != null) { photo.restore(file); failed.value = true }
                } else {
                    saved["sent"] = repo.threadIdOf(id) ?: 0L
                }
            }
        }
    }
}
