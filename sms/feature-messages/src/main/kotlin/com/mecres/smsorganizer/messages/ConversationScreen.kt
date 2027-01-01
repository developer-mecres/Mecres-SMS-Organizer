package com.mecres.smsorganizer.messages

import com.mecres.smsorganizer.model.REACTIONS
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mecres.core.designsystem.LocalMecresColors
import com.mecres.core.ui.str
import com.mecres.smsorganizer.model.Conversation
import com.mecres.smsorganizer.model.Category
import com.mecres.smsorganizer.model.CategoryOrigin
import androidx.compose.material3.AssistChip
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.mecres.smsorganizer.model.Attachment
import com.mecres.smsorganizer.model.DownloadState
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mecres.smsorganizer.model.SendState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clipToBounds
import java.text.DateFormat
import java.util.Date

/**
 * One thread, newest at the bottom, with the reply box. Links are handled by [MessageBody]. Send is measured first, so
 * the banner and messages shrink, never the button (also with the keyboard open and large text).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ConversationScreen(
    state: Conversation?,
    reply: String = "",
    onReply: (String) -> Unit = {},
    canReply: Boolean = true,
    onSend: () -> Unit = {},
    onRetry: (Long) -> Unit = {},
    photo: ImageBitmap? = null,
    photoSize: String? = null,
    onCamera: () -> Unit = {},
    voice: VoiceControls? = null,
    onAttach: () -> Unit = {},
    onRemovePhoto: () -> Unit = {},
    /** Decodes a received or sent picture part, scaled to about this many pixels. */
    loadImage: suspend (Attachment, Int) -> ImageBitmap? = { _, _ -> null },
    onSave: (Attachment) -> Unit = {},
    onDownload: (Long) -> Unit = {},
    notice: String? = null,
    onStar: (Long) -> Unit = {},
    onReact: (messageId: Long, emoji: String) -> Unit = { _, _ -> },
    /** True when a reaction to a received message is also texted, which the picker then says. */
    reactionSends: Boolean = false,
    /** Null hides the menu entry (groups cannot be blocked as one). */
    onBlock: (() -> Unit)? = null,
    /** Null hides the call icon (groups, and senders that are not a phone number). */
    onCall: (() -> Unit)? = null,
    onOpenLink: (url: String, scam: Boolean) -> Unit = { _, _ -> },
    /** The category the conversation is filed under; shown as a label that can be tapped to change it. */
    category: Category? = null,
    /** Where [category] came from, for the handshake mark. */
    categoryOrigin: CategoryOrigin = CategoryOrigin.NONE,
    /** Opens "Change category": for one message by id, or for the conversation's deciding message with null. Null hides it. */
    onChangeCategory: ((messageId: Long?) -> Unit)? = null,
    /** A community question about this conversation's newest message, or null. */
    question: CommunityQuestionUi? = null,
    onAnswerQuestion: (Category) -> Unit = {},
    onOtherAnswer: () -> Unit = {},
    onDismissQuestion: () -> Unit = {},
    /** Scheduled texts for this conversation, shown under the newest message. */
    scheduled: List<ScheduledUi> = emptyList(),
    onScheduledTap: (ScheduledUi) -> Unit = {},
    schedule: ScheduleControls? = null,
) {
    var confirmBlock by remember { mutableStateOf(false) }
    val colors = LocalMecresColors.current
    val list = rememberLazyListState()
    var viewing by remember { mutableStateOf<Attachment?>(null) }
    // Only received text can be moved; a conversation of sent messages or pictures offers no category change.
    val move = onChangeCategory?.takeIf { state?.messages?.any { it.incoming && it.download == null && it.body.isNotBlank() } == true }
    // A keyed reverse list keeps the old position, which would hide a message just sent.
    val newest = state?.messages?.firstOrNull()
    LaunchedEffect(newest?.id) { if (newest != null && !newest.incoming) list.scrollToItem(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).clipToBounds()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(state?.title.orEmpty(), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (onCall != null) IconButton(onClick = onCall, modifier = Modifier.testTag("call")) { Icon(Icons.Filled.Call, contentDescription = str("msg_call")) }
            if (onBlock != null || move != null) Box {
                var menu by remember { mutableStateOf(false) }
                IconButton(onClick = { menu = true }, modifier = Modifier.testTag("conversation_more")) { Icon(Icons.Filled.MoreVert, contentDescription = str("common_more_options")) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (move != null) DropdownMenuItem(text = { Text(str("cat_change")) }, onClick = { menu = false; move(null) }, modifier = Modifier.testTag("menu_change_category"))
                    if (onBlock != null) DropdownMenuItem(text = { Text(str("scam_block_sender")) }, onClick = { menu = false; confirmBlock = true }, modifier = Modifier.testTag("block"))
                }
            }
        }
        // The category, visible and tappable, so changing it is easy to find (a long press is hidden by nature).
        if (category != null && move != null) {
            val name = str("chip_${category.name.lowercase()}")
            val mark = communityMarkText(categoryOrigin)
            val spoken = listOfNotNull(str("cat_label_a11y", name), mark).joinToString(" ")
            AssistChip(
                onClick = { move(null) },
                label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = if (categoryOrigin != CategoryOrigin.NONE) ({ CommunityMark(categoryOrigin, decorative = true) }) else null,
                trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) },
                modifier = Modifier.padding(start = 16.dp, bottom = 4.dp).semantics { contentDescription = spoken }.testTag("category_label"),
            )
        }
        if (question != null) CommunityQuestionCard(question, onAnswerQuestion, onOtherAnswer, onDismissQuestion, Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        if (state?.messages?.any { it.isScam } == true) {
            Text(str("scam_warning"), Modifier.fillMaxWidth().background(colors.dangerBg).padding(12.dp).testTag("scam_banner"), color = colors.dangerInk)
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.Bottom)) {
                // Reverse layout: these come first, so they sit at the bottom, after the newest message.
                items(scheduled.asReversed(), key = { "scheduled:" + it.key }) { item -> ScheduledBubble(item) { onScheduledTap(item) } }
                items(state?.messages.orEmpty(), key = { it.id }) { m ->
                    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp), contentAlignment = if (m.incoming) Alignment.CenterStart else Alignment.CenterEnd) {
                        var picking by rememberSaveable { mutableStateOf(false) }
                        val clipboard = LocalClipboardManager.current
                        Column(
                            Modifier.widthIn(max = 480.dp)
                                .background(if (m.incoming) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp))
                                // Long press: react or copy. A screen reader offers it as the long-click action.
                                .combinedClickable(onClick = {}, onLongClick = { picking = true })
                                .padding(12.dp).testTag("bubble_${m.id}"),
                        ) {
                            DropdownMenu(expanded = picking, onDismissRequest = { picking = false }) {
                                Row(Modifier.padding(horizontal = 4.dp)) {
                                    for ((index, emoji) in REACTIONS.withIndex()) {
                                        TextButton(
                                            onClick = { picking = false; onReact(m.id, emoji) }, contentPadding = PaddingValues(0.dp),
                                            modifier = Modifier.width(48.dp).testTag("react_$index"),
                                        ) { Text(emoji, style = MaterialTheme.typography.titleLarge) }
                                    }
                                }
                                if (reactionSends && m.incoming) Text(str("react_sends"), Modifier.padding(horizontal = 16.dp).testTag("react_note"), style = MaterialTheme.typography.labelSmall)
                                if (m.body.isNotEmpty()) {
                                    DropdownMenuItem(text = { Text(str("react_copy")) }, onClick = { picking = false; clipboard.setText(AnnotatedString(m.body)) }, modifier = Modifier.testTag("copy"))
                                }
                                if (onChangeCategory != null && m.incoming && m.body.isNotBlank()) {
                                    DropdownMenuItem(text = { Text(str("cat_change")) }, onClick = { picking = false; onChangeCategory(m.id) }, modifier = Modifier.testTag("bubble_change_category"))
                                }
                            }
                            m.sender?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                            when (m.download) {
                                null -> Unit
                                DownloadState.DOWNLOADING -> Text(str("mms_downloading"))
                                DownloadState.EXPIRED -> Text(str("mms_expired"))
                                DownloadState.WAITING, DownloadState.FAILED -> TextButton(onClick = { onDownload(m.id) }, modifier = Modifier.testTag("download_${m.id}")) {
                                    Text(str(if (m.download == DownloadState.FAILED) "mms_download_failed" else "mms_tap_download"))
                                }
                            }
                            for (attachment in m.attachments) {
                                if (attachment.isAudio && voice != null) AudioRow(attachment.partId, voice)
                                if (attachment.isVideo && voice?.video != null) VideoMessage(attachment.partId, m.hidePhotos, voice) { picking = true }
                                if (attachment.isImage) {
                                    Photo(attachment, m.hidePhotos, loadImage, onLongPress = { picking = true }) { viewing = attachment }
                                } else {
                                    TextButton(onClick = { onSave(attachment) }) { Text("${str("common_save")}: ${attachment.name}") }
                                }
                            }
                            if (m.body.isNotEmpty()) MessageBody(m.id, m.body, m.isScam, onOpenLink)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(m.dateMillis)), style = MaterialTheme.typography.labelSmall)
                                IconButton(onClick = { onStar(m.id) }, modifier = Modifier.testTag("star_${m.id}")) {
                                    Icon(
                                        Icons.Filled.Star, contentDescription = str(if (m.starred) "msg_unstar" else "msg_star"),
                                        tint = if (m.starred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            m.reaction?.let { Text(it, Modifier.testTag("reaction_${m.id}"), style = MaterialTheme.typography.titleMedium) }
                            when (m.sendState) {
                                // Android reports no upload progress for picture messages, so the bar only shows that it is going.
                                SendState.SENDING -> Column {
                                    val bytes = m.attachments.sumOf { it.sizeBytes }
                                    Text(str("msg_sending") + if (bytes > 0) " · ${megabytes(bytes)}" else "", style = MaterialTheme.typography.labelSmall)
                                    if (m.attachments.isNotEmpty()) LinearProgressIndicator(Modifier.width(120.dp).padding(top = 2.dp).testTag("progress_${m.id}"))
                                }
                                SendState.SENT -> Text(str("msg_sent"), style = MaterialTheme.typography.labelSmall)
                                SendState.DELIVERED -> Text(str("msg_delivered"), style = MaterialTheme.typography.labelSmall)
                                SendState.FAILED -> TextButton(onClick = { onRetry(m.id) }, modifier = Modifier.testTag("retry_${m.id}")) { Text(str("msg_not_sent"), color = colors.dangerInk) }
                                null -> Unit
                            }
                        }
                    }
                }
            }
        }
        }
        if (notice != null) Text(notice, Modifier.padding(horizontal = 16.dp).testTag("notice"), color = colors.dangerInk)
        if (canReply) Composer(reply, onReply, enabled = reply.isNotBlank() || photo != null || voice?.state?.draft != null, onSend = onSend, photo = photo, onAttach = onAttach, onRemovePhoto = onRemovePhoto, photoSize = photoSize, onCamera = onCamera, voice = voice, note = notice, schedule = schedule)
        else if (state != null) Text(str("msg_cant_reply"), Modifier.fillMaxWidth().padding(16.dp).testTag("cant_reply"))
    }
    if (confirmBlock && onBlock != null) {
        AlertDialog(
            onDismissRequest = { confirmBlock = false },
            title = { Text(str("scam_block_sender")) },
            text = { Text(state?.title.orEmpty()) },
            confirmButton = { TextButton(onClick = { confirmBlock = false; onBlock() }, modifier = Modifier.testTag("block_confirm")) { Text(str("common_ok")) } },
            dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text(str("common_cancel")) } },
        )
    }
    viewing?.let { PhotoViewer(it, loadImage, onSave = { onSave(it) }, onClose = { viewing = null }) }
}

/** True when [address] is a phone number the dialler can take, not a named sender ID or a group. */
fun isCallable(address: String): Boolean = address.count { it.isDigit() } >= 3 && address.all { it.isDigit() || it in "+ -()" }

/** A picture in a bubble. From a stranger it is not even decoded until tapped. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Photo(attachment: Attachment, hidden: Boolean, load: suspend (Attachment, Int) -> ImageBitmap?, onLongPress: () -> Unit, onOpen: () -> Unit) {
    var shown by rememberSaveable(attachment.partId) { mutableStateOf(!hidden) }
    if (!shown) {
        TextButton(onClick = { shown = true }, modifier = Modifier.testTag("show_photo_${attachment.partId}")) { Text(str("mms_show_photo")) }
        return
    }
    val image by produceState<Result<ImageBitmap?>?>(null, attachment.partId) { value = Result.success(load(attachment, 720)) }
    val bitmap = image?.getOrNull()
    if (bitmap != null) {
        Image(bitmap, contentDescription = str("msg_photo"), modifier = Modifier.heightIn(max = 240.dp).combinedClickable(role = Role.Button, onLongClick = onLongPress, onClick = onOpen).testTag("photo_${attachment.partId}"))
    } else if (image != null) {
        Text(str("mms_photo_failed"))
    }
}

/** Full screen. Save and Close stay pinned below the picture. */
@Composable
private fun PhotoViewer(attachment: Attachment, load: suspend (Attachment, Int) -> ImageBitmap?, onSave: () -> Unit, onClose: () -> Unit) {
    val image by produceState<ImageBitmap?>(null, attachment.partId) { value = load(attachment, 2048) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    image?.let { Image(it, contentDescription = str("msg_photo"), modifier = Modifier.fillMaxSize()) }
                }
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onSave, modifier = Modifier.testTag("viewer_save")) { Text(str("common_save")) }
                    TextButton(onClick = onClose, modifier = Modifier.testTag("viewer_close")) { Text(str("common_close")) }
                }
            }
        }
    }
}
