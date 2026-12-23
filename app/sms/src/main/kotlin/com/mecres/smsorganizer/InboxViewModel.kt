package com.mecres.smsorganizer

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mecres.smsorganizer.messages.MessagesUiState
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.MessageFilter
import com.mecres.smsorganizer.notifications.SmsNotifier
import com.mecres.smsorganizer.telephony.DefaultSmsRole
import com.mecres.smsorganizer.telephony.InboxRepository
import com.mecres.smsorganizer.telephony.Recipients
import com.mecres.smsorganizer.telephony.SmsSender
import com.mecres.smsorganizer.telephony.homeCountry
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: InboxRepository,
    private val notifier: SmsNotifier,
    private val sender: SmsSender,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val refresh = MutableStateFlow(0) // bumped on resume, so a newly granted SMS role is picked up
    private val filter = saved.getStateFlow("filter", MessageFilter.DEFAULT.name)
    val openThreadId: StateFlow<Long?> = saved.getStateFlow<Long?>("thread", null)

    private val inbox = refresh.flatMapLatest {
        val held = DefaultSmsRole.isHeld(context)
        repo.inbox().map { held to it }
    }

    val messages: StateFlow<MessagesUiState> = combine(inbox, filter) { (held, box), name ->
        MessagesUiState(
            filter = MessageFilter.valueOf(name), unread = MessageFilter.unreadCounts(box.items), items = box.items,
            senderNames = box.senderNames, isDefaultSmsApp = held,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagesUiState(isDefaultSmsApp = DefaultSmsRole.isHeld(context), loading = true))

    val conversation: StateFlow<Conversation?> = combine(openThreadId, refresh) { id, _ -> id }
        .flatMapLatest { id -> if (id == null) flowOf(null) else repo.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val sims = SimGate(context)
    /** The unsent reply of the open thread. */
    val reply: StateFlow<String> = saved.getStateFlow("reply", "")
    fun onReply(text: String) { saved["reply"] = text }

    fun canReply(c: Conversation) = Recipients.sendable(c.address, homeCountry(context)) != null

    fun send(c: Conversation) {
        sims.run { subId ->
            val text = reply.value
            if (text.isBlank()) return@run // a second tap: the first already took the text
            saved["reply"] = ""
            viewModelScope.launch { if (sender.send(c.address, text, subId) == null) saved["reply"] = text }
        }
    }

    fun retry(id: Long) {
        sims.run { subId -> viewModelScope.launch { sender.retry(id, subId) } }
    }

    fun onFilter(f: MessageFilter) { saved["filter"] = f.name }
    fun open(threadId: Long) {
        if (saved.get<Long?>("thread") != threadId) saved["reply"] = ""
        saved["thread"] = threadId
    }
    fun close() { saved["thread"] = null }
    fun onResume() {
        refresh.value++
        viewModelScope.launch { sender.failStale() }
    }

    /** Called while the conversation is on screen: mark it read and drop its notifications. */
    fun onConversationShown(c: Conversation) {
        notifier.cancelThread(c.threadId)
        val newestUnread = c.messages.filter { it.unread }.maxOfOrNull { it.id } ?: return
        viewModelScope.launch { repo.markRead(c.threadId, newestUnread) }
    }
}
