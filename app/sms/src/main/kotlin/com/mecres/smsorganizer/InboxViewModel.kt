package com.mecres.smsorganizer

import com.mecres.smsorganizer.parse.SenderNormalizer
import com.mecres.smsorganizer.parse.SenderKind
import com.mecres.smsorganizer.model.reactionText
import com.mecres.smsorganizer.telephony.Reactions
import com.mecres.core.telemetry.TelemetryEvent
import com.mecres.core.common.reporting
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.mecres.smsorganizer.model.Attachment
import com.mecres.smsorganizer.model.DefaultSim
import com.mecres.smsorganizer.model.SearchHit
import com.mecres.smsorganizer.telephony.Blocking
import com.mecres.smsorganizer.telephony.SenderCategories
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.telephony.Stars
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.mapLatest
import com.mecres.smsorganizer.telephony.MmsImages
import com.mecres.smsorganizer.telephony.MmsTransport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import com.mecres.smsorganizer.telephony.Inbox
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class InboxViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: InboxRepository,
    private val notifier: SmsNotifier,
    private val sms: SmsSender,
    private val mms: MmsTransport,
    private val saved: SavedStateHandle,
    val settings: SettingsStore,
) : ViewModel() {
    private val refresh = MutableStateFlow(0) // bumped on resume, so a newly granted SMS role is picked up
    private val filter = saved.getStateFlow("filter", settings.settings.value.defaultFilter.name)
    val openThreadId: StateFlow<Long?> = saved.getStateFlow<Long?>("thread", null)

    // Kept apart from the messages, so the screen knows at once, not after a long first load.
    private val held = refresh.map { DefaultSmsRole.isHeld(context) to DefaultSmsRole.canRead(context) }
    private var loadedAll = false
    private var loadFailed = false
    /** What the inbox reading depends on. The reading follows new messages by itself, so coming back to the app does not start it again. */
    private val access = refresh.map { Triple(DefaultSmsRole.isHeld(context), DefaultSmsRole.canRead(context), context.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) }
        .distinctUntilChanged { old, new -> !loadFailed && old == new }
    private val inbox = access.flatMapLatest {
        repo.inbox(quickFirst = !loadedAll).onEach {
            loadedAll = it.complete
            loadFailed = !it.complete && it.items.isEmpty()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Inbox())

    val messages: StateFlow<MessagesUiState> = combine(held, inbox, filter) { (held, canRead), box, name ->
        MessagesUiState(
            filter = MessageFilter.valueOf(name), unread = MessageFilter.unreadCounts(box.items), items = box.items,
            senderNames = box.senderNames, isDefaultSmsApp = held, canRead = canRead, loading = canRead && !box.complete,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagesUiState(isDefaultSmsApp = DefaultSmsRole.isHeld(context), canRead = DefaultSmsRole.canRead(context), loading = true))

    /**
     * Returns when the list is loaded, or after [LOAD_WAIT_MS]. Heavy work that can wait (opening the encrypted
     * database, reading texts for Finance) uses this, so it does not compete with the first screen. Starts the loading.
     */
    suspend fun awaitLoaded() {
        if (openThreadId.value != null) return // a conversation is on screen, not the list
        withTimeoutOrNull(LOAD_WAIT_MS) { messages.first { !it.loading } }
    }

    val conversation: StateFlow<Conversation?> = combine(openThreadId, refresh) { id, _ -> id }
        .flatMapLatest { id -> if (id == null) flowOf(null) else repo.conversation(id) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val sims = SimGate(context) { (settings.settings.value.defaultSim as? DefaultSim.Fixed)?.subscriptionId }
    /** The unsent reply of the open thread. */
    val reply: StateFlow<String> = saved.getStateFlow("reply", "")
    fun onReply(text: String) { saved["reply"] = text }

    private val sender = MessageSender(context, sms, mms)
    val photo = PhotoDraft(context, saved)
    val voice = VoiceController(context, viewModelScope, saved, settings)
    private val failed = MutableStateFlow(false)
    val photoFailed: StateFlow<Boolean> = failed
    fun onPhoto(uri: Uri?) { failed.value = false; if (uri != null) viewModelScope.launch { photo.choose(uri) } }
    fun removePhoto() { failed.value = false; photo.clear() }

    fun canReply(c: Conversation): Boolean {
        val home = homeCountry(context)
        val people = recipientsOf(c.address)
        return people.isNotEmpty() && people.all { Recipients.sendable(it, home) != null }
    }

    fun send(c: Conversation) {
        sims.run { subId ->
            val text = reply.value
            val file = photo.file
            voice.stop(keep = true)
            val note = voice.file
            val seconds = voice.seconds
            if (text.isBlank() && file == null && note == null) return@run // a second tap: the first already took them
            saved["reply"] = ""
            photo.clear(delete = false)
            voice.clear(delete = false)
            viewModelScope.launch {
                if (sender.send(recipientsOf(c.address), text, file, subId, c.threadId, note) == null) {
                    if (note != null) voice.restore(note, seconds)
                    saved["reply"] = text
                    if (file != null) { photo.restore(file); failed.value = true }
                }
            }
        }
    }

    /** A failed text or (negative id) picture message. */
    fun retry(id: Long) {
        sims.run { subId -> viewModelScope.launch { if (id < 0) mms.retry(-id, subId) else sms.retry(id, subId) } }
    }

    fun download(id: Long) { viewModelScope.launch { mms.download(-id, null) } }

    suspend fun loadImage(attachment: Attachment, maxSide: Int): ImageBitmap? =
        withContext(Dispatchers.IO) { MmsImages.decodePart(context, attachment.partId, maxSide)?.asImageBitmap() }

    /** The part the user is choosing a place for. */
    fun onSaveRequested(attachment: Attachment) { saved["save"] = attachment.partId }

    fun saveTo(target: Uri?) {
        val partId = saved.get<Long>("save") ?: return
        if (target == null) return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                reporting("InboxViewModel.1") {
                    val source = context.contentResolver.openInputStream(Uri.parse("content://mms/part/$partId")) ?: error("unreadable")
                    source.use { i -> context.contentResolver.openOutputStream(target)!!.use { o -> i.copyTo(o) } }
                }.isSuccess
            }
            val strings = ResourceStrings(context)
            Toast.makeText(context, strings.get(if (ok) "mms_saved" else "mms_save_failed"), Toast.LENGTH_SHORT).show()
        }
    }

    val query: StateFlow<String> = saved.getStateFlow("query", "")
    fun onQuery(text: String) { saved["query"] = text }
    val results: StateFlow<List<SearchHit>> = combine(query, refresh) { q, _ -> q }
        .mapLatest { delay(200); repo.search(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun toggleStar(id: Long) = Stars(context).toggle(id)

    /** A message being moved to another category: what the picker shows and what the change acts on. */
    private val picking = MutableStateFlow<com.mecres.smsorganizer.telephony.CategoryTarget?>(null)
    val categoryPicker: StateFlow<com.mecres.smsorganizer.telephony.CategoryTarget?> = picking

    /** Opens the picker for [messageId] in [threadId], or for the message that decides the conversation's category. */
    fun pickCategory(threadId: Long, messageId: Long? = null) {
        viewModelScope.launch {
            val target = repo.categoryTarget(threadId, messageId)
            if (target == null) Toast.makeText(context, ResourceStrings(context).get("cat_no_text"), Toast.LENGTH_SHORT).show()
            picking.value = target
        }
    }

    fun dismissCategoryPicker() { picking.value = null }

    /** A community question about a conversation's newest message: the message, and the choices to show. */
    class MessageQuestion internal constructor(val threadId: Long, val target: com.mecres.smsorganizer.telephony.CategoryTarget, val ui: com.mecres.smsorganizer.messages.CommunityQuestionUi)
    private val asking = MutableStateFlow<MessageQuestion?>(null)
    val communityQuestion: StateFlow<MessageQuestion?> = asking

    /**
     * Looks for a community question about [threadId] when it is opened (Arif, 29 Dec 2026): only for contributors,
     * only when the community still needs answers for that format, never for a one-time code, a personal message or
     * a contact, never once the user chose a category for it, at most 3 a day and never the same one twice.
     */
    fun checkQuestion(threadId: Long) {
        if (asking.value?.threadId != threadId) asking.value = null
        viewModelScope.launch {
            val now = settings.settings.value
            if (!Community.isOn(context, now)) return@launch
            val target = repo.categoryTarget(threadId, null) ?: return@launch
            val store = com.mecres.smsorganizer.telephony.MessageCategories.store(context)
            val found = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val chose = store.lookupChoice(target.correction.address, target.correction.senderKey, target.correction.body) != null
                val q = Community.messageQuestion(context, now, target)
                val key = Community.messageQuestionKey(target)
                if (key == null || !com.mecres.smsorganizer.parse.community.CommunityAsk.mayAskAboutMessage(q, target.current, target.isContact, chose, true)) null
                else if (!Community.asks(context).tryAsk(key, System.currentTimeMillis())) null
                else q
            } ?: return@launch
            val options = if (found.disputed) found.messageCounts().map { (c, n) -> c to n }
                else listOf(Category.TRANSACTIONS, Category.PROMOTIONS, Category.SERVICES, Category.GOVERNMENT).map { it to null }
            if (found.disputed && options.isEmpty()) return@launch
            asking.value = MessageQuestion(threadId, target, com.mecres.smsorganizer.messages.CommunityQuestionUi(found.disputed, options))
        }
    }

    /** The answer is the user's own choice on this phone, and their vote: a yes to a suggested category counts too. */
    fun answerQuestion(category: Category) {
        val q = asking.value ?: return
        asking.value = null
        changeCategory(q.target, category, allFromSender = false)
    }

    /** "Something else": the full picker for the same message. */
    fun answerQuestionWithPicker() {
        val q = asking.value ?: return
        asking.value = null
        picking.value = q.target
    }

    fun dismissQuestion() { asking.value = null }

    /** What the last change did, for the Undo on the snackbar. */
    class CategoryChange internal constructor(
        val to: Category, internal val undo: com.mecres.smsorganizer.parse.community.CategoryCorrections.Undo,
        internal val senderBefore: Category?, internal val allFromSender: Boolean, internal val address: String,
        @Volatile internal var shareId: String? = null,
    ) {
        /** Orders the queuing of the report and an Undo, so an Undo pressed while the report is being queued still takes it back. */
        internal val lock = kotlinx.coroutines.sync.Mutex()
        internal var undone = false
    }
    private val changes = MutableStateFlow<CategoryChange?>(null)
    /** The change the snackbar offers to undo; null once it is gone. */
    val lastCategoryChange: StateFlow<CategoryChange?> = changes

    /**
     * Files the picked message under [category] at once (the list moves it straight away) and, when the user
     * contributes, queues the masked report, which waits long enough for Undo. With [allFromSender] the whole sender
     * is filed there too, as the older sender choice did.
     */
    fun changeCategory(target: com.mecres.smsorganizer.telephony.CategoryTarget, category: Category, allFromSender: Boolean) {
        picking.value = null
        val address = target.correction.address
        val store = com.mecres.smsorganizer.telephony.MessageCategories.store(context)
        val undo = store.set(target.correction, category)
        val senderBefore = senderCategories.of(address)
        if (allFromSender) senderCategories.set(address, category) else com.mecres.smsorganizer.telephony.MessageCategories.changed()
        val change = CategoryChange(category, undo, senderBefore, allFromSender, address)
        changes.value = change
        viewModelScope.launch {
            change.lock.withLock {
                if (change.undone) return@withLock
                val id = Community.reportMessage(context, settings.settings.value, target, target.current, category) ?: return@withLock
                change.shareId = id
                // Teal handshake: this choice went (or is about to go) to the community.
                store.markShared(target.correction)
                com.mecres.smsorganizer.telephony.MessageCategories.changed()
            }
        }
    }

    /** Puts back what [change] did, unless a newer choice was made since; the queued report is taken back too. */
    fun undoCategoryChange(change: CategoryChange) {
        if (changes.value === change) changes.value = null
        val store = com.mecres.smsorganizer.telephony.MessageCategories.store(context)
        store.undo(change.undo)
        if (change.allFromSender && senderCategories.of(change.address) == change.to) senderCategories.set(change.address, change.senderBefore)
        com.mecres.smsorganizer.telephony.MessageCategories.changed()
        viewModelScope.launch {
            change.lock.withLock {
                change.undone = true
                change.shareId?.let { Community.cancel(context, it) }
            }
        }
    }

    fun categoryChangeShown(change: CategoryChange) { if (changes.value === change) changes.value = null }

    private val senderCategories = SenderCategories(context)

    /**
     * Whether reacting also texts the other side. Never to short codes (a text to one can be charged at a premium),
     * names that cannot be answered, or a conversation that looks like a scam.
     */
    fun reactionSends(c: Conversation): Boolean {
        val home = homeCountry(context)
        val people = recipientsOf(c.address)
        return DefaultSmsRole.isHeld(context) && people.isNotEmpty() && c.messages.none { it.isScam } &&
            people.all { Recipients.sendable(it, home) != null && SenderNormalizer.normalize(it, home).kind == SenderKind.PHONE }
    }

    /** Puts [emoji] on a message, or takes it off if it is already there. */
    fun react(c: Conversation, messageId: Long, emoji: String) {
        val message = c.messages.firstOrNull { it.id == messageId } ?: return
        val reactions = Reactions(context)
        if (message.reaction == emoji || !message.incoming || !reactionSends(c)) {
            reactions.set(messageId, emoji.takeIf { it != message.reaction })
            return
        }
        sims.run { subId ->
            reactions.set(messageId, emoji)
            val quoted = message.body.ifEmpty { if (message.attachments.any { it.isAudio }) "\uD83C\uDFA4" else "\uD83D\uDCF7" }
            viewModelScope.launch {
                if (sender.send(recipientsOf(c.address), reactionText(emoji, quoted), null, subId, c.threadId) == null) reactions.set(messageId, message.reaction)
            }
        }
    }

    private val blocking = Blocking(context)
    private val blockedState = MutableStateFlow<List<String>>(emptyList())
    val blocked: StateFlow<List<String>> = blockedState
    fun loadBlocked() { viewModelScope.launch { blockedState.value = withContext(Dispatchers.IO) { blocking.list() } } }
    fun unblock(address: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { blocking.unblock(address) }
            loadBlocked()
        }
    }
    fun block(address: String) {
        viewModelScope.launch {
            if (withContext(Dispatchers.IO) { blocking.block(address) }) {
                Toast.makeText(context, ResourceStrings(context).get("toast_blocked"), Toast.LENGTH_LONG).show()
                close()
            }
        }
    }

    fun onFilter(f: MessageFilter) { Analytics.track(TelemetryEvent.FILTER_TAPPED, mapOf("filter" to f.analyticsName)); saved["filter"] = f.name }
    fun open(threadId: Long) {
        if (saved.get<Long?>("thread") != threadId) {
            saved["reply"] = ""
            removePhoto()
            voice.release()
            voice.clear()
        }
        saved["thread"] = threadId
    }
    fun close() {
        voice.release()
        saved["thread"] = null
    }
    override fun onCleared() = voice.release()
    private companion object { const val LOAD_WAIT_MS = 10_000L }
    fun onResume() {
        refresh.value++
        viewModelScope.launch {
            sms.failStale()
            mms.failStale()
        }
    }

    /** Called while the conversation is on screen: mark it read and drop its notifications. */
    fun onConversationShown(c: Conversation) {
        notifier.cancelThread(c.threadId)
        if (c.messages.any { it.isScam }) Analytics.track(TelemetryEvent.SCAM_WARNING_SHOWN)
        // Texts and picture messages (negative ids) are numbered separately.
        val unread = c.messages.filter { it.unread }.map { it.id }
        val newest = listOfNotNull(unread.filter { it > 0 }.maxOrNull(), unread.filter { it < 0 }.minOrNull())
        if (newest.isNotEmpty()) viewModelScope.launch { newest.forEach { repo.markRead(c.threadId, it) } }
    }
}
